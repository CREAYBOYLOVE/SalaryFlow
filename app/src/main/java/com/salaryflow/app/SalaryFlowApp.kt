package com.salaryflow.app

import android.app.Application
import android.content.Context
import com.salaryflow.app.data.db.AppDatabase
import com.salaryflow.app.data.repo.ConfigRepository
import com.salaryflow.app.data.repo.DataRepository
import com.salaryflow.app.data.repo.SettlementRepository
import com.salaryflow.app.data.repo.ShiftRepository
import java.time.LocalDateTime
import java.time.ZoneId

/** 轻量服务定位器：单进程应用，直接持有一个实例即可。 */
object ServiceLocator {
    lateinit var db: AppDatabase
        private set
    lateinit var shiftRepo: ShiftRepository
        private set
    lateinit var configRepo: ConfigRepository
        private set
    lateinit var settlementRepo: SettlementRepository
        private set
    lateinit var dataRepo: DataRepository
        private set

    fun init(context: Context) {
        if (::db.isInitialized) return
        db = AppDatabase.get(context)
        shiftRepo = ShiftRepository(db)
        configRepo = ConfigRepository(db)
        settlementRepo = SettlementRepository(db, shiftRepo)
        dataRepo = DataRepository(db)
    }

    fun now(): LocalDateTime = LocalDateTime.now(ZoneId.systemDefault())
}

class SalaryFlowApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
    }
}
