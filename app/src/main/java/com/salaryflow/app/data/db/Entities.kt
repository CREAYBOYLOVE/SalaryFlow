package com.salaryflow.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 第一层：工资标准（版本化）。每次修改生成新版本记录，历史版本不可变。
 */
@Entity(
    tableName = "salary_config",
    indices = [Index(value = ["effectiveYearMonth", "version"], unique = true)],
)
data class SalaryConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val version: Int,
    val effectiveYearMonth: String,      // "2026-10"，可预设未来月份
    val createdAt: Long,
    val changeNote: String,
    val active: Boolean,                 // 仅一个生效版本
    // 固定月薪
    val baseSalary: String,              // 4000.00
    val workBonus: String,               // 500.00
    // 奖金津贴
    val performanceBonus: String,        // 200.00
    val techAllowance: String,           // 300.00
    val otherBonus: String,              // 0.00
    val bonusAccrualMode: String,        // MONTH_END / ATTENDANCE_RATIO / HOURS_RATIO / MANUAL
    // 加班
    val overtimeHourlyRate: String,      // 30.00
    val otMultiplierWorkday: String,
    val otMultiplierRestDay: String,
    val otMultiplierHoliday: String,
    val nightShiftAllowance: String,     // 15.00 元/夜班
    val restDayAllOvertime: Boolean,     // 周末/节假日上班：全部计薪工时按加班时薪
    val overtimeRounding: String,        // FLOOR / ROUND / CEIL（最小 1 小时）
    // 排班
    val dayShiftStart: String,           // "08:00"
    val dayShiftRegularMinutes: Long,    // 480（计薪 8 小时）
    val dayShiftDefaultOvertimeMinutes: Long, // 120（默认加班 2 小时）
    val dayBreakWindows: String,         // "12:00~13:00,17:00~18:00"
    val nightShiftStart: String,         // "20:00"
    val nightShiftRegularMinutes: Long,  // 480（计薪 8 小时）
    val nightShiftDefaultOvertimeMinutes: Long, // 180（默认加班 3 小时）
    val nightBreakWindows: String,       // "22:00~22:30,02:00~02:30"
    // 月度计划
    val plannedWorkDays: Int,            // 20
    val plannedMonthlyRegularMinutes: Long, // 20 × 480 = 9600 分钟 = 160 小时
    val payday: Int,
    val allocationMode: String,
    // 扣款（编码为 DeductionItem 序列化串，见 SalaryParamsCodec）
    val pension: String,
    val medical: String,
    val criticalIllness: String,
    val unemployment: String,
    val housingFund: String,
    val tax: String,
    val accommodation: String,
    val utilities: String,
    val otherDeduction: String,
)

/**
 * 每月独立计划配置：修改一个月份不影响其他月份。
 */
@Entity(tableName = "monthly_plan", primaryKeys = ["yearMonth"])
data class MonthlyPlanEntity(
    val yearMonth: String,                 // "2026-10"
    val plannedWorkDays: Int,              // 计划工作天数（可修改，默认 20）
    val plannedMonthlyRegularMinutes: Long, // 计划有效工时（分摊分母）= 天数 × 480
    val plannedOvertimeMinutes: Long,      // 计划加班总时长
    val payday: Int,                       // 发薪日
    val plannedRegularMinutesPerDay: Long, // 每日计划计薪工时 = 480
)

/**
 * 每日排班。
 */
@Entity(tableName = "schedule", primaryKeys = ["date"])
data class ScheduleEntity(
    val date: String,                     // "2026-10-12"
    val shiftType: String,                // DAY / NIGHT / REST / CUSTOM
    val overtimeMinutes: Long,            // 白班默认 120（2h）；夜班默认 180（3h）；可选 0
    val startOverride: String?,           // "HH:mm" 自定义开始
    val regularMinutesOverride: Long?,    // 自定义计薪正常工时
    val breakWindows: String?,            // 覆盖当天休息时段，null = 用参数默认
    val dateType: String,                 // WORKDAY / REST_DAY / HOLIDAY
)

/**
 * 第二层：实时计薪记录（工作班次）。同日可有多段，开始时锁定参数快照。
 */
@Entity(
    tableName = "work_session",
    indices = [Index(value = ["date", "actualStartMs"], unique = true)],
)
data class WorkSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,                     // 班次归属日期（夜班为开始日）
    val shiftType: String,                // DAY / NIGHT / CUSTOM
    val dateType: String,                 // WORKDAY / REST_DAY / HOLIDAY
    val plannedStart: String,             // epoch ms
    val plannedEnd: String,               // epoch ms
    val actualStartMs: Long?,             // 实际上班
    val actualEndMs: Long?,               // 实际下班
    val pauseSegments: String,            // "start;end|start;end" epoch ms（未闭合段以 ";" 结尾）
    val breakWindows: String,             // 本班次快照的休息时段
    val breakMinutes: Long,               // 实际扣除的休息分钟
    val spanMinutes: Long,                // 在岗跨度（含吃饭）
    val plannedRegularMinutes: Long,
    val plannedOvertimeMinutes: Long,
    val status: String,                   // SessionStatus
    val confirmedRegularMinutes: Long?,   // 核对后锁定
    val confirmedOvertimeMinutes: Long?,
    val accruedBase: String,
    val accruedWorkBonus: String,
    val accruedOvertimePay: String,
    val accruedNightAllowance: String,
    val configId: Long,                   // 关联工资标准版本
    val paramsSnapshot: String,           // SalaryParamsCodec 编码
    val historyLog: String,               // 追加式修改记录
    val updatedAt: Long,
)

/**
 * 第三层：月末结算档案。封存后只读。
 */
@Entity(
    tableName = "monthly_settlement",
    indices = [Index(value = ["yearMonth"], unique = true)],
)
data class MonthlySettlementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val yearMonth: String,
    val configId: Long,
    val configVersion: Int,
    val plannedWorkDays: Int,
    val actualAttendanceDays: Int,
    val regularMinutes: Long,
    val overtimeMinutes: Long,
    // 收入
    val baseSalary: String,
    val workBonus: String,
    val overtimePay: String,
    val performanceBonus: String,
    val techAllowance: String,
    val otherBonus: String,
    val grossIncome: String,
    // 扣款
    val socialInsurance: String,   // 五险一金合计
    val tax: String,
    val otherDeductions: String,
    // 结果
    val estimatedNet: String,
    val actualPayslipAmount: String?,   // 工资条金额
    val actualReceivedAmount: String?,  // 实际到账
    val variance: String?,              // 预计-实际差额
    val settledAt: Long,
    val sealed: Boolean,                // 封存后只读
    val version: Int,
)

/**
 * 历史更正记录：保留原值、更正值、时间、原因，不静默覆盖。
 */
@Entity(tableName = "correction_log")
data class CorrectionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetType: String,       // SETTLEMENT / SESSION
    val targetKey: String,        // yearMonth 或 sessionId
    val field: String,
    val originalValue: String,
    val correctedValue: String,
    val reason: String,
    val correctedAt: Long,
)

/**
 * 参数变更记录。
 */
@Entity(tableName = "config_change_log")
data class ConfigChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val configId: Long,
    val version: Int,
    val changedAt: Long,
    val note: String,
    val changeSummary: String,    // 变更字段摘要
)
