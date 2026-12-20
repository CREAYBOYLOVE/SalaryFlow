package com.salaryflow.app.engine

import java.time.LocalTime

/**
 * SalaryParams 快照编解码器。
 * 采用带版本头的位置式编码（"SF2|字段|字段|..."），仅引擎内部使用，
 * 避免 JSON 反射依赖，保证 JVM 单测与 Android 运行时行为一致。
 */
object SalaryParamsCodec {
    private const val HEADER = "SF2"
    private const val SEP = "|"

    fun encode(p: SalaryParams): String = buildString {
        append(HEADER)
        append(SEP).append(p.versionId)
        append(SEP).append(p.version)
        append(SEP).append(p.effectiveYearMonth)
        append(SEP).append(p.baseSalary.toPlainString())
        append(SEP).append(p.workBonus.toPlainString())
        append(SEP).append(p.performanceBonus.toPlainString())
        append(SEP).append(p.techAllowance.toPlainString())
        append(SEP).append(p.otherBonus.toPlainString())
        append(SEP).append(p.bonusAccrualMode.name)
        append(SEP).append(p.overtimeHourlyRate.toPlainString())
        append(SEP).append(p.otMultiplierWorkday.toPlainString())
        append(SEP).append(p.otMultiplierRestDay.toPlainString())
        append(SEP).append(p.otMultiplierHoliday.toPlainString())
        append(SEP).append(p.nightShiftAllowance.toPlainString())
        append(SEP).append(p.restDayAllOvertime)
        append(SEP).append(p.overtimeRounding.name)
        append(SEP).append(p.dayShiftStart.toString())
        append(SEP).append(p.dayShiftRegularMinutes)
        append(SEP).append(p.dayShiftDefaultOvertimeMinutes)
        append(SEP).append(BreakWindow.encodeList(p.dayBreakWindows))
        append(SEP).append(p.nightShiftStart.toString())
        append(SEP).append(p.nightShiftRegularMinutes)
        append(SEP).append(p.nightShiftDefaultOvertimeMinutes)
        append(SEP).append(BreakWindow.encodeList(p.nightBreakWindows))
        append(SEP).append(p.plannedWorkDays)
        append(SEP).append(p.plannedMonthlyRegularMinutes)
        append(SEP).append(p.payday)
        append(SEP).append(p.allocationMode.name)
        append(SEP).append(p.pension.encode())
        append(SEP).append(p.medical.encode())
        append(SEP).append(p.criticalIllness.encode())
        append(SEP).append(p.unemployment.encode())
        append(SEP).append(p.housingFund.encode())
        append(SEP).append(p.tax.encode())
        append(SEP).append(p.accommodation.encode())
        append(SEP).append(p.utilities.encode())
        append(SEP).append(p.otherDeduction.encode())
    }

    fun decode(raw: String): SalaryParams {
        val f = raw.split(SEP)
        require(f[0] == HEADER) { "未知快照版本: ${f[0]}" }
        var i = 1
        fun next(): String = f[i++]
        return SalaryParams(
            versionId = next().toLong(),
            version = next().toInt(),
            effectiveYearMonth = next(),
            baseSalary = Money.of(next()),
            workBonus = Money.of(next()),
            performanceBonus = Money.of(next()),
            techAllowance = Money.of(next()),
            otherBonus = Money.of(next()),
            bonusAccrualMode = AccrualMode.valueOf(next()),
            overtimeHourlyRate = Money.of(next()),
            otMultiplierWorkday = Money.of(next()),
            otMultiplierRestDay = Money.of(next()),
            otMultiplierHoliday = Money.of(next()),
            nightShiftAllowance = Money.of(next()),
            restDayAllOvertime = next().toBoolean(),
            overtimeRounding = OvertimeRounding.valueOf(next()),
            dayShiftStart = LocalTime.parse(next()),
            dayShiftRegularMinutes = next().toLong(),
            dayShiftDefaultOvertimeMinutes = next().toLong(),
            dayBreakWindows = BreakWindow.decodeList(next()),
            nightShiftStart = LocalTime.parse(next()),
            nightShiftRegularMinutes = next().toLong(),
            nightShiftDefaultOvertimeMinutes = next().toLong(),
            nightBreakWindows = BreakWindow.decodeList(next()),
            plannedWorkDays = next().toInt(),
            plannedMonthlyRegularMinutes = next().toLong(),
            payday = next().toInt(),
            allocationMode = AllocationMode.valueOf(next()),
            pension = DeductionItem.decode(next()),
            medical = DeductionItem.decode(next()),
            criticalIllness = DeductionItem.decode(next()),
            unemployment = DeductionItem.decode(next()),
            housingFund = DeductionItem.decode(next()),
            tax = DeductionItem.decode(next()),
            accommodation = DeductionItem.decode(next()),
            utilities = DeductionItem.decode(next()),
            otherDeduction = DeductionItem.decode(next()),
        )
    }
}
