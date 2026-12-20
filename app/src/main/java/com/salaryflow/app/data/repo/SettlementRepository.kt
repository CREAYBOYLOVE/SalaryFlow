package com.salaryflow.app.data.repo

import com.salaryflow.app.data.db.AppDatabase
import com.salaryflow.app.data.db.CorrectionLogEntity
import com.salaryflow.app.data.db.MonthlySettlementEntity
import com.salaryflow.app.engine.AccrualMode
import com.salaryflow.app.engine.DateType
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.MonthWorkFacts
import com.salaryflow.app.engine.SalaryCalculationEngine
import com.salaryflow.app.engine.SessionStatus
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * 月度汇总与月末结算仓库。
 * 结算 = 汇总第二层有效计薪记录；固定月薪只计入一次；各项扣款只扣一次。
 */
class SettlementRepository(private val db: AppDatabase, private val shiftRepo: ShiftRepository) {

    private val settlementDao = db.monthlySettlementDao()
    private val sessionDao = db.workSessionDao()

    /** 月度工作事实（首页/统计共用）。 */
    suspend fun monthFacts(ym: String): MonthWorkFacts? {
        val params = shiftRepoConfigParams(ym) ?: return null
        val sessions = sessionDao.getRange("$ym-01", lastDay(ym))
        var regular = 0L
        var overtime = 0L
        var otPay = Money.ZERO
        var night = Money.ZERO
        val attendance = mutableSetOf<String>()
        for (s in sessions) {
            if (s.status != SessionStatus.ENDED.name && s.status != SessionStatus.REVIEWED.name) continue
            val r = s.confirmedRegularMinutes ?: effectiveRegular(s)
            val o = s.confirmedOvertimeMinutes ?: effectiveOvertime(s)
            regular += r
            overtime += o
            otPay = Money.round2(otPay.add(Money.ofSafe(s.accruedOvertimePay)))
            night = Money.round2(night.add(Money.ofSafe(s.accruedNightAllowance)))
            if (r + o > 0) attendance.add(s.date)
        }
        return MonthWorkFacts(
            yearMonth = ym,
            plannedWorkDays = params.plannedWorkDays,
            actualAttendanceDays = attendance.size,
            totalRegularMinutes = regular,
            totalOvertimeMinutes = overtime,
            totalOvertimePay = otPay,
            totalNightAllowance = night,
        )
    }

    private suspend fun shiftRepoConfigParams(ym: String) =
        db.salaryConfigDao().getLatestForMonth(ym)?.let { cfg ->
            com.salaryflow.app.data.db.Mappers.toParams(cfg, db.monthlyPlanDao().get(ym))
        } ?: db.salaryConfigDao().getActive()?.let { cfg ->
            com.salaryflow.app.data.db.Mappers.toParams(cfg, db.monthlyPlanDao().get(ym))
        }

    /** 预览月度预计（不写库）。 */
    suspend fun previewMonth(ym: String): Pair<MonthWorkFacts, com.salaryflow.app.engine.MonthlyProjection>? {
        val params = shiftRepoConfigParams(ym) ?: return null
        val facts = monthFacts(ym) ?: return null
        return facts to SalaryCalculationEngine.projectMonth(params, facts)
    }

    /** 生成/更新未封存结算档案。 */
    suspend fun buildSettlement(ym: String, now: LocalDateTime): MonthlySettlementEntity? {
        val existing = settlementDao.get(ym)
        if (existing?.sealed == true) return existing
        val params = shiftRepoConfigParams(ym) ?: return null
        val facts = monthFacts(ym) ?: return null
        val proj = SalaryCalculationEngine.projectMonth(params, facts)
        val entity = MonthlySettlementEntity(
            id = existing?.id ?: 0,
            yearMonth = ym,
            configId = params.versionId,
            configVersion = params.version,
            plannedWorkDays = facts.plannedWorkDays,
            actualAttendanceDays = facts.actualAttendanceDays,
            regularMinutes = facts.totalRegularMinutes,
            overtimeMinutes = facts.totalOvertimeMinutes,
            baseSalary = Money.fmt(proj.baseSalary),
            workBonus = Money.fmt(proj.workBonus),
            overtimePay = Money.fmt(proj.overtimePay),
            performanceBonus = Money.fmt(proj.performanceBonus),
            techAllowance = Money.fmt(proj.techAllowance),
            otherBonus = Money.fmt(proj.otherBonus),
            grossIncome = Money.fmt(proj.grossIncome),
            socialInsurance = Money.fmt(proj.socialInsurance),
            tax = Money.fmt(proj.tax),
            otherDeductions = Money.fmt(proj.otherDeductions),
            estimatedNet = Money.fmt(proj.estimatedNet),
            actualPayslipAmount = existing?.actualPayslipAmount,
            actualReceivedAmount = existing?.actualReceivedAmount,
            variance = existing?.variance,
            settledAt = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            sealed = false,
            version = (existing?.version ?: 0) + 1,
        )
        settlementDao.upsert(entity)
        return entity
    }

    /** 录入工资条并核对差异。 */
    suspend fun enterActual(ym: String, payslip: String?, received: String?): MonthlySettlementEntity? {
        val s = settlementDao.get(ym) ?: return null
        if (s.sealed) return null
        val variance = received?.let { r ->
            Money.round2(Money.of(s.estimatedNet).subtract(Money.of(r))).toPlainString()
        }
        val updated = s.copy(actualPayslipAmount = payslip ?: s.actualPayslipAmount, actualReceivedAmount = received ?: s.actualReceivedAmount, variance = variance)
        settlementDao.upsert(updated)
        return updated
    }

    /** 核对并封存。封存后默认只读。 */
    suspend fun seal(ym: String, now: LocalDateTime): Boolean {
        val s = settlementDao.get(ym) ?: return false
        settlementDao.upsert(s.copy(sealed = true))
        return true
    }

    /** 封存后更正：保留原记录与更正记录，生成新版本。 */
    suspend fun correctSealed(ym: String, field: String, newValue: String, reason: String, now: LocalDateTime): Boolean {
        val s = settlementDao.get(ym) ?: return false
        if (!s.sealed) return false
        val original = readField(s, field) ?: return false
        db.correctionLogDao().insert(
            CorrectionLogEntity(
                targetType = "SETTLEMENT",
                targetKey = ym,
                field = field,
                originalValue = original,
                correctedValue = newValue,
                reason = reason,
                correctedAt = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            ),
        )
        val updated = writeField(s, field, newValue)
        if (updated != null) settlementDao.upsert(updated.copy(version = s.version + 1))
        return updated != null
    }

    /** 对未封存月份按新参数重估（调用方先展示差异确认）。 */
    suspend fun reestimate(ym: String, now: LocalDateTime): Pair<MonthlySettlementEntity?, MonthlySettlementEntity?>? {
        val old = settlementDao.get(ym) ?: return null
        if (old.sealed) return null
        val new = buildSettlement(ym, now) ?: return null
        return old to new
    }

    fun observe(ym: String): Flow<MonthlySettlementEntity?> = settlementDao.observe(ym)
    fun observeAll(): Flow<List<MonthlySettlementEntity>> = settlementDao.observeAll()

    private fun readField(s: MonthlySettlementEntity, field: String): String? = when (field) {
        "actualPayslipAmount" -> s.actualPayslipAmount ?: ""
        "actualReceivedAmount" -> s.actualReceivedAmount ?: ""
        "estimatedNet" -> s.estimatedNet
        else -> null
    }

    private fun writeField(s: MonthlySettlementEntity, field: String, v: String): MonthlySettlementEntity? = when (field) {
        "actualPayslipAmount" -> s.copy(actualPayslipAmount = v)
        "actualReceivedAmount" -> s.copy(
            actualReceivedAmount = v,
            variance = Money.round2(Money.of(s.estimatedNet).subtract(Money.of(v))).toPlainString(),
        )
        "estimatedNet" -> s.copy(estimatedNet = v)
        else -> null
    }

    private fun lastDay(ym: String): String = YearMonth.parse(ym).atEndOfMonth().toString()

    private fun splitOf(s: com.salaryflow.app.data.db.WorkSessionEntity): Pair<Long, Long> {
        val start = s.actualStartMs ?: return 0L to 0L
        val end = s.actualEndMs ?: return 0L to 0L
        if (end <= start) return 0L to 0L
        val params = runCatching { com.salaryflow.app.engine.SalaryParamsCodec.decode(s.paramsSnapshot) }
            .getOrNull() ?: return 0L to 0L
        val windows = com.salaryflow.app.engine.BreakWindow.decodeList(s.breakWindows)
        val breaks = SalaryCalculationEngine.breakIntervalsInRange(start, end, windows, ZoneId.systemDefault())
        val pauses = ShiftRepository.parsePauses(s.pauseSegments, end)
        val effective = SalaryCalculationEngine.effectiveMinutes(
            listOf(com.salaryflow.app.engine.Interval(start, end)), pauses, breaks,
        )
        return SalaryCalculationEngine.splitRegularOvertime(
            effective, s.plannedRegularMinutes,
            com.salaryflow.app.engine.DateType.valueOf(s.dateType),
            params.restDayAllOvertime, params.overtimeRounding,
        )
    }

    private fun effectiveRegular(s: com.salaryflow.app.data.db.WorkSessionEntity): Long = splitOf(s).first

    private fun effectiveOvertime(s: com.salaryflow.app.data.db.WorkSessionEntity): Long = splitOf(s).second
}
