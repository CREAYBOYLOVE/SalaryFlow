package com.salaryflow.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase

/** ShiftRepository 依赖的最小数据库接口（便于 JVM 单元测试用内存假 DAO 替换）。 */
interface ShiftDb {
    fun salaryConfigDao(): SalaryConfigDao
    fun monthlyPlanDao(): MonthlyPlanDao
    fun scheduleDao(): ScheduleDao
    fun workSessionDao(): WorkSessionDao
    fun monthlySettlementDao(): MonthlySettlementDao
}

@Database(
    entities = [
        SalaryConfigEntity::class,
        MonthlyPlanEntity::class,
        ScheduleEntity::class,
        WorkSessionEntity::class,
        MonthlySettlementEntity::class,
        CorrectionLogEntity::class,
        ConfigChangeLogEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase(), ShiftDb {
    abstract override fun salaryConfigDao(): SalaryConfigDao
    abstract override fun monthlyPlanDao(): MonthlyPlanDao
    abstract override fun scheduleDao(): ScheduleDao
    abstract override fun workSessionDao(): WorkSessionDao
    abstract override fun monthlySettlementDao(): MonthlySettlementDao
    abstract fun correctionLogDao(): CorrectionLogDao
    abstract fun configChangeLogDao(): ConfigChangeLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "salaryflow.db",
                )
                    .addMigrations(object : Migration(2, 3) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            db.execSQL("DROP INDEX index_work_session_date")
                            db.execSQL("CREATE UNIQUE INDEX index_work_session_date_actualStartMs ON work_session(date, actualStartMs)")
                        }
                    })
                    .build().also { instance = it }
            }
    }
}
