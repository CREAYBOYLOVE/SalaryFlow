package com.salaryflow.app.data.db

import com.salaryflow.app.engine.AccrualMode
import com.salaryflow.app.engine.AllocationMode
import com.salaryflow.app.engine.BreakWindow
import com.salaryflow.app.engine.DeductionItem
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.OvertimeRounding
import com.salaryflow.app.engine.SalaryParams
import java.time.LocalTime

/**
 * 实体与引擎参数的映射。仅在此处转换，UI 与引擎不接触 Room 实体。
 */
object Mappers {

    fun toParams(e: SalaryConfigEntity, plan: MonthlyPlanEntity?): SalaryParams {
        val workDays = plan?.plannedWorkDays ?: e.plannedWorkDays
        val monthlyMinutes = plan?.plannedMonthlyRegularMinutes ?: e.plannedMonthlyRegularMinutes
        return SalaryParams(
            versionId = e.id,
            version = e.version,
            effectiveYearMonth = e.effectiveYearMonth,
            baseSalary = Money.of(e.baseSalary),
            workBonus = Money.of(e.workBonus),
            performanceBonus = Money.of(e.performanceBonus),
            techAllowance = Money.of(e.techAllowance),
            otherBonus = Money.of(e.otherBonus),
            bonusAccrualMode = AccrualMode.valueOf(e.bonusAccrualMode),
            overtimeHourlyRate = Money.of(e.overtimeHourlyRate),
            otMultiplierWorkday = Money.of(e.otMultiplierWorkday),
            otMultiplierRestDay = Money.of(e.otMultiplierRestDay),
            otMultiplierHoliday = Money.of(e.otMultiplierHoliday),
            nightShiftAllowance = Money.of(e.nightShiftAllowance),
            restDayAllOvertime = e.restDayAllOvertime,
            overtimeRounding = runCatching { OvertimeRounding.valueOf(e.overtimeRounding) }.getOrDefault(OvertimeRounding.FLOOR),
            dayShiftStart = LocalTime.parse(e.dayShiftStart),
            dayShiftRegularMinutes = plan?.plannedRegularMinutesPerDay ?: e.dayShiftRegularMinutes,
            dayShiftDefaultOvertimeMinutes = e.dayShiftDefaultOvertimeMinutes,
            dayBreakWindows = BreakWindow.decodeList(e.dayBreakWindows),
            nightShiftStart = LocalTime.parse(e.nightShiftStart),
            nightShiftRegularMinutes = e.nightShiftRegularMinutes,
            nightShiftDefaultOvertimeMinutes = e.nightShiftDefaultOvertimeMinutes,
            nightBreakWindows = BreakWindow.decodeList(e.nightBreakWindows),
            plannedWorkDays = workDays,
            plannedMonthlyRegularMinutes = monthlyMinutes,
            payday = plan?.payday ?: e.payday,
            allocationMode = AllocationMode.valueOf(e.allocationMode),
            pension = parseDed(e.pension),
            medical = parseDed(e.medical),
            criticalIllness = parseDed(e.criticalIllness),
            unemployment = parseDed(e.unemployment),
            housingFund = parseDed(e.housingFund),
            tax = parseDed(e.tax),
            accommodation = parseDed(e.accommodation),
            utilities = parseDed(e.utilities),
            otherDeduction = parseDed(e.otherDeduction),
        )
    }

    fun fromParams(p: SalaryParams, changeNote: String, active: Boolean, now: Long): SalaryConfigEntity =
        SalaryConfigEntity(
            id = p.versionId,
            version = p.version,
            effectiveYearMonth = p.effectiveYearMonth,
            createdAt = now,
            changeNote = changeNote,
            active = active,
            baseSalary = Money.fmt(p.baseSalary),
            workBonus = Money.fmt(p.workBonus),
            performanceBonus = Money.fmt(p.performanceBonus),
            techAllowance = Money.fmt(p.techAllowance),
            otherBonus = Money.fmt(p.otherBonus),
            bonusAccrualMode = p.bonusAccrualMode.name,
            overtimeHourlyRate = Money.fmt(p.overtimeHourlyRate),
            otMultiplierWorkday = Money.fmt(p.otMultiplierWorkday),
            otMultiplierRestDay = Money.fmt(p.otMultiplierRestDay),
            otMultiplierHoliday = Money.fmt(p.otMultiplierHoliday),
            nightShiftAllowance = Money.fmt(p.nightShiftAllowance),
            restDayAllOvertime = p.restDayAllOvertime,
            overtimeRounding = p.overtimeRounding.name,
            dayShiftStart = p.dayShiftStart.toString(),
            dayShiftRegularMinutes = p.dayShiftRegularMinutes,
            dayShiftDefaultOvertimeMinutes = p.dayShiftDefaultOvertimeMinutes,
            dayBreakWindows = BreakWindow.encodeList(p.dayBreakWindows),
            nightShiftStart = p.nightShiftStart.toString(),
            nightShiftRegularMinutes = p.nightShiftRegularMinutes,
            nightShiftDefaultOvertimeMinutes = p.nightShiftDefaultOvertimeMinutes,
            nightBreakWindows = BreakWindow.encodeList(p.nightBreakWindows),
            plannedWorkDays = p.plannedWorkDays,
            plannedMonthlyRegularMinutes = p.plannedMonthlyRegularMinutes,
            payday = p.payday,
            allocationMode = p.allocationMode.name,
            pension = ded(p.pension),
            medical = ded(p.medical),
            criticalIllness = ded(p.criticalIllness),
            unemployment = ded(p.unemployment),
            housingFund = ded(p.housingFund),
            tax = ded(p.tax),
            accommodation = ded(p.accommodation),
            utilities = ded(p.utilities),
            otherDeduction = ded(p.otherDeduction),
        )

    private fun ded(d: DeductionItem): String = d.encode()

    fun parseDed(s: String): DeductionItem = DeductionItem.decode(s)
}
