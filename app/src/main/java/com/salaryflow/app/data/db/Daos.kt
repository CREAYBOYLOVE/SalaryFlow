package com.salaryflow.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SalaryConfigDao {
    @Query("SELECT * FROM salary_config WHERE active = 1 LIMIT 1")
    suspend fun getActive(): SalaryConfigEntity?

    @Query("SELECT * FROM salary_config WHERE effectiveYearMonth = :yearMonth ORDER BY version DESC LIMIT 1")
    suspend fun getLatestForMonth(yearMonth: String): SalaryConfigEntity?

    @Query("SELECT * FROM salary_config WHERE effectiveYearMonth = :yearMonth ORDER BY version DESC LIMIT 1")
    fun observeLatestForMonth(yearMonth: String): Flow<SalaryConfigEntity?>

    @Query("SELECT * FROM salary_config ORDER BY effectiveYearMonth DESC, version DESC")
    fun observeAll(): Flow<List<SalaryConfigEntity>>

    @Query("SELECT * FROM salary_config")
    suspend fun getAll(): List<SalaryConfigEntity>

    @Query("SELECT * FROM salary_config WHERE id = :id")
    suspend fun getById(id: Long): SalaryConfigEntity?

    @Query("SELECT MAX(version) FROM salary_config")
    suspend fun maxVersion(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SalaryConfigEntity): Long

    @Query("UPDATE salary_config SET active = 0")
    suspend fun deactivateAll()

    @Query("DELETE FROM salary_config")
    suspend fun clear()
}

@Dao
interface MonthlyPlanDao {
    @Query("SELECT * FROM monthly_plan WHERE yearMonth = :yearMonth")
    suspend fun get(yearMonth: String): MonthlyPlanEntity?

    @Query("SELECT * FROM monthly_plan WHERE yearMonth = :yearMonth")
    fun observe(yearMonth: String): Flow<MonthlyPlanEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MonthlyPlanEntity)

    @Query("SELECT * FROM monthly_plan")
    fun observeAll(): Flow<List<MonthlyPlanEntity>>

    @Query("SELECT * FROM monthly_plan")
    suspend fun getAll(): List<MonthlyPlanEntity>

    @Query("DELETE FROM monthly_plan")
    suspend fun clear()
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedule WHERE date = :date")
    suspend fun get(date: String): ScheduleEntity?

    @Query("SELECT * FROM schedule WHERE date = :date")
    fun observe(date: String): Flow<ScheduleEntity?>

    @Query("SELECT * FROM schedule WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeRange(from: String, to: String): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedule WHERE date BETWEEN :from AND :to ORDER BY date")
    suspend fun getRange(from: String, to: String): List<ScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ScheduleEntity)

    @Query("SELECT * FROM schedule")
    suspend fun getAll(): List<ScheduleEntity>

    @Query("DELETE FROM schedule")
    suspend fun clear()
}

@Dao
interface WorkSessionDao {
    @Query("SELECT * FROM work_session WHERE date = :date ORDER BY id DESC LIMIT 1")
    suspend fun getByDate(date: String): WorkSessionEntity?

    @Query("SELECT * FROM work_session WHERE date = :date ORDER BY id DESC LIMIT 1")
    fun observeByDate(date: String): Flow<WorkSessionEntity?>

    @Query("SELECT * FROM work_session WHERE date = :date ORDER BY id DESC LIMIT 1")
    fun observeToday(date: String): Flow<WorkSessionEntity?>

    @Query("SELECT * FROM work_session WHERE date BETWEEN :from AND :to ORDER BY date, id")
    fun observeRange(from: String, to: String): Flow<List<WorkSessionEntity>>

    @Query("SELECT * FROM work_session WHERE date BETWEEN :from AND :to ORDER BY date, id")
    suspend fun getRange(from: String, to: String): List<WorkSessionEntity>

    @Query("SELECT * FROM work_session WHERE status IN ('WORKING','PAUSED') ORDER BY date DESC LIMIT 1")
    suspend fun getActiveSession(): WorkSessionEntity?

    /** 所有进行中班次（跨午夜夜班 + 当天白班可能同时存在，需分别计提后再汇总）。 */
    @Query("SELECT * FROM work_session WHERE status IN ('WORKING','PAUSED') ORDER BY date DESC")
    suspend fun getActiveSessions(): List<WorkSessionEntity>

    @Query("SELECT * FROM work_session WHERE status IN ('WORKING','PAUSED') ORDER BY date DESC LIMIT 1")
    fun observeActiveSession(): Flow<WorkSessionEntity?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: WorkSessionEntity): Long

    @Update
    suspend fun update(entity: WorkSessionEntity)

    @Query("SELECT * FROM work_session ORDER BY date DESC")
    fun observeAll(): Flow<List<WorkSessionEntity>>

    @Query("SELECT * FROM work_session ORDER BY date DESC")
    suspend fun getAll(): List<WorkSessionEntity>

    @Query("DELETE FROM work_session")
    suspend fun clear()
}

@Dao
interface MonthlySettlementDao {
    @Query("SELECT * FROM monthly_settlement WHERE yearMonth = :yearMonth")
    suspend fun get(yearMonth: String): MonthlySettlementEntity?

    @Query("SELECT * FROM monthly_settlement WHERE yearMonth = :yearMonth")
    fun observe(yearMonth: String): Flow<MonthlySettlementEntity?>

    @Query("SELECT * FROM monthly_settlement ORDER BY yearMonth DESC")
    fun observeAll(): Flow<List<MonthlySettlementEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MonthlySettlementEntity)

    @Query("SELECT * FROM monthly_settlement ORDER BY yearMonth DESC")
    suspend fun getAll(): List<MonthlySettlementEntity>

    @Query("DELETE FROM monthly_settlement")
    suspend fun clear()
}

@Dao
interface CorrectionLogDao {
    @Insert
    suspend fun insert(entity: CorrectionLogEntity): Long

    @Query("SELECT * FROM correction_log ORDER BY correctedAt DESC")
    fun observeAll(): Flow<List<CorrectionLogEntity>>

    @Query("SELECT * FROM correction_log ORDER BY correctedAt DESC")
    suspend fun getAll(): List<CorrectionLogEntity>

    @Query("DELETE FROM correction_log")
    suspend fun clear()
}

@Dao
interface ConfigChangeLogDao {
    @Insert
    suspend fun insert(entity: ConfigChangeLogEntity): Long

    @Query("SELECT * FROM config_change_log ORDER BY changedAt DESC")
    fun observeAll(): Flow<List<ConfigChangeLogEntity>>

    @Query("DELETE FROM config_change_log")
    suspend fun clear()
}
