package com.salaryflow.app.ui.detail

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.ui.home.money
import com.salaryflow.app.ui.schedule.shiftLabel
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary

/** 工资明细页：按日期查看收入构成、有效工时和计算依据。 */
@Composable
fun DetailScreen(vm: DetailViewModel) {
    val state by vm.state.collectAsState()

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeMonth(-1) }) { Text("◀") }
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text("${state.yearMonth}", color = Color(0xFFF3F7FF), fontSize = 18.sp)
                Text("月度已计提合计 ¥${money(state.monthTotal)}", color = WebRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { vm.changeMonth(1) }) { Text("▶") }
        }
        Spacer(Modifier.height(8.dp))

        if (state.days.isEmpty()) {
            Text("本月暂无班次记录", color = TextSecondary, modifier = Modifier.padding(top = 24.dp))
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.days, key = { it.id }) { d ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548))) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${d.date} · ${shiftLabel(d.shiftType)}", color = Color(0xFFF3F7FF), fontSize = 14.sp)
                            Text("¥${money(d.total)}", color = WebRed, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                        Text(
                            "正常 ${d.regularMinutes / 60.0}h · 加班 ${d.overtimeMinutes / 60.0}h · 有效 ${(d.effectiveMinutes) / 60.0}h",
                            color = TextSecondary, fontSize = 12.sp,
                        )
                        Text(
                            "基本薪资(分摊) ¥${money(d.base)} · 工作奖金(分摊) ¥${money(d.workBonus)} · 加班费 ¥${money(d.overtimePay)}" +
                                if (d.nightAllowance > java.math.BigDecimal.ZERO) " · 夜班津贴 ¥${money(d.nightAllowance)}" else "",
                            color = TextSecondary, fontSize = 12.sp,
                        )
                        Text(
                            "计算依据：班次快照参数版本 v${d.snapshotVersion}（修改工资设置不影响本班次）",
                            color = Amber, fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}
