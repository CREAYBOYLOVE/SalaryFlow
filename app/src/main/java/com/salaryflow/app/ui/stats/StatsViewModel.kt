package com.salaryflow.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.data.db.MonthlySettlementEntity
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.MonthWorkFacts
import com.salaryflow.app.engine.SalaryCalculationEngine
import com.salaryflow.app.engine.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.YearMonth

data class MonthStats(
    val yearMonth: String,
    val plannedWorkDays: Int,
    val actualAttendanceDays: Int,
    val regularMinutes: Long,
    val overtimeMinutes: Long,
    val accruedTotal: BigDecimal,
    val estimatedNet: BigDecimal?,   // 来自结算档案或实时预估
)

data class StatsUiState(
    val currentMonth: MonthStats? = null,
    val history: List<MonthStats> = emptyList(),
)

/** 月度统计页：计划与实际对比、历史月份对比。 */
class StatsViewModel : ViewModel() {
    private val _state = MutableStateFlow(StatsUiState())
    val state: StateFlow<StatsUiState> = _state

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val now = ServiceLocator.now()
            val ym = YearMonth.from(now).toString()
            val current = buildStats(ym)
            // 历史：取有结算档案或有班次的月份
            val history = ServiceLocator.db.monthlySettlementDao().getAll()
                .map { it.yearMonth }
                .distinct()
                .sortedDescending()
                .take(12)
                .mapNotNull { m -> if (m == ym) null else buildStats(m) }
            _state.value = StatsUiState(currentMonth = current, history = history)
        }
    }

    private suspend fun buildStats(ym: String): MonthStats? {
        val sessions = ServiceLocator.db.workSessionDao().getRange("$ym-01", YearMonth.parse(ym).atEndOfMonth().toString())
        var regular = 0L
        var overtime = 0L
        val attendance = mutableSetOf<String>()
        var overtimePay = Money.ZERO
        var nightPay = Money.ZERO
        var accrued = BigDecimal.ZERO
        for (s in sessions) {
            if (s.status != SessionStatus.ENDED.name && s.status != SessionStatus.REVIEWED.name) continue
            regular += s.confirmedRegularMinutes ?: 0L
            overtime += s.confirmedOvertimeMinutes ?: 0L
            if ((s.confirmedRegularMinutes ?: 0L) + (s.confirmedOvertimeMinutes ?: 0L) > 0) attendance.add(s.date)
            overtimePay += Money.ofSafe(s.accruedOvertimePay)
            nightPay += Money.ofSafe(s.accruedNightAllowance)
            accrued = accrued.add(Money.of(s.accruedBase)).add(Money.of(s.accruedWorkBonus))
                .add(Money.of(s.accruedOvertimePay)).add(Money.of(s.accruedNightAllowance))
        }
        val settlement: MonthlySettlementEntity? = ServiceLocator.db.monthlySettlementDao().get(ym)
        val params = ServiceLocator.configRepo.paramsForMonth(ym)
        val estimated = settlement?.let { Money.of(it.estimatedNet) } ?: params?.let { p ->
            runCatching {
                SalaryCalculationEngine.projectMonth(
                    p,
                    MonthWorkFacts(ym, p.plannedWorkDays, attendance.size, regular, overtime, overtimePay, nightPay),
                ).estimatedNet
            }.getOrNull()
        }
        return MonthStats(
            yearMonth = ym,
            plannedWorkDays = params?.plannedWorkDays ?: settlement?.plannedWorkDays ?: 0,
            actualAttendanceDays = attendance.size,
            regularMinutes = regular,
            overtimeMinutes = overtime,
            accruedTotal = Money.round2(accrued),
            estimatedNet = estimated,
        )
    }
}
