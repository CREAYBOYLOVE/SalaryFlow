package com.salaryflow.app.data.repo

import com.salaryflow.app.data.db.ShiftDb
import com.salaryflow.app.data.db.Mappers
import com.salaryflow.app.data.db.MonthlyPlanDao
import com.salaryflow.app.data.db.MonthlyPlanEntity
import com.salaryflow.app.data.db.MonthlySettlementDao
import com.salaryflow.app.data.db.MonthlySettlementEntity
import com.salaryflow.app.data.db.SalaryConfigDao
import com.salaryflow.app.data.db.SalaryConfigEntity
import com.salaryflow.app.data.db.ScheduleDao
import com.salaryflow.app.data.db.ScheduleEntity
import com.salaryflow.app.data.db.WorkSessionDao
import com.salaryflow.app.data.db.WorkSessionEntity
import com.salaryflow.app.engine.Money
import com.salaryflow.app.engine.SessionStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 用内存假 DAO 直接跑 ShiftRepository 的真实建班 / 暂停 / 恢复 / 补记逻辑。
 * 覆盖：工作日自动计薪、周末不自动、周末手动上班、暂停冻结、恢复不重复计薪、
 * 跨午夜今日清零、跨月切换、进程杀死后重开的日期补记。
 */
class AutoScheduleIntegrationTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun ms(t: LocalDateTime): Long = t.atZone(zone).toInstant().toEpochMilli()

    // ---------------- 内存假 DAO ----------------

    private class MemSessions : WorkSessionDao {
        val rows = LinkedHashMap<String, WorkSessionEntity>()
        override suspend fun getByDate(date: String): WorkSessionEntity? = rows[date]
        override fun observeByDate(date: String): Flow<WorkSessionEntity?> = flowOf(rows[date])
        override fun observeToday(date: String): Flow<WorkSessionEntity?> = flowOf(rows[date])
        override fun observeActiveSession(): Flow<WorkSessionEntity?> = flowOf(actives().firstOrNull())
        override fun observeRange(from: String, to: String): Flow<List<WorkSessionEntity>> = flowOf(range(from, to))
        override suspend fun getRange(from: String, to: String): List<WorkSessionEntity> = range(from, to)
        private fun range(from: String, to: String) =
            rows.values.filter { it.date >= from && it.date <= to }.sortedBy { it.date }
        override suspend fun getActiveSession(): WorkSessionEntity? = actives().firstOrNull()
        override suspend fun getActiveSessions(): List<WorkSessionEntity> = actives()
        private fun actives() = rows.values
            .filter { it.status == SessionStatus.WORKING.name || it.status == SessionStatus.PAUSED.name }
            .sortedByDescending { it.date }
        override suspend fun insert(entity: WorkSessionEntity): Long {
            if (rows.values.any { it.date == entity.date && it.actualStartMs == entity.actualStartMs }) return -1L
            rows.remove(entity.date)?.let { rows["#${it.id}"] = it }
            rows[entity.date] = entity.copy(id = (rows.size + 1).toLong())
            return rows.size.toLong()
        }
        override suspend fun update(entity: WorkSessionEntity) { rows[entity.date] = entity }
        override fun observeAll(): Flow<List<WorkSessionEntity>> = flowOf(rows.values.toList())
        override suspend fun getAll(): List<WorkSessionEntity> = rows.values.toList()
        override suspend fun clear() { rows.clear() }
    }

    private class MemConfigs(var active: SalaryConfigEntity? = null) : SalaryConfigDao {
        override suspend fun getActive(): SalaryConfigEntity? = active
        override suspend fun getLatestForMonth(yearMonth: String): SalaryConfigEntity? =
            active?.takeIf { it.effectiveYearMonth == yearMonth }
        override fun observeLatestForMonth(yearMonth: String): Flow<SalaryConfigEntity?> = flowOf(active)
        override fun observeAll(): Flow<List<SalaryConfigEntity>> = flowOf(listOfNotNull(active))
        override suspend fun getAll(): List<SalaryConfigEntity> = listOfNotNull(active)
        override suspend fun getById(id: Long): SalaryConfigEntity? = active?.takeIf { it.id == id }
        override suspend fun maxVersion(): Int? = active?.version
        override suspend fun insert(entity: SalaryConfigEntity): Long { active = entity; return entity.id }
        override suspend fun deactivateAll() { active = active?.copy(active = false) }
        override suspend fun clear() { active = null }
    }

    private class MemPlans : MonthlyPlanDao {
        val rows = HashMap<String, MonthlyPlanEntity>()
        override suspend fun get(yearMonth: String): MonthlyPlanEntity? = rows[yearMonth]
        override fun observe(yearMonth: String): Flow<MonthlyPlanEntity?> = flowOf(rows[yearMonth])
        override suspend fun upsert(entity: MonthlyPlanEntity) { rows[entity.yearMonth] = entity }
        override fun observeAll(): Flow<List<MonthlyPlanEntity>> = flowOf(rows.values.toList())
        override suspend fun getAll(): List<MonthlyPlanEntity> = rows.values.toList()
        override suspend fun clear() { rows.clear() }
    }

    private class MemSchedules : ScheduleDao {
        val rows = HashMap<String, ScheduleEntity>()
        override suspend fun get(date: String): ScheduleEntity? = rows[date]
        override fun observe(date: String): Flow<ScheduleEntity?> = flowOf(rows[date])
        override fun observeRange(from: String, to: String): Flow<List<ScheduleEntity>> =
            flowOf(rows.values.filter { it.date >= from && it.date <= to })
        override suspend fun getRange(from: String, to: String): List<ScheduleEntity> =
            rows.values.filter { it.date >= from && it.date <= to }
        override suspend fun upsert(entity: ScheduleEntity) { rows[entity.date] = entity }
        override suspend fun getAll(): List<ScheduleEntity> = rows.values.toList()
        override suspend fun clear() { rows.clear() }
    }

    private class MemSettlements : MonthlySettlementDao {
        val rows = HashMap<String, MonthlySettlementEntity>()
        override suspend fun get(yearMonth: String): MonthlySettlementEntity? = rows[yearMonth]
        override fun observe(yearMonth: String): Flow<MonthlySettlementEntity?> = flowOf(rows[yearMonth])
        override fun observeAll(): Flow<List<MonthlySettlementEntity>> = flowOf(rows.values.toList())
        override suspend fun upsert(entity: MonthlySettlementEntity) { rows[entity.yearMonth] = entity }
        override suspend fun getAll(): List<MonthlySettlementEntity> = rows.values.toList()
        override suspend fun clear() { rows.clear() }
    }

    private class FakeDb(
        val sessions: MemSessions, val configs: MemConfigs, val plans: MemPlans,
        val schedules: MemSchedules, val settlements: MemSettlements,
    ) : ShiftDb {
        override fun salaryConfigDao(): SalaryConfigDao = configs
        override fun monthlyPlanDao(): MonthlyPlanDao = plans
        override fun scheduleDao(): ScheduleDao = schedules
        override fun workSessionDao(): WorkSessionDao = sessions
        override fun monthlySettlementDao(): MonthlySettlementDao = settlements
    }

    private inner class Fixture {
        val sessions = MemSessions()
        val configs = MemConfigs()
        val plans = MemPlans()
        val schedules = MemSchedules()
        val settlements = MemSettlements()
        val db = FakeDb(sessions, configs, plans, schedules, settlements)
        val repo = ShiftRepository(db, zone = zone)

        init {
            val now = LocalDateTime.of(2026, 11, 3, 10, 0)
            configs.active = Mappers.fromParams(
                ConfigRepository.Defaults.params(now), "测试工资标准", true, ms(now),
            )
        }

        /** 模拟首页「今日已计提收入」。 */
        fun todayAccrued(now: LocalDateTime): BigDecimal {
            val s = sessions.rows[now.toLocalDate().toString()] ?: return Money.ZERO
            return if (s.status == SessionStatus.ENDED.name || s.status == SessionStatus.REVIEWED.name) {
                Money.ofSafe(s.accruedBase).add(Money.ofSafe(s.accruedWorkBonus))
                    .add(Money.ofSafe(s.accruedOvertimePay)).add(Money.ofSafe(s.accruedNightAllowance))
            } else {
                runBlocking { repo.liveAccruals(now)[now.toLocalDate().toString()]?.totalAccrued } ?: Money.ZERO
            }
        }
    }

    // ---------------- 场景 ----------------

    @Test
    fun 白夜白连续切换重启每五秒增长下班后停止() = runTest {
        val f = Fixture()
        val date = "2026-11-03"
        var t = LocalDateTime.of(2026, 11, 3, 8, 0)
        var prior = Money.ZERO
        for (type in listOf("DAY", "NIGHT", "DAY", "NIGHT")) {
            f.repo.setDaySchedule(ScheduleEntity(date, type, 120, null, null, null, "WORKDAY"))
            assertEquals(ShiftResult.Ok, f.repo.restartShift(t))
            val restarted = ShiftRepository(f.db, zone)
            restarted.reconcileOnResume(t.plusSeconds(10), t.toLocalDate())
            var prev = prior
            for (sec in 10L..35L step 5) {
                val live = restarted.liveAccrual(t.plusSeconds(sec))!!
                val total = com.salaryflow.app.ui.home.dailyTotals(f.sessions.getAll(), live).totalAccrued
                assertTrue(total > prev)
                assertEquals(Money.round(prior + live.totalAccrued), total)
                prev = total
            }
            restarted.endShift(t.plusMinutes(10))
            prior = com.salaryflow.app.ui.home.dailyTotals(f.sessions.getAll(), null).totalAccrued
            restarted.ensureTodayAuto(t.plusMinutes(11))
            assertEquals(null, restarted.liveAccrual(t.plusMinutes(11)))
            assertEquals(prior, com.salaryflow.app.ui.home.dailyTotals(f.sessions.getAll(), null).totalAccrued)
            t = t.plusHours(1)
        }
        assertEquals(4, f.sessions.getAll().size)
        assertEquals(2, f.sessions.getAll().count { Money.of(it.accruedNightAllowance) > Money.ZERO })
    }

    @Test
    fun 延迟夜班不与次日白班重叠() = runTest {
        val f = Fixture()
        val t = LocalDateTime.of(2026, 11, 3, 21, 0)
        f.repo.setDaySchedule(ScheduleEntity("2026-11-03", "NIGHT", 180, null, null, null, "WORKDAY"))
        f.repo.startShift(t)
        f.repo.ensureTodayAuto(t.plusHours(11))
        assertEquals(1, f.sessions.getAll().size)
        f.repo.ensureTodayAuto(t.plusHours(13))
        assertEquals(ms(t.plusHours(12)), f.sessions.getActiveSession()!!.actualStartMs)
    }

    @Test
    fun 跨月夜班暂停恢复与日期归属() = runTest {
        val f = Fixture()
        val t = LocalDateTime.of(2026, 11, 30, 20, 0)
        f.repo.setDaySchedule(ScheduleEntity("2026-11-30", "NIGHT", 180, null, null, null, "WORKDAY"))
        f.repo.ensureAutoSchedule(t.plusHours(5), t.toLocalDate())
        assertEquals(ShiftResult.Ok, f.repo.pauseShift(t.plusHours(5)))
        val frozen = f.repo.liveAccrual(t.plusHours(5))!!.totalAccrued
        assertEquals(frozen, f.repo.liveAccrual(t.plusHours(6))!!.totalAccrued)
        assertEquals(ShiftResult.Ok, f.repo.resumeShift(t.plusHours(7)))
        assertTrue(f.repo.liveAccruals(t.plusHours(8)).getValue("2026-11-30").totalAccrued > frozen)
        assertEquals(null, f.sessions.getByDate("2026-12-01"))
    }

    @Test
    fun 同日再次打卡保留前一段并拒绝重复打卡() = runTest {
        val f = Fixture()
        val t = LocalDateTime.of(2026, 11, 3, 8, 0)
        f.repo.ensureTodayAuto(t)
        assertEquals(ShiftResult.Ok, f.repo.endShift(t.plusHours(2)))
        val first = f.sessions.getAll().single()
        assertEquals(ShiftResult.Ok, f.repo.restartShift(t.plusHours(3)))
        assertEquals(2, f.sessions.getAll().size)
        assertTrue(first in f.sessions.getAll())
        assertTrue(f.repo.restartShift(t.plusHours(3).plusSeconds(1)) is ShiftResult.Error)
    }

    @Test
    fun 夜班凌晨首次打开仍在上班() = runTest {
        val f = Fixture()
        val t = LocalDateTime.of(2026, 11, 3, 20, 0)
        f.repo.setDaySchedule(ScheduleEntity("2026-11-03", "NIGHT", 180, null, null, null, "WORKDAY"))
        f.repo.reconcileOnResume(t.plusHours(6), t.toLocalDate())
        assertEquals(SessionStatus.WORKING.name, f.sessions.getAll().single().status)
    }
    @Test
    fun 工作日打开APP_无需打卡自动开始计薪() = runTest {
        val f = Fixture()
        val now = LocalDateTime.of(2026, 11, 3, 14, 0) // 周二 14:00
        f.repo.ensureAutoSchedule(now, now.toLocalDate())
        val s = f.sessions.rows["2026-11-03"]
        assertNotNull("工作日应自动生成班次", s)
        assertEquals(SessionStatus.WORKING.name, s!!.status)
        assertEquals(ms(LocalDateTime.of(2026, 11, 3, 8, 0)), s.actualStartMs)
        assertTrue("14:00 打开应累计 08:00 起的工资", f.todayAccrued(now) > Money.of("100"))
    }

    @Test
    fun 周六周日打开APP_默认不计薪() = runTest {
        val f = Fixture()
        val sat = LocalDateTime.of(2026, 11, 7, 10, 0)
        f.repo.ensureAutoSchedule(sat, sat.toLocalDate())
        assertTrue("周末不应生成班次", f.sessions.rows.isEmpty())
        assertEquals(0, Money.ZERO.compareTo(f.todayAccrued(sat)))
    }

    @Test
    fun 周末手动上班后开始计薪() = runTest {
        val f = Fixture()
        val sat = LocalDateTime.of(2026, 11, 7, 10, 0)
        f.repo.ensureAutoSchedule(sat, sat.toLocalDate())
        assertEquals(ShiftResult.Ok, f.repo.startShift(sat))
        val a = f.todayAccrued(sat.plusSeconds(20))
        val b = f.todayAccrued(sat.plusMinutes(30))
        assertTrue("周末手动打卡后金额必须增长", b > a)
        assertTrue(a > Money.ZERO)
    }

    @Test
    fun 工作日暂停后停止增长_恢复后不重复计薪() = runTest {
        val f = Fixture()
        val start = LocalDateTime.of(2026, 11, 3, 8, 0)
        f.repo.ensureAutoSchedule(LocalDateTime.of(2026, 11, 3, 12, 0), start.toLocalDate())
        val pauseAt = LocalDateTime.of(2026, 11, 3, 14, 0)
        assertEquals(ShiftResult.Ok, f.repo.pauseShift(pauseAt))
        val frozen = f.todayAccrued(pauseAt)
        val still = f.todayAccrued(LocalDateTime.of(2026, 11, 3, 15, 0))
        assertEquals("暂停期间金额必须冻结", 0, frozen.compareTo(still))

        val resumeAt = LocalDateTime.of(2026, 11, 3, 16, 0)
        assertEquals(ShiftResult.Ok, f.repo.resumeShift(resumeAt))
        val after = f.todayAccrued(LocalDateTime.of(2026, 11, 3, 17, 0))
        assertTrue("恢复后继续增长", after > frozen)
        val g = Fixture()
        g.repo.ensureAutoSchedule(LocalDateTime.of(2026, 11, 3, 12, 0), start.toLocalDate())
        val noPause = g.todayAccrued(LocalDateTime.of(2026, 11, 3, 17, 0))
        assertTrue("暂停区间不得重复计薪", after < noPause)
    }

    @Test
    fun 跨午夜_今日清零_本月保留之前累计() = runTest {
        val f = Fixture()
        val tue = LocalDateTime.of(2026, 11, 3, 21, 0) // 周二晚（已过 20:00 封口）
        f.repo.ensureAutoSchedule(tue, tue.toLocalDate())
        val tuesday = f.todayAccrued(tue)
        assertTrue(tuesday > Money.ZERO)

        val wed = LocalDateTime.of(2026, 11, 4, 0, 1)
        f.repo.ensureAutoSchedule(wed, tue.toLocalDate())
        assertEquals("新一天今日收入清零", 0, Money.ZERO.compareTo(f.todayAccrued(wed)))
        val month = f.sessions.rows.values
            .filter { it.date.startsWith("2026-11-") && (it.status == SessionStatus.ENDED.name || it.status == SessionStatus.REVIEWED.name) }
            .sumOf {
                Money.ofSafe(it.accruedBase).add(Money.ofSafe(it.accruedWorkBonus))
                    .add(Money.ofSafe(it.accruedOvertimePay)).add(Money.ofSafe(it.accruedNightAllowance)).toDouble()
            }
        assertTrue("本月仍保留周二累计", month >= tuesday.toDouble())
        assertFalse("周三 00:01 不应提前生成班次", f.sessions.rows.containsKey("2026-11-04"))
    }

    @Test
    fun 进程杀死期间的工作日_重开APP按日期补记() = runTest {
        val f = Fixture()
        val monday = LocalDateTime.of(2026, 11, 2, 9, 0)
        val thursday = LocalDateTime.of(2026, 11, 5, 15, 0)
        f.repo.ensureAutoSchedule(thursday, monday.toLocalDate())
        assertEquals("应补记周一~周四共 4 个工作日", 4, f.sessions.rows.size)
        listOf("2026-11-02", "2026-11-03", "2026-11-04").forEach { d ->
            assertEquals("$d 应为已结算", SessionStatus.ENDED.name, f.sessions.rows[d]!!.status)
        }
        assertEquals("今天应为进行中", SessionStatus.WORKING.name, f.sessions.rows["2026-11-05"]!!.status)
        val f2 = Fixture()
        val sun = LocalDateTime.of(2026, 11, 8, 10, 0)
        f2.repo.ensureAutoSchedule(sun, LocalDateTime.of(2026, 11, 7, 10, 0).toLocalDate())
        assertTrue("周六周日不应补记", f2.sessions.rows.isEmpty())
    }

    @Test
    fun 跨自然月_本月数据切换到新月份() = runTest {
        val f = Fixture()
        val oct31 = LocalDateTime.of(2026, 10, 31, 10, 0)
        f.repo.ensureAutoSchedule(oct31, LocalDateTime.of(2026, 10, 30, 10, 0).toLocalDate())
        val nov2 = LocalDateTime.of(2026, 11, 2, 10, 0)
        f.repo.ensureAutoSchedule(nov2, LocalDateTime.of(2026, 10, 30, 10, 0).toLocalDate())
        val octRows = f.sessions.rows.values.count { it.date.startsWith("2026-10-") }
        val novRows = f.sessions.rows.values.count { it.date.startsWith("2026-11-") }
        assertTrue("10 月数据独立保留", octRows > 0)
        assertTrue("11 月数据独立生成", novRows > 0)
    }
}
