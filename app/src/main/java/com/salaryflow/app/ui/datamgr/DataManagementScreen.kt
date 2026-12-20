package com.salaryflow.app.ui.datamgr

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salaryflow.app.ui.theme.Amber
import com.salaryflow.app.ui.theme.Cyan
import com.salaryflow.app.ui.theme.Danger
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.TextSecondary
import java.io.File
import java.time.YearMonth

/** 数据管理页：本地备份、恢复、CSV 导出、数据更正和重置配置。 */
@Composable
fun DataManagementScreen(vm: DataManagementViewModel) {
    val s by vm.state.collectAsState()
    val context = LocalContext.current
    var exportMonth by remember { mutableStateOf(YearMonth.now().toString()) }
    var restorePath by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("数据管理", color = Color(0xFFF3F7FF), fontSize = 18.sp)
        Text("全部数据仅保存在本机，可随时备份与恢复。", color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("CSV 导出", color = WebRed, fontSize = 15.sp)
                OutlinedTextField(
                    value = exportMonth,
                    onValueChange = { exportMonth = it },
                    label = { Text("月份 (yyyy-MM)") },
                    singleLine = true,
                )
                Button(onClick = { vm.exportCsv(context, exportMonth) }, enabled = !s.busy) { Text("导出当月明细 CSV") }
                s.lastExportPath?.let { Text("上次导出：$it", color = TextSecondary, fontSize = 11.sp) }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF102548)), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("备份与恢复", color = WebRed, fontSize = 15.sp)
                Button(onClick = { vm.backup(context) }, enabled = !s.busy) { Text("本地全量备份") }
                s.lastBackupPath?.let { Text("上次备份：$it", color = TextSecondary, fontSize = 11.sp) }
                OutlinedTextField(
                    value = restorePath,
                    onValueChange = { restorePath = it },
                    label = { Text("备份文件完整路径") },
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = { vm.restore(context, File(restorePath)) },
                    enabled = !s.busy && restorePath.isNotBlank(),
                ) { Text("从备份恢复（覆盖当前数据）") }
                Text("恢复后配置、排班、班次、结算三层数据保持一致。", color = Cyan, fontSize = 11.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF301526)), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("危险操作", color = Danger, fontSize = 15.sp)
                OutlinedButton(onClick = { vm.resetConfig() }) { Text("重置工资配置（保留班次与结算）") }
                OutlinedButton(onClick = { confirmWipe = true }) { Text("清空全部数据", color = Danger) }
            }
        }

        s.message?.let {
            Text(it, color = Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("确认清空全部数据？") },
            text = { Text("将删除所有配置、班次、结算与更正记录，且不可恢复。建议先备份。") },
            confirmButton = {
                TextButton(onClick = { vm.wipeAll(); confirmWipe = false }) { Text("确认清空", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("取消") } },
        )
    }
}
