package ru.finpulse.network
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.*
import androidx.hilt.work.HiltWorker
import dagger.assisted.*
import kotlinx.coroutines.flow.first
import ru.finpulse.model.*
@HiltWorker class BudgetWorker @AssistedInject constructor(@Assisted c:Context,@Assisted p:WorkerParameters,private val repository:FinanceRepository):CoroutineWorker(c,p) {
 override suspend fun doWork():Result {
  val manager=applicationContext.getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("budgets","Лимиты бюджета",NotificationManager.IMPORTANCE_DEFAULT))
  if(Build.VERSION.SDK_INT>=33 && applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return Result.success()
  val s=repository.snapshot.first();val prefs=applicationContext.getSharedPreferences("alerts",Context.MODE_PRIVATE)
  for(b in s.budgets.filter{it.syncStatus!=SyncStatus.DELETED && it.periodMonth==java.time.YearMonth.now().toString()}) {
   val (spent,level)=CheckBudgetLimitUseCase()(s,b)
   // Отдельная отметка на каждый порог. Повторные фоновые проверки не дублируют уведомление.
   for(threshold in listOf(b.notifyAtPercent,100).filter{it<=level}) {
    val key="${b.id}:${b.periodMonth}:${b.limitAmount}:$threshold"
    if(prefs.getBoolean(key,false))continue
    val category=s.categories.find{it.id==b.categoryId}?.title.orEmpty()
    val intent=applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)
    val pending=intent?.let{PendingIntent.getActivity(applicationContext,0,it,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)}
    val notification=Notification.Builder(applicationContext,"budgets").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Бюджет: $category, $threshold%").setContentText("Потрачено ${Money.format(spent)} ${b.currency}").setContentIntent(pending).setAutoCancel(true).build()
    manager.notify(key.hashCode(),notification);prefs.edit().putBoolean(key,true).apply()
   }
  }
  return Result.success()
 }
}
