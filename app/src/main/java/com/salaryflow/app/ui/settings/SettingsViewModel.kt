package com.salaryflow.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.engine.AccrualMode
import com.salaryflow.app.engine.DeductionItem
import com.salaryflow.app.engine.DeductionMode
import com.salaryflow.app.engine.DeductionTiming
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.SalaryParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalTime

data class DeductionEdit(
    val name: String,
    val amount: String,
    val percent: String,
    val mode: DeductionMode,
    val timing: DeductionTiming,
)

data class SettingsUiState(
    // 固定月薪
    val baseSalary: String = "4000",
    val workBonus: String = "500",
    // 奖金津贴
    val performanceBonus: String = "200",
    val techAllowance: String = "300",
    val otherBonus: String = "0",
    val bonusAccrualMode: AccrualMode = AccrualMode.MONTH_END,
    // 加班
    val overtimeHourlyRate: String = "30.00",
    val multWorkday: String = "1",
    val multRestDay: String = "1",
    val multHoliday: String = "1",
    val nightShiftAllowance: String = "15",
    val restDayAllOvertime: Boolean = true,
    val overtimeRounding: com.salaryflow.app.engine.OvertimeRounding = com.salaryflow.app.engine.OvertimeRounding.FLOOR,
    // 排班
    val dayShiftStart: String = "08:00",
    val dayShiftHours: String = "8",
    val dayShiftDefaultOtHours: String = "2",
    val dayBreakWindows: String = "12:00~13:00,17:00~18:00",
    val nightShiftStart: String = "20:00",
    val nightShiftHours: String = "8",
    val nightShiftDefaultOtHours: String = "3",
    val nightBreakWindows: String = "22:00~22:30,02:00~02:30",
    // 月度计划
    val plannedWorkDays: String = "20",
    val plannedMonthlyHours: String = "160",
    val payday: String = "15",
    val allocationMode: com.salaryflow.app.engine.AllocationMode = com.salaryflow.app.engine.AllocationMode.BY_PLANNED_HOURS,
    // 扣款
    val pension: DeductionEdit = DeductionEdit("养老保险", "300", "0.08", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val medical: DeductionEdit = DeductionEdit("医疗保险", "100", "0.02", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val criticalIllness: DeductionEdit = DeductionEdit("大病医疗保险", "10", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val unemployment: DeductionEdit = DeductionEdit("失业保险", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val housingFund: DeductionEdit = DeductionEdit("住房公积金", "250", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val tax: DeductionEdit = DeductionEdit("个人所得税(估算)", "50", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val accommodation: DeductionEdit = DeductionEdit("住宿费", "100", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val utilities: DeductionEdit = DeductionEdit("水电费等", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val otherDeduction: DeductionEdit = DeductionEdit("其他扣款", "0", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
    val version: Int = 0,
    val savedMessage: String? = null,
)

/** 工资设置页：保存时生成新版本并记录变更。 */
class SettingsViewModel : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            val p = runCatching { ServiceLocator.configRepo.activeParams(ServiceLocator.now()) }.getOrNull() ?: return@launch
            _state.value = SettingsUiState(
                baseSalary = Money.fmt(p.baseSalary),
                workBonus = Money.fmt(p.workBonus),
                performanceBonus = Money.fmt(p.performanceBonus),
                techAllowance = Money.fmt(p.techAllowance),
                otherBonus = Money.fmt(p.otherBonus),
                bonusAccrualMode = p.bonusAccrualMode,
                overtimeHourlyRate = Money.fmt(p.overtimeHourlyRate),
                multWorkday = Money.fmt(p.otMultiplierWorkday),
                multRestDay = Money.fmt(p.otMultiplierRestDay),
                multHoliday = Money.fmt(p.otMultiplierHoliday),
                nightShiftAllowance = Money.fmt(p.nightShiftAllowance),
                restDayAllOvertime = p.restDayAllOvertime,
                overtimeRounding = p.overtimeRounding,
                dayShiftStart = p.dayShiftStart.toString(),
                dayShiftHours = (p.dayShiftRegularMinutes / 60.0).toString(),
                dayShiftDefaultOtHours = (p.dayShiftDefaultOvertimeMinutes / 60.0).toString(),
                dayBreakWindows = com.salaryflow.app.engine.BreakWindow.encodeList(p.dayBreakWindows),
                nightShiftStart = p.nightShiftStart.toString(),
                nightShiftHours = (p.nightShiftRegularMinutes / 60.0).toString(),
                nightShiftDefaultOtHours = (p.nightShiftDefaultOvertimeMinutes / 60.0).toString(),
                nightBreakWindows = com.salaryflow.app.engine.BreakWindow.encodeList(p.nightBreakWindows),
                plannedWorkDays = p.plannedWorkDays.toString(),
                plannedMonthlyHours = (p.plannedMonthlyRegularMinutes / 60.0).toString(),
                payday = p.payday.toString(),
                allocationMode = p.allocationMode,
                pension = toEdit(p.pension),
                medical = toEdit(p.medical),
                criticalIllness = toEdit(p.criticalIllness),
                unemployment = toEdit(p.unemployment),
                housingFund = toEdit(p.housingFund),
                tax = toEdit(p.tax),
                accommodation = toEdit(p.accommodation),
                utilities = toEdit(p.utilities),
                otherDeduction = toEdit(p.otherDeduction),
                version = p.version,
            )
        }
    }

    private fun toEdit(d: DeductionItem) = DeductionEdit(d.name, d.monthlyAmount, d.percent, d.mode, d.timing)
    private fun toItem(e: DeductionEdit) = DeductionItem(e.name, e.amount, e.percent, e.mode, e.timing)

    fun update(transform: (SettingsUiState) -> SettingsUiState) {
        _state.value = transform(_state.value)
    }

    /** 保存为新版本（历史版本保留，历史班次不受影响）。 */
    fun save(note: String) {
        val s = _state.value
        val current = runCatching { kotlinx.coroutines.runBlocking { ServiceLocator.configRepo.activeParams(ServiceLocator.now()) } }.getOrNull()
        val p = SalaryParams(
            versionId = 0,
            version = (current?.version ?: 0) + 1,
            effectiveYearMonth = java.time.YearMonth.from(ServiceLocator.now()).toString(),
            baseSalary = BigDecimal(s.baseSalary),
            workBonus = BigDecimal(s.workBonus),
            performanceBonus = BigDecimal(s.performanceBonus),
            techAllowance = BigDecimal(s.techAllowance),
            otherBonus = BigDecimal(s.otherBonus),
            bonusAccrualMode = s.bonusAccrualMode,
            overtimeHourlyRate = BigDecimal(s.overtimeHourlyRate),
            otMultiplierWorkday = BigDecimal(s.multWorkday),
            otMultiplierRestDay = BigDecimal(s.multRestDay),
            otMultiplierHoliday = BigDecimal(s.multHoliday),
            nightShiftAllowance = BigDecimal(s.nightShiftAllowance),
            restDayAllOvertime = s.restDayAllOvertime,
            overtimeRounding = s.overtimeRounding,
            dayShiftStart = LocalTime.parse(s.dayShiftStart),
            dayShiftRegularMinutes = (s.dayShiftHours.toDoubleOrNull() ?: 8.0).times(60).toLong(),
            dayShiftDefaultOvertimeMinutes = (s.dayShiftDefaultOtHours.toDoubleOrNull() ?: 2.0).times(60).toLong(),
            dayBreakWindows = com.salaryflow.app.engine.BreakWindow.decodeList(s.dayBreakWindows),
            nightShiftStart = LocalTime.parse(s.nightShiftStart),
            nightShiftRegularMinutes = (s.nightShiftHours.toDoubleOrNull() ?: 8.0).times(60).toLong(),
            nightShiftDefaultOvertimeMinutes = (s.nightShiftDefaultOtHours.toDoubleOrNull() ?: 3.0).times(60).toLong(),
            nightBreakWindows = com.salaryflow.app.engine.BreakWindow.decodeList(s.nightBreakWindows),
            plannedWorkDays = s.plannedWorkDays.toIntOrNull() ?: 0,
            plannedMonthlyRegularMinutes = (s.plannedMonthlyHours.toDoubleOrNull() ?: 0.0).times(60).toLong(),
            payday = s.payday.toIntOrNull() ?: 15,
            allocationMode = s.allocationMode,
            pension = toItem(s.pension),
            medical = toItem(s.medical),
            criticalIllness = toItem(s.criticalIllness),
            unemployment = toItem(s.unemployment),
            housingFund = toItem(s.housingFund),
            tax = toItem(s.tax),
            accommodation = toItem(s.accommodation),
            utilities = toItem(s.utilities),
            otherDeduction = toItem(s.otherDeduction),
        )
        viewModelScope.launch {
            runCatching { ServiceLocator.configRepo.saveNewVersion(p, note, ServiceLocator.now()) }
                .onSuccess {
                    // 同步当月计划表（分摊分母独立按月保存）
                    ServiceLocator.configRepo.saveMonthlyPlan(
                        com.salaryflow.app.data.db.MonthlyPlanEntity(
                            yearMonth = java.time.YearMonth.from(ServiceLocator.now()).toString(),
                            plannedWorkDays = p.plannedWorkDays,
                            plannedMonthlyRegularMinutes = p.plannedMonthlyRegularMinutes,
                            plannedOvertimeMinutes = 0,
                            payday = p.payday,
                            plannedRegularMinutesPerDay = p.dayShiftRegularMinutes,
                        ),
                    )
                    _state.value = s.copy(savedMessage = "已保存为新版本 v${it.version}，历史班次与已封存月份不受影响。", version = it.version)
                }
                .onFailure { _state.value = s.copy(savedMessage = "保存失败：${it.message}") }
        }
    }

    fun clearMessage() { _state.value = _state.value.copy(savedMessage = null) }
}
