package com.salaryflow.app.ui.settle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.data.db.CorrectionLogEntity
import com.salaryflow.app.data.db.MonthlySettlementEntity
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.MonthlyProjection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.YearMonth

data class SettleUiState(
    val yearMonth: String = YearMonth.now().toString(),
    val settlement: MonthlySettlementEntity? = null,
    val preview: MonthlyProjection? = null,
    val attendanceDays: Int = 0,
    val corrections: List<CorrectionLogEntity> = emptyList(),
    val message: String? = null,
    val diffBefore: String? = null,
    val diffAfter: String? = null,
)

/** 月末结算页：工资条核对、差异分析、结算与封存。 */
class SettlementViewModel : ViewModel() {
    private val _state = MutableStateFlow(SettleUiState())
    val state: StateFlow<SettleUiState> = _state

    init { load(YearMonth.now().toString()) }

    fun load(ym: String) {
        viewModelScope.launch {
            val previewPair = ServiceLocator.settlementRepo.previewMonth(ym)
            _state.value = SettleUiState(
                yearMonth = ym,
                settlement = ServiceLocator.db.monthlySettlementDao().get(ym),
                preview = previewPair?.second,
                attendanceDays = previewPair?.first?.actualAttendanceDays ?: 0,
                corrections = ServiceLocator.db.correctionLogDao().getAll().filter { it.targetKey == ym },
            )
        }
    }

    fun changeMonth(delta: Long) = load(YearMonth.parse(_state.value.yearMonth).plusMonths(delta).toString())

    /** 生成结算档案。 */
    fun buildSettlement() {
        val ym = _state.value.yearMonth
        viewModelScope.launch {
            val r = ServiceLocator.settlementRepo.buildSettlement(ym, ServiceLocator.now())
            _state.value = _state.value.copy(
                settlement = r,
                message = if (r == null) "无可结算数据（需工资标准与班次记录）" else "结算档案已更新",
            )
        }
    }

    /** 录入工资条/到账金额并计算差额。 */
    fun enterActual(payslip: String?, received: String?) {
        val ym = _state.value.yearMonth
        viewModelScope.launch {
            val r = ServiceLocator.settlementRepo.enterActual(ym, payslip, received)
            _state.value = _state.value.copy(
                settlement = r,
                message = if (r == null) "请先生成结算档案" else "已录入，差额 = 预计 - 实际到账",
            )
        }
    }

    /** 核对并封存。 */
    fun seal() {
        val ym = _state.value.yearMonth
        viewModelScope.launch {
            val ok = ServiceLocator.settlementRepo.seal(ym, ServiceLocator.now())
            _state.value = _state.value.copy(
                settlement = ServiceLocator.db.monthlySettlementDao().get(ym),
                message = if (ok) "已封存，本月档案默认只读" else "封存失败：请先生成结算档案",
            )
        }
    }

    /** 封存后更正（保留原始记录与更正记录）。 */
    fun correct(field: String, value: String, reason: String) {
        val ym = _state.value.yearMonth
        viewModelScope.launch {
            val ok = ServiceLocator.settlementRepo.correctSealed(ym, field, value, reason, ServiceLocator.now())
            _state.value = _state.value.copy(
                settlement = ServiceLocator.db.monthlySettlementDao().get(ym),
                message = if (ok) "已更正，原值与原因已保留在更正记录" else "更正失败",
            )
        }
    }

    /** 未封存月份按新参数重估，展示变更前后差异。 */
    fun reestimate() {
        val ym = _state.value.yearMonth
        viewModelScope.launch {
            val r = ServiceLocator.settlementRepo.reestimate(ym, ServiceLocator.now())
            _state.value = _state.value.copy(
                settlement = ServiceLocator.db.monthlySettlementDao().get(ym),
                diffBefore = r?.first?.estimatedNet,
                diffAfter = r?.second?.estimatedNet,
                message = if (r == null) "无未封存的结算档案可重估" else "已按新参数重估：预计到手 ${r.first?.estimatedNet} → ${r.second?.estimatedNet}",
            )
        }
    }

    fun clearMessage() { _state.value = _state.value.copy(message = null) }
}
