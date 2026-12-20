package com.salaryflow.app.ui.datamgr

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.salaryflow.app.ServiceLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class DataUiState(
    val message: String? = null,
    val lastBackupPath: String? = null,
    val lastExportPath: String? = null,
    val busy: Boolean = false,
)

/** 数据管理页：本地备份、恢复、CSV 导出、数据更正和重置配置。 */
class DataManagementViewModel : ViewModel() {
    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state

    private fun outDir(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "export").apply { mkdirs() }

    fun exportCsv(context: Context, ym: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val result = withContext(Dispatchers.IO) {
                runCatching { ServiceLocator.dataRepo.exportMonthCsv(ym, File(outDir(context), "salaryflow_$ym.csv")) }
            }
            val path = result.getOrNull()?.absolutePath
            _state.value = _state.value.copy(
                busy = false,
                lastExportPath = path,
                message = path?.let { "CSV 已导出：$it" } ?: "导出失败：${result.exceptionOrNull()?.message}",
            )
        }
    }

    fun backup(context: Context) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val name = "salaryflow_backup_" + System.currentTimeMillis() + ".txt"
            val result = withContext(Dispatchers.IO) {
                runCatching { ServiceLocator.dataRepo.backup(File(outDir(context), name)) }
            }
            val path = result.getOrNull()?.absolutePath
            _state.value = _state.value.copy(
                busy = false,
                lastBackupPath = path,
                message = path?.let { "备份完成：$it" } ?: "备份失败：${result.exceptionOrNull()?.message}",
            )
        }
    }

    fun restore(context: Context, file: File) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val r = withContext(Dispatchers.IO) { runCatching { ServiceLocator.dataRepo.restore(file).getOrThrow() } }
            _state.value = _state.value.copy(
                busy = false,
                message = r.fold({ "恢复完成，三层数据已覆盖写入" }, { "恢复失败：${it.message}" }),
            )
        }
    }

    fun resetConfig() {
        viewModelScope.launch {
            runCatching { ServiceLocator.dataRepo.resetConfig() }
            runCatching { ServiceLocator.configRepo.ensureSeeded(ServiceLocator.now()) }
            _state.value = _state.value.copy(message = "已重置配置并恢复初始参考值（班次与结算记录保留）")
        }
    }

    fun wipeAll() {
        viewModelScope.launch {
            runCatching { ServiceLocator.dataRepo.wipeAll() }
            runCatching { ServiceLocator.configRepo.ensureSeeded(ServiceLocator.now()) }
            _state.value = _state.value.copy(message = "已清空全部数据并重新初始化")
        }
    }

    fun clearMessage() { _state.value = _state.value.copy(message = null) }
}
