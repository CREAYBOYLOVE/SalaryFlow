package com.salaryflow.app.engine

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 金额工具：统一小数位与 HALF_UP 舍入，禁止各处自行舍入。
 *
 * 计算精度 SCALE = 4（内部运算与落库，不要随意改）。
 * 显示精度：普通金额 2 位（DISPLAY_SCALE），主页「实时累计薪资」4 位（LIVE_SCALE）。
 */
object Money {
    val ZERO: BigDecimal = BigDecimal.ZERO

    /** 计算精度：金额运算统一保留的小数位数（改这里会影响计算与存储，不建议动）。 */
    const val SCALE: Int = 4

    /** 显示精度：除「实时累计薪资」外，其余金额与统计数字统一 2 位小数。 */
    const val DISPLAY_SCALE: Int = 2

    /** 实时累计薪资显示精度（主页中央大数字）。 */
    const val LIVE_SCALE: Int = 4

    fun of(v: String): BigDecimal = BigDecimal(v)

    /** 容错读取：脏数据/空值时按 0 处理，避免一次解析失败导致整个首页金额不再刷新。 */
    fun ofSafe(v: String?): BigDecimal = runCatching { BigDecimal(v) }.getOrDefault(ZERO)

    /** 统一舍入入口：保留 SCALE 位小数，HALF_UP。 */
    fun round(v: BigDecimal): BigDecimal = v.setScale(SCALE, RoundingMode.HALF_UP)

    /** 兼容旧调用名，等价于 round()。 */
    fun round2(v: BigDecimal): BigDecimal = round(v)

    /** 显示用格式化：默认 2 位小数（金额展示与导出）。 */
    fun fmt(v: BigDecimal): String = v.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP).toPlainString()

    /** 显示用格式化（BigDecimal 便捷重载）。 */
    fun fmt2(v: BigDecimal): String = fmt(v)

    /** 实时累计薪资专用：4 位小数，保证每 5 秒的增量看得见。 */
    fun fmtLive(v: BigDecimal): String = v.setScale(LIVE_SCALE, RoundingMode.HALF_UP).toPlainString()

    fun ofMinutes(minutes: Long): BigDecimal =
        BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 8, RoundingMode.HALF_UP)
}

/** 日期类型：工作日 / 休息日（周末）/ 法定节假日。 */
enum class DateType { WORKDAY, REST_DAY, HOLIDAY }

/** 班次类型。 */
enum class ShiftType { DAY, NIGHT, REST, CUSTOM }

/** 班次状态机。 */
enum class SessionStatus { NOT_STARTED, WORKING, PAUSED, ENDED, REVIEWED }

/** 固定月薪分摊方式。 */
enum class AllocationMode { BY_PLANNED_HOURS, BY_ATTENDANCE_DAYS, MONTH_END_ONLY }

/** 奖金/津贴计提方式。 */
enum class AccrualMode { MONTH_END, ATTENDANCE_RATIO, HOURS_RATIO, MANUAL }

/** 扣款模式。 */
enum class DeductionMode { FIXED, PERCENT, PAUSED, MANUAL }

/** 扣款计入时机。 */
enum class DeductionTiming { REALTIME, MONTH_END }

/** 加班时长取整方式。最小计量单位为 1 小时。 */
enum class OvertimeRounding { FLOOR, ROUND, CEIL }

/** 扣款明细项。 */
data class DeductionItem(
    val name: String,
    val monthlyAmount: String,   // 月度固定金额（元）
    val percent: String,         // 按比例时的小数，如 "0.08"
    val mode: DeductionMode,
    val timing: DeductionTiming,
) {
    fun monthlyValue(grossForPercent: BigDecimal): BigDecimal = when (mode) {
        DeductionMode.FIXED, DeductionMode.MANUAL -> Money.of(monthlyAmount)
        DeductionMode.PERCENT -> Money.round2(Money.of(percent).multiply(grossForPercent))
        DeductionMode.PAUSED -> Money.ZERO
    }

    fun encode(): String = listOf(name, monthlyAmount, percent, mode.name, timing.name).joinToString("~")

    companion object {
        fun decode(s: String): DeductionItem {
            val a = s.split("~")
            return DeductionItem(a[0], a[1], a[2], DeductionMode.valueOf(a[3]), DeductionTiming.valueOf(a[4]))
        }
    }
}

/**
 * 不计薪休息时段（固定钟点，不是"上班满 N 小时后休息"）。
 * end <= start 表示跨午夜，例如 23:30-00:30。
 */
data class BreakWindow(val start: LocalTime, val end: LocalTime) {
    fun durationMinutes(): Long {
        var m = java.time.Duration.between(start, end).toMinutes()
        if (m <= 0) m += 24 * 60
        return m
    }

    fun encode(): String = "${start}~${end}"

    companion object {
        fun decode(s: String): BreakWindow {
            val a = s.split("~")
            return BreakWindow(LocalTime.parse(a[0]), LocalTime.parse(a[1]))
        }

        /** "12:00~13:00,17:00~18:00" */
        fun decodeList(raw: String): List<BreakWindow> =
            raw.split(",").filter { it.isNotBlank() }.map { decode(it.trim()) }

        fun encodeList(list: List<BreakWindow>): String = list.joinToString(",") { it.encode() }

        fun totalMinutes(list: List<BreakWindow>): Long = list.sumOf { it.durationMinutes() }
    }
}

/**
 * 工资参数快照。班次开始时锁定，历史班次不得随参数修改而重算。
 * 所有金额以字符串形式保存，保证 BigDecimal 精度无损。
 */
data class SalaryParams(
    val versionId: Long,
    val version: Int,
    val effectiveYearMonth: String,           // "2026-10"
    // 固定月薪
    val baseSalary: BigDecimal,               // 4000
    val workBonus: BigDecimal,                // 500
    // 月度奖金津贴
    val performanceBonus: BigDecimal,         // 124
    val techAllowance: BigDecimal,            // 300
    val otherBonus: BigDecimal,
    val bonusAccrualMode: AccrualMode,
    // 加班
    val overtimeHourlyRate: BigDecimal,       // 30.00
    val otMultiplierWorkday: BigDecimal,
    val otMultiplierRestDay: BigDecimal,
    val otMultiplierHoliday: BigDecimal,
    val nightShiftAllowance: BigDecimal,      // 每个夜班津贴（上班即给）
    val restDayAllOvertime: Boolean,          // 周末/节假日上班：全部计薪工时按加班时薪
    val overtimeRounding: OvertimeRounding,   // 加班时长取整方式（最小 1 小时）
    // 排班
    val dayShiftStart: LocalTime,             // 08:00
    val dayShiftRegularMinutes: Long,         // 480（计薪 8 小时）
    val dayShiftDefaultOvertimeMinutes: Long, // 120（默认加班 2 小时）
    val dayBreakWindows: List<BreakWindow>,   // 12:00-13:00 / 17:00-18:00
    val nightShiftStart: LocalTime,           // 20:00
    val nightShiftRegularMinutes: Long,       // 480（计薪 8 小时）
    val nightShiftDefaultOvertimeMinutes: Long, // 180（默认加班 3 小时）
    val nightBreakWindows: List<BreakWindow>, // 22:00-22:30 / 02:00-02:30
    // 月度计划
    val plannedWorkDays: Int,                 // 20
    val plannedMonthlyRegularMinutes: Long,   // 计划有效工时（分摊分母）= 天数 × 480
    val payday: Int,                          // 发薪日
    val allocationMode: AllocationMode,
    // 五险一金
    val pension: DeductionItem,
    val medical: DeductionItem,
    val criticalIllness: DeductionItem,
    val unemployment: DeductionItem,
    val housingFund: DeductionItem,
    // 个税与其他扣款
    val tax: DeductionItem,
    val accommodation: DeductionItem,
    val utilities: DeductionItem,
    val otherDeduction: DeductionItem,
)

/** 单个班次的计提结果。 */
data class SessionAccrual(
    val regularMinutes: Long,      // 计薪正常工时
    val overtimeMinutes: Long,     // 计薪加班工时（已取整）
    val spanMinutes: Long,         // 在岗跨度（含吃饭）
    val breakMinutes: Long,        // 不计薪吃饭时长
    val baseSalaryAccrued: BigDecimal,
    val workBonusAccrued: BigDecimal,
    val overtimePay: BigDecimal,
    val nightAllowance: BigDecimal,
    val totalAccrued: BigDecimal,
)

/** 时间区间（epoch 毫秒）。 */
data class Interval(val startMs: Long, val endMs: Long) {
    init { require(endMs >= startMs) { "interval end < start" } }
    val minutes: Long get() = (endMs - startMs) / 60_000
}

/** 月度汇总输入。 */
data class MonthWorkFacts(
    val yearMonth: String,
    val plannedWorkDays: Int,
    val actualAttendanceDays: Int,
    val totalRegularMinutes: Long,
    val totalOvertimeMinutes: Long,
    val totalOvertimePay: BigDecimal,
    val totalNightAllowance: BigDecimal,
)

/** 月度预计工资输出。 */
data class MonthlyProjection(
    val baseSalary: BigDecimal,
    val workBonus: BigDecimal,
    val overtimePay: BigDecimal,
    val performanceBonus: BigDecimal,
    val techAllowance: BigDecimal,
    val otherBonus: BigDecimal,
    val grossIncome: BigDecimal,
    val socialInsurance: BigDecimal,
    val tax: BigDecimal,
    val otherDeductions: BigDecimal,
    val totalDeductions: BigDecimal,
    val estimatedNet: BigDecimal,
)

/** 日历排班请求。 */
data class DayShiftPlan(
    val date: LocalDate,
    val shiftType: ShiftType,
    val overtimeMinutes: Long,          // 计划加班
    val startOverride: LocalTime?,      // 自定义开始时间
    val regularMinutesOverride: Long?,  // 自定义计薪正常工时
    val breakWindows: List<BreakWindow>, // 当天不计薪休息时段
    val dateType: DateType,
)

/**
 * 独立工资计算引擎。首页、每日明细、月度统计、月末结算、导出全部共用本引擎，
 * 禁止在 Compose UI 中实现任何工资计算逻辑。
 */
object SalaryCalculationEngine {

    // ---------- 排班与计划时间 ----------

    /**
     * 计划下班时间 = 开始 + 计薪正常工时 + 不计薪吃饭 + 计划加班。
     * 白班 08:00 + 8h + 2h饭 + 2h加班 = 20:00
     * 夜班 20:00 + 8h + 1h夜宵 + 3h加班 = 次日 08:00
     */
    fun plannedEnd(
        start: LocalDateTime,
        regularMinutes: Long,
        overtimeMinutes: Long,
        breakMinutes: Long,
    ): LocalDateTime = start.plusMinutes(regularMinutes + breakMinutes + overtimeMinutes)

    /** 按排班解析某天的开始时间。 */
    fun plannedStart(params: SalaryParams, plan: DayShiftPlan): LocalDateTime {
        val time = plan.startOverride ?: when (plan.shiftType) {
            ShiftType.NIGHT -> params.nightShiftStart
            else -> params.dayShiftStart
        }
        return LocalDateTime.of(plan.date, time)
    }

    /** 某天的计薪正常工时（分钟）。 */
    fun plannedRegularMinutes(params: SalaryParams, plan: DayShiftPlan): Long =
        plan.regularMinutesOverride ?: when (plan.shiftType) {
            ShiftType.NIGHT -> params.nightShiftRegularMinutes
            ShiftType.REST -> 0L
            else -> params.dayShiftRegularMinutes
        }

    /** 某天的不计薪休息时段。 */
    fun plannedBreakWindows(params: SalaryParams, plan: DayShiftPlan): List<BreakWindow> =
        plan.breakWindows.ifEmpty {
            when (plan.shiftType) {
                ShiftType.NIGHT -> params.nightBreakWindows
                else -> params.dayBreakWindows
            }
        }

    /** 默认加班时长：白班 2 小时，夜班 3 小时。 */
    fun defaultOvertimeMinutes(params: SalaryParams, shiftType: ShiftType): Long = when (shiftType) {
        ShiftType.NIGHT -> params.nightShiftDefaultOvertimeMinutes
        else -> params.dayShiftDefaultOvertimeMinutes
    }

    // ---------- 不计薪休息（固定钟点） ----------

    /**
     * 把固定钟点休息时段映射到工作区间内的实际 epoch 区间。
     * 夜班跨午夜时会自动尝试开始日与次日两个日期。
     */
    fun breakIntervalsInRange(
        startMs: Long,
        endMs: Long,
        windows: List<BreakWindow>,
        zone: ZoneId,
    ): List<Interval> {
        if (windows.isEmpty() || endMs <= startMs) return emptyList()
        val startDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(startMs), zone).toLocalDate()
        val endDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(endMs), zone).toLocalDate()
        val out = mutableListOf<Interval>()
        var d = startDate
        val last = endDate.plusDays(1)
        while (!d.isAfter(last)) {
            for (w in windows) {
                val ws = LocalDateTime.of(d, w.start)
                val we = if (w.end <= w.start) LocalDateTime.of(d.plusDays(1), w.end) else LocalDateTime.of(d, w.end)
                val a = ws.atZone(zone).toInstant().toEpochMilli()
                val b = we.atZone(zone).toInstant().toEpochMilli()
                val s = maxOf(a, startMs)
                val e = minOf(b, endMs)
                if (e > s) out.add(Interval(s, e))
            }
            d = d.plusDays(1)
        }
        return mergeIntervals(out)
    }

    /** 已扣除的休息分钟数（工作区间与休息时段的交集）。 */
    fun breakMinutesInRange(startMs: Long, endMs: Long, windows: List<BreakWindow>, zone: ZoneId): Long =
        breakIntervalsInRange(startMs, endMs, windows, zone).sumOf { it.minutes }

    // ---------- 有效工时 ----------

    /**
     * 有效计薪时长 = 已确认工作区间 − 暂停计薪区间 − 不计薪休息区间。
     * 区间先合并再去重，避免重叠重复计算。
     */
    fun effectiveMinutes(work: List<Interval>, pauses: List<Interval>, unpaidBreaks: List<Interval>): Long {
        val excluded = mergeIntervals(pauses + unpaidBreaks)
        val net = subtractIntervals(mergeIntervals(work), excluded)
        return net.sumOf { it.endMs - it.startMs } / 60_000
    }

    /**
     * 同 effectiveMinutes，但以「秒」为单位：实时金额按秒累计，
     * 否则分钟级取整会让金额在一分钟内完全不动（看起来像停止增长）。
     */
    fun effectiveSeconds(work: List<Interval>, pauses: List<Interval>, unpaidBreaks: List<Interval>): Long {
        val excluded = mergeIntervals(pauses + unpaidBreaks)
        val net = subtractIntervals(mergeIntervals(work), excluded)
        return net.sumOf { it.endMs - it.startMs } / 1000
    }

    /** 加班时长取整：最小计量单位 1 小时。 */
    fun roundOvertimeMinutes(minutes: Long, mode: OvertimeRounding): Long {
        if (minutes <= 0) return 0L
        val unit = 60L
        return when (mode) {
            OvertimeRounding.FLOOR -> (minutes / unit) * unit
            OvertimeRounding.CEIL -> ((minutes + unit - 1) / unit) * unit
            OvertimeRounding.ROUND -> ((minutes + unit / 2) / unit) * unit
        }
    }

    /**
     * 正常/加班拆分。
     * 工作日：有效时长中不超过计划正常工时的部分为正常工时，其余为加班（取整到 1 小时）。
     * 休息日/节假日上班（开启 restDayAllOvertime）：全部计薪工时按加班计算，且不计入月薪分摊。
     */
    fun splitRegularOvertime(
        effectiveMinutes: Long,
        plannedRegularMinutes: Long,
        dateType: DateType,
        restDayAllOvertime: Boolean,
        rounding: OvertimeRounding,
    ): Pair<Long, Long> {
        if (effectiveMinutes <= 0) return 0L to 0L
        if (dateType != DateType.WORKDAY && restDayAllOvertime) {
            return 0L to roundOvertimeMinutes(effectiveMinutes, rounding)
        }
        val regular = minOf(effectiveMinutes, plannedRegularMinutes).coerceAtLeast(0)
        val overtime = roundOvertimeMinutes((effectiveMinutes - plannedRegularMinutes).coerceAtLeast(0), rounding)
        return regular to overtime
    }

    // ---------- 计薪 ----------

    /** 加班费 = 加班分钟 × 时薪 × 日期倍率。 */
    fun overtimePay(overtimeMinutes: Long, hourlyRate: BigDecimal, dateType: DateType, params: SalaryParams): BigDecimal {
        if (overtimeMinutes <= 0) return Money.ZERO
        val multiplier = multiplierOf(dateType, params)
        val amount = Money.ofMinutes(overtimeMinutes).multiply(hourlyRate).multiply(multiplier)
        return Money.round2(amount)
    }

    /** 加班费（分钟可为小数，供实时秒级计提）。 */
    private fun overtimePayMinutes(overtimeMinutes: BigDecimal, hourlyRate: BigDecimal, dateType: DateType, params: SalaryParams): BigDecimal {
        if (overtimeMinutes <= Money.ZERO) return Money.ZERO
        val amount = overtimeMinutes
            .divide(BigDecimal("60"), 8, RoundingMode.HALF_UP)
            .multiply(hourlyRate)
            .multiply(multiplierOf(dateType, params))
        return Money.round2(amount)
    }

    private fun multiplierOf(dateType: DateType, params: SalaryParams): BigDecimal = when (dateType) {
        DateType.WORKDAY -> params.otMultiplierWorkday
        DateType.REST_DAY -> params.otMultiplierRestDay
        DateType.HOLIDAY -> params.otMultiplierHoliday
    }

    /** 加班时长取整（分钟可为小数）：最小计量单位 1 小时。 */
    private fun roundOvertimeBd(minutes: BigDecimal, mode: OvertimeRounding): BigDecimal {
        if (minutes <= Money.ZERO) return Money.ZERO
        val units = minutes.divide(BigDecimal("60"), 8, RoundingMode.HALF_UP)
        val rounded = when (mode) {
            OvertimeRounding.FLOOR -> units.setScale(0, RoundingMode.FLOOR)
            OvertimeRounding.CEIL -> units.setScale(0, RoundingMode.CEILING)
            OvertimeRounding.ROUND -> units.setScale(0, RoundingMode.HALF_UP)
        }
        return rounded.multiply(BigDecimal("60"))
    }

    /** 按配置的工资基数与倍率反算加班时薪（仅当用户选择该模式时调用）。 */
    fun overtimeHourlyFromBase(monthlyBase: BigDecimal, multiplier: BigDecimal): BigDecimal =
        Money.round2(monthlyBase.multiply(multiplier).divide(BigDecimal("21.75").multiply(BigDecimal(8)), 6, RoundingMode.HALF_UP))

    /**
     * 单班次计提（分钟口径，用于下班结算与历史归档）。
     * 加班时长按 1 小时最小单位取整。
     */
    fun accrueSession(
        params: SalaryParams,
        effectiveMinutes: Long,
        spanMinutes: Long,
        breakMinutes: Long,
        dateType: DateType,
        isNightShift: Boolean,
    ): SessionAccrual = accrueSeconds(
        params = params,
        effectiveSeconds = effectiveMinutes * 60,
        spanSeconds = spanMinutes * 60,
        breakSeconds = breakMinutes * 60,
        dateType = dateType,
        isNightShift = isNightShift,
        roundOvertime = true,
    )

    /**
     * 单班次计提（秒口径）。开始班次时已锁定 params 快照。
     *
     * - 实时展示用 [roundOvertime] = false：加班费按实际分钟计，金额随秒持续增长，
     *   不会出现「休息日上班前 59 分钟金额一动不动」的现象。
     * - 下班结算用 [roundOvertime] = true：严格执行「加班按 1 小时最小单位」的口径。
     * - 夜班津贴：只要开始上班且有效工时 > 0 即计发，中途下班也计发。
     */
    fun accrueSeconds(
        params: SalaryParams,
        effectiveSeconds: Long,
        spanSeconds: Long,
        breakSeconds: Long,
        dateType: DateType,
        isNightShift: Boolean,
        roundOvertime: Boolean = true,
    ): SessionAccrual {
        if (effectiveSeconds <= 0) {
            val night = if (isNightShift) params.nightShiftAllowance else Money.ZERO
            return SessionAccrual(0, 0, spanSeconds / 60, breakSeconds / 60,
                Money.ZERO, Money.ZERO, Money.ZERO, night, night)
        }
        val plannedRegular = if (isNightShift) params.nightShiftRegularMinutes else params.dayShiftRegularMinutes
        val effectiveBd = BigDecimal.valueOf(effectiveSeconds)
            .divide(BigDecimal("60"), 8, RoundingMode.HALF_UP)
        val restDayAll = dateType != DateType.WORKDAY && params.restDayAllOvertime
        val regularBd: BigDecimal
        val overtimeBd: BigDecimal
        if (restDayAll) {
            regularBd = Money.ZERO
            overtimeBd = if (roundOvertime) roundOvertimeBd(effectiveBd, params.overtimeRounding) else effectiveBd
        } else {
            val cap = BigDecimal.valueOf(plannedRegular)
            regularBd = if (effectiveBd > cap) cap else effectiveBd
            val raw = effectiveBd.subtract(cap)
            overtimeBd = if (roundOvertime) roundOvertimeBd(raw, params.overtimeRounding) else if (raw > Money.ZERO) raw else Money.ZERO
        }
        val ot = overtimePayMinutes(overtimeBd, params.overtimeHourlyRate, dateType, params)
        val night = if (isNightShift) params.nightShiftAllowance else Money.ZERO
        val base = if (regularBd > Money.ZERO) {
            allocateFixed(params.baseSalary, regularBd, params.plannedMonthlyRegularMinutes)
        } else Money.ZERO
        val bonus = if (regularBd > Money.ZERO) {
            allocateFixed(params.workBonus, regularBd, params.plannedMonthlyRegularMinutes)
        } else Money.ZERO
        val total = Money.round2(base.add(bonus).add(ot).add(night))
        return SessionAccrual(
            regularMinutes = regularBd.setScale(0, RoundingMode.FLOOR).toLong(),
            overtimeMinutes = overtimeBd.setScale(0, RoundingMode.FLOOR).toLong(),
            spanMinutes = spanSeconds / 60,
            breakMinutes = breakSeconds / 60,
            baseSalaryAccrued = base,
            workBonusAccrued = bonus,
            overtimePay = ot,
            nightAllowance = night,
            totalAccrued = total,
        )
    }

    /**
     * 固定月薪实时分摊：仅按计划月度有效工时进度展示，不是额外收入。
     * 分母未配置（<=0）时抛错，由 UI 提示用户，不得使用隐藏默认值。
     */
    fun allocateFixed(fixedMonthly: BigDecimal, minutesSoFar: Long, plannedMonthlyMinutes: Long): BigDecimal =
        allocateFixed(fixedMonthly, BigDecimal.valueOf(minutesSoFar), plannedMonthlyMinutes)

    /** 固定月薪分摊（分钟可为小数）。 */
    fun allocateFixed(fixedMonthly: BigDecimal, minutesSoFar: BigDecimal, plannedMonthlyMinutes: Long): BigDecimal {
        if (plannedMonthlyMinutes <= 0) {
            throw IllegalStateException("月度计划有效工时未配置，无法分摊固定月薪")
        }
        val ratio = minutesSoFar.divide(BigDecimal.valueOf(plannedMonthlyMinutes), 8, RoundingMode.HALF_UP)
        return Money.round2(fixedMonthly.multiply(ratio))
    }

    /** 分母是否已配置。 */
    fun allocationDenominatorConfigured(params: SalaryParams): Boolean =
        params.plannedMonthlyRegularMinutes > 0 && params.plannedWorkDays > 0

    // ---------- 月度预计 ----------

    /** 月底一次性计入的奖金津贴总额。 */
    fun monthEndBonuses(params: SalaryParams): BigDecimal =
        Money.round2(params.performanceBonus.add(params.techAllowance).add(params.otherBonus))

    /** 按出勤比例计提的奖金。 */
    fun bonusByAttendance(params: SalaryParams, attendanceDays: Int): BigDecimal {
        if (params.plannedWorkDays <= 0) {
            throw IllegalStateException("计划工作天数未配置，无法按出勤比例计提奖金")
        }
        val ratio = BigDecimal(attendanceDays).divide(BigDecimal(params.plannedWorkDays), 6, RoundingMode.HALF_UP)
        return Money.round2(monthEndBonuses(params).multiply(ratio))
    }

    /** 按有效工时比例计提的奖金。 */
    fun bonusByHours(params: SalaryParams, effectiveMinutesSoFar: Long): BigDecimal {
        if (params.plannedMonthlyRegularMinutes <= 0) {
            throw IllegalStateException("计划有效工时未配置，无法按工时比例计提奖金")
        }
        val ratio = BigDecimal.valueOf(effectiveMinutesSoFar)
            .divide(BigDecimal.valueOf(params.plannedMonthlyRegularMinutes), 6, RoundingMode.HALF_UP)
        return Money.round2(monthEndBonuses(params).multiply(ratio))
    }

    /**
     * 月度预计工资。
     * 固定月薪只计入一次；扣款按各自模式与时机计算，绝不重复扣除。
     */
    fun projectMonth(params: SalaryParams, facts: MonthWorkFacts, includeMonthEndBonuses: Boolean = true): MonthlyProjection {
        val base = params.baseSalary
        val bonus = params.workBonus
        val overtime = Money.round2(facts.totalOvertimePay).add(Money.round2(facts.totalNightAllowance))

        val bonuses = when (params.bonusAccrualMode) {
            AccrualMode.MONTH_END, AccrualMode.MANUAL -> if (includeMonthEndBonuses) monthEndBonuses(params) else Money.ZERO
            AccrualMode.ATTENDANCE_RATIO -> bonusByAttendance(params, facts.actualAttendanceDays)
            AccrualMode.HOURS_RATIO -> bonusByHours(params, facts.totalRegularMinutes + facts.totalOvertimeMinutes)
        }

        val gross = Money.round2(base.add(bonus).add(overtime).add(bonuses))

        val socialItems = listOf(params.pension, params.medical, params.criticalIllness, params.unemployment, params.housingFund)
        val otherItems = listOf(params.accommodation, params.utilities, params.otherDeduction)
        val social = Money.round2(socialItems.sumOf { it.monthlyValue(gross) })
        val tax = Money.round2(params.tax.monthlyValue(gross))
        val other = Money.round2(otherItems.sumOf { it.monthlyValue(gross) })
        val totalDed = Money.round2(social.add(tax).add(other))
        val net = Money.round2(gross.subtract(totalDed))

        return MonthlyProjection(
            baseSalary = Money.round2(base),
            workBonus = Money.round2(bonus),
            overtimePay = overtime,
            performanceBonus = params.performanceBonus,
            techAllowance = params.techAllowance,
            otherBonus = params.otherBonus,
            grossIncome = gross,
            socialInsurance = social,
            tax = tax,
            otherDeductions = other,
            totalDeductions = totalDed,
            estimatedNet = net,
        )
    }

    /** 实时扣款（在实时预计净收入中分摊的扣款）。 */
    fun realtimeDeductions(params: SalaryParams, grossForPercent: BigDecimal): BigDecimal {
        val items = allDeductions(params)
        return Money.round2(items.filter { it.timing == DeductionTiming.REALTIME }.sumOf { it.monthlyValue(grossForPercent) })
    }

    /** 月末扣款（只在结算时扣除）。 */
    fun monthEndDeductions(params: SalaryParams, grossForPercent: BigDecimal): BigDecimal {
        val items = allDeductions(params)
        return Money.round2(items.filter { it.timing == DeductionTiming.MONTH_END }.sumOf { it.monthlyValue(grossForPercent) })
    }

    fun allDeductions(params: SalaryParams): List<DeductionItem> = listOf(
        params.pension, params.medical, params.criticalIllness, params.unemployment,
        params.housingFund, params.tax, params.accommodation, params.utilities, params.otherDeduction,
    )

    // ---------- 区间运算 ----------

    fun mergeIntervals(list: List<Interval>): List<Interval> {
        if (list.isEmpty()) return emptyList()
        val sorted = list.sortedBy { it.startMs }
        val out = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            val last = out.last()
            if (cur.startMs <= last.endMs) {
                out[out.lastIndex] = Interval(last.startMs, maxOf(last.endMs, cur.endMs))
            } else {
                out.add(cur)
            }
        }
        return out
    }

    /** from - cut。 */
    fun subtractIntervals(from: List<Interval>, cut: List<Interval>): List<Interval> {
        if (from.isEmpty()) return emptyList()
        if (cut.isEmpty()) return from
        val out = mutableListOf<Interval>()
        for (f in from) {
            var cursor = f.startMs
            for (c in cut.sortedBy { it.startMs }) {
                if (c.endMs <= cursor || c.startMs >= f.endMs) continue
                if (c.startMs > cursor) out.add(Interval(cursor, c.startMs))
                cursor = maxOf(cursor, c.endMs)
                if (cursor >= f.endMs) break
            }
            if (cursor < f.endMs) out.add(Interval(cursor, f.endMs))
        }
        return out
    }

    // ---------- 发薪日 ----------

    /** 某月的发薪日（固定于每月第 N 天；若当月天数不足则取月末）。 */
    fun paydayOf(yearMonth: java.time.YearMonth, payday: Int): LocalDate {
        val day = payday.coerceAtMost(yearMonth.lengthOfMonth())
        return yearMonth.atDay(day)
    }

    /** 距下一个发薪日的剩余天数（当天即发薪日则为 0）。 */
    fun daysUntilPayday(today: LocalDate, payday: Int): Int {
        var next = paydayOf(java.time.YearMonth.from(today), payday)
        if (next.isBefore(today)) next = paydayOf(java.time.YearMonth.from(today).plusMonths(1), payday)
        return java.time.temporal.ChronoUnit.DAYS.between(today, next).toInt()
    }

    // ---------- 系统时间异常 ----------

    /**
     * 检测系统时间是否被回拨/前跳超过阈值。
     * 返回提示信息；正常返回 null。
     */
    fun detectClockAnomaly(lastSavedWallMs: Long, currentWallMs: Long, thresholdMinutes: Long = 30): String? {
        val diffMin = (currentWallMs - lastSavedWallMs) / 60_000
        return when {
            diffMin < -thresholdMinutes -> "检测到系统时间回拨约 ${-diffMin} 分钟，请核对计薪记录，避免产生异常工资。"
            diffMin > 60L * 24 * 365 -> "检测到系统时间跳变异常（+${diffMin / 1440} 天），请核对系统时间。"
            else -> null
        }
    }
}

/**
 * 标准双休工作制规则（纯日期/规则判断，不依赖 APP 是否打开）。
 * 周一至周五自动计薪；周六日休息，只有手动打卡才计薪。
 * 排班页显式设为 REST 的工作日不自动计薪。
 */
object WorkCalendar {
    /** 自动建班标记，写入 WorkSessionEntity.historyLog，便于 UI 区分自动/手动。 */
    const val MARKER_AUTO = "AUTO_WEEKDAY"

    fun isWeekend(date: LocalDate): Boolean = date.dayOfWeek.value >= 6

    /** 该日是否应自动进入上班状态。savedShiftType 为该日在排班页显式保存的班次类型。 */
    fun shouldAutoStart(date: LocalDate, savedShiftType: ShiftType?): Boolean =
        !isWeekend(date) && savedShiftType != ShiftType.REST

    /**
     * 自动班次的计划起止：以「计划上班时间」为起点（不是打开 APP 的时间），
     * 结束 = 起点 + 计薪工时 + 不计薪吃饭 + 计划加班。
     * 因此进程被杀死后重开，仍可按日期与时间戳还原出准确的当日工资。
     */
    fun autoWindow(params: SalaryParams, plan: DayShiftPlan): Pair<LocalDateTime, LocalDateTime> {
        val start = SalaryCalculationEngine.plannedStart(params, plan)
        val regular = SalaryCalculationEngine.plannedRegularMinutes(params, plan)
        val windows = SalaryCalculationEngine.plannedBreakWindows(params, plan)
        val total = (regular + BreakWindow.totalMinutes(windows) + plan.overtimeMinutes).coerceAtLeast(60)
        return start to start.plusMinutes(total)
    }
}
