package com.salaryflow.app.ui.settle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.ui.home.money
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.Danger
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary
import java.math.BigDecimal

/** 月末结算页：工资条核对、差异分析、结算与封存。 */
@Composable
fun SettlementScreen(vm: SettlementViewModel) {
    val s by vm.state.collectAsState()
    var payslip by remember { mutableStateOf("") }
    var received by remember { mutableStateOf("") }
    var showCorrect by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeMonth(-1) }) { Text("◀") }
            Text("${s.yearMonth} 月末结算", color = Color(0xFFF3F7FF), fontSize = 18.sp)
            TextButton(onClick = { vm.changeMonth(1) }) { Text("▶") }
        }
        Spacer(Modifier.height(10.dp))

        val settle = s.settlement
        if (settle == null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    if (s.preview != null) {
                        val p = s.preview!!
                        Text("实时预估（未生成档案）", color = TextSecondary, fontSize = 12.sp)
                        Text("税前 ¥${money(p.grossIncome)} · 预计到手 ¥${money(p.estimatedNet)}", color = WebRed, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("本月出勤 ${s.attendanceDays} 天", color = TextSecondary, fontSize = 12.sp)
                    } else {
                        Text("本月暂无班次数据，无法结算", color = TextSecondary, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.buildSettlement() }) { Text("生成/更新结算档案") }
                }
            }
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("结算档案 v${settle.version}", color = WebRed, fontSize = 15.sp)
                        Text(if (settle.sealed) "已封存(只读)" else "未封存", color = if (settle.sealed) Danger else Amber, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    SettleRow("计划 / 实际出勤", "${settle.plannedWorkDays} 天 / ${settle.actualAttendanceDays} 天")
                    SettleRow("正常工时 / 加班工时", "${settle.regularMinutes} 分 / ${settle.overtimeMinutes} 分")
                    SettleRow("固定基本薪资", "¥${settle.baseSalary}")
                    SettleRow("工作奖金", "¥${settle.workBonus}")
                    SettleRow("加班费(含夜班津贴)", "¥${settle.overtimePay}")
                    SettleRow("绩效奖金 / 技术津贴 / 其他", "¥${settle.performanceBonus} / ¥${settle.techAllowance} / ¥${settle.otherBonus}")
                    SettleRow("税前总收入", "¥${settle.grossIncome}", highlight = true)
                    SettleRow("五险一金", "-¥${settle.socialInsurance}")
                    SettleRow("个税(估算)", "-¥${settle.tax}")
                    SettleRow("住宿及其他扣款", "-¥${settle.otherDeductions}")
                    SettleRow("预计到手工资", "¥${settle.estimatedNet}", highlight = true)
                    SettleRow("工资条金额", settle.actualPayslipAmount?.let { "¥$it" } ?: "未录入")
                    SettleRow("实际到账", settle.actualReceivedAmount?.let { "¥$it" } ?: "未录入")
                    SettleRow("差额(预计-实际)", settle.variance?.let { "¥$it" } ?: "-", highlight = settle.variance != null)

                    if (!settle.sealed) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = payslip, onValueChange = { payslip = it },
                                label = { Text("工资条金额") }, singleLine = true, modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = received, onValueChange = { received = it },
                                label = { Text("实际到账") }, singleLine = true, modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                vm.enterActual(payslip.ifBlank { null }, received.ifBlank { null })
                            }) { Text("录入并核对") }
                            Button(onClick = { vm.seal() }) { Text("核对并封存") }
                            OutlinedButton(onClick = { vm.reestimate() }) { Text("按新参数重估") }
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { showCorrect = true }) { Text("历史更正(保留原记录)") }
                    }
                }
            }

            if (s.corrections.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B39)), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("更正记录", color = Amber, fontSize = 14.sp)
                        s.corrections.forEach { c ->
                            Text(
                                "${c.correctedAt} ${c.field}: ${c.originalValue} → ${c.correctedValue}（${c.reason}）",
                                color = TextSecondary, fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }

        s.message?.let {
            Text(it, color = WebRed, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showCorrect) {
        var field by remember { mutableStateOf("actualReceivedAmount") }
        var value by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCorrect = false },
            title = { Text("封存档案更正") },
            text = {
                Column {
                    Text("可更正字段：actualPayslipAmount / actualReceivedAmount / estimatedNet", color = TextSecondary, fontSize = 11.sp)
                    OutlinedTextField(value = field, onValueChange = { field = it }, label = { Text("字段名") }, singleLine = true)
                    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("更正值") }, singleLine = true)
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("更正原因（必填）") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.correct(field, value, reason)
                    showCorrect = false
                }) { Text("提交更正") }
            },
            dismissButton = { TextButton(onClick = { showCorrect = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SettleRow(label: String, value: String, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextSecondary, fontSize = 13.sp)
        Text(
            value,
            color = if (highlight) WebRed else Color(0xFFF3F7FF),
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace,
        )
    }
}
