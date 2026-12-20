package com.salaryflow.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.engine.DateType
import com.salaryflow.app.engine.SessionStatus
import com.salaryflow.app.engine.ShiftType
import com.salaryflow.app.ui.home.fmtHours
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.Cyan
import com.salaryflow.app.ui.theme.Danger
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** 排班页：日历、白夜班、休息日、加班时长和每日打卡。 */
@Composable
fun ScheduleScreen(vm: ScheduleViewModel) {
    val state by vm.state.collectAsState()
    val month = state.month
    val firstDow = month.atDay(1).dayOfWeek.value % 7 // 周日=0
    val days = (1..month.lengthOfMonth()).map { month.atDay(it) }
    var showEdit by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeMonth(-1) }) { Text("◀") }
            Text("${month.year}年${month.monthValue}月", color = Color(0xFFF3F7FF), fontSize = 18.sp)
            TextButton(onClick = { vm.changeMonth(1) }) { Text("▶") }
        }

        // 日历
        Row(Modifier.fillMaxWidth()) {
            listOf("日", "一", "二", "三", "四", "五", "六").forEach {
                Text(it, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            modifier = Modifier.fillMaxWidth().height(((firstDow + days.size + 6) / 7 * 56).dp),
        ) {
            items(firstDow) { Spacer(Modifier.aspectRatio(1f)) }
            items(days) { d ->
                val session = state.monthSessions[d.toString()]
                val isToday = d == LocalDate.now()
                val selected = d == state.selectedDate
                val label = when {
                    session?.status == SessionStatus.WORKING.name -> "班"
                    session?.status == SessionStatus.PAUSED.name -> "停"
                    session?.status == SessionStatus.ENDED.name -> "完"
                    session?.status == SessionStatus.REVIEWED.name -> "✓"
                    else -> ""
                }
                val labelColor = when (session?.status) {
                    SessionStatus.WORKING.name, SessionStatus.REVIEWED.name -> WebRed
                    SessionStatus.PAUSED.name -> Amber
                    else -> Cyan
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .aspectRatio(1f)
                        .padding(2.dp)
                        .background(
                            when {
                                selected -> WebRed.copy(alpha = 0.18f)
                                isToday -> Color(0xFF25416A)
                                else -> Color.Transparent
                            },
                            RoundedCornerShape(8.dp),
                        )
                        .border(if (isToday) 1.dp else 0.dp, Cyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .clickable { vm.select(d) },
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("${d.dayOfMonth}", color = if (selected) WebRed else Color(0xFFF3F7FF), fontSize = 13.sp)
                    if (label.isNotEmpty()) Text(label, color = labelColor, fontSize = 10.sp)
                }
            }
        }

        // 选中日期详情
        val d = state.selectedDate
        val session = state.monthSessions[d.toString()]
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("${d} · ${dowLabel(d.dayOfWeek)}", color = WebRed, fontSize = 16.sp)
                if (session != null) {
                    Text("班次：${shiftLabel(session.shiftType)}  状态：${statusLabel(session.status)}", color = Color(0xFFF3F7FF), fontSize = 13.sp)
                    Text("计划工时：${fmtHours(session.plannedRegularMinutes)} + 加班 ${fmtHours(session.plannedOvertimeMinutes)}", color = TextSecondary, fontSize = 12.sp)
                    Text("有效工时：${fmtHours((session.confirmedRegularMinutes ?: 0) + (session.confirmedOvertimeMinutes ?: 0))}", color = TextSecondary, fontSize = 12.sp)
                } else {
                    Text("该日暂无班次记录", color = TextSecondary, fontSize = 13.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showEdit = true }) { Text("设置排班") }
                    if (d == LocalDate.now()) {
                        OutlinedButton(onClick = { vm.quickStart() }) { Text("开始上班") }
                        OutlinedButton(onClick = { vm.quickEnd() }) { Text("下班打卡") }
                    }
                    if (session != null) {
                        OutlinedButton(onClick = { showEdit = true }) { Text("修改打卡") }
                    }
                }
            }
        }

        state.message?.let {
            Text(it, color = Amber, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp).clickable { vm.clearMessage() })
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showEdit) {
        EditDayDialog(vm, state) { showEdit = false }
    }
}

@Composable
private fun EditDayDialog(vm: ScheduleViewModel, state: ScheduleUiState, onDismiss: () -> Unit) {
    val existing = state.schedule
    var shiftType by remember { mutableStateOf(existing?.let { ShiftType.valueOf(it.shiftType) } ?: ShiftType.DAY) }
    var otHours by remember { mutableStateOf(((existing?.overtimeMinutes ?: 0) / 60).toString()) }
    var startOverride by remember { mutableStateOf(existing?.startOverride ?: "") }
    var regularHours by remember { mutableStateOf(existing?.regularMinutesOverride?.let { (it / 60.0).toString() } ?: "") }
    var breakWindows by remember { mutableStateOf(existing?.breakWindows ?: "") }
    var dateType by remember { mutableStateOf(existing?.let { DateType.valueOf(it.dateType) } ?: DateType.WORKDAY) }
    var amendStart by remember { mutableStateOf("") }
    var amendEnd by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("手动修正") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置 ${state.selectedDate} 排班") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ShiftType.DAY to "白班", ShiftType.NIGHT to "夜班", ShiftType.REST to "休息").forEach { (t, label) ->
                        FilterChip(selected = shiftType == t, onClick = { shiftType = t }, label = { Text(label) })
                    }
                }
                Text("计划加班时长（小时；白班默认 2，夜班默认 3）", color = TextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("0", "2", "3").forEach { h ->
                        FilterChip(selected = otHours == h, onClick = { otHours = h }, label = { Text("${h}h") })
                    }
                }
                OutlinedTextField(value = otHours, onValueChange = { otHours = it }, label = { Text("加班小时") }, singleLine = true)
                OutlinedTextField(value = startOverride, onValueChange = { startOverride = it }, label = { Text("自定义上班时间 HH:mm（可空）") }, singleLine = true)
                OutlinedTextField(value = regularHours, onValueChange = { regularHours = it }, label = { Text("自定义正常工时(小时)（可空）") }, singleLine = true)
                Text("不计薪休息时段（留空=用设置页默认；格式 12:00~13:00,17:00~18:00）", color = TextSecondary, fontSize = 11.sp)
                OutlinedTextField(value = breakWindows, onValueChange = { breakWindows = it }, label = { Text("休息时段") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(DateType.WORKDAY to "工作日", DateType.REST_DAY to "休息日", DateType.HOLIDAY to "节假日").forEach { (t, label) ->
                        FilterChip(selected = dateType == t, onClick = { dateType = t }, label = { Text(label) })
                    }
                }
                Text("修改当天最后一段打卡（留空只保存排班）", color = TextSecondary, fontSize = 11.sp)
                OutlinedTextField(value = amendStart, onValueChange = { amendStart = it }, label = { Text("实际上班 epoch(ms)") }, singleLine = true)
                OutlinedTextField(value = amendEnd, onValueChange = { amendEnd = it }, label = { Text("实际下班 epoch(ms)") }, singleLine = true)
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("修改原因") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.saveDayPlan(
                    shiftType = shiftType,
                    overtimeMinutes = (otHours.toDoubleOrNull() ?: 0.0).times(60).toLong(),
                    startOverride = startOverride.ifBlank { null },
                    regularMinutesOverride = regularHours.toDoubleOrNull()?.times(60)?.toLong(),
                    breakWindows = breakWindows.ifBlank { null },
                    dateType = dateType,
                )
                if (amendStart.isNotBlank() || amendEnd.isNotBlank()) {
                    vm.amendPunch(amendStart.toLongOrNull(), amendEnd.toLongOrNull(), reason)
                }
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun dowLabel(d: DayOfWeek): String = when (d) {
    DayOfWeek.MONDAY -> "周一"; DayOfWeek.TUESDAY -> "周二"; DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"; DayOfWeek.FRIDAY -> "周五"; DayOfWeek.SATURDAY -> "周六"; DayOfWeek.SUNDAY -> "周日"
}

fun shiftLabel(s: String): String = when (s) {
    "DAY" -> "白班"; "NIGHT" -> "夜班"; "REST" -> "休息"; else -> "自定义"
}

fun statusLabel(s: String): String = when (s) {
    "NOT_STARTED" -> "未上班"; "WORKING" -> "工作中"; "PAUSED" -> "暂停计薪"
    "ENDED" -> "已下班"; "REVIEWED" -> "已完成待核对/已核对"; else -> s
}
