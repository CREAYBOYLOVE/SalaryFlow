package com.salaryflow.app.ui.settings

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.engine.AccrualMode
import com.salaryflow.app.engine.DeductionMode
import com.salaryflow.app.engine.DeductionTiming
import com.salaryflow.app.engine.Money
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.Cyan
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary
import java.math.BigDecimal

/** 工资设置页：修改月薪、奖金、津贴、时薪、扣款和计薪规则。 */
@Composable
fun SettingsScreen(vm: SettingsViewModel) {
    val s by vm.state.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("工资设置（当前版本 v${s.version}）", color = Color(0xFFF3F7FF), fontSize = 18.sp)
        Text("每次保存生成新版本；已核对班次与已封存月份保留原参数快照。", color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        SectionCard("固定月薪（元/月）") {
            FieldRow("基本薪资", s.baseSalary, { v -> vm.update { it.copy(baseSalary = v) } })
            FieldRow("工作奖金", s.workBonus, { v -> vm.update { it.copy(workBonus = v) } })
            Text(
                "固定月薪合计 ¥${Money.fmt(BigDecimal(s.baseSalary).add(BigDecimal(s.workBonus)))}，不随月份天数变化，月末只计入一次。",
                color = Cyan, fontSize = 11.sp,
            )
        }

        SectionCard("月度奖金与津贴（元/月）") {
            FieldRow("绩效奖金", s.performanceBonus, { v -> vm.update { it.copy(performanceBonus = v) } })
            FieldRow("技术津贴", s.techAllowance, { v -> vm.update { it.copy(techAllowance = v) } })
            FieldRow("其他奖金", s.otherBonus, { v -> vm.update { it.copy(otherBonus = v) } })
            Text("计提方式", color = TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    AccrualMode.MONTH_END to "月底一次性", AccrualMode.ATTENDANCE_RATIO to "按出勤",
                    AccrualMode.HOURS_RATIO to "按工时", AccrualMode.MANUAL to "手动",
                ).forEach { (m, label) ->
                    FilterChip(selected = s.bonusAccrualMode == m, onClick = { vm.update { it.copy(bonusAccrualMode = m) } }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            if (s.bonusAccrualMode == AccrualMode.MONTH_END) {
                Text("月底计入模式下，奖金津贴不出现在实时已计提收入中。", color = Amber, fontSize = 11.sp)
            }
        }

        SectionCard("加班计薪") {
            FieldRow("加班时薪（元/小时）", s.overtimeHourlyRate, { v -> vm.update { it.copy(overtimeHourlyRate = v) } })
            FieldRow("工作日倍率", s.multWorkday, { v -> vm.update { it.copy(multWorkday = v) } })
            FieldRow("休息日倍率", s.multRestDay, { v -> vm.update { it.copy(multRestDay = v) } })
            FieldRow("法定节假日倍率", s.multHoliday, { v -> vm.update { it.copy(multHoliday = v) } })
            FieldRow("夜班津贴（元/班）", s.nightShiftAllowance, { v -> vm.update { it.copy(nightShiftAllowance = v) } })
            Text("周末/节假日上班", color = TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = s.restDayAllOvertime, onClick = { vm.update { it.copy(restDayAllOvertime = true) } }, label = { Text("全部工时按加班时薪", fontSize = 11.sp) })
                FilterChip(selected = !s.restDayAllOvertime, onClick = { vm.update { it.copy(restDayAllOvertime = false) } }, label = { Text("仅超出部分算加班", fontSize = 11.sp) })
            }
            Text("加班取整方式（最小 1 小时）", color = TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    com.salaryflow.app.engine.OvertimeRounding.FLOOR to "向下取整",
                    com.salaryflow.app.engine.OvertimeRounding.ROUND to "四舍五入",
                    com.salaryflow.app.engine.OvertimeRounding.CEIL to "向上取整",
                ).forEach { (m, label) ->
                    FilterChip(selected = s.overtimeRounding == m, onClick = { vm.update { it.copy(overtimeRounding = m) } }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            Text("加班费只按实际确认的有效加班时间计入。", color = Amber, fontSize = 11.sp)
        }

        SectionCard("班次与排班") {
            FieldRow("白班上班时间 (HH:mm)", s.dayShiftStart, { v -> vm.update { it.copy(dayShiftStart = v) } })
            FieldRow("白班计薪工时（小时，不含吃饭）", s.dayShiftHours, { v -> vm.update { it.copy(dayShiftHours = v) } })
            FieldRow("白班默认加班（小时）", s.dayShiftDefaultOtHours, { v -> vm.update { it.copy(dayShiftDefaultOtHours = v) } })
            FieldRow("白班吃饭时段", s.dayBreakWindows, { v -> vm.update { it.copy(dayBreakWindows = v) } })
            FieldRow("夜班上班时间 (HH:mm)", s.nightShiftStart, { v -> vm.update { it.copy(nightShiftStart = v) } })
            FieldRow("夜班计薪工时（小时，不含吃饭）", s.nightShiftHours, { v -> vm.update { it.copy(nightShiftHours = v) } })
            FieldRow("夜班默认加班（小时）", s.nightShiftDefaultOtHours, { v -> vm.update { it.copy(nightShiftDefaultOtHours = v) } })
            FieldRow("夜班吃饭时段", s.nightBreakWindows, { v -> vm.update { it.copy(nightBreakWindows = v) } })
            Text("吃饭时段格式：12:00~13:00,17:00~18:00（多段用英文逗号分隔）", color = Amber, fontSize = 11.sp)
        }

        SectionCard("月度计划（分摊分母）") {
            FieldRow("计划工作天数", s.plannedWorkDays, { v -> vm.update { it.copy(plannedWorkDays = v) } })
            FieldRow("计划月度有效工时（小时）", s.plannedMonthlyHours, { v -> vm.update { it.copy(plannedMonthlyHours = v) } })
            FieldRow("工资发放日（每月几号）", s.payday, { v -> vm.update { it.copy(payday = v) } })
            Text("未配置天数或工时时，实时分摊与预计工资会明确提示，不会使用隐藏默认值。", color = Amber, fontSize = 11.sp)
        }

        DeductionSection("五险一金", listOf("pension" to s.pension, "medical" to s.medical, "criticalIllness" to s.criticalIllness, "unemployment" to s.unemployment, "housingFund" to s.housingFund)) { key, edit ->
            vm.update { st ->
                when (key) {
                    "pension" -> st.copy(pension = edit); "medical" -> st.copy(medical = edit)
                    "criticalIllness" -> st.copy(criticalIllness = edit); "unemployment" -> st.copy(unemployment = edit)
                    else -> st.copy(housingFund = edit)
                }
            }
        }

        DeductionSection("个税与其他扣款", listOf("tax" to s.tax, "accommodation" to s.accommodation, "utilities" to s.utilities, "otherDeduction" to s.otherDeduction)) { key, edit ->
            vm.update { st ->
                when (key) {
                    "tax" -> st.copy(tax = edit); "accommodation" -> st.copy(accommodation = edit)
                    "utilities" -> st.copy(utilities = edit)
                    else -> st.copy(otherDeduction = edit)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        var note by remember { mutableStateOf("调整工资参数") }
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("变更说明") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.save(note) }, modifier = Modifier.fillMaxWidth()) { Text("保存为新版本") }
        s.savedMessage?.let {
            Text(
                it, color = WebRed, fontSize = 12.sp,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clickable { vm.clearMessage() },
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = WebRed, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
private fun FieldRow(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun DeductionSection(
    title: String,
    items: List<Pair<String, DeductionEdit>>,
    onUpdate: (String, DeductionEdit) -> Unit,
) {
    SectionCard(title) {
        items.forEach { (key, d) ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(d.name, color = Color(0xFFF3F7FF), fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(DeductionMode.FIXED to "固定", DeductionMode.PERCENT to "比例", DeductionMode.PAUSED to "暂停", DeductionMode.MANUAL to "手动").forEach { (m, label) ->
                        FilterChip(selected = d.mode == m, onClick = { onUpdate(key, d.copy(mode = m)) }, label = { Text(label, fontSize = 11.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(DeductionTiming.MONTH_END to "月末扣除", DeductionTiming.REALTIME to "实时分摊").forEach { (t, label) ->
                        FilterChip(selected = d.timing == t, onClick = { onUpdate(key, d.copy(timing = t)) }, label = { Text(label, fontSize = 11.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = d.amount, onValueChange = { onUpdate(key, d.copy(amount = it)) },
                        label = { Text("金额(元/月)") }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = d.percent, onValueChange = { onUpdate(key, d.copy(percent = it)) },
                        label = { Text("比例") }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
