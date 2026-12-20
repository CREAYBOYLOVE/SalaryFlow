package com.salaryflow.app.data.repo

import com.salaryflow.app.data.db.AppDatabase
import com.salaryflow.app.data.db.ConfigChangeLogEntity
import com.salaryflow.app.data.db.Mappers
import com.salaryflow.app.data.db.MonthlyPlanEntity
import com.salaryflow.app.data.db.SalaryConfigEntity
import com.salaryflow.app.engine.BreakWindow
import com.salaryflow.app.engine.DeductionItem
import com.salaryflow.app.engine.DeductionMode
import com.salaryflow.app.engine.DeductionTiming
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.OvertimeRounding
import com.salaryflow.app.engine.SalaryParams
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/**
 * 工资标准仓库：版本化保存，历史版本不可变。
 * 支持预设未来月份：生效月份晚于当前月份时只登记，不激活，也不影响历史班次。
 */
class ConfigRepository(private val db: AppDatabase) {

    private val configDao = db.salaryConfigDao()
    private val planDao = db.monthlyPlanDao()

    fun observeAll(): Flow<List<SalaryConfigEntity>> = configDao.observeAll()
    fun observeMonth(ym: String): Flow<SalaryConfigEntity?> = configDao.observeLatestForMonth(ym)
    fun observePlan(ym: String): Flow<MonthlyPlanEntity?> = planDao.observe(ym)

    suspend fun activeParams(now: LocalDateTime): SalaryParams {
        val ym = YearMonth.from(now).toString()
        val config = configDao.getActive() ?: configDao.getLatestForMonth(ym) ?: return Defaults.params(now)
        return Mappers.toParams(config, planDao.get(ym))
    }

    suspend fun paramsForMonth(ym: String): SalaryParams? {
        val config = configDao.getLatestForMonth(ym) ?: configDao.getActive() ?: return null
        return Mappers.toParams(config, planDao.get(ym))
    }

    /**
     * 保存新版本。
     * - 生效月份 <= 当前月份：旧版本全部置为 inactive，新版本立即生效。
     * - 生效月份 > 当前月份：只登记新版本，不激活，当前月份与历史班次不受影响。
     */
    suspend fun saveNewVersion(updated: SalaryParams, note: String, now: LocalDateTime): SalaryParams {
        val nowMs = System.currentTimeMillis()
        val current = configDao.getActive()
        val nextVersion = (maxOf(current?.version ?: 0, configDao.maxVersion() ?: 0)) + 1
        val currentYm = YearMonth.from(now).toString()
        val isFuture = updated.effectiveYearMonth > currentYm

        if (!isFuture) {
            configDao.deactivateAll()
        }
        val newParams = updated.copy(versionId = 0, version = nextVersion)
        val entity = Mappers.fromParams(newParams, note, active = !isFuture, now = nowMs)
        val id = configDao.insert(entity)
        db.configChangeLogDao().insert(
            ConfigChangeLogEntity(
                configId = id, version = nextVersion, changedAt = nowMs,
                note = note, changeSummary = summarize(current, entity) +
                    if (isFuture) "（预设 ${updated.effectiveYearMonth} 生效，当前月份不受影响）" else "",
            ),
        )
        return newParams.copy(versionId = id)
    }

    /** 保存月度计划（独立于参数版本，按月覆盖）。 */
    suspend fun saveMonthlyPlan(plan: MonthlyPlanEntity) = planDao.upsert(plan)

    suspend fun monthlyPlan(ym: String): MonthlyPlanEntity? = planDao.get(ym)

    /** 示例工资，请按实际情况修改。 */
    suspend fun ensureSeeded(now: LocalDateTime) {
        if (configDao.getActive() != null) return
        val p = Defaults.params(now)
        configDao.insert(Mappers.fromParams(p, "示例工资，请按实际情况修改", active = true, now = System.currentTimeMillis()))
        val ym = YearMonth.from(now).toString()
        planDao.upsert(
            MonthlyPlanEntity(
                yearMonth = ym,
                plannedWorkDays = Defaults.PLANNED_WORK_DAYS,
                plannedMonthlyRegularMinutes = Defaults.PLANNED_WORK_DAYS * Defaults.REGULAR_MINUTES_PER_DAY,
                plannedOvertimeMinutes = 0,
                payday = 15,
                plannedRegularMinutesPerDay = Defaults.REGULAR_MINUTES_PER_DAY,
            ),
        )
    }

    private fun summarize(old: SalaryConfigEntity?, new: SalaryConfigEntity): String {
        if (old == null) return "新建版本"
        val fields = listOf(
            "baseSalary", "workBonus", "overtimeHourlyRate", "plannedWorkDays",
            "nightShiftAllowance", "dayShiftDefaultOvertimeMinutes", "nightShiftDefaultOvertimeMinutes",
            "dayBreakWindows", "nightBreakWindows",
        )
        return fields.mapNotNull { f ->
            val a = readField(old, f)
            val b = readField(new, f)
            if (a != b) "$f: $a→$b" else null
        }.joinToString("; ").ifEmpty { "其他字段调整" }
    }

    private fun readField(e: SalaryConfigEntity, f: String): String = when (f) {
        "baseSalary" -> e.baseSalary
        "workBonus" -> e.workBonus
        "overtimeHourlyRate" -> e.overtimeHourlyRate
        "plannedWorkDays" -> e.plannedWorkDays.toString()
        "nightShiftAllowance" -> e.nightShiftAllowance
        "dayShiftDefaultOvertimeMinutes" -> e.dayShiftDefaultOvertimeMinutes.toString()
        "nightShiftDefaultOvertimeMinutes" -> e.nightShiftDefaultOvertimeMinutes.toString()
        "dayBreakWindows" -> e.dayBreakWindows
        "nightBreakWindows" -> e.nightBreakWindows
        else -> ""
    }

    /** 首次安装参考值。 */
    object Defaults {
        /** 每日计薪正常工时：8 小时（吃饭时间不计薪，但要占在岗跨度）。 */
        const val REGULAR_MINUTES_PER_DAY = 480L
        /** 默认月度计划工作天数。 */
        const val PLANNED_WORK_DAYS = 20

        fun params(now: LocalDateTime): SalaryParams {
            val ym = YearMonth.from(now).toString()
            return SalaryParams(
                versionId = 0,
                version = 1,
                effectiveYearMonth = ym,
                baseSalary = Money.of("4000"),
                workBonus = Money.of("500"),
                performanceBonus = Money.of("200"),
                techAllowance = Money.of("300"),
                otherBonus = Money.of("0"),
                bonusAccrualMode = com.salaryflow.app.engine.AccrualMode.MONTH_END,
                overtimeHourlyRate = Money.of("30.00"),
                // 统一按 30.00 元/小时，不区分工作日/周末倍率
                otMultiplierWorkday = BigDecimal("1"),
                otMultiplierRestDay = BigDecimal("1"),
                otMultiplierHoliday = BigDecimal("1"),
                nightShiftAllowance = Money.of("15"),
                restDayAllOvertime = true,
                overtimeRounding = OvertimeRounding.FLOOR,
                dayShiftStart = LocalTime.of(8, 0),
                dayShiftRegularMinutes = REGULAR_MINUTES_PER_DAY,
                dayShiftDefaultOvertimeMinutes = 120,
                dayBreakWindows = listOf(
                    BreakWindow(LocalTime.of(12, 0), LocalTime.of(13, 0)),
                    BreakWindow(LocalTime.of(17, 0), LocalTime.of(18, 0)),
                ),
                nightShiftStart = LocalTime.of(20, 0),
                nightShiftRegularMinutes = REGULAR_MINUTES_PER_DAY,
                nightShiftDefaultOvertimeMinutes = 180,
                nightBreakWindows = listOf(
                    BreakWindow(LocalTime.of(22, 0), LocalTime.of(22, 30)),
                    BreakWindow(LocalTime.of(2, 0), LocalTime.of(2, 30)),
                ),
                plannedWorkDays = PLANNED_WORK_DAYS,
                plannedMonthlyRegularMinutes = PLANNED_WORK_DAYS * REGULAR_MINUTES_PER_DAY,
                payday = 15,
                allocationMode = com.salaryflow.app.engine.AllocationMode.BY_PLANNED_HOURS,
                pension = DeductionItem("养老保险", "300", "0.08", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                medical = DeductionItem("医疗保险", "100", "0.02", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                criticalIllness = DeductionItem("大病医疗保险", "10", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                unemployment = DeductionItem("失业保险", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                housingFund = DeductionItem("住房公积金", "250", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                tax = DeductionItem("个人所得税(估算)", "50", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                accommodation = DeductionItem("住宿费", "100", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                utilities = DeductionItem("水电费等", "40", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
                otherDeduction = DeductionItem("其他扣款", "0", "0", DeductionMode.FIXED, DeductionTiming.MONTH_END),
            )
        }
    }
}
