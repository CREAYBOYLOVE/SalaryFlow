package com.salaryflow.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.engine.DateType
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.SalaryCalculationEngine
import com.salaryflow.app.engine.SalaryParamsCodec
import com.salaryflow.app.engine.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.YearMonth

data class DayDetail(
    val id: Long,
    val date: String,
    val shiftType: String,
    val status: String,
    val regularMinutes: Long,
    val overtimeMinutes: Long,
    val base: BigDecimal,
    val workBonus: BigDecimal,
    val overtimePay: BigDecimal,
    val nightAllowance: BigDecimal,
    val total: BigDecimal,
    val snapshotVersion: Int,
    val effectiveMinutes: Long,
)

data class DetailUiState(
    val yearMonth: String = YearMonth.now().toString(),
    val days: List<DayDetail> = emptyList(),
    val monthTotal: BigDecimal = BigDecimal.ZERO,
    val message: String? = null,
)

/** 工资明细页：按日期查看收入构成、有效工时和计算依据。 */
class DetailViewModel : ViewModel() {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state

    init { load(YearMonth.now().toString()) }

    fun load(ym: String) {
        viewModelScope.launch {
            val from = "$ym-01"
            val to = YearMonth.parse(ym).atEndOfMonth().toString()
            val sessions = ServiceLocator.db.workSessionDao().getRange(from, to)
            val days = sessions.map { s ->
                val params = runCatching { SalaryParamsCodec.decode(s.paramsSnapshot) }.getOrNull()
                val snapshotDenom = params?.plannedMonthlyRegularMinutes ?: 0
                val end = s.actualEndMs
                val start = s.actualStartMs
                val breaks = if (start != null && end != null && end > start) {
                    SalaryCalculationEngine.breakIntervalsInRange(
                        start, end, com.salaryflow.app.engine.BreakWindow.decodeList(s.breakWindows),
                        java.time.ZoneId.systemDefault(),
                    )
                } else emptyList()
                val eff = if (start != null && end != null) {
                    SalaryCalculationEngine.effectiveMinutes(
                        listOf(com.salaryflow.app.engine.Interval(start, end)),
                        com.salaryflow.app.data.repo.ShiftRepository.parsePauses(s.pauseSegments, end),
                        breaks,
                    )
                } else 0L
                val reviewed = s.status == SessionStatus.REVIEWED.name
                val (reg, ot) = if (reviewed && s.confirmedRegularMinutes != null) {
                    (s.confirmedRegularMinutes ?: 0L) to (s.confirmedOvertimeMinutes ?: 0L)
                } else {
                    SalaryCalculationEngine.splitRegularOvertime(
                        eff, s.plannedRegularMinutes, DateType.valueOf(s.dateType),
                        params?.restDayAllOvertime ?: true,
                        params?.overtimeRounding ?: com.salaryflow.app.engine.OvertimeRounding.FLOOR,
                    )
                }
                // 每日明细按班次参数快照重算，保证计算依据可追溯
                val accrual = if (params != null && end != null) {
                    runCatching {
                        SalaryCalculationEngine.accrueSession(
                            params, eff, s.spanMinutes, breaks.sumOf { it.minutes },
                            DateType.valueOf(s.dateType), s.shiftType == "NIGHT",
                        )
                    }.getOrNull()
                } else null
                DayDetail(
                    id = s.id,
                    date = s.date,
                    shiftType = s.shiftType,
                    status = s.status,
                    regularMinutes = reg,
                    overtimeMinutes = ot,
                    base = accrual?.baseSalaryAccrued ?: Money.of(s.accruedBase),
                    workBonus = accrual?.workBonusAccrued ?: Money.of(s.accruedWorkBonus),
                    overtimePay = accrual?.overtimePay ?: Money.of(s.accruedOvertimePay),
                    nightAllowance = accrual?.nightAllowance ?: Money.of(s.accruedNightAllowance),
                    total = (accrual?.totalAccrued ?: Money.of(s.accruedBase).add(Money.of(s.accruedWorkBonus)).add(Money.of(s.accruedOvertimePay)).add(Money.of(s.accruedNightAllowance))),
                    snapshotVersion = params?.version ?: 0,
                    effectiveMinutes = eff,
                )
            }
            _state.value = DetailUiState(
                yearMonth = ym,
                days = days,
                monthTotal = Money.round2(days.sumOf { it.total }),
            )
        }
    }

    fun changeMonth(delta: Long) = load(
        YearMonth.parse(_state.value.yearMonth).plusMonths(delta).toString(),
    )
}
