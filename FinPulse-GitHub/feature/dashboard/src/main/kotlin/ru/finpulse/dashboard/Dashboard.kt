package ru.finpulse.dashboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.finpulse.model.*
import ru.finpulse.ui.*
@HiltViewModel class DashboardViewModel @Inject constructor(repository:FinanceRepository):FinanceViewModel(repository)
@Composable fun DashboardScreen(onAdd:()->Unit,onSettings:()->Unit,vm:DashboardViewModel=hiltViewModel()) {
 val s by vm.state.collectAsState()
 Page("FinPulse") {
  Text("Баланс",style=MaterialTheme.typography.titleLarge)
  GetBalanceSummaryUseCase()(s).forEach{(c,a)->AmountText(a,c)}
  if(s.accounts.none{it.syncStatus!=SyncStatus.DELETED})Text("Добавьте счет в настройках, затем первую операцию")
  Button(onClick=onAdd){Text("+ Добавить операцию")};OutlinedButton(onClick=onSettings){Text("Настройки и счета")}
  Text("Расходы за ${java.time.YearMonth.now()}")
  Currency.entries.forEach{currency->val accounts=s.accounts.filter{it.currency==currency}.map{it.id};val sum=s.transactions.filter{it.syncStatus!=SyncStatus.DELETED&&it.type==Kind.EXPENSE&&it.accountId in accounts&&it.month()==java.time.YearMonth.now().toString()}.sumOf{it.amount};AmountText(sum,currency)}
  Text("Последние 5 операций",style=MaterialTheme.typography.titleMedium)
  s.transactions.filter{it.syncStatus!=SyncStatus.DELETED}.sortedByDescending{it.timestamp}.take(5).forEach{t->val a=s.accounts.find{it.id==t.accountId};Text("${s.categories.find{it.id==t.categoryId}?.title?:"Перевод"}: ${Money.format(t.amount)} ${a?.currency?:""}")}
 }
}
