package com.salaryflow.app.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import com.salaryflow.app.data.db.ScheduleEntity
import com.salaryflow.app.data.db.WorkSessionEntity
import com.salaryflow.app.data.repo.ShiftResult
import com.salaryflow.app.engine.DateType
import com.salaryflow.app.engine.ShiftType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class ScheduleUiState(
    val month: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val schedule: ScheduleEntity? = null,
    val session: WorkSessionEntity? = null,
    val monthSessions: Map<String, WorkSessionEntity> = emptyMap(),
    val message: String? = null,
)

class ScheduleViewModel : ViewModel() {

    private val shiftRepo = ServiceLocator.shiftRepo
    private val _state = MutableStateFlow(ScheduleUiState())
    val state: StateFlow<ScheduleUiState> = _state

    init { select(LocalDate.now()) }

    fun select(date: LocalDate) {
        viewModelScope.launch {
            val existing = ServiceLocator.db.scheduleDao().get(date.toString())
            _state.value = _state.value.copy(selectedDate = date, schedule = existing, message = null)
            refreshMonth()
        }
    }

    fun changeMonth(delta: Long) {
        val m = _state.value.month.plusMonths(delta)
        _state.value = _state.value.copy(month = m)
        refreshMonth()
    }

    private fun refreshMonth() {
        val month = _state.value.month
        viewModelScope.launch {
            val list = ServiceLocator.db.workSessionDao().getRange(month.atDay(1).toString(), month.atEndOfMonth().toString())
            _state.value = _state.value.copy(monthSessions = list.associateBy { it.date })
        }
    }

    /** 保存某日排班。breakWindows 为 null 表示沿用参数默认值。 */
    fun saveDayPlan(
        shiftType: ShiftType,
        overtimeMinutes: Long,
        startOverride: String?,
        regularMinutesOverride: Long?,
        breakWindows: String?,
        dateType: DateType,
    ) {
        val date = _state.value.selectedDate
        viewModelScope.launch {
            shiftRepo.setDaySchedule(
                ScheduleEntity(
                    date = date.toString(), shiftType = shiftType.name, overtimeMinutes = overtimeMinutes,
                    startOverride = startOverride, regularMinutesOverride = regularMinutesOverride,
                    breakWindows = breakWindows, dateType = dateType.name,
                ),
            )
            _state.value = _state.value.copy(
                schedule = ServiceLocator.db.scheduleDao().get(date.toString()),
                message = "已保存 ${date} 的排班",
            )
        }
    }

    /** 手动补录/修改打卡。 */
    fun amendPunch(startMs: Long?, endMs: Long?, reason: String) {
        val date = _state.value.selectedDate.toString()
        viewModelScope.launch {
            val r = shiftRepo.amendPunch(date, startMs, endMs, reason, ServiceLocator.now())
            _state.value = _state.value.copy(
                message = if (r is ShiftResult.Error) r.message else "已修改打卡记录（保留修改历史）",
                session = ServiceLocator.db.workSessionDao().getByDate(date),
            )
            refreshMonth()
        }
    }

    /** 快速打卡：开始/下班（选中日期为今天时）。 */
    fun quickStart() = viewModelScope.launch {
        val r = shiftRepo.startShift(ServiceLocator.now())
        _state.value = _state.value.copy(message = (r as? ShiftResult.Error)?.message ?: "已开始上班", session = ServiceLocator.db.workSessionDao().getByDate(LocalDate.now().toString()))
        refreshMonth()
    }

    fun quickEnd() = viewModelScope.launch {
        val r = shiftRepo.endShift(ServiceLocator.now())
        _state.value = _state.value.copy(message = (r as? ShiftResult.Error)?.message ?: "已下班打卡", session = ServiceLocator.db.workSessionDao().getByDate(LocalDate.now().toString()))
        refreshMonth()
    }

    fun clearMessage() { _state.value = _state.value.copy(message = null) }
}
