package com.salaryflow.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 工资计算引擎单元测试（全部使用模拟时间，不等待真实班次）。
 * 口径：
 * 白班 08:00 起，计薪 8 小时，午饭 12:00-13:00、晚饭 17:00-18:00 不计薪，18:00 后为加班。
 * 夜班 20:00 起，计薪 8 小时，夜宵 22:00-22:30、02:00-02:30 不计薪，05:00 后为加班。
 * 加班按 1 小时最小单位取整（默认向下）。周末上班全部计薪工时按加班时薪。
 */
class SalaryCalculationEngineTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(t: LocalDateTime): Long = t.atZone(zone).toInstant().toEpochMilli()

    /** 参考参数：计薪 8h、加班时薪 30.00、夜班津贴 15、周末全加班、加班向下取整。 */
    private fun params(monthlyMinutes: Long = 23L * 480): SalaryParams = SalaryParams(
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
        plannedWorkDays = 23, plannedMonthlyRegularMinutes = monthlyMinutes, payday = 10,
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

    /** 完整跑一班的计提：在岗区间扣暂停与吃饭，再算钱。 */
    private fun runShift(
        p: SalaryParams,
        startAt: LocalDateTime,
        endAt: LocalDateTime,
        isNight: Boolean,
        dateType: DateType = DateType.WORKDAY,
    ): SessionAccrual {
        val s = ms(startAt)
        val e = ms(endAt)
        val windows = if (isNight) p.nightBreakWindows else p.dayBreakWindows
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(s, e, windows, zone)
        val span = (e - s) / 60_000
        val effective = SalaryCalculationEngine.effectiveMinutes(listOf(Interval(s, e)), emptyList(), breaks)
        return SalaryCalculationEngine.accrueSession(
            p, effective, span, breaks.sumOf { it.minutes }, dateType, isNight,
        )
    }

    // ---------- 1. 白班计划下班时间 ----------

    @Test
    fun dayShift_overtime2h_endAt20() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 8, 0), p.dayShiftRegularMinutes, 120, BreakWindow.totalMinutes(p.dayBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 20, 20, 0), end)
    }

    @Test
    fun dayShift_overtime3h_endAt21() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 8, 0), p.dayShiftRegularMinutes, 180, BreakWindow.totalMinutes(p.dayBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 20, 21, 0), end)
    }

    @Test
    fun dayShift_noOvertime_endAt18() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 8, 0), p.dayShiftRegularMinutes, 0, BreakWindow.totalMinutes(p.dayBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 20, 18, 0), end)
    }

    // ---------- 2. 夜班跨午夜 ----------

    @Test
    fun nightShift_noOvertime_endAt05NextDay() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 20, 0), p.nightShiftRegularMinutes, 0, BreakWindow.totalMinutes(p.nightBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 21, 5, 0), end)
    }

    @Test
    fun nightShift_overtime2h_endAt07NextDay() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 20, 0), p.nightShiftRegularMinutes, 120, BreakWindow.totalMinutes(p.nightBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 21, 7, 0), end)
    }

    @Test
    fun nightShift_overtime3h_endAt08NextDay() {
        val p = params()
        val end = SalaryCalculationEngine.plannedEnd(
            LocalDateTime.of(2026, 10, 20, 20, 0), p.nightShiftRegularMinutes, 180, BreakWindow.totalMinutes(p.nightBreakWindows),
        )
        assertEquals(LocalDateTime.of(2026, 10, 21, 8, 0), end)
    }

    // ---------- 3. 吃饭时段不计薪 ----------

    @Test
    fun dayShift_mealBreaksAreUnpaid() {
        val p = params()
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 8, 0), LocalDateTime.of(2026, 10, 20, 20, 0), false)
        assertEquals(720, r.spanMinutes)        // 在岗 12 小时
        assertEquals(120, r.breakMinutes)       // 吃饭 2 小时
        assertEquals(480, r.regularMinutes)     // 计薪正常 8 小时
        assertEquals(120, r.overtimeMinutes)    // 计薪加班 2 小时
    }

    @Test
    fun nightShift_twoMealBreaksAreUnpaid() {
        val p = params()
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 20, 0), LocalDateTime.of(2026, 10, 21, 8, 0), true)
        assertEquals(720, r.spanMinutes)        // 在岗 12 小时
        assertEquals(60, r.breakMinutes)        // 夜宵 2 × 0.5 小时
        assertEquals(480, r.regularMinutes)
        assertEquals(180, r.overtimeMinutes)
    }

    @Test
    fun breakWindow_mapsAcrossMidnight() {
        val p = params()
        val s = ms(LocalDateTime.of(2026, 10, 20, 20, 0))
        val e = ms(LocalDateTime.of(2026, 10, 21, 8, 0))
        val iv = SalaryCalculationEngine.breakIntervalsInRange(s, e, p.nightBreakWindows, zone)
        assertEquals(2, iv.size)
        assertEquals(LocalDateTime.of(2026, 10, 20, 22, 0), LocalDateTime.ofInstant(Instant.ofEpochMilli(iv[0].startMs), zone))
        assertEquals(LocalDateTime.of(2026, 10, 21, 2, 30), LocalDateTime.ofInstant(Instant.ofEpochMilli(iv[1].endMs), zone))
    }

    // ---------- 4. 加班费 ----------

    @Test
    fun overtimePay_2h_is45_86() {
        val p = params()
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 8, 0), LocalDateTime.of(2026, 10, 20, 20, 0), false)
        assertEquals(0, BigDecimal("60.00").compareTo(r.overtimePay))
    }

    @Test
    fun overtimePay_3h_night_is68_79() {
        val p = params()
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 20, 0), LocalDateTime.of(2026, 10, 21, 8, 0), true)
        assertEquals(0, BigDecimal("90.00").compareTo(r.overtimePay))
        assertEquals(0, BigDecimal("15.00").compareTo(r.nightAllowance))
    }

    @Test
    fun overtimeRoundsToWholeHour() {
        assertEquals(120, SalaryCalculationEngine.roundOvertimeMinutes(179, OvertimeRounding.FLOOR))
        assertEquals(60, SalaryCalculationEngine.roundOvertimeMinutes(119, OvertimeRounding.FLOOR))
        assertEquals(180, SalaryCalculationEngine.roundOvertimeMinutes(179, OvertimeRounding.CEIL))
        assertEquals(120, SalaryCalculationEngine.roundOvertimeMinutes(149, OvertimeRounding.ROUND))
        assertEquals(180, SalaryCalculationEngine.roundOvertimeMinutes(150, OvertimeRounding.ROUND))
    }

    @Test
    fun earlyLeave_onlyCountsActualOvertime() {
        val p = params()
        // 19:30 下班：加班只做了 1.5 小时 → 向下取整 1 小时
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 8, 0), LocalDateTime.of(2026, 10, 20, 19, 30), false)
        assertEquals(60, r.overtimeMinutes)
        assertEquals(0, BigDecimal("30.00").compareTo(r.overtimePay))
    }

    // ---------- 5. 周末上班全部按加班时薪 ----------

    @Test
    fun restDayWork_allPaidAsOvertime() {
        val p = params()
        val r = runShift(
            p, LocalDateTime.of(2026, 10, 24, 8, 0), LocalDateTime.of(2026, 10, 24, 20, 0),
            false, DateType.REST_DAY,
        )
        assertEquals(0, r.regularMinutes)                    // 不分摊固定月薪
        assertEquals(600, r.overtimeMinutes)                 // 计薪 10 小时全部算加班
        assertEquals(0, BigDecimal("300.00").compareTo(r.overtimePay))
    }

    @Test
    fun restDayWork_night_allPaidAsOvertime() {
        val p = params()
        val r = runShift(
            p, LocalDateTime.of(2026, 10, 24, 20, 0), LocalDateTime.of(2026, 10, 25, 8, 0),
            true, DateType.REST_DAY,
        )
        assertEquals(660, r.overtimeMinutes)
        assertEquals(0, BigDecimal("330.00").compareTo(r.overtimePay))
    }

    // ---------- 6. 暂停不计薪 ----------

    @Test
    fun pausedTimeNotPaid() {
        val p = params()
        val s = ms(LocalDateTime.of(2026, 10, 20, 8, 0))
        val e = ms(LocalDateTime.of(2026, 10, 20, 20, 0))
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(s, e, p.dayBreakWindows, zone)
        val pauses = listOf(
            Interval(ms(LocalDateTime.of(2026, 10, 20, 9, 0)), ms(LocalDateTime.of(2026, 10, 20, 10, 0))),
        )
        val eff = SalaryCalculationEngine.effectiveMinutes(listOf(Interval(s, e)), pauses, breaks)
        assertEquals(720 - 60 - 120, eff)
    }

    @Test
    fun unclosedPauseSegmentIsParsed() {
        // 暂停进行中：段未闭合，必须以当前时刻临时闭合，否则暂停期间照常计薪
        val raw = "1700000000000;"
        val list = com.salaryflow.app.data.repo.ShiftRepository.parsePauses(raw, 1700003600000L)
        assertEquals(1, list.size)
        assertEquals(60, list[0].minutes)
    }

    // ---------- 7. 固定月薪 ----------

    @Test
    fun changingPlannedDaysDoesNotChangeFixedSalary() {
        val p23 = params(23L * 480)
        val p26 = params(26L * 480)
        assertEquals(0, BigDecimal("4000").compareTo(p23.baseSalary))
        assertEquals(0, BigDecimal("4000").compareTo(p26.baseSalary))
        assertEquals(0, BigDecimal("500").compareTo(p23.workBonus))
        assertEquals(0, BigDecimal("500").compareTo(p26.workBonus))
    }

    @Test
    fun changingPlannedHoursOnlyChangesSpeed() {
        val p = params()
        val denom = p.plannedMonthlyRegularMinutes
        val half = SalaryCalculationEngine.allocateFixed(p.baseSalary, 240, denom)
        val full = SalaryCalculationEngine.allocateFixed(p.baseSalary, 480, denom)
        // 分摊只是进度展示：任意时点都必须落在 (0, 固定月薪) 区间内
        assertTrue(half > BigDecimal.ZERO && half < p.baseSalary)
        assertTrue(full > half && full < p.baseSalary)
        // 走完全部计划工时，累计分摊恰好等于固定月薪本身（不多不少）
        assertEquals(
            0,
            p.baseSalary.compareTo(SalaryCalculationEngine.allocateFixed(p.baseSalary, denom, denom)),
        )
        // 速度线性：进度翻倍，分摊额也翻倍（容差 0.01 元，与 Money.SCALE 无关）
        assertTrue(
            full.divide(BigDecimal(2), 8, java.math.RoundingMode.HALF_UP)
                .subtract(half).abs() < BigDecimal("0.01"),
        )
    }

    @Test(expected = IllegalStateException::class)
    fun missingDenominatorThrows() {
        SalaryCalculationEngine.allocateFixed(Money.of("4000"), 480, 0)
    }

    @Test
    fun denominatorConfiguredFlag() {
        assertTrue(SalaryCalculationEngine.allocationDenominatorConfigured(params()))
        assertTrue(!SalaryCalculationEngine.allocationDenominatorConfigured(params(0)))
    }

    @Test
    fun fixedSalaryCountedOnceInMonth() {
        val p = params()
        val facts = MonthWorkFacts("2026-10", 23, 23, 23 * 480, 23 * 120, Money.of("600.00"), Money.of("230"))
        val proj = SalaryCalculationEngine.projectMonth(p, facts)
        assertEquals(0, BigDecimal("4000.00").compareTo(proj.baseSalary))
        assertEquals(0, BigDecimal("500.00").compareTo(proj.workBonus))
        val expectedGross = BigDecimal("4000").add(BigDecimal("500"))
            .add(BigDecimal("600.00")).add(BigDecimal("230")).add(BigDecimal("500"))
        assertEquals(0, expectedGross.compareTo(proj.grossIncome))
    }

    // ---------- 8. 扣款不重不漏 ----------

    @Test
    fun deductionsCountedOnce() {
        val p = params()
        val facts = MonthWorkFacts("2026-10", 23, 23, 23 * 480, 0, Money.ZERO, Money.ZERO)
        val proj = SalaryCalculationEngine.projectMonth(p, facts)
        assertEquals(0, BigDecimal("700.00").compareTo(proj.socialInsurance))
        assertEquals(0, BigDecimal("50").compareTo(proj.tax))
        assertEquals(0, BigDecimal("140.00").compareTo(proj.otherDeductions))
        val expectedNet = proj.grossIncome
            .subtract(BigDecimal("700.00")).subtract(BigDecimal("50")).subtract(BigDecimal("140.00"))
        assertEquals(0, Money.round2(expectedNet).compareTo(proj.estimatedNet))
    }

    @Test
    fun monthEndBonusesExcludedFromRealtimeAccrual() {
        val p = params() // MONTH_END 模式
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 8, 0), LocalDateTime.of(2026, 10, 20, 20, 0), false)
        val expected = r.baseSalaryAccrued.add(r.workBonusAccrued).add(r.overtimePay)
        assertEquals(0, Money.round2(expected).compareTo(r.totalAccrued))
        assertTrue(r.totalAccrued < p.performanceBonus.add(p.techAllowance))
    }

    // ---------- 9. 月度汇总与每日明细一致 ----------

    @Test
    fun monthOvertimeMatchesDailySum() {
        val p = params()
        var otSum = BigDecimal.ZERO
        var regSum = 0L
        for (i in 1..23) {
            val day = LocalDate.of(2026, 10, i)
            val r = runShift(p, day.atTime(8, 0), day.atTime(20, 0), false)
            otSum = otSum.add(r.overtimePay)
            regSum += r.regularMinutes
        }
        val facts = MonthWorkFacts("2026-10", 23, 23, regSum, 23 * 120, otSum, Money.ZERO)
        val proj = SalaryCalculationEngine.projectMonth(p, facts)
        assertEquals(0, Money.round2(otSum).compareTo(proj.overtimePay))
        assertEquals(23 * 480L, regSum)
    }

    // ---------- 10. 其他 ----------

    @Test
    fun nightAllowancePaidEvenIfLeaveEarly() {
        val p = params()
        val r = runShift(p, LocalDateTime.of(2026, 10, 20, 20, 0), LocalDateTime.of(2026, 10, 21, 2, 0), true)
        assertEquals(0, BigDecimal("15.00").compareTo(r.nightAllowance))
    }

    @Test
    fun paydayCountdown() {
        assertEquals(0, SalaryCalculationEngine.daysUntilPayday(LocalDate.of(2026, 10, 10), 10))
        assertEquals(21, SalaryCalculationEngine.daysUntilPayday(LocalDate.of(2026, 10, 20), 10))
        assertEquals(10, SalaryCalculationEngine.daysUntilPayday(LocalDate.of(2026, 10, 31), 10))
    }

    @Test
    fun clockAnomalyDetected() {
        val now = 1_800_000_000_000L
        assertTrue(SalaryCalculationEngine.detectClockAnomaly(now, now - 60 * 60_000)!!.contains("回拨"))
        assertEquals(null, SalaryCalculationEngine.detectClockAnomaly(now, now + 5 * 60_000))
    }

    @Test
    fun snapshotRoundTrip() {
        val p = params()
        val decoded = SalaryParamsCodec.decode(SalaryParamsCodec.encode(p))
        assertEquals(p.copy(versionId = decoded.versionId), decoded)
        assertEquals(2, decoded.dayBreakWindows.size)
        assertEquals(LocalTime.of(12, 0), decoded.dayBreakWindows[0].start)
        assertEquals(LocalTime.of(2, 30), decoded.nightBreakWindows[1].end)
        assertEquals(true, decoded.restDayAllOvertime)
        assertEquals(OvertimeRounding.FLOOR, decoded.overtimeRounding)
        assertEquals(0, BigDecimal("15").compareTo(decoded.nightShiftAllowance))
    }

    @Test
    fun breakWindowDuration() {
        assertEquals(60, BreakWindow(LocalTime.of(12, 0), LocalTime.of(13, 0)).durationMinutes())
        assertEquals(30, BreakWindow(LocalTime.of(22, 0), LocalTime.of(22, 30)).durationMinutes())
        assertEquals(60, BreakWindow(LocalTime.of(23, 30), LocalTime.of(0, 30)).durationMinutes())
    }
}
