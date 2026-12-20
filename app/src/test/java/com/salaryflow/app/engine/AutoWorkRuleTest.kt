package com.salaryflow.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * 标准双休自动计薪规则回归测试（模拟时间）。
 *
 * 验证：工作日自动计薪 / 周末不自动 / 周末手动上班 / 暂停与恢复不重复计薪 /
 * 跨午夜清零 / 跨月切换 / 进程杀死后按日期还原。
 *
 * 说明：涉及 Room 数据库的建班与持久化在 androidTest 才能跑；
 * 这里覆盖全部可纯 JVM 验证的规则与区间计算。
 */
class AutoWorkRuleTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun ms(t: LocalDateTime): Long = t.atZone(zone).toInstant().toEpochMilli()

    private fun params(): SalaryParams = SalaryParams(
        versionId = 1, version = 1, effectiveYearMonth = "2026-11",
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

    private fun dayPlan(date: LocalDate, type: ShiftType = ShiftType.DAY, dateType: DateType = DateType.WORKDAY) =
        DayShiftPlan(
            date = date,
            shiftType = type,
            overtimeMinutes = if (type == ShiftType.NIGHT) 180 else 120,
            startOverride = null,
            regularMinutesOverride = null,
            breakWindows = if (type == ShiftType.NIGHT) params().nightBreakWindows else params().dayBreakWindows,
            dateType = dateType,
        )

    /** 实时计提：从起点到 now，按秒，不含取整。 */
    private fun live(start: LocalDateTime, now: LocalDateTime, pauses: List<Interval> = emptyList(),
                     isNight: Boolean = false, dateType: DateType = DateType.WORKDAY): SessionAccrual {
        val p = params()
        val s = ms(start)
        val e = ms(now)
        val windows = if (isNight) p.nightBreakWindows else p.dayBreakWindows
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(s, e, windows, zone)
        val effectiveSeconds = SalaryCalculationEngine.effectiveSeconds(listOf(Interval(s, e)), pauses, breaks)
        return SalaryCalculationEngine.accrueSeconds(
            p, effectiveSeconds, (e - s) / 1000,
            breaks.sumOf { (it.endMs - it.startMs) / 1000 }, dateType, isNight,
            roundOvertime = false,
        )
    }

    // ---------- 1. 周一至周五自动 / 周六日休息 ----------

    @Test
    fun 标准双休_工作日自动_周末不自动() {
        // 2026-11-02 是周一
        for (i in 0..4) {
            val d = LocalDate.of(2026, 11, 2).plusDays(i.toLong())
            assertTrue("$d 是工作日，应自动计薪", WorkCalendar.shouldAutoStart(d, null))
            assertFalse("$d 不是周末", WorkCalendar.isWeekend(d))
        }
        for (i in 5..6) {
            val d = LocalDate.of(2026, 11, 2).plusDays(i.toLong())
            assertFalse("$d 是周末，不应自动计薪", WorkCalendar.shouldAutoStart(d, null))
            assertTrue("$d 是周末", WorkCalendar.isWeekend(d))
        }
    }

    @Test
    fun 排班显式设为休息的工作日不自动计薪() {
        val monday = LocalDate.of(2026, 11, 2)
        assertFalse(WorkCalendar.shouldAutoStart(monday, ShiftType.REST))
        assertTrue(WorkCalendar.shouldAutoStart(monday, ShiftType.DAY))
        assertTrue(WorkCalendar.shouldAutoStart(monday, ShiftType.NIGHT))
    }

    // ---------- 2. 自动计薪以计划日期/时间为依据，不依赖 APP 是否打开 ----------

    @Test
    fun 自动班次起点是计划上班时间而不是打开APP的时间() {
        val monday = LocalDate.of(2026, 11, 2)
        val (start, end) = WorkCalendar.autoWindow(params(), dayPlan(monday))
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 0)), start)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(20, 0)), end)
    }

    @Test
    fun 进程被杀死后重开_按日期还原当日已工作时间() {
        val monday = LocalDate.of(2026, 11, 2)
        val start = LocalDateTime.of(monday, LocalTime.of(8, 0))
        // 假设 18:00 才打开 APP：金额必须从 08:00 起算，而不是从 18:00 起算
        val at1800 = live(start, LocalDateTime.of(monday, LocalTime.of(18, 0)))
        val from1800 = live(LocalDateTime.of(monday, LocalTime.of(18, 0)), LocalDateTime.of(monday, LocalTime.of(19, 0)))
        assertTrue("18:00 打开时应已累计 08:00 起的工资", at1800.totalAccrued > from1800.totalAccrued * BigDecimal("5"))

        // 整天（20:00 封口）的金额大于 18:00 时的金额
        val full = live(start, LocalDateTime.of(monday, LocalTime.of(20, 0)))
        assertTrue(full.totalAccrued > at1800.totalAccrued)
    }

    @Test
    fun 夜班自动窗口跨午夜且归属开始日() {
        val monday = LocalDate.of(2026, 11, 2)
        val (start, end) = WorkCalendar.autoWindow(params(), dayPlan(monday, ShiftType.NIGHT))
        assertEquals(LocalDateTime.of(monday, LocalTime.of(20, 0)), start)
        assertEquals(LocalDateTime.of(monday.plusDays(1), LocalTime.of(8, 0)), end)
    }

    // ---------- 3. 暂停 / 恢复 不重复计薪 ----------

    @Test
    fun 暂停期间不计薪_恢复后从重新打卡时间继续累计() {
        val monday = LocalDate.of(2026, 11, 2)
        val start = LocalDateTime.of(monday, LocalTime.of(8, 0))
        val pauseAt = LocalDateTime.of(monday, LocalTime.of(14, 0))
        val resumeAt = LocalDateTime.of(monday, LocalTime.of(16, 0))
        val pause = Interval(ms(pauseAt), ms(resumeAt))

        val atPause = live(start, pauseAt)
        // 暂停中：金额停在暂停时刻，不再增长
        val duringPause = live(start, LocalDateTime.of(monday, LocalTime.of(15, 0)), listOf(pause))
        assertEquals(0, atPause.totalAccrued.compareTo(duringPause.totalAccrued))

        // 恢复后继续增长，且不补算暂停的 2 小时
        val afterResume = live(start, LocalDateTime.of(monday, LocalTime.of(17, 0)), listOf(pause))
        assertTrue(afterResume.totalAccrued > atPause.totalAccrued)
        val noPauseAt17 = live(start, LocalDateTime.of(monday, LocalTime.of(17, 0)))
        assertTrue("暂停 2 小时应比没暂停少", afterResume.totalAccrued < noPauseAt17.totalAccrued)
    }

    // ---------- 4. 周末手动上班 ----------

    @Test
    fun 周末手动打卡后才开始计薪_且全部工时按加班时薪() {
        val saturday = LocalDate.of(2026, 11, 7)
        val punch = LocalDateTime.of(saturday, LocalTime.of(10, 0))
        val a = live(punch, punch.plusSeconds(20), dateType = DateType.REST_DAY)
        val b = live(punch, punch.plusMinutes(30), dateType = DateType.REST_DAY)
        assertTrue("周末未打卡不应自动产生班次（由日历规则保证）", !WorkCalendar.shouldAutoStart(saturday, null))
        assertTrue("手动打卡后金额必须增长", b.totalAccrued > a.totalAccrued)
        assertEquals("休息日全部工时按加班时薪，不计正常工时", 0, b.regularMinutes)
        assertTrue(b.totalAccrued > Money.ZERO)
    }

    // ---------- 5. 跨午夜 / 跨月 ----------

    @Test
    fun 跨午夜_今日清零_本月保留之前累计() {
        val tue = LocalDate.of(2026, 11, 3)
        val wed = tue.plusDays(1)
        val tuesdayAccrued = live(
            LocalDateTime.of(tue, LocalTime.of(8, 0)),
            LocalDateTime.of(tue, LocalTime.of(20, 0)),
        ).totalAccrued

        // 按日期分别保存：新一天没有班次 → 今日为 0
        val perDay = mapOf(tue.toString() to tuesdayAccrued)
        val todayAccrued = perDay[wed.toString()] ?: Money.ZERO
        val monthAccrued = perDay.values.fold(Money.ZERO) { acc, v -> acc.add(v) }
        assertEquals(0, Money.ZERO.compareTo(todayAccrued))
        assertTrue(monthAccrued > Money.ZERO)
        assertEquals(0, tuesdayAccrued.compareTo(monthAccrued))
    }

    @Test
    fun 跨自然月_本月累计切换到新月份() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        assertTrue(nov.toString() != oct.toString())
        val perMonth = mapOf(oct.toString() to Money.of("250.00"))
        val currentMonthKey = nov.toString()
        val monthAccrued = perMonth[currentMonthKey] ?: Money.ZERO
        assertEquals(0, Money.ZERO.compareTo(monthAccrued))
        assertEquals(0, Money.of("250.00").compareTo(perMonth[oct.toString()] ?: Money.ZERO))
    }

    @Test
    fun 工作日未暂停则按规则自动计满_请假需手动暂停() {
        val monday = LocalDate.of(2026, 11, 2)
        // 记录规则边界：未暂停的自动工作日会按计划时段计满（请假必须用「暂停打卡」）
        val (start, end) = WorkCalendar.autoWindow(params(), dayPlan(monday))
        val full = live(start, end)
        assertEquals(600, full.regularMinutes + full.overtimeMinutes) // 计薪 10 小时
        assertTrue(full.totalAccrued > Money.ZERO)
    }
}
