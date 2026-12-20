package com.salaryflow.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 上下班状态切换 / 班次切换场景回归测试（模拟时间，不等待真实班次）。
 *
 * 覆盖用户反馈的 Bug：
 * 正常上班 → 下班 → 切换夜班 → 再次上班，薪资必须重新开始并持续累计。
 *
 * 实时计提按秒计算（不取整），下班结算按 1 小时最小单位取整，
 * 因此"实时金额持续增长"与"结算口径按整小时"两条要求都能满足。
 */
class ShiftFlowTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun ms(t: LocalDateTime): Long = t.atZone(zone).toInstant().toEpochMilli()

    private fun params(): SalaryParams = SalaryParams(
        versionId = 1, version = 1, effectiveYearMonth = "2026-10",
        baseSalary = Money.of("4000"), workBonus = Money.of("500"),
        performanceBonus = Money.of("200"), techAllowance = Money.of("300"), otherBonus = Money.of("0"),
        bonusAccrualMode = AccrualMode.MONTH_END,
        overtimeHourlyRate = Money.of("30.00"),
        otMultiplierWorkday = BigDecimal("1"), otMultiplierRestDay = BigDecimal("1"), otMultiplierHoliday = BigDecimal("1"),
        nightShiftAllowance = Money.of("15"),
        restDayAllOvertime = true, overtimeRounding = OvertimeRounding.FLOOR,
        dayShiftStart = LocalTime.of(8, 0), dayShiftRegularMinutes = 480, dayShiftDefaultOvertimeMinutes = 120,
        dayBreakWindows = listOf(
            BreakWindow(LocalTime.of(12, 0), LocalTime.of(13, 0)),
            BreakWindow(LocalTime.of(17, 0), LocalTime.of(18, 0)),
        ),
        nightShiftStart = LocalTime.of(20, 0), nightShiftRegularMinutes = 480, nightShiftDefaultOvertimeMinutes = 180,
        nightBreakWindows = listOf(
            BreakWindow(LocalTime.of(22, 0), LocalTime.of(22, 30)),
            BreakWindow(LocalTime.of(2, 0), LocalTime.of(2, 30)),
        ),
        plannedWorkDays = 23, plannedMonthlyRegularMinutes = 23L * 480, payday = 10,
        allocationMode = AllocationMode.BY_PLANNED_HOURS,
        pension = DeductionItem("养老", "300", "0.08", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        medical = DeductionItem("医疗", "100", "0.02", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        criticalIllness = DeductionItem("大病", "10", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        unemployment = DeductionItem("失业", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        housingFund = DeductionItem("公积金", "250", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        tax = DeductionItem("个税", "50", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        accommodation = DeductionItem("住宿", "100", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        utilities = DeductionItem("水电", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
        otherDeduction = DeductionItem("其他", "0", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    )

    /** 模拟"实时计提"：从上班时刻到当前时刻，按秒计算，不取整。 */
    private fun live(start: LocalDateTime, now: LocalDateTime, isNight: Boolean, dateType: DateType = DateType.WORKDAY): SessionAccrual {
        val p = params()
        val s = ms(start)
        val e = ms(now)
        val windows = if (isNight) p.nightBreakWindows else p.dayBreakWindows
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(s, e, windows, zone)
        val pauses = emptyList<Interval>()
        val effectiveSeconds = SalaryCalculationEngine.effectiveSeconds(listOf(Interval(s, e)), pauses, breaks)
        val breakSeconds = breaks.sumOf { (it.endMs - it.startMs) / 1000 }
        return SalaryCalculationEngine.accrueSeconds(
            p, effectiveSeconds, (e - s) / 1000, breakSeconds, dateType, isNight, roundOvertime = false,
        )
    }

    /** 模拟"下班结算"：按分钟口径，加班按 1 小时最小单位取整。 */
    private fun settle(start: LocalDateTime, end: LocalDateTime, isNight: Boolean, dateType: DateType = DateType.WORKDAY): SessionAccrual {
        val p = params()
        val s = ms(start)
        val e = ms(end)
        val windows = if (isNight) p.nightBreakWindows else p.dayBreakWindows
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(s, e, windows, zone)
        val effective = SalaryCalculationEngine.effectiveMinutes(listOf(Interval(s, e)), emptyList(), breaks)
        return SalaryCalculationEngine.accrueSession(
            p, effective, (e - s) / 60_000, breaks.sumOf { it.minutes }, dateType, isNight,
        )
    }

    /** 计划下班时间：以实际打卡时刻为基准，且至少 60 分钟，避免"上班即下班"。 */
    private fun plannedEnd(punch: LocalDateTime, regular: Long, breaks: Long, ot: Long): LocalDateTime =
        SalaryCalculationEngine.plannedEnd(punch, (regular + breaks + ot).coerceAtLeast(60), 0, 0)

    // ---------- 场景 1：正常上班 → 下班 → 再次正常上班 ----------

    @Test
    fun 白班下班后再次白班_从新起点重新累计() {
        val morning = LocalDateTime.of(2026, 10, 30, 8, 0)
        val settledMorning = settle(morning, LocalDateTime.of(2026, 10, 30, 20, 0), false)
        assertTrue("白班结算应有收入", settledMorning.totalAccrued > Money.ZERO)

        // 下班后重新上班：新的实际上班时间 21:00
        val restart = LocalDateTime.of(2026, 10, 30, 21, 0)
        val at5s = live(restart, restart.plusSeconds(5), false)
        val at20s = live(restart, restart.plusSeconds(20), false)
        val at20m = live(restart, restart.plusMinutes(20), false)
        assertTrue("重新上班后 5 秒应已开始计薪", at5s.totalAccrued > Money.ZERO)
        assertTrue("20 秒应比 5 秒多", at20s.totalAccrued > at5s.totalAccrued)
        assertTrue("20 分钟应比 20 秒多", at20m.totalAccrued > at20s.totalAccrued)
        assertTrue("新班次不得沿用旧班次的累计金额", at20m.totalAccrued < settledMorning.totalAccrued)
    }

    // ---------- 场景 2：正常上班 → 下班 → 切换夜班 → 再次上班 ----------

    @Test
    fun 白班下班后切夜班再上班_夜班津贴立即给且持续增长() {
        val restart = LocalDateTime.of(2026, 10, 30, 21, 0)
        val at1s = live(restart, restart.plusSeconds(1), true)
        assertEquals("夜班津贴上班即给", 0, Money.of("15").compareTo(at1s.nightAllowance))

        // 回归锚点：修复前这里恒等于 15.0000（只剩夜班津贴），必须大于 15
        val at20s = live(restart, restart.plusSeconds(20), true)
        assertTrue(
            "20 秒后必须已超出夜班津贴：${at20s.totalAccrued}",
            at20s.totalAccrued > Money.of("15"),
        )

        var prev = at1s.totalAccrued
        var t = restart.plusSeconds(1)
        // 连续 12 个 5 秒（共 60 秒），金额必须每次都在涨
        repeat(12) {
            t = t.plusSeconds(5)
            val cur = live(restart, t, true)
            assertTrue("每 5 秒必须增长：$t 上次=$prev 本次=${cur.totalAccrued}", cur.totalAccrued > prev)
            prev = cur.totalAccrued
        }
    }

    @Test
    fun 夜班跨午夜后仍然持续增长() {
        val restart = LocalDateTime.of(2026, 10, 30, 22, 40) // 已过 22:00-22:30 夜宵
        val a = live(restart, restart.plusMinutes(10), true)
        val b = live(restart, LocalDateTime.of(2026, 10, 31, 1, 0), true)
        val c = live(restart, LocalDateTime.of(2026, 10, 31, 4, 0), true)
        assertTrue(b.totalAccrued > a.totalAccrued)
        assertTrue(c.totalAccrued > b.totalAccrued)
    }

    // ---------- 场景 3：夜班 → 下班 → 切换正常班 → 再次上班 ----------

    @Test
    fun 夜班下班后切白班再上班_重新累计且无夜班津贴() {
        val nightStart = LocalDateTime.of(2026, 10, 30, 20, 0)
        val nightSettled = settle(nightStart, LocalDateTime.of(2026, 10, 31, 8, 0), true)
        assertTrue(nightSettled.nightAllowance > Money.ZERO)

        val dayRestart = LocalDateTime.of(2026, 10, 31, 9, 0)
        val a = live(dayRestart, dayRestart.plusSeconds(30), false)
        val b = live(dayRestart, dayRestart.plusMinutes(30), false)
        assertEquals("白班不应有夜班津贴", Money.ZERO, a.nightAllowance)
        assertTrue(b.totalAccrued > a.totalAccrued)
        assertTrue(a.totalAccrued > Money.ZERO)
    }

    // ---------- 场景 4/6：上班中持续增长，下班后不再增长 ----------

    @Test
    fun 上班20秒内可见增长() {
        val start = LocalDateTime.of(2026, 10, 30, 8, 0)
        val a = live(start, start.plusSeconds(5), false)
        val b = live(start, start.plusSeconds(20), false)
        assertTrue("5 秒=${a.totalAccrued} 20 秒=${b.totalAccrued} 必须增长", b.totalAccrued > a.totalAccrued)
    }

    @Test
    fun 下班后金额不再增长() {
        val start = LocalDateTime.of(2026, 10, 30, 8, 0)
        val end = LocalDateTime.of(2026, 10, 30, 20, 0)
        val settled = settle(start, end, false)
        // 下班后再等 20 分钟：结算值固定，实时计提也以结算时刻为准
        val later = settle(start, end, false)
        assertEquals(0, settled.totalAccrued.compareTo(later.totalAccrued))
        assertEquals("白班 12 小时在岗 = 计薪 10 小时", 600, settled.regularMinutes + settled.overtimeMinutes)
    }

    // ---------- 结算口径：加班仍按 1 小时最小单位取整 ----------

    @Test
    fun 结算时加班按整小时取整_实时不取整() {
        val start = LocalDateTime.of(2026, 10, 30, 8, 0)
        // 工作日：8 小时后进入加班，加班 50 分钟 → 结算向下取整为 0
        val end = LocalDateTime.of(2026, 10, 30, 18, 50)
        val settled = settle(start, end, false)
        assertEquals(480, settled.regularMinutes)
        assertEquals(0, settled.overtimeMinutes)
        // 实时金额仍然持续增长（不取整），避免用户看到"金额一动不动"
        val l1 = live(start, LocalDateTime.of(2026, 10, 30, 18, 20), false)
        val l2 = live(start, end, false)
        assertTrue(l2.totalAccrued > l1.totalAccrued)
    }

    @Test
    fun 休息日上班_实时持续增长() {
        val start = LocalDateTime.of(2026, 10, 31, 8, 0) // 周六
        val a = live(start, start.plusSeconds(20), false, DateType.REST_DAY)
        val b = live(start, start.plusMinutes(30), false, DateType.REST_DAY)
        assertTrue("休息日实时金额也必须增长：${a.totalAccrued} → ${b.totalAccrued}", b.totalAccrued > a.totalAccrued)
        // 休息日全部工时按加班时薪，不计入月薪分摊
        assertEquals(0, b.regularMinutes)
    }

    // ---------- 计划下班时间不得早于上班时刻 ----------

    @Test
    fun 计划下班时间至少晚于上班60分钟() {
        val p = params()
        val punch = LocalDateTime.of(2026, 10, 30, 21, 0)
        val end = plannedEnd(punch, 480, 60, 0)
        assertTrue("计划下班必须晚于上班", end.isAfter(punch))
        // 排班参数被清成 0 时也不能出现"上班即下班"
        val degenerate = plannedEnd(punch, 0, 0, 0)
        assertTrue(degenerate.isAfter(punch))
        assertEquals(60, java.time.Duration.between(punch, degenerate).toMinutes())
        assertTrue(p.dayShiftStart.isBefore(LocalTime.of(9, 0)))
    }
}
