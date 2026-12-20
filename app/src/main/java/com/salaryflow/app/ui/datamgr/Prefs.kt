package com.salaryflow.app.ui.datamgr

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

private val Context.dataStore by preferencesDataStore(name = "salaryflow_prefs")

/** 用户偏好（DataStore）：月度工资目标等轻量设置。 */
object Prefs {
    private val KEY_MONTH_GOAL = stringPreferencesKey("month_goal")
    private val KEY_AUTO_FROM = stringPreferencesKey("auto_work_from")

    fun monthGoal(context: Context): Flow<BigDecimal> =
        context.dataStore.data.map { it[KEY_MONTH_GOAL]?.toBigDecimalOrNull() ?: BigDecimal.ZERO }

    suspend fun setMonthGoal(context: Context, value: BigDecimal) {
        context.dataStore.edit { it[KEY_MONTH_GOAL] = value.toPlainString() }
    }

    /**
     * 自动计薪的启用日期：首次打开 APP 时记为当天。
     * 补记历史工作日只从这个日期开始，避免刚安装就凭空补出一个月工资。
     */
    suspend fun initAutoWorkFrom(context: Context, today: String): String {
        var result = today
        context.dataStore.edit { prefs ->
            result = prefs[KEY_AUTO_FROM] ?: today
            if (prefs[KEY_AUTO_FROM] == null) prefs[KEY_AUTO_FROM] = today
        }
        return result
    }
}
