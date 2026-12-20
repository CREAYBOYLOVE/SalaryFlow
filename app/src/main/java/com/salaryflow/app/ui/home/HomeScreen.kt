package com.salaryflow.app.ui.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import com.salaryflow.app.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.Cyan
import com.salaryflow.app.ui.theme.Danger
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.SuitRed
import com.salaryflow.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** 首页：实时金额、工作状态、今日收入、累计工时。 */
@Composable
fun HomeScreen(vm: HomeViewModel, onNavigate: (String) -> Unit = {}) {
    val state by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    // 从后台/锁屏回到前台时立即按时间戳重算一次，不依赖后台定时任务
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, vm) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            vm.runClock()
        }
    }
    var showDetail by remember { mutableStateOf(false) }
    var showGoal by remember { mutableStateOf(false) }
    var showReview by remember { mutableStateOf(false) }
    var reviewMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 状态胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onNavigate("settle") }) { Text("月末结算 ›", color = Cyan, fontSize = 12.sp) }
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(44.dp))
            TextButton(onClick = { onNavigate("data") }) { Text("数据管理 ›", color = Cyan, fontSize = 12.sp) }
        }
        Column(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFA30D2B), Color(0xFF132B64), Color(0xFF074EBA))))
                .drawBehind {
                    val web = Path()
                    for (r in listOf(32.dp, 60.dp, 90.dp, 124.dp)) {
                        val d = r.toPx()
                        web.moveTo(d, 0f)
                        web.quadraticTo(d * .72f, d * .14f, d * .7f, d * .7f)
                        web.quadraticTo(d * .14f, d * .72f, 0f, d)
                    }
                    for (slope in listOf(.35f, 1f, 2.85f)) {
                        val x = 124.dp.toPx() / maxOf(1f, slope)
                        web.moveTo(8.dp.toPx(), 8.dp.toPx())
                        web.lineTo(x, x * slope)
                    }
                    drawPath(web, Color.White.copy(alpha = .13f), style = Stroke(1.dp.toPx()))
                }
                .padding(horizontal = 10.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val statusColor = if (state.isPaused) Amber else Color.White
            Box(
                modifier = Modifier
                    .background(statusColor.copy(alpha = 0.15f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text("${state.statusText} · ${state.now.toLocalTime().withNano(0)}", color = statusColor, fontSize = 13.sp)
            }

            Spacer(Modifier.height(18.dp))

            // 中央大金额：今日已计提收入（位数变多时自动缩小字号，避免撑破屏幕）
            Text("今日已计提收入", color = Color(0xFFDBE9FF), fontSize = 13.sp)
            // 只有实时累计薪资保留 4 位小数，其余金额统一 2 位
            val mainAmount = "¥ " + moneyLive(state.todayAccrued)
            Text(
                mainAmount,
                fontSize = autoAmountSp(mainAmount),
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                "+¥${money(state.liveAccruedPerSecond)} / 秒（当前估算）",
                color = Color.White, fontSize = 12.sp,
            )
            Text(
                if (state.isAutoToday) "工作日自动计薪 · 无需打卡；请假请点「暂停打卡」"
                else "实时金额按秒估算；下班结算时加班时长按 1 小时最小单位取整。",
                color = Color(0xFFDBE9FF), fontSize = 11.sp, textAlign = TextAlign.Center,
            )

        }
        Spacer(Modifier.height(14.dp))

        // 月度目标
        if (state.monthGoalPercent != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { (state.monthGoalPercent ?: 0) / 100f },
                    modifier = Modifier.weight(1f),
                    color = WebRed,
                    trackColor = Color(0xFF25416A),
                )
                Text(
                    "  目标 ${state.monthGoalPercent}%",
                    color = TextSecondary, fontSize = 12.sp,
                    modifier = Modifier.clickable { showGoal = true },
                )
            }
        } else {
            Text(
                "设置月度工资目标 →",
                color = Cyan, fontSize = 12.sp,
                modifier = Modifier.clickable { showGoal = true },
            )
        }

        Spacer(Modifier.height(14.dp))

        // 计算出错时明确暴露，避免静默失败
        state.errorText?.let {
            Text(it, color = Danger, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        }

        // 打卡操作
        var confirmRestart by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                state.isWorking -> {
                    Button(onClick = { vm.pauseShift() }) { Text("暂停打卡") }
                    OutlinedButton(onClick = { vm.endShift() }) { Text("下班打卡") }
                }
                state.isPaused -> {
                    Button(
                        onClick = { vm.resumeShift() },
                        colors = ButtonDefaults.buttonColors(containerColor = SuitRed, contentColor = Color.White),
                    ) { Text("上班打卡") }
                    OutlinedButton(onClick = { vm.endShift() }) { Text("下班打卡") }
                }
                state.todayEnded -> {
                    OutlinedButton(onClick = { confirmRestart = true }) { Text("重新上班") }
                    OutlinedButton(onClick = { showReview = true }) { Text("核对班次") }
                }
                else -> {
                    Button(
                        onClick = { vm.startShift() },
                        colors = ButtonDefaults.buttonColors(containerColor = SuitRed, contentColor = Color.White),
                    ) { Text("上班打卡") }
                }
            }
        }
        // 操作结果提示（含失败原因）
        state.actionMessage?.let {
            Text(
                it, color = Amber, fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp).clickable { vm.dismissActionMessage() },
            )
        }
        if (confirmRestart) {
            AlertDialog(
                onDismissRequest = { confirmRestart = false },
                title = { Text("重新上班？") },
                text = { Text("保留今天已结算的工资，从现在开始记录新班次。") },
                confirmButton = {
                    TextButton(onClick = { confirmRestart = false; vm.restartShift() }) { Text("开始新班次") }
                },
                dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("取消") } },
            )
        }

        Spacer(Modifier.height(16.dp))

        // 关键指标网格
        MetricGrid(state)

        // 预计到手
        val proj = state.projection
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF10274E)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .animateContentSize(),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("本月预计到手工资", color = TextSecondary, fontSize = 13.sp)
                    Text("发薪日倒计时 ${state.paydayCountdown ?: "-"} 天", color = TextSecondary, fontSize = 12.sp)
                }
                if (proj != null) {
                    Text(
                        "¥ " + money(proj.estimatedNet),
                        fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Cyan,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "税前 ¥${money(proj.grossIncome)} · 扣款 ¥${money(proj.totalDeductions)}",
                        color = TextSecondary, fontSize = 12.sp,
                    )
                } else {
                    Text(
                        if (state.denominatorMissing) "月度计划工作天数/工时未配置，暂无法预计" else "计算中…",
                        color = Amber, fontSize = 13.sp,
                    )
                }
                Text(
                    if (showDetail) "收起明细 ▲" else "展开收入与扣款明细 ▼",
                    color = WebRed, fontSize = 13.sp,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable { showDetail = !showDetail },
                )
                if (showDetail) {
                    Column(Modifier.padding(top = 6.dp)) {
                        state.breakdown.forEach { (label, v) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, color = TextSecondary, fontSize = 12.sp)
                                Text(money(v), color = Color(0xFFF3F7FF), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                        Text("注：固定月薪月末只计入一次，实时分摊仅为进度展示。", color = TextSecondary, fontSize = 11.sp)
                    }
                }
            }
        }

        state.warnings.forEach { w ->
            Card(colors = CardDefaults.cardColors(containerColor = Danger.copy(alpha = 0.12f)), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(w, color = Danger, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showGoal) {
        var goalText by remember { mutableStateOf(if (vm.monthGoal > BigDecimal.ZERO) vm.monthGoal.toPlainString() else "") }
        AlertDialog(
            onDismissRequest = { showGoal = false },
            title = { Text("月度工资目标") },
            text = {
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it },
                    label = { Text("到手工资目标（元）") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(enabled = goalText.trim().toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true, onClick = {
                    vm.setMonthGoal(goalText.trim().toBigDecimal())
                    showGoal = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showGoal = false }) { Text("取消") } },
        )
    }

    if (showReview) {
        AlertDialog(
            onDismissRequest = { showReview = false },
            title = { Text("核对今天最后一段班次") },
            text = { Text("核对后将锁定本段有效工时与计提结果，之后参数修改不会影响本班次。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { reviewMsg = vm.reviewToday(); showReview = false }
                }) { Text("确认核对") }
            },
            dismissButton = { TextButton(onClick = { showReview = false }) { Text("取消") } },
        )
    }

    reviewMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { reviewMsg = null },
            title = { Text("核对结果") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { reviewMsg = null }) { Text("知道了") } },
        )
    }
}

@Composable
private fun MetricGrid(state: HomeUiState) {
    val items = listOf(
        "本月已计提税前收入" to "¥" + money(state.monthAccrued),
        "今日计薪工时" to fmtHours(state.todayRegularMinutes + state.todayOvertimeMinutes),
        "今日在岗跨度" to fmtHours(state.todaySpanMinutes),
        "今日已计提加班费" to "¥" + money(state.todayOvertimePay),
        "本月计薪工时" to fmtHours(state.monthRegularMinutes + state.monthOvertimeMinutes),
        "本月在岗跨度" to fmtHours(state.monthSpanMinutes),
        "本月正常工时" to fmtHours(state.monthRegularMinutes),
        "本月累计加班" to fmtHours(state.monthOvertimeMinutes),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { (label, value) ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(label, color = TextSecondary, fontSize = 12.sp)
                            Text(value, color = Color(0xFFF3F7FF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** 普通金额显示：统一 2 位小数（引擎里 Money.DISPLAY_SCALE 控制）。 */
fun money(v: BigDecimal): String = com.salaryflow.app.engine.Money.fmt(v)

/** 实时累计薪资显示：4 位小数，保证每 5 秒的增量可见。 */
fun moneyLive(v: BigDecimal): String = com.salaryflow.app.engine.Money.fmtLive(v)

/** 大号金额自适应字号：字符越多越小，保证单行放得下。 */
fun autoAmountSp(text: String): androidx.compose.ui.unit.TextUnit = when {
    text.length <= 7 -> 52.sp
    text.length <= 9 -> 44.sp
    text.length <= 11 -> 36.sp
    text.length <= 13 -> 30.sp
    else -> 25.sp
}

fun fmtHours(minutes: Long): String = money(com.salaryflow.app.engine.Money.ofMinutes(minutes)) + " 小时"
