package com.salaryflow.app.data.repo

import com.salaryflow.app.data.db.ShiftDb
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.data.db.Mappers
import com.salaryflow.app.data.db.SalaryConfigEntity
import com.salaryflow.app.data.db.MonthlyPlanEntity
import com.salaryflow.app.data.db.ScheduleEntity
import com.salaryflow.app.data.db.WorkSessionEntity
import com.salaryflow.app.engine.BreakWindow
import com.salaryflow.app.engine.DateType
import com.salaryflow.app.engine.Interval
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.SalaryCalculationEngine
import com.salaryflow.app.engine.SalaryParams
import com.salaryflow.app.engine.SalaryParamsCodec
import com.salaryflow.app.engine.DayShiftPlan
import com.salaryflow.app.engine.SessionAccrual
import com.salaryflow.app.engine.SessionStatus
import com.salaryflow.app.engine.ShiftType
import com.salaryflow.app.engine.WorkCalendar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** 班次操作结果。 */
sealed class ShiftResult {
    data object Ok : ShiftResult()
    data class Error(val message: String) : ShiftResult()
    /** 系统时间异常提示。 */
    data class ClockWarning(val message: String) : ShiftResult()
}

/**
 * 班次/打卡仓库：开始、暂停、恢复、下班、修改打卡、核对。
 * 同日允许分段打卡，写入前串行检查状态，重复打卡不会重复创建或重复计薪。
 * 不依赖后台定时任务：金额由持久化时间戳在打开时重算。
 */
class ShiftRepository(private val db: ShiftDb, private val zone: ZoneId = ZoneId.systemDefault()) {

    private val shiftLock = Mutex()
    private val sessionDao = db.workSessionDao()
    private val scheduleDao = db.scheduleDao()
    private val configDao = db.salaryConfigDao()
    private val planDao = db.monthlyPlanDao()

    /** 当前生效参数（含当月计划覆盖）。 */
    suspend fun currentParams(now: LocalDateTime): SalaryParams {
        val ym = YearMonth.from(now).toString()
        val config = activeConfig(ym) ?: throw IllegalStateException("尚未初始化工资标准")
        return Mappers.toParams(config, planDao.get(ym))
    }

    /**
     * 取当前生效工资标准。若尚未初始化（首次安装后立刻打卡、seed 协程还没跑完）
     * 则就地落一份默认标准 + 当月计划，避免 `!!` 抛空导致点打卡「看起来没反应」。
     */
    private suspend fun activeConfig(ym: String): SalaryConfigEntity {
        configDao.getActive()?.let { return it }
        configDao.getLatestForMonth(ym)?.let { return it }
        val now = ServiceLocator.now()
        val seed = Mappers.fromParams(
            ConfigRepository.Defaults.params(now),
            "首次使用自动初始化", active = true, now = System.currentTimeMillis(),
        )
        configDao.insert(seed)
        planDao.upsert(
            MonthlyPlanEntity(
                yearMonth = ym,
                plannedWorkDays = ConfigRepository.Defaults.PLANNED_WORK_DAYS,
                plannedMonthlyRegularMinutes = ConfigRepository.Defaults.PLANNED_WORK_DAYS *
                    ConfigRepository.Defaults.REGULAR_MINUTES_PER_DAY,
                plannedOvertimeMinutes = 0,
                payday = 15,
                plannedRegularMinutesPerDay = ConfigRepository.Defaults.REGULAR_MINUTES_PER_DAY,
            ),
        )
        return configDao.getActive() ?: seed
    }

    /** 解析某日排班（无自定义排班时按班次类型与参数推默认值）。 */
    suspend fun resolvePlan(date: LocalDate): DayShiftPlan {
        val ym = YearMonth.from(date).toString()
        val config = activeConfig(ym)
        val params = Mappers.toParams(config, planDao.get(ym))
        val saved = scheduleDao.get(date.toString())
        val dow = date.dayOfWeek.value // 1=Mon..7=Sun
        val isWeekend = dow >= 6
        if (saved != null) {
            return DayShiftPlan(
                date = date,
                shiftType = ShiftType.valueOf(saved.shiftType),
                overtimeMinutes = saved.overtimeMinutes,
                startOverride = saved.startOverride?.let { LocalTime.parse(it) },
                regularMinutesOverride = saved.regularMinutesOverride,
                breakWindows = saved.breakWindows?.let { BreakWindow.decodeList(it) }
                    ?: defaultWindows(params, ShiftType.valueOf(saved.shiftType)),
                dateType = DateType.valueOf(saved.dateType),
            )
        }
        // 默认排班：周一至周五白班（默认加班 2 小时），周六日休息
        return DayShiftPlan(
            date = date,
            shiftType = if (isWeekend) ShiftType.REST else ShiftType.DAY,
            overtimeMinutes = if (isWeekend) 0 else SalaryCalculationEngine.defaultOvertimeMinutes(params, ShiftType.DAY),
            startOverride = null,
            regularMinutesOverride = null,
            breakWindows = defaultWindows(params, if (isWeekend) ShiftType.REST else ShiftType.DAY),
            dateType = if (isWeekend) DateType.REST_DAY else DateType.WORKDAY,
        )
    }

    private fun defaultWindows(params: SalaryParams, type: ShiftType): List<BreakWindow> =
        if (type == ShiftType.NIGHT) params.nightBreakWindows else params.dayBreakWindows

    // ---------- 标准双休工作制：按日期自动计薪 ----------

    /** 某日生效参数。 */
    private suspend fun paramsFor(date: LocalDate): SalaryParams {
        val ym = YearMonth.from(date).toString()
        return Mappers.toParams(activeConfig(ym), planDao.get(ym))
    }

    /** 该日是否自动计薪（工作日且排班未显式设为休息）；返回当天的参数与排班。 */
    private suspend fun autoPlanOf(date: LocalDate): Pair<SalaryParams, DayShiftPlan>? {
        val saved = scheduleDao.get(date.toString())
        val savedType = saved?.let { runCatching { ShiftType.valueOf(it.shiftType) }.getOrNull() }
        if (!WorkCalendar.shouldAutoStart(date, savedType)) return null
        return paramsFor(date) to resolvePlan(date)
    }

    /**
     * 构造自动班次：起点是「计划上班时间」，不是打开 APP 的时间。
     * 历史日期直接生成已结算记录，保证进程被杀死后重开仍能按日期还原准确工资。
     */
    private fun autoEntity(
        date: LocalDate, params: SalaryParams, plan: DayShiftPlan,
        start: LocalDateTime, end: LocalDateTime, nowMs: Long,
    ): WorkSessionEntity {
        val startMs = start.atZone(zone).toInstant().toEpochMilli()
        val endMs = end.atZone(zone).toInstant().toEpochMilli()
        var e = WorkSessionEntity(
            date = date.toString(),
            shiftType = plan.shiftType.name,
            dateType = plan.dateType.name,
            plannedStart = startMs.toString(),
            plannedEnd = endMs.toString(),
            actualStartMs = startMs,
            actualEndMs = null,
            pauseSegments = "",
            breakWindows = BreakWindow.encodeList(SalaryCalculationEngine.plannedBreakWindows(params, plan)),
            breakMinutes = 0,
            spanMinutes = 0,
            plannedRegularMinutes = SalaryCalculationEngine.plannedRegularMinutes(params, plan),
            plannedOvertimeMinutes = plan.overtimeMinutes,
            status = SessionStatus.WORKING.name,
            confirmedRegularMinutes = null,
            confirmedOvertimeMinutes = null,
            accruedBase = "0.00",
            accruedWorkBonus = "0.00",
            accruedOvertimePay = "0.00",
            accruedNightAllowance = "0.00",
            configId = params.versionId,
            paramsSnapshot = SalaryParamsCodec.encode(params),
            historyLog = WorkCalendar.MARKER_AUTO,
            updatedAt = nowMs,
        )
        if (endMs <= nowMs) {
            e = e.copy(actualEndMs = endMs, status = SessionStatus.ENDED.name)
            e = recomputeAccrual(e)
        }
        return e
    }

    /**
     * 打开 APP / 回到前台：补齐当月所有应自动计薪的工作日（含进程被杀死期间的日子）。
     * 只按「实际日期 + 预设工作日规则 + 排班」判断，不依赖前台计时器。
     */
    suspend fun ensureAutoSchedule(now: LocalDateTime, from: LocalDate): List<String> = shiftLock.withLock {
        val warnings = mutableListOf<String>()
        val today = now.toLocalDate()
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        var d = from
        while (d <= today) {
            if (ensureAutoDay(d, now, nowMs) && d < today) {
                warnings.add("已自动补记 ${d} 工作日计薪，如当天请假请在排班页更正。")
            }
            d = d.plusDays(1)
        }
        closeElapsedSessions(now)
        return warnings
    }

    private suspend fun ensureAutoDay(date: LocalDate, now: LocalDateTime, nowMs: Long): Boolean {
        if (sessionDao.getByDate(date.toString()) != null) return false
        if (db.monthlySettlementDao().get(YearMonth.from(date).toString())?.sealed == true) return false
        val (params, plan) = autoPlanOf(date) ?: return false
        val (planned, end) = WorkCalendar.autoWindow(params, plan)
        if (now < planned) return false
        // 昨晚延迟打卡时，今天的自动班不能重复计入重叠时段。
        val previous = sessionDao.getByDate(date.minusDays(1).toString())
        val priorEnd = previous?.actualEndMs ?: previous?.plannedEnd?.toLongOrNull()
        val start = if (priorEnd == null) planned else maxOf(planned, java.time.Instant.ofEpochMilli(priorEnd).atZone(zone).toLocalDateTime())
        if (now < start || start >= end) return false
        return sessionDao.insert(autoEntity(date, params, plan, start, end, nowMs)) > 0
    }

    suspend fun ensureTodayAuto(now: LocalDateTime) = shiftLock.withLock {
        closeElapsedSessions(now)
        ensureAutoDay(now.toLocalDate(), now, now.atZone(zone).toInstant().toEpochMilli())
        Unit
    }

    /** 计划下班时间已过的进行中班次 → 按计划时间封口结算（含未闭合暂停段）。 */
    private suspend fun closeElapsedSessions(now: LocalDateTime) {
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        for (s in sessionDao.getActiveSessions()) {
            val plannedEndMs = s.plannedEnd.toLongOrNull() ?: continue
            if (plannedEndMs > nowMs) continue
            val startMs = s.actualStartMs ?: continue
            val endMs = maxOf(plannedEndMs, startMs)
            sessionDao.update(
                recomputeAccrual(
                    s.copy(
                        actualEndMs = endMs,
                        status = SessionStatus.ENDED.name,
                        pauseSegments = if (s.status == SessionStatus.PAUSED.name) closePause(s.pauseSegments, endMs) else s.pauseSegments,
                        updatedAt = nowMs,
                    ),
                ),
            )
        }
    }

    suspend fun startShift(now: LocalDateTime): ShiftResult = beginShift(now, false)

    suspend fun restartShift(now: LocalDateTime): ShiftResult = beginShift(now, true)

    private suspend fun beginShift(now: LocalDateTime, restart: Boolean): ShiftResult = shiftLock.withLock {
        val date = now.toLocalDate()
        closeElapsedSessions(now)
        if (db.monthlySettlementDao().get(YearMonth.from(date).toString())?.sealed == true)
            return ShiftResult.Error("当月已封存")
        if (sessionDao.getActiveSession() != null) return ShiftResult.Error("请先结束当前班次")
        val existing = sessionDao.getByDate(date.toString())
        if (existing != null && !restart) return ShiftResult.Error(existingStatusMessage(existing))
        if ((existing?.actualEndMs ?: 0) > now.atZone(zone).toInstant().toEpochMilli())
            return ShiftResult.Error("上班时间不能早于上一段下班时间")
        var plan = resolvePlan(date)
        if (plan.shiftType == ShiftType.REST) {
            // 周末/休息日手动上班：按白班时段计薪
            plan = plan.copy(
                shiftType = ShiftType.DAY,
                overtimeMinutes = 0,
                dateType = if (WorkCalendar.isWeekend(date)) DateType.REST_DAY else DateType.WORKDAY,
            )
        }
        // 周末上班一律按加班时薪（全部计薪工时），且不计入固定月薪分摊
        if (WorkCalendar.isWeekend(date)) plan = plan.copy(dateType = DateType.REST_DAY)
        val ym = YearMonth.from(date).toString()
        val config = activeConfig(ym)
        val params = Mappers.toParams(config, planDao.get(ym))
        val start = SalaryCalculationEngine.plannedStart(params, plan)
        val regular = SalaryCalculationEngine.plannedRegularMinutes(params, plan)
        val windows = SalaryCalculationEngine.plannedBreakWindows(params, plan)
        val breakMinutes = BreakWindow.totalMinutes(windows)
        // 计划下班以"实际打卡时刻"为基准：否则在非计划时段打卡（如 21:00 才上班）
        // 会得到早于上班时刻的计划下班时间，实时金额被封顶为 0，看起来"点了没反应"。
        // 计划时长至少 60 分钟，避免排班参数为 0 时算出"上班即下班"导致金额恒为 0。
        val plannedMinutes = (regular + breakMinutes + plan.overtimeMinutes).coerceAtLeast(60)
        val plannedEnd = SalaryCalculationEngine.plannedEnd(
            now, plannedMinutes, 0, 0,
        )
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val rowId = sessionDao.insert(
            WorkSessionEntity(
                date = date.toString(),
                shiftType = plan.shiftType.name,
                dateType = plan.dateType.name,
                plannedStart = start.atZone(zone).toInstant().toEpochMilli().toString(),
                plannedEnd = plannedEnd.atZone(zone).toInstant().toEpochMilli().toString(),
                actualStartMs = nowMs,
                actualEndMs = null,
                pauseSegments = "",
                breakWindows = BreakWindow.encodeList(windows),
                breakMinutes = 0,
                spanMinutes = 0,
                plannedRegularMinutes = regular,
                plannedOvertimeMinutes = plan.overtimeMinutes,
                status = SessionStatus.WORKING.name,
                confirmedRegularMinutes = null,
                confirmedOvertimeMinutes = null,
                accruedBase = "0.00",
                accruedWorkBonus = "0.00",
                accruedOvertimePay = "0.00",
                accruedNightAllowance = "0.00",
                configId = config.id,
                paramsSnapshot = SalaryParamsCodec.encode(params),
                historyLog = "",
                updatedAt = nowMs,
            ),
        )
        // insert 用了 IGNORE 策略：写不进去必须明确报错，不能"点了没反应"
        if (rowId <= 0L) return ShiftResult.Error("打卡失败：该日期已存在班次记录，请返回首页刷新后重试。")
        return ShiftResult.Ok
    }

    private fun existingStatusMessage(s: WorkSessionEntity): String = when (s.status) {
        SessionStatus.WORKING.name -> "今天已经开始上班了，无需重复打卡。"
        SessionStatus.PAUSED.name -> "今天班次正在暂停中，请先点『恢复计薪』。"
        SessionStatus.ENDED.name -> "今天已下班打卡。如需重来，请点『重新上班』（保留已结算记录）。"
        else -> "今天班次已核对。如需修改请用明细页的更正功能。"
    }

    suspend fun pauseShift(now: LocalDateTime): ShiftResult = shiftLock.withLock {
        closeElapsedSessions(now)
        val s = sessionDao.getActiveSession() ?: return ShiftResult.Error("当前没有进行中的班次")
        if (s.status != SessionStatus.WORKING.name) return ShiftResult.Error("班次不在工作中")
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        sessionDao.update(
            s.copy(
                status = SessionStatus.PAUSED.name,
                pauseSegments = appendPause(s.pauseSegments, nowMs),
                updatedAt = nowMs,
            ),
        )
        return ShiftResult.Ok
    }

    /** 恢复计薪。 */
    suspend fun resumeShift(now: LocalDateTime): ShiftResult = shiftLock.withLock {
        closeElapsedSessions(now)
        val s = sessionDao.getActiveSession() ?: return ShiftResult.Error("当前没有进行中的班次")
        if (s.status != SessionStatus.PAUSED.name) return ShiftResult.Error("班次未处于暂停状态")
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        sessionDao.update(
            s.copy(
                status = SessionStatus.WORKING.name,
                pauseSegments = closePause(s.pauseSegments, nowMs),
                updatedAt = nowMs,
            ),
        )
        return ShiftResult.Ok
    }

    /** 下班打卡。以实际下班时间为准，计划工时不代替实际工时。 */
    suspend fun endShift(now: LocalDateTime): ShiftResult = shiftLock.withLock {
        closeElapsedSessions(now)
        val s = sessionDao.getActiveSession() ?: return ShiftResult.Error("当前没有进行中的班次")
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        var updated = s.copy(
            actualEndMs = nowMs,
            status = SessionStatus.ENDED.name,
            pauseSegments = if (s.status == SessionStatus.PAUSED.name) closePause(s.pauseSegments, nowMs) else s.pauseSegments,
            updatedAt = nowMs,
        )
        updated = recomputeAccrual(updated)
        sessionDao.update(updated)
        return ShiftResult.Ok
    }

    /** 手动补录/修改打卡时间（保留修改历史）。 */
    suspend fun amendPunch(date: String, startMs: Long?, endMs: Long?, reason: String, now: LocalDateTime): ShiftResult {
        val s = sessionDao.getByDate(date) ?: return ShiftResult.Error("该日期没有班次记录")
        if (s.status == SessionStatus.REVIEWED.name) return ShiftResult.Error("已核对班次请使用更正功能")
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        var updated = s.copy(
            actualStartMs = startMs ?: s.actualStartMs,
            actualEndMs = endMs ?: s.actualEndMs,
            status = if (endMs != null) SessionStatus.ENDED.name else s.status,
            historyLog = s.historyLog + "\n" + "$now: 修改打卡 原因=$reason 原开始=${s.actualStartMs} 原结束=${s.actualEndMs}",
            updatedAt = nowMs,
        )
        updated = recomputeAccrual(updated)
        sessionDao.update(updated)
        return ShiftResult.Ok
    }

    /** 核对班次：锁定有效工时与计提结果。 */
    suspend fun reviewShift(date: String, now: LocalDateTime): ShiftResult {
        val s = sessionDao.getByDate(date) ?: return ShiftResult.Error("该日期没有班次记录")
        if (s.status != SessionStatus.ENDED.name) return ShiftResult.Error("班次尚未下班")
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val updated = recomputeAccrual(s.copy(status = SessionStatus.REVIEWED.name, updatedAt = nowMs))
        sessionDao.update(updated)
        return ShiftResult.Ok
    }

    /**
     * 进程恢复：打开 APP 时对未下班班次按时间戳校正。
     * 计划下班后未打卡的时间不计为有效工时（超过计划结束 2 小时未操作则自动按计划结束时间封口）。
     */
    suspend fun reconcileOnResume(now: LocalDateTime, autoFrom: LocalDate): List<String> {
        val warnings = mutableListOf<String>()
        // 按日期补齐自动计薪的工作日（含 APP 未打开的日子），再清理遗留未下班班次
        warnings.addAll(ensureAutoSchedule(now, autoFrom))
        val active = sessionDao.getActiveSession() ?: return warnings
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        SalaryCalculationEngine.detectClockAnomaly(active.updatedAt, nowMs)?.let { warnings.add(it) }
        return warnings
    }

    /**
     * 重算计提。
     * 有效计薪工时 = 在岗区间 − 暂停区间 − 不计薪吃饭区间（按固定钟点与区间求交）。
     * ENDED 与 REVIEWED 都写入确认工时，避免月度统计漏算"已下班未核对"的班次。
     */
    fun recomputeAccrual(s: WorkSessionEntity): WorkSessionEntity {
        val endMs = s.actualEndMs ?: return s
        val startMs = s.actualStartMs ?: return s
        if (endMs <= startMs) return s
        val params = SalaryParamsCodec.decode(s.paramsSnapshot)
        val windows = BreakWindow.decodeList(s.breakWindows)
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(startMs, endMs, windows, zone)
        val breaksMinutes = breaks.sumOf { it.minutes }
        val pauses = parsePauses(s.pauseSegments, endMs)
        val spanMinutes = (endMs - startMs) / 60_000
        val effective = SalaryCalculationEngine.effectiveMinutes(listOf(Interval(startMs, endMs)), pauses, breaks)
        val dateType = DateType.valueOf(s.dateType)
        val isNight = s.shiftType == ShiftType.NIGHT.name
        val accrual = SalaryCalculationEngine.accrueSession(params, effective, spanMinutes, breaksMinutes, dateType, isNight)
        return s.copy(
            breakMinutes = breaksMinutes,
            spanMinutes = spanMinutes,
            confirmedRegularMinutes = accrual.regularMinutes,
            confirmedOvertimeMinutes = accrual.overtimeMinutes,
            accruedBase = Money.fmtLive(accrual.baseSalaryAccrued),
            accruedWorkBonus = Money.fmtLive(accrual.workBonusAccrued),
            accruedOvertimePay = Money.fmtLive(accrual.overtimePay),
            accruedNightAllowance = Money.fmtLive(accrual.nightAllowance),
        )
    }

    /** 主进行中班次的实时计提（不写库，保留给兼容调用）。 */
    suspend fun liveAccrual(now: LocalDateTime): SessionAccrual? =
        sessionDao.getActiveSession()?.let { accrualFor(it, now) }

    /**
     * 所有进行中班次的实时计提，按「班次归属日期」返回。
     * 跨午夜夜班与当天白班可能同时在进行，必须分别计提再汇总，避免漏算或重复算。
     */
    suspend fun liveAccruals(now: LocalDateTime): Map<String, SessionAccrual> {
        val out = mutableMapOf<String, SessionAccrual>()
        for (s in sessionDao.getActiveSessions()) {
            val a = accrualFor(s, now) ?: continue
            out[s.date] = a
        }
        return out
    }

    /** 单个班次的实时计提（不写库，供首页实时展示）。 */
    internal fun accrualFor(s: WorkSessionEntity, now: LocalDateTime): SessionAccrual? {
        val startMs = s.actualStartMs ?: return null
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val params = SalaryParamsCodec.decode(s.paramsSnapshot)
        val plannedEndMs = s.plannedEnd.toLongOrNull()
        // 超过计划下班时间的部分不计入实时金额。
        // 只有当计划下班时间确实晚于上班时刻时才封顶，否则（历史/异常数据）退化为不封顶，
        // 避免出现"金额恒为 0、点了没反应"。
        val cappedEnd = if (
            plannedEndMs != null && plannedEndMs > startMs && s.status == SessionStatus.WORKING.name
        ) minOf(nowMs, plannedEndMs) else nowMs
        val end = maxOf(cappedEnd, startMs)
        val windows = BreakWindow.decodeList(s.breakWindows)
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(startMs, end, windows, zone)
        val pauses = parsePauses(s.pauseSegments, end)
        val spanSeconds = (end - startMs) / 1000
        val effectiveSeconds = SalaryCalculationEngine.effectiveSeconds(listOf(Interval(startMs, end)), pauses, breaks)
        val breakSeconds = breaks.sumOf { (it.endMs - it.startMs) / 1000 }
        // 实时展示不加"加班取整"，保证金额随秒持续增长；下班结算时才按 1 小时最小单位取整。
        return SalaryCalculationEngine.accrueSeconds(
            params, effectiveSeconds, spanSeconds, breakSeconds,
            DateType.valueOf(s.dateType), s.shiftType == ShiftType.NIGHT.name,
            roundOvertime = false,
        )
    }

    fun observeToday(date: String): Flow<WorkSessionEntity?> = sessionDao.observeToday(date)
    fun observeActive(): Flow<WorkSessionEntity?> = sessionDao.observeActiveSession()
    fun observeRange(from: String, to: String): Flow<List<WorkSessionEntity>> = sessionDao.observeRange(from, to)
    fun observeAll(): Flow<List<WorkSessionEntity>> = sessionDao.observeAll()

    suspend fun getByDate(date: String) = sessionDao.getByDate(date)

    suspend fun setDaySchedule(entity: ScheduleEntity) = scheduleDao.upsert(entity)
    fun observeSchedule(date: String): Flow<ScheduleEntity?> = scheduleDao.observe(date)
    fun observeScheduleRange(from: String, to: String): Flow<List<ScheduleEntity>> = scheduleDao.observeRange(from, to)

    suspend fun setMonthlyPlan(entity: MonthlyPlanEntity) = planDao.upsert(entity)
    fun observeMonthlyPlan(ym: String): Flow<MonthlyPlanEntity?> = planDao.observe(ym)

    companion object {
        /**
         * 解析暂停区间。未闭合的段（暂停进行中）以 fallbackEnd（当前时刻）临时闭合，
         * 保证暂停期间不会继续计薪。
         */
        fun parsePauses(raw: String, fallbackEnd: Long = Long.MAX_VALUE / 4): List<Interval> {
            if (raw.isBlank()) return emptyList()
            return raw.split("|").filter { it.isNotBlank() }.mapNotNull {
                val p = it.split(";")
                val a = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                val b = p.getOrNull(1)?.toLongOrNull() ?: fallbackEnd
                if (b <= a) null else Interval(a, b)
            }
        }

        fun appendPause(raw: String, startMs: Long): String =
            if (raw.isBlank()) "$startMs;" else "$raw|$startMs;"

        fun closePause(raw: String, endMs: Long): String =
            if (raw.endsWith(";")) raw + endMs else raw
    }
}
