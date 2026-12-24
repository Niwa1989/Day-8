package ru.finpulse.budgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.finpulse.model.*
import ru.finpulse.ui.*
@HiltViewModel class BudgetsViewModel @Inject constructor(repository:FinanceRepository):FinanceViewModel(repository) {
 fun save(b:Budget)=action{repository.saveBudget(b)}
 fun delete(id:String)=action{repository.deleteBudget(id)}
}
@Composable fun BudgetsScreen(vm:BudgetsViewModel=hiltViewModel()) {
 val s by vm.state.collectAsState();var create by remember{mutableStateOf(false)};var edit by remember{mutableStateOf<Budget?>(null)}
 Page("Бюджеты") {
  Button(onClick={edit=null;create=true}){Text("+ Лимит")};Message(vm)
  s.budgets.filter{it.syncStatus!=SyncStatus.DELETED}.sortedByDescending{it.periodMonth}.forEach{b->
   val (spent,level)=CheckBudgetLimitUseCase()(s,b)
   Text("${s.categories.find{it.id==b.categoryId}?.title} · ${b.periodMonth} · ${b.currency}")
   LinearProgressIndicator(progress={ (spent.toDouble()/b.limitAmount).coerceIn(0.0,1.0).toFloat() })
   Text("${Money.format(spent)} из ${Money.format(b.limitAmount)}; остаток ${Money.format(b.limitAmount-spent)}")
   if(level>0)Text(if(level==100)"Лимит достигнут или превышен" else "Достигнут порог ${b.notifyAtPercent}%")
   TextButton(onClick={edit=b;create=true}){Text("Изменить")};TextButton(onClick={vm.delete(b.id)}){Text("Удалить")}
  }
  if(s.budgets.none{it.syncStatus!=SyncStatus.DELETED})Text("Установите первый месячный лимит")
 }
 if(create)CreateBudgetDialog(s,edit,{create=false}){vm.save(it);create=false}
}
@Composable fun CreateBudgetDialog(s:Snapshot,edit:Budget?,dismiss:()->Unit,save:(Budget)->Unit) {
 var category by remember{mutableStateOf(edit?.categoryId?:s.categories.firstOrNull{it.type==Kind.EXPENSE}?.id.orEmpty())}
 var currency by remember{mutableStateOf(edit?.currency?:Currency.RUB)};var amount by remember{mutableStateOf(edit?.let{Money.format(it.limitAmount)}?:"")}
 var month by remember{mutableStateOf(edit?.periodMonth?:java.time.YearMonth.now().toString())};var threshold by remember{mutableStateOf((edit?.notifyAtPercent?:80).toString())};var error by remember{mutableStateOf("")}
 AlertDialog(onDismissRequest=dismiss,title={Text("Месячный лимит")},text={androidx.compose.foundation.layout.Column {
 Choice("Категория",s.categories.filter{it.type==Kind.EXPENSE}.map{it.id},category,{id->s.categories.find{it.id==id}?.title.orEmpty()}){category=it}
 Choice("Валюта",Currency.entries,currency,{it.name}){currency=it}
 Field("Сумма",amount){amount=it};Field("Месяц YYYY-MM",month){month=it};Field("Порог, %",threshold){threshold=it};Text(error)
 }},confirmButton={TextButton(onClick={try{val value=Money.parse(amount);require(value>0);java.time.YearMonth.parse(month);val percent=threshold.toInt();require(percent in 1..99);require(s.budgets.none{it.id!=edit?.id&&it.syncStatus!=SyncStatus.DELETED&&it.categoryId==category&&it.currency==currency&&it.periodMonth==month}){"Лимит уже существует"};save(Budget(edit?.id?:java.util.UUID.randomUUID().toString(),category,value,month,percent,currency))}catch(e:Exception){error=e.message?:"Проверьте поля"}}){Text("Сохранить")}},dismissButton={TextButton(onClick=dismiss){Text("Отмена")}})
}
