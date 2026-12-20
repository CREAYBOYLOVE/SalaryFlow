package com.salaryflow.app.data.repo

import com.salaryflow.app.data.db.AppDatabase
import com.salaryflow.app.data.db.MonthlyPlanEntity
import com.salaryflow.app.data.db.MonthlySettlementEntity
import com.salaryflow.app.data.db.ScheduleEntity
import com.salaryflow.app.data.db.SalaryConfigEntity
import com.salaryflow.app.data.db.WorkSessionEntity
import java.io.File

/**
 * 数据管理：CSV 导出、本地备份与恢复。
 * 备份采用"段落 + 制表符分隔行"的纯文本格式，无转义歧义，便于人工检查。
 */
class DataRepository(private val db: AppDatabase) {

    /** 导出月度明细 CSV（金额直接取会话已计提与结算档案，与计算引擎一致）。 */
    suspend fun exportMonthCsv(ym: String, out: File): File? {
        val sessions = db.workSessionDao().getRange("$ym-01", lastDay(ym))
        val settlement = db.monthlySettlementDao().get(ym)
        if (sessions.isEmpty() && settlement == null) return null
        val sb = StringBuilder()
        sb.append("日期,班次,状态,在岗跨度(分),吃饭(分),计薪正常工时(分),计薪加班(分),已计提基本薪资,已计提工作奖金,加班费,夜班津贴\n")
        for (s in sessions) {
            sb.append(s.date).append(',')
                .append(s.shiftType).append(',')
                .append(s.status).append(',')
                .append(s.spanMinutes).append(',')
                .append(s.breakMinutes).append(',')
                .append(s.confirmedRegularMinutes ?: "").append(',')
                .append(s.confirmedOvertimeMinutes ?: "").append(',')
                .append(s.accruedBase).append(',')
                .append(s.accruedWorkBonus).append(',')
                .append(s.accruedOvertimePay).append(',')
                .append(s.accruedNightAllowance).append('\n')
        }
        if (settlement != null) {
            sb.append("\n月度结算\n")
            sb.append("结算月份,${settlement.yearMonth},工资标准版本,${settlement.configVersion}\n")
            sb.append("实际出勤天数,${settlement.actualAttendanceDays},计划工作天数,${settlement.plannedWorkDays}\n")
            sb.append("正常工时(分),${settlement.regularMinutes},加班工时(分),${settlement.overtimeMinutes}\n")
            sb.append("固定基本薪资,${settlement.baseSalary},工作奖金,${settlement.workBonus}\n")
            sb.append("绩效奖金,${settlement.performanceBonus},技术津贴,${settlement.techAllowance}\n")
            sb.append("加班费,${settlement.overtimePay},税前总收入,${settlement.grossIncome}\n")
            sb.append("五险一金,${settlement.socialInsurance},个税,${settlement.tax}\n")
            sb.append("其他扣款,${settlement.otherDeductions},预计到手,${settlement.estimatedNet}\n")
            sb.append("工资条金额,${settlement.actualPayslipAmount ?: ""},实际到账,${settlement.actualReceivedAmount ?: ""}\n")
            sb.append("差额,${settlement.variance ?: ""},封存,${settlement.sealed}\n")
        }
        out.writeText(sb.toString(), Charsets.UTF_8)
        return out
    }

    /** 本地全量备份。 */
    suspend fun backup(out: File): File {
        val sb = StringBuilder("SALARYFLOW_BACKUP_V2\n")
        sb.append("[CONFIG]\n")
        db.salaryConfigDao().getAll().forEach {
            sb.append(
                row(
                    it.id, it.version, it.effectiveYearMonth, it.createdAt, it.changeNote, it.active,
                    it.baseSalary, it.workBonus, it.performanceBonus, it.techAllowance, it.otherBonus,
                    it.bonusAccrualMode, it.overtimeHourlyRate, it.otMultiplierWorkday, it.otMultiplierRestDay,
                    it.otMultiplierHoliday, it.nightShiftAllowance, it.restDayAllOvertime, it.overtimeRounding,
                    it.dayShiftStart, it.dayShiftRegularMinutes, it.dayShiftDefaultOvertimeMinutes, it.dayBreakWindows,
                    it.nightShiftStart, it.nightShiftRegularMinutes, it.nightShiftDefaultOvertimeMinutes, it.nightBreakWindows,
                    it.plannedWorkDays, it.plannedMonthlyRegularMinutes, it.payday, it.allocationMode,
                    it.pension, it.medical, it.criticalIllness, it.unemployment, it.housingFund,
                    it.tax, it.accommodation, it.utilities, it.otherDeduction,
                ),
            )
        }
        sb.append("[PLAN]\n")
        db.monthlyPlanDao().getAll().forEach {
            sb.append(row(it.yearMonth, it.plannedWorkDays, it.plannedMonthlyRegularMinutes, it.plannedOvertimeMinutes, it.payday, it.plannedRegularMinutesPerDay))
        }
        sb.append("[SCHEDULE]\n")
        db.scheduleDao().getAll().forEach {
            sb.append(row(it.date, it.shiftType, it.overtimeMinutes, it.startOverride ?: "", it.regularMinutesOverride ?: -1, it.breakWindows ?: "", it.dateType))
        }
        sb.append("[SESSION]\n")
        db.workSessionDao().getAll().forEach {
            sb.append(
                row(
                    it.id, it.date, it.shiftType, it.dateType, it.plannedStart, it.plannedEnd,
                    it.actualStartMs ?: -1, it.actualEndMs ?: -1, it.pauseSegments, it.breakWindows,
                    it.breakMinutes, it.spanMinutes, it.plannedRegularMinutes, it.plannedOvertimeMinutes,
                    it.status, it.confirmedRegularMinutes ?: -1, it.confirmedOvertimeMinutes ?: -1,
                    it.accruedBase, it.accruedWorkBonus, it.accruedOvertimePay, it.accruedNightAllowance,
                    it.configId, it.paramsSnapshot, it.historyLog, it.updatedAt,
                ),
            )
        }
        sb.append("[SETTLEMENT]\n")
        db.monthlySettlementDao().getAll().forEach {
            sb.append(
                row(
                    it.id, it.yearMonth, it.configId, it.configVersion, it.plannedWorkDays, it.actualAttendanceDays,
                    it.regularMinutes, it.overtimeMinutes, it.baseSalary, it.workBonus, it.overtimePay,
                    it.performanceBonus, it.techAllowance, it.otherBonus, it.grossIncome,
                    it.socialInsurance, it.tax, it.otherDeductions, it.estimatedNet,
                    it.actualPayslipAmount ?: "", it.actualReceivedAmount ?: "", it.variance ?: "",
                    it.settledAt, it.sealed, it.version,
                ),
            )
        }
        out.writeText(sb.toString(), Charsets.UTF_8)
        return out
    }

    /** 从备份恢复（覆盖当前数据）。 */
    suspend fun restore(file: File): Result<Unit> = runCatching {
        val lines = file.readLines()
        require(lines.firstOrNull() in setOf("SALARYFLOW_BACKUP_V1", "SALARYFLOW_BACKUP_V2")) {
            "不是有效的 SalaryFlow 备份文件"
        }
        val v2 = lines.firstOrNull() == "SALARYFLOW_BACKUP_V2"
        var section = ""
        val configs = mutableListOf<SalaryConfigEntity>()
        val plans = mutableListOf<MonthlyPlanEntity>()
        val schedules = mutableListOf<ScheduleEntity>()
        val sessions = mutableListOf<WorkSessionEntity>()
        val settlements = mutableListOf<MonthlySettlementEntity>()
        for (line in lines.drop(1)) {
            when {
                line.startsWith("[") && line.endsWith("]") -> section = line
                line.isBlank() -> {}
                else -> {
                    val f = line.split("\t")
                    when (section) {
                        "[CONFIG]" -> configs.add(
                            if (v2) {
                                SalaryConfigEntity(
                                    id = f[0].toLong(), version = f[1].toInt(), effectiveYearMonth = f[2], createdAt = f[3].toLong(),
                                    changeNote = f[4], active = f[5].toBoolean(), baseSalary = f[6], workBonus = f[7],
                                    performanceBonus = f[8], techAllowance = f[9], otherBonus = f[10], bonusAccrualMode = f[11],
                                    overtimeHourlyRate = f[12], otMultiplierWorkday = f[13], otMultiplierRestDay = f[14],
                                    otMultiplierHoliday = f[15], nightShiftAllowance = f[16],
                                    restDayAllOvertime = f[17].toBoolean(), overtimeRounding = f[18],
                                    dayShiftStart = f[19], dayShiftRegularMinutes = f[20].toLong(),
                                    dayShiftDefaultOvertimeMinutes = f[21].toLong(), dayBreakWindows = f[22],
                                    nightShiftStart = f[23], nightShiftRegularMinutes = f[24].toLong(),
                                    nightShiftDefaultOvertimeMinutes = f[25].toLong(), nightBreakWindows = f[26],
                                    plannedWorkDays = f[27].toInt(), plannedMonthlyRegularMinutes = f[28].toLong(),
                                    payday = f[29].toInt(), allocationMode = f[30],
                                    pension = f[31], medical = f[32], criticalIllness = f[33], unemployment = f[34],
                                    housingFund = f[35], tax = f[36], accommodation = f[37], utilities = f[38],
                                    otherDeduction = f[39],
                                )
                            } else {
                                // V1 备份：按新口径补齐默认字段
                                SalaryConfigEntity(
                                    id = f[0].toLong(), version = f[1].toInt(), effectiveYearMonth = f[2], createdAt = f[3].toLong(),
                                    changeNote = f[4], active = f[5].toBoolean(), baseSalary = f[6], workBonus = f[7],
                                    performanceBonus = f[8], techAllowance = f[9], otherBonus = f[10], bonusAccrualMode = f[11],
                                    overtimeHourlyRate = f[12], otMultiplierWorkday = f[13], otMultiplierRestDay = f[14],
                                    otMultiplierHoliday = f[15], nightShiftAllowance = f[16],
                                    restDayAllOvertime = true, overtimeRounding = "FLOOR",
                                    dayShiftStart = f[17], dayShiftRegularMinutes = f[18].toLong(),
                                    dayShiftDefaultOvertimeMinutes = 120, dayBreakWindows = "12:00~13:00,17:00~18:00",
                                    nightShiftStart = f[19], nightShiftRegularMinutes = f[20].toLong(),
                                    nightShiftDefaultOvertimeMinutes = 180, nightBreakWindows = "22:00~22:30,02:00~02:30",
                                    plannedWorkDays = f[22].toInt(), plannedMonthlyRegularMinutes = f[23].toLong(),
                                    payday = f[24].toInt(), allocationMode = f[25],
                                    pension = f[26], medical = f[27], criticalIllness = f[28], unemployment = f[29],
                                    housingFund = f[30], tax = f[31], accommodation = f[32], utilities = f[33],
                                    otherDeduction = f[34],
                                )
                            },
                        )
                        "[PLAN]" -> plans.add(
                            MonthlyPlanEntity(f[0], f[1].toInt(), f[2].toLong(), f[3].toLong(), f[4].toInt(), f[5].toLong()),
                        )
                        "[SCHEDULE]" -> schedules.add(
                            if (v2) {
                                ScheduleEntity(
                                    f[0], f[1], f[2].toLong(), f[3].ifEmpty { null },
                                    f[4].toLong().let { if (it < 0) null else it }, f[5].ifEmpty { null }, f[6],
                                )
                            } else {
                                ScheduleEntity(f[0], f[1], f[2].toLong(), f[3].ifEmpty { null },
                                    f[4].toLong().let { if (it < 0) null else it }, null, f[6])
                            },
                        )
                        "[SESSION]" -> sessions.add(
                            if (v2) {
                                WorkSessionEntity(
                                    id = f[0].toLong(), date = f[1], shiftType = f[2], dateType = f[3],
                                    plannedStart = f[4], plannedEnd = f[5],
                                    actualStartMs = f[6].toLong().let { if (it < 0) null else it },
                                    actualEndMs = f[7].toLong().let { if (it < 0) null else it },
                                    pauseSegments = f[8], breakWindows = f[9],
                                    breakMinutes = f[10].toLongOrNull() ?: 0, spanMinutes = f[11].toLongOrNull() ?: 0,
                                    plannedRegularMinutes = f[12].toLong(), plannedOvertimeMinutes = f[13].toLong(),
                                    status = f[14], confirmedRegularMinutes = f[15].toLong().let { if (it < 0) null else it },
                                    confirmedOvertimeMinutes = f[16].toLong().let { if (it < 0) null else it },
                                    accruedBase = f[17], accruedWorkBonus = f[18], accruedOvertimePay = f[19],
                                    accruedNightAllowance = f[20], configId = f[21].toLong(), paramsSnapshot = f[22],
                                    historyLog = f[23], updatedAt = f[24].toLong(),
                                )
                            } else {
                                WorkSessionEntity(
                                    id = f[0].toLong(), date = f[1], shiftType = f[2], dateType = f[3],
                                    plannedStart = f[4], plannedEnd = f[5],
                                    actualStartMs = f[6].toLong().let { if (it < 0) null else it },
                                    actualEndMs = f[7].toLong().let { if (it < 0) null else it },
                                    pauseSegments = f[8], breakWindows = "",
                                    breakMinutes = 0, spanMinutes = 0,
                                    plannedRegularMinutes = f[10].toLong(), plannedOvertimeMinutes = f[11].toLong(),
                                    status = f[12], confirmedRegularMinutes = f[13].toLong().let { if (it < 0) null else it },
                                    confirmedOvertimeMinutes = f[14].toLong().let { if (it < 0) null else it },
                                    accruedBase = f[15], accruedWorkBonus = f[16], accruedOvertimePay = f[17],
                                    accruedNightAllowance = f[18], configId = f[19].toLong(), paramsSnapshot = f[20],
                                    historyLog = f[21], updatedAt = f[22].toLong(),
                                )
                            },
                        )
                        "[SETTLEMENT]" -> settlements.add(
                            MonthlySettlementEntity(
                                id = f[0].toLong(), yearMonth = f[1], configId = f[2].toLong(), configVersion = f[3].toInt(),
                                plannedWorkDays = f[4].toInt(), actualAttendanceDays = f[5].toInt(),
                                regularMinutes = f[6].toLong(), overtimeMinutes = f[7].toLong(),
                                baseSalary = f[8], workBonus = f[9], overtimePay = f[10], performanceBonus = f[11],
                                techAllowance = f[12], otherBonus = f[13], grossIncome = f[14],
                                socialInsurance = f[15], tax = f[16], otherDeductions = f[17], estimatedNet = f[18],
                                actualPayslipAmount = f[19].ifEmpty { null }, actualReceivedAmount = f[20].ifEmpty { null },
                                variance = f[21].ifEmpty { null }, settledAt = f[22].toLong(),
                                sealed = f[23].toBoolean(), version = f[24].toInt(),
                            ),
                        )
                    }
                }
            }
        }
        // 覆盖写入
        db.salaryConfigDao().clear(); configs.forEach { db.salaryConfigDao().insert(it) }
        db.monthlyPlanDao().clear(); plans.forEach { db.monthlyPlanDao().upsert(it) }
        db.scheduleDao().clear(); schedules.forEach { db.scheduleDao().upsert(it) }
        db.workSessionDao().clear(); sessions.forEach { db.workSessionDao().insert(it) }
        db.monthlySettlementDao().clear(); settlements.forEach { db.monthlySettlementDao().upsert(it) }
    }

    /** 重置配置（清空配置与日志，保留班次与结算）。 */
    suspend fun resetConfig() {
        db.salaryConfigDao().clear()
        db.monthlyPlanDao().clear()
        db.configChangeLogDao().clear()
    }

    /** 清空全部数据。 */
    suspend fun wipeAll() {
        db.salaryConfigDao().clear()
        db.monthlyPlanDao().clear()
        db.scheduleDao().clear()
        db.workSessionDao().clear()
        db.monthlySettlementDao().clear()
        db.correctionLogDao().clear()
        db.configChangeLogDao().clear()
    }

    private fun row(vararg cells: Any?): String = cells.joinToString("\t") { it?.toString() ?: "" }

    private fun lastDay(ym: String): String = java.time.YearMonth.parse(ym).atEndOfMonth().toString()
}
