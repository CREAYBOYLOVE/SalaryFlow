package com.salaryflow.app.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.ui.home.fmtHours
import com.salaryflow.app.ui.home.money
import com.salaryflow.app.ui.theme.Cyan
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary

/** 月度统计页：计划与实际工作天数、工时、收入及历史对比。 */
@Composable
fun StatsScreen(vm: StatsViewModel, onNavigate: (String) -> Unit = {}) {
    val state by vm.state.collectAsState()

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("月度统计", color = Color(0xFFF3F7FF), fontSize = 18.sp)
                TextButton(onClick = { vm.refresh() }) { Text("刷新") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onNavigate("settle") }) { Text("月末结算") }
                OutlinedButton(onClick = { onNavigate("data") }) { Text("数据管理") }
            }
        }

        state.currentMonth?.let { cur ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548))) {
                    Column(Modifier.padding(14.dp)) {
                        Text("本月 ${cur.yearMonth}", color = WebRed, fontSize = 16.sp)
                        StatRow("计划工作天数", "${cur.plannedWorkDays} 天")
                        StatRow("实际出勤天数", "${cur.actualAttendanceDays} 天")
                        if (cur.plannedWorkDays > 0) {
                            LinearProgressIndicator(
                                progress = { (cur.actualAttendanceDays.toFloat() / cur.plannedWorkDays).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                color = Cyan,
                            )
                        }
                        StatRow("正常工时", fmtHours(cur.regularMinutes))
                        StatRow("加班工时", fmtHours(cur.overtimeMinutes))
                        StatRow("已计提收入", "¥${money(cur.accruedTotal)}")
                        StatRow("预计到手工资", cur.estimatedNet?.let { "¥${money(it)}" } ?: "暂不可用（需配置月度计划）")
                    }
                }
            }
        }

        item { Text("历史月份", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }

        if (state.history.isEmpty()) {
            item { Text("暂无历史数据", color = TextSecondary, fontSize = 13.sp) }
        }
        items(state.history, key = { it.yearMonth }) { h ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B39))) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(h.yearMonth, color = Color(0xFFF3F7FF), fontSize = 14.sp)
                        Text(
                            "出勤 ${h.actualAttendanceDays}/${h.plannedWorkDays} 天 · ¥${money(h.estimatedNet ?: h.accruedTotal)}",
                            color = Cyan, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "正常 ${fmtHours(h.regularMinutes)} · 加班 ${fmtHours(h.overtimeMinutes)} · 已计提 ¥${money(h.accruedTotal)}",
                        color = TextSecondary, fontSize = 12.sp,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextSecondary, fontSize = 13.sp)
        Text(value, color = Color(0xFFF3F7FF), fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    }
}
