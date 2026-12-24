package ru.finpulse.transactions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.cachedIn
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import ru.finpulse.model.*
import ru.finpulse.ui.*
import java.time.*
import java.util.UUID
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel class TransactionsViewModel @Inject constructor(repository:FinanceRepository,pages:TransactionPages):FinanceViewModel(repository) {
 val query=MutableStateFlow(Query())
 val rows=query.flatMapLatest{pages.pages(it)}.cachedIn(viewModelScope)
 fun save(t:Transaction)=action{CreateTransactionUseCase(repository)(t)}
 fun delete(id:String)=action{repository.deleteTransaction(id)}
}
@Composable fun TransactionsListScreen(openAdd:Boolean=false,onOpened:()->Unit={},vm:TransactionsViewModel=hiltViewModel()) {
 val s by vm.state.collectAsState();val q by vm.query.collectAsState();val rows=vm.rows.collectAsLazyPagingItems()
 var adding by remember{mutableStateOf(false)};var edit by remember{mutableStateOf<Transaction?>(null)};var deleting by remember{mutableStateOf<Transaction?>(null)}
 LaunchedEffect(openAdd){if(openAdd){adding=true;onOpened()}}
 Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
  Text("Операции",style=MaterialTheme.typography.headlineSmall);Button(onClick={edit=null;adding=true}){Text("+ Добавить")}
  Field("Поиск по комментарию",q.search){vm.query.value=q.copy(search=it)}
  Row { Choice("Счет",listOf("")+s.accounts.filter{it.syncStatus!=SyncStatus.DELETED}.map{it.id},q.account,{id->s.accounts.find{it.id==id}?.name?:"Все"}){vm.query.value=q.copy(account=it)}
   Choice("Категория",listOf("")+s.categories.map{it.id},q.category,{id->s.categories.find{it.id==id}?.title?:"Все"}){vm.query.value=q.copy(category=it)} }
  Message(vm)
  if(rows.itemCount==0)Text("Операций пока нет")
  LazyColumn(Modifier.weight(1f)) { items(count=rows.itemCount,key={i->rows.peek(i)?.id?:"placeholder$i"}){i->rows[i]?.let{t->
   val date=Instant.ofEpochMilli(t.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
   val previous=if(i>0)rows.peek(i-1)?.let{Instant.ofEpochMilli(it.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()} else null
   if(date!=previous)Text(date.toString(),style=MaterialTheme.typography.titleMedium)
   ListItem(headlineContent={Text(s.categories.find{it.id==t.categoryId}?.title?:"Перевод")},supportingContent={Text("${s.accounts.find{it.id==t.accountId}?.name}: ${t.note}")},trailingContent={AmountText(t.amount,s.accounts.find{it.id==t.accountId}?.currency?:Currency.RUB)})
   Row{TextButton(onClick={edit=t;adding=true}){Text("Изменить")};TextButton(onClick={deleting=t}){Text("Удалить")}}
  }} }
 }
 if(adding)AddTransactionSheet(s,edit,onDismiss={adding=false},onSave={vm.save(it);adding=false})
 deleting?.let{t->AlertDialog(onDismissRequest={deleting=null},title={Text("Удалить операцию?")},text={Text("Баланс счета будет пересчитан")},confirmButton={TextButton(onClick={vm.delete(t.id);deleting=null}){Text("Удалить")}},dismissButton={TextButton(onClick={deleting=null}){Text("Отмена")}})}
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AddTransactionSheet(s:Snapshot,edit:Transaction?,onDismiss:()->Unit,onSave:(Transaction)->Unit) {
 var kind by remember{mutableStateOf(edit?.type?:Kind.EXPENSE)};var account by remember{mutableStateOf(edit?.accountId?:s.accounts.firstOrNull{it.syncStatus!=SyncStatus.DELETED}?.id.orEmpty())}
 var target by remember{mutableStateOf(edit?.targetAccountId.orEmpty())};var category by remember{mutableStateOf(edit?.categoryId?:s.categories.firstOrNull{it.type==kind}?.id.orEmpty())}
 var amount by remember{mutableStateOf(edit?.let{Money.format(it.amount)}?:"")};var note by remember{mutableStateOf(edit?.note.orEmpty())}
 var date by remember{mutableStateOf(edit?.let{Instant.ofEpochMilli(it.timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString()}?:LocalDate.now().toString())};var error by remember{mutableStateOf("")}
 ModalBottomSheet(onDismissRequest=onDismiss){Page(if(edit==null)"Новая операция" else "Изменить операцию") {
  Choice("Тип",Kind.entries,kind,{when(it){Kind.INCOME->"Доход";Kind.EXPENSE->"Расход";Kind.TRANSFER->"Перевод"}}){kind=it;category=s.categories.firstOrNull{c->c.type==it}?.id.orEmpty()}
  Choice("Счет",s.accounts.filter{it.syncStatus!=SyncStatus.DELETED}.map{it.id},account,{id->s.accounts.find{it.id==id}?.name.orEmpty()}){account=it}
  if(kind==Kind.TRANSFER)Choice("Получатель",s.accounts.filter{it.id!=account&&it.syncStatus!=SyncStatus.DELETED}.map{it.id},target,{id->s.accounts.find{it.id==id}?.name.orEmpty()}){target=it}
  else Choice("Категория",s.categories.filter{it.type==kind}.map{it.id},category,{id->s.categories.find{it.id==id}?.title.orEmpty()}){category=it}
  NumPadView(amount){amount=it};Field("Дата YYYY-MM-DD",date){date=it};Field("Комментарий",note){note=it};if(error.isNotEmpty())Text(error)
  Button(onClick={try{
   val value=Money.parse(amount);require(value>0){"Введите сумму больше нуля"};require(account.isNotEmpty()){"Добавьте счет в настройках"}
   if(kind==Kind.TRANSFER)require(target!=account&&s.accounts.find{it.id==target}?.currency==s.accounts.find{it.id==account}?.currency){"Выберите другой счет той же валюты"}
   val timestamp=if(edit!=null&&date==Instant.ofEpochMilli(edit.timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString())edit.timestamp else LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
   onSave(Transaction(edit?.id?:UUID.randomUUID().toString(),account,if(kind==Kind.TRANSFER)"" else category,value,kind,timestamp,note,targetAccountId=if(kind==Kind.TRANSFER)target else null))
  }catch(e:Exception){error=e.message?:"Проверьте поля"}}){Text("Сохранить")}
 }}
}
