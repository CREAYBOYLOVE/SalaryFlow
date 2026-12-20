package com.salaryflow.app.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.ui.datamgr.Prefs
import com.salaryflow.app.data.db.WorkSessionEntity
import com.salaryflow.app.data.repo.ShiftRepository
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.MonthlyProjection
import com.salaryflow.app.engine.SalaryCalculationEngine
import com.salaryflow.app.engine.SalaryParams
import com.salaryflow.app.engine.SessionAccrual
import com.salaryflow.app.engine.SessionStatus
import com.salaryflow.app.engine.WorkCalendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/** 首页 UI 状态。区分已计提收入 / 预计金额 / 扣款。 */
data class HomeUiState(
    val now: LocalDateTime = LocalDateTime.now(),
    val statusText: String = "未上班",
    val isWorking: Boolean = false,
    val isPaused: Boolean = false,
    val hasActiveSession: Boolean = false,
    val isAutoToday: Boolean = false,        // 今天是否为工作日自动计薪
    // 已计提
    val monthAccrued: BigDecimal = BigDecimal.ZERO,      // 本月已计提税前收入（实时，含进行中班次）
    val todayAccrued: BigDecimal = BigDecimal.ZERO,      // 今日已计提收入
    val todayRegularMinutes: Long = 0,                   // 今日计薪工时
    val todayOvertimeMinutes: Long = 0,
    val todayOvertimePay: BigDecimal = BigDecimal.ZERO,  // 今日已计提加班费
    val monthRegularMinutes: Long = 0,                   // 本月累计计薪工时
    val monthOvertimeMinutes: Long = 0,
    // 在岗跨度（含吃饭，仅展示）
    val todaySpanMinutes: Long = 0,
    val monthSpanMinutes: Long = 0,
    // 预计
    val projection: MonthlyProjection? = null,           // 预计月底工资
    val liveAccruedPerSecond: BigDecimal = BigDecimal.ZERO, // 实时每秒增速
    val denominatorMissing: Boolean = false,             // 分摊分母未配置提示
    val paydayCountdown: Int? = null,                    // 距发薪日天数
    val monthGoalPercent: Int? = null,                   // 月度目标完成比例
    val monthGoal: BigDecimal = BigDecimal.ZERO,
    // 明细
    val breakdown: List<Pair<String, BigDecimal>> = emptyList(),
    val warnings: List<String> = emptyList(),
    // 今日是否已有已结束/已核对的班次（决定显示「开始上班」还是「重新上班」）
    val todayEnded: Boolean = false,
    // 计算或操作出错时显示，不再静默吞掉
    val errorText: String? = null,
    val actionMessage: String? = null,
)

class HomeViewModel(private val app: Application) : AndroidViewModel(app) {

    /** 主页金额刷新间隔（毫秒）。下班后不再刷新增长，只显示结算值。 */
    private val REFRESH_MS = 5_000L

    private val shiftRepo = ServiceLocator.shiftRepo
    private val configRepo = ServiceLocator.configRepo
    private val settlementRepo = ServiceLocator.settlementRepo

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    private var params: SalaryParams? = null

    /** 自动计薪启用日期（首次打开 APP 的日期），用于限定历史补记范围。 */
    private var autoFrom: LocalDate? = null

    /** 恢复时的提示（自动补记历史工作日等），每次重算都保留显示。 */
    private var resumeWarnings: List<String> = emptyList()

    /** 月度工资目标（默认为 0 = 未设置，不显示比例）。持久化在 DataStore。 */
    var monthGoal: BigDecimal = BigDecimal.ZERO
        private set

    private val ready = viewModelScope.launch {
        runCatching { ServiceLocator.configRepo.ensureSeeded(ServiceLocator.now()) }
        autoFrom = runCatching {
            LocalDate.parse(Prefs.initAutoWorkFrom(app, ServiceLocator.now().toLocalDate().toString()))
        }.getOrDefault(ServiceLocator.now().toLocalDate())
        runCatching { shiftRepo.reconcileOnResume(ServiceLocator.now(), autoFrom!!) }
            .onSuccess { if (it.isNotEmpty()) resumeWarnings = it }
            .onFailure { resumeWarnings = listOf("历史补记失败：${it.message}") }
    }

    init {
        // 月度目标从 DataStore 读取并持续跟随，退出重进后不再丢失
        viewModelScope.launch {
            runCatching {
                Prefs.monthGoal(app).collect { goal ->
                    monthGoal = goal
                    _state.value = _state.value.copy(monthGoal = goal)
                }
            }
        }
    }

    // 首页可见时才刷新。离开页面后计薪仍由已保存的打卡时间决定。
    suspend fun runClock(): Unit = kotlinx.coroutines.coroutineScope {
        ready.join()
        launch {
            while (true) {
                _state.value = _state.value.copy(now = ServiceLocator.now())
                delay(1000)
            }
        }
        val from = autoFrom
        if (from != null) {
            runCatching { shiftRepo.ensureAutoSchedule(ServiceLocator.now(), from) }
                .onSuccess { if (it.isNotEmpty()) resumeWarnings = it }
                .onFailure { resumeWarnings = listOf("历史补记失败：${it.message}") }
        }
        while (true) {
            try {
                recompute()
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: Exception) {
                _state.value = _state.value.copy(errorText = "计算失败：${err.message}")
            }
            delay(REFRESH_MS)
        }
    }

    fun dismissActionMessage() { _state.value = _state.value.copy(actionMessage = null) }

    private val refreshLock = Mutex()

    private suspend fun recompute() = refreshLock.withLock {
        val now = ServiceLocator.now()
        val ym = YearMonth.from(now).toString()
        val today = now.toLocalDate().toString()
        val p = runCatching { configRepo.activeParams(now) }.getOrNull() ?: params
        params = p
        if (p == null) return

        // 按日期补齐今天应自动计薪的班次：起点是计划上班时间，不依赖前台计时器
        var calcError: String? = null
        runCatching { shiftRepo.ensureTodayAuto(now) }.exceptionOrNull()?.let {
            calcError = "自动计薪失败：${it.message}"
        }

        val denomConfigured = SalaryCalculationEngine.allocationDenominatorConfigured(p)
        val monthSessions = ServiceLocator.db.workSessionDao().getRange("$ym-01", ym + "-31")
        val todaySessions = monthSessions.filter { it.date == today }
        val todaySession = todaySessions.lastOrNull()
        val active = ServiceLocator.db.workSessionDao().getActiveSession()

        // 本月已计提 = 本月已结束/已核对班次 + 本月进行中班次实时计提
        var monthAccrued = BigDecimal.ZERO
        var monthRegular = 0L
        var monthOvertime = 0L
        var monthSpan = 0L
        var monthBase = BigDecimal.ZERO
        var monthBonus = BigDecimal.ZERO
        var monthOtPay = BigDecimal.ZERO
        var monthNight = BigDecimal.ZERO
        for (s in monthSessions) {
            if (s.status == SessionStatus.ENDED.name || s.status == SessionStatus.REVIEWED.name) {
                monthAccrued = monthAccrued.add(Money.ofSafe(s.accruedBase)).add(Money.ofSafe(s.accruedWorkBonus))
                    .add(Money.ofSafe(s.accruedOvertimePay)).add(Money.ofSafe(s.accruedNightAllowance))
                monthRegular += s.confirmedRegularMinutes ?: 0L
                monthOvertime += s.confirmedOvertimeMinutes ?: 0L
                monthSpan += s.spanMinutes
                monthBase = monthBase.add(Money.ofSafe(s.accruedBase))
                monthBonus = monthBonus.add(Money.ofSafe(s.accruedWorkBonus))
                monthOtPay = monthOtPay.add(Money.ofSafe(s.accruedOvertimePay))
                monthNight = monthNight.add(Money.ofSafe(s.accruedNightAllowance))
            }
        }

        // 所有进行中班次分别计提（跨午夜夜班与当天白班可并存），再按归属月份汇总
        val liveMap = runCatching { shiftRepo.liveAccruals(now) }.getOrDefault(emptyMap())
        if (liveMap.isEmpty() && active != null) {
            calcError = "实时计提计算失败，请检查工资设置中的计划工时是否配置。"
        }
        val monthLive = liveMap.filterKeys { it.startsWith("$ym-") }
        for ((_, a) in monthLive) {
            monthAccrued = Money.round2(monthAccrued.add(a.totalAccrued))
            monthBase = monthBase.add(a.baseSalaryAccrued)
            monthBonus = monthBonus.add(a.workBonusAccrued)
            monthOtPay = monthOtPay.add(a.overtimePay)
            monthNight = monthNight.add(a.nightAllowance)
            monthRegular += a.regularMinutes
            monthOvertime += a.overtimeMinutes
            monthSpan += a.spanMinutes
        }

        // 今日：只取归属日期为今天的班次，跨午夜自动切换到新的计薪周期
        val daily = dailyTotals(todaySessions, liveMap[today])

        // 预计月底工资（固定月薪只计一次，实时分摊不计入预计）
        val facts = runCatching { settlementRepo.monthFacts(ym) }.getOrNull()
        val liveOt = monthLive.values.fold(BigDecimal.ZERO) { acc, a -> acc.add(a.overtimePay) }
        val liveNight = monthLive.values.fold(BigDecimal.ZERO) { acc, a -> acc.add(a.nightAllowance) }
        val projection = if (facts != null && denomConfigured) {
            val factsWithLive = facts.copy(
                totalOvertimePay = Money.round2(facts.totalOvertimePay.add(liveOt)),
                totalNightAllowance = Money.round2(facts.totalNightAllowance.add(liveNight)),
            )
            runCatching { SalaryCalculationEngine.projectMonth(p, factsWithLive) }.getOrNull()
        } else null

        val perSecond = if (active?.status == SessionStatus.WORKING.name) {
            val current = liveMap[active.date]?.totalAccrued
            val next = shiftRepo.accrualFor(active, now.plusSeconds(1))?.totalAccrued
            if (current != null && next != null) next - current else BigDecimal.ZERO
        } else BigDecimal.ZERO

        val warnings = resumeWarnings.toMutableList()
        if (!denomConfigured) warnings.add("月度计划工作天数或计划有效工时未配置，固定月薪分摊与预计工资暂不可用，请在工资设置页确认。")
        if (active != null) {
            val plannedEndMs = active.plannedEnd.toLongOrNull()
            val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (plannedEndMs != null && nowMs > plannedEndMs && active.status == SessionStatus.WORKING.name) {
                warnings.add("已超过计划下班时间且未打卡，超出部分不会自动计薪，请及时下班打卡或修改打卡。")
            }
        }

        val autoToday = active?.date == today && active.historyLog?.contains(WorkCalendar.MARKER_AUTO) == true
        val breakdown = buildBreakdown(p, projection, monthBase, monthBonus, monthOtPay, monthNight)

        _state.value = HomeUiState(
            now = now,
            statusText = when {
                active != null && active.date != today -> "${active.date} 班次 · " + if (active.status == SessionStatus.PAUSED.name) "已暂停" else "计薪中"
                active?.status == SessionStatus.WORKING.name -> if (autoToday) "自动计薪中" else "工作中"
                active?.status == SessionStatus.PAUSED.name -> "已暂停计薪"
                todaySession != null -> "已下班"
                WorkCalendar.isWeekend(now.toLocalDate()) -> "周末休息"
                else -> "未上班"
            },
            isWorking = active?.status == SessionStatus.WORKING.name,
            isPaused = active?.status == SessionStatus.PAUSED.name,
            hasActiveSession = active != null,
            isAutoToday = autoToday,
            monthAccrued = Money.round2(monthAccrued),
            todayAccrued = daily.totalAccrued,
            todayRegularMinutes = daily.regularMinutes,
            todayOvertimeMinutes = daily.overtimeMinutes,
            todayOvertimePay = daily.overtimePay,
            monthRegularMinutes = monthRegular,
            monthOvertimeMinutes = monthOvertime,
            todaySpanMinutes = daily.spanMinutes,
            monthSpanMinutes = monthSpan,
            projection = projection,
            liveAccruedPerSecond = perSecond,
            denominatorMissing = !denomConfigured,
            paydayCountdown = SalaryCalculationEngine.daysUntilPayday(now.toLocalDate(), p.payday),
            monthGoalPercent = if (monthGoal > BigDecimal.ZERO) {
                Money.round2(monthAccrued.multiply(BigDecimal(100)).divide(monthGoal, 1, RoundingMode.HALF_UP))
                    .toInt().coerceIn(0, 999)
            } else null,
            monthGoal = monthGoal,
            breakdown = breakdown,
            warnings = warnings,
            todayEnded = todaySession != null &&
                (todaySession.status == SessionStatus.ENDED.name || todaySession.status == SessionStatus.REVIEWED.name),
            errorText = calcError,
        )
    }

    /** 收入明细：本月已计提（含进行中实时）+ 月末预计。 */
    private fun buildBreakdown(
        p: SalaryParams,
        proj: MonthlyProjection?,
        monthBase: BigDecimal,
        monthBonus: BigDecimal,
        monthOtPay: BigDecimal,
        monthNight: BigDecimal,
    ): List<Pair<String, BigDecimal>> {
        val list = mutableListOf<Pair<String, BigDecimal>>()
        list.add("本月已计提基本薪资(分摊)" to Money.round2(monthBase))
        list.add("本月已计提工作奖金(分摊)" to Money.round2(monthBonus))
        list.add("本月已计提加班费" to Money.round2(monthOtPay))
        val night = Money.round2(monthNight)
        if (night > BigDecimal.ZERO) list.add("本月已计提夜班津贴" to night)
        if (proj != null) {
            list.add("预计固定基本薪资(月末一次)" to proj.baseSalary)
            list.add("预计工作奖金(月末一次)" to proj.workBonus)
            list.add("预计加班费合计" to proj.overtimePay)
            list.add("绩效奖金(${accrualLabel(p)})" to proj.performanceBonus)
            list.add("技术津贴(${accrualLabel(p)})" to proj.techAllowance)
            list.add("其他奖金" to proj.otherBonus)
            list.add("预计税前总收入" to proj.grossIncome)
            list.add("五险一金(预计)" to proj.socialInsurance)
            list.add("个税(估算)" to proj.tax)
            list.add("住宿及其他扣款(预计)" to proj.otherDeductions)
            list.add("预计到手工资" to proj.estimatedNet)
        }
        return list
    }

    private fun accrualLabel(p: SalaryParams): String = when (p.bonusAccrualMode) {
        com.salaryflow.app.engine.AccrualMode.MONTH_END -> "月底计入"
        com.salaryflow.app.engine.AccrualMode.ATTENDANCE_RATIO -> "按出勤"
        com.salaryflow.app.engine.AccrualMode.HOURS_RATIO -> "按工时"
        com.salaryflow.app.engine.AccrualMode.MANUAL -> "手动"
    }

    // ---------- 操作 ----------

    /** 打卡操作统一把结果回显到 UI，失败原因不再被静默吞掉。 */
    private fun runShiftAction(block: suspend () -> com.salaryflow.app.data.repo.ShiftResult) {
        viewModelScope.launch {
            val r = runCatching { block() }
                .getOrElse { com.salaryflow.app.data.repo.ShiftResult.Error(it.message ?: "操作失败") }
            val msg = when (r) {
                is com.salaryflow.app.data.repo.ShiftResult.Error -> r.message
                is com.salaryflow.app.data.repo.ShiftResult.ClockWarning -> r.message
                else -> null
            }
            runCatching { recompute() }
            _state.value = _state.value.copy(actionMessage = msg)
        }
    }

    fun startShift() = runShiftAction { shiftRepo.startShift(ServiceLocator.now()) }
    fun pauseShift() = runShiftAction { shiftRepo.pauseShift(ServiceLocator.now()) }
    fun resumeShift() = runShiftAction { shiftRepo.resumeShift(ServiceLocator.now()) }
    fun endShift() = runShiftAction { shiftRepo.endShift(ServiceLocator.now()) }
    fun restartShift() = runShiftAction { shiftRepo.restartShift(ServiceLocator.now()) }

    suspend fun reviewToday(): String? {
        val today = ServiceLocator.now().toLocalDate().toString()
        val r = shiftRepo.reviewShift(today, ServiceLocator.now())
        recompute()
        return (r as? com.salaryflow.app.data.repo.ShiftResult.Error)?.message
    }

    /** 月度目标写入 DataStore，退出重进后仍然保留。 */
    fun setMonthGoal(v: BigDecimal) {
        viewModelScope.launch {
            runCatching { Prefs.setMonthGoal(app, v) }
                .onSuccess { monthGoal = v }
                .onFailure {
                    _state.value = _state.value.copy(actionMessage = "月度目标保存失败：${it.message}")
                    return@launch
                }
            runCatching { recompute() }
        }
    }

    fun observeToday(): Flow<WorkSessionEntity?> =
        shiftRepo.observeToday(ServiceLocator.now().toLocalDate().toString())
}

internal fun dailyTotals(rows: List<WorkSessionEntity>, live: SessionAccrual?): SessionAccrual {
    val settled = rows.filter { it.status == SessionStatus.ENDED.name || it.status == SessionStatus.REVIEWED.name }
    val base = settled.sumOf { Money.ofSafe(it.accruedBase) } + (live?.baseSalaryAccrued ?: Money.ZERO)
    val bonus = settled.sumOf { Money.ofSafe(it.accruedWorkBonus) } + (live?.workBonusAccrued ?: Money.ZERO)
    val ot = settled.sumOf { Money.ofSafe(it.accruedOvertimePay) } + (live?.overtimePay ?: Money.ZERO)
    val night = settled.sumOf { Money.ofSafe(it.accruedNightAllowance) } + (live?.nightAllowance ?: Money.ZERO)
    return SessionAccrual(
        settled.sumOf { it.confirmedRegularMinutes ?: 0L } + (live?.regularMinutes ?: 0L),
        settled.sumOf { it.confirmedOvertimeMinutes ?: 0L } + (live?.overtimeMinutes ?: 0L),
        settled.sumOf { it.spanMinutes } + (live?.spanMinutes ?: 0L),
        settled.sumOf { it.breakMinutes } + (live?.breakMinutes ?: 0L),
        base, bonus, ot, night, Money.round(base + bonus + ot + night),
    )
}
