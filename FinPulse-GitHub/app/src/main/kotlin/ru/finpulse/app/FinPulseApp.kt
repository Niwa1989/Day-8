package ru.finpulse.app
import android.app.Application
import androidx.work.Configuration
import androidx.work.*
import androidx.hilt.work.HiltWorkerFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.*
import ru.finpulse.database.RoomFinanceRepository
import ru.finpulse.network.*
import java.util.concurrent.TimeUnit
@HiltAndroidApp class FinPulseApp:Application(),Configuration.Provider {
 @Inject lateinit var workerFactory:HiltWorkerFactory
 @Inject lateinit var repository:RoomFinanceRepository
 override val workManagerConfiguration:Configuration get()=Configuration.Builder().setWorkerFactory(workerFactory).build()
 override fun onCreate(){super.onCreate();CoroutineScope(SupervisorJob()+Dispatchers.IO).launch{repository.seed()}
  WorkManager.getInstance(this).enqueueUniquePeriodicWork("budget-periodic",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<BudgetWorker>(15,TimeUnit.MINUTES).build())
  WorkManager.getInstance(this).enqueueUniquePeriodicWork("cloud-periodic",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<SyncWorker>(15,TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
 }
}
