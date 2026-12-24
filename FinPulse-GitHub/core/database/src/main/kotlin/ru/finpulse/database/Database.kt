package ru.finpulse.database
import android.content.Context
import androidx.room.*
import androidx.room.Query
import androidx.paging.PagingSource
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.map
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.*
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.*
import kotlinx.coroutines.flow.*
import ru.finpulse.model.*
import ru.finpulse.model.Transaction

@Entity(tableName="accounts") data class AccountRow(@PrimaryKey val id:String,val name:String,val opening:Long,val balance:Long,val currency:String,val colorHex:String,val syncStatus:String)
@Entity(tableName="categories") data class CategoryRow(@PrimaryKey val id:String,val title:String,val type:String,val iconName:String,val colorHex:String)
@Entity(tableName="transactions",indices=[Index("timestamp"),Index("accountId"),Index("categoryId")]) data class TransactionRow(@PrimaryKey val id:String,val accountId:String,val categoryId:String,val amount:Long,val type:String,val timestamp:Long,val note:String,val syncStatus:String,val targetAccountId:String?)
@Entity(tableName="budgets") data class BudgetRow(@PrimaryKey val id:String,val categoryId:String,val limitAmount:Long,val periodMonth:String,val notifyAtPercent:Int,val currency:String,val syncStatus:String)
@Dao interface AccountDao {
 @Query("SELECT * FROM accounts") fun observe():Flow<List<AccountRow>>
 @Query("SELECT * FROM accounts") suspend fun all():List<AccountRow>
 @Upsert suspend fun upsert(rows:List<AccountRow>)
}
@Dao interface CategoryDao {
 @Query("SELECT * FROM categories") fun observe():Flow<List<CategoryRow>>
 @Query("SELECT * FROM categories") suspend fun all():List<CategoryRow>
 @Upsert suspend fun upsert(rows:List<CategoryRow>)
}
@Dao interface TransactionDao {
 @Query("SELECT * FROM transactions") fun observe():Flow<List<TransactionRow>>
 @Query("SELECT * FROM transactions") suspend fun all():List<TransactionRow>
 @Upsert suspend fun upsert(rows:List<TransactionRow>)
 @Query("SELECT * FROM transactions WHERE syncStatus NOT IN ('DELETED','DELETED_ACK') AND (:account = '' OR accountId = :account) AND (:category = '' OR categoryId = :category) AND instr(lower(note), lower(:search)) > 0 ORDER BY timestamp DESC, id")
 fun paging(search:String,account:String,category:String):PagingSource<Int,TransactionRow>
}
@Dao interface BudgetDao {
 @Query("SELECT * FROM budgets") fun observe():Flow<List<BudgetRow>>
 @Query("SELECT * FROM budgets") suspend fun all():List<BudgetRow>
 @Upsert suspend fun upsert(rows:List<BudgetRow>)
}
@Database(entities=[AccountRow::class,CategoryRow::class,TransactionRow::class,BudgetRow::class],version=1,exportSchema=false)
abstract class FinPulseDatabase:RoomDatabase() {
 abstract fun accounts():AccountDao
 abstract fun categories():CategoryDao
 abstract fun transactions():TransactionDao
 abstract fun budgets():BudgetDao
}
fun AccountRow.model()=Account(id,name,opening,Currency.valueOf(currency),colorHex,if(syncStatus=="DELETED_ACK") SyncStatus.DELETED else SyncStatus.valueOf(syncStatus),balance)
fun Account.row()=AccountRow(id,name,opening,balance,currency.name,colorHex,syncStatus.name)
fun CategoryRow.model()=Category(id,title,Kind.valueOf(type),iconName,colorHex)
fun Category.row()=CategoryRow(id,title,type.name,iconName,colorHex)
fun TransactionRow.model()=Transaction(id,accountId,categoryId,amount,Kind.valueOf(type),timestamp,note,if(syncStatus=="DELETED_ACK") SyncStatus.DELETED else SyncStatus.valueOf(syncStatus),targetAccountId)
fun Transaction.row()=TransactionRow(id,accountId,categoryId,amount,type.name,timestamp,note,syncStatus.name,targetAccountId)
fun BudgetRow.model()=Budget(id,categoryId,limitAmount,periodMonth,notifyAtPercent,Currency.valueOf(currency),if(syncStatus=="DELETED_ACK") SyncStatus.DELETED else SyncStatus.valueOf(syncStatus))
fun Budget.row()=BudgetRow(id,categoryId,limitAmount,periodMonth,notifyAtPercent,currency.name,syncStatus.name)
private val Context.settings by preferencesDataStore("settings")
@Singleton class SettingsStore @Inject constructor(@ApplicationContext private val context:Context):SettingsRepository {
 override val dark=context.settings.data.map { it[booleanPreferencesKey("dark")] ?: false }
 override suspend fun setDark(dark:Boolean) { context.settings.edit { it[booleanPreferencesKey("dark")]=dark } }
}
@Singleton class RoomFinanceRepository @Inject constructor(private val db:FinPulseDatabase,private val scheduler:SyncScheduler):FinanceRepository {
 override val snapshot=combine(db.accounts().observe(),db.categories().observe(),db.transactions().observe(),db.budgets().observe()) { a,c,t,b -> Snapshot(a.map{it.model()},c.map{it.model()},t.map{it.model()},b.map{it.model()}) }
 private suspend fun read()=Snapshot(db.accounts().all().map{it.model()},db.categories().all().map{it.model()},db.transactions().all().map{it.model()},db.budgets().all().map{it.model()})
 suspend fun seed() { db.withTransaction {
  if(db.categories().all().isEmpty()) db.categories().upsert(listOf(Category("food","Продукты",Kind.EXPENSE,colorHex="#52846A"),Category("transport","Транспорт",Kind.EXPENSE,colorHex="#507C9E"),Category("home","Дом",Kind.EXPENSE,colorHex="#A77B4E"),Category("other","Прочее",Kind.EXPENSE,colorHex="#91719A"),Category("salary","Зарплата",Kind.INCOME),Category("gift","Подарки",Kind.INCOME)).map{it.row()})
 } }
 private suspend fun balances() {
  val s=read()
  db.accounts().upsert(s.accounts.filter { it.syncStatus!=SyncStatus.DELETED }.map { it.copy(balance=s.balance(it)).row() })
 }
 override suspend fun saveAccount(account:Account) {
  require(account.name.isNotBlank()) { "Укажите название счета" }
  db.withTransaction {
   val s=read();val old=s.accounts.find{it.id==account.id}
   require(old==null || old.currency==account.currency || s.transactions.none{it.syncStatus!=SyncStatus.DELETED && (it.accountId==account.id || it.targetAccountId==account.id)}) { "Нельзя менять валюту счета с операциями" }
   db.accounts().upsert(listOf(account.copy(name=account.name.trim(),syncStatus=SyncStatus.PENDING).row()));balances()
  };scheduler.enqueue()
 }
 override suspend fun deleteAccount(id:String) {
  db.withTransaction {
   val s=read(); require(s.transactions.none{it.syncStatus!=SyncStatus.DELETED && (it.accountId==id || it.targetAccountId==id)}) { "Сначала удалите операции счета" }
   s.accounts.find{it.id==id}?.let{db.accounts().upsert(listOf(it.copy(syncStatus=SyncStatus.DELETED).row()))}
  };scheduler.enqueue()
 }
 override suspend fun saveTransaction(transaction:Transaction) {
  require(transaction.amount>0) { "Сумма должна быть больше нуля" }
  db.withTransaction {
   val s=read();val a=s.accounts.find{it.id==transaction.accountId && it.syncStatus!=SyncStatus.DELETED} ?: error("Счет не найден")
   if(transaction.type==Kind.TRANSFER) {
    val target=s.accounts.find{it.id==transaction.targetAccountId && it.syncStatus!=SyncStatus.DELETED} ?: error("Выберите счет получателя")
    require(target.id!=a.id && target.currency==a.currency) { "Перевод возможен между разными счетами одной валюты" }
   } else require(s.categories.any{it.id==transaction.categoryId && it.type==transaction.type}) { "Категория не соответствует типу операции" }
   db.transactions().upsert(listOf(transaction.copy(syncStatus=SyncStatus.PENDING).row()));balances()
  };scheduler.enqueue()
 }
 override suspend fun deleteTransaction(id:String) {
  db.withTransaction { db.transactions().all().find{it.id==id}?.let { db.transactions().upsert(listOf(it.copy(syncStatus="DELETED")));balances() } };scheduler.enqueue()
 }
 override suspend fun saveBudget(budget:Budget) {
  require(budget.limitAmount>0 && budget.notifyAtPercent in 1..99) { "Проверьте лимит и порог" }
  java.time.YearMonth.parse(budget.periodMonth)
  db.withTransaction {
   val s=read(); require(s.categories.any{it.id==budget.categoryId && it.type==Kind.EXPENSE}) { "Нужна категория расходов" }
   require(s.budgets.none{it.id!=budget.id && it.syncStatus!=SyncStatus.DELETED && it.periodMonth==budget.periodMonth && it.categoryId==budget.categoryId && it.currency==budget.currency}) { "Лимит для этой категории уже есть" }
   db.budgets().upsert(listOf(budget.copy(syncStatus=SyncStatus.PENDING).row()))
  };scheduler.enqueue()
 }
 override suspend fun deleteBudget(id:String) { db.withTransaction { db.budgets().all().find{it.id==id}?.let{db.budgets().upsert(listOf(it.copy(syncStatus="DELETED")))} };scheduler.enqueue() }
 override suspend fun pending():Snapshot=db.withTransaction { Snapshot(
 db.accounts().all().filter{it.syncStatus in listOf("PENDING","DELETED")}.map{it.model()},
 db.categories().all().map{it.model()},
 db.transactions().all().filter{it.syncStatus in listOf("PENDING","DELETED")}.map{it.model()},
 db.budgets().all().filter{it.syncStatus in listOf("PENDING","DELETED")}.map{it.model()}) }
 override suspend fun merge(remote:Snapshot,sent:Snapshot) { db.withTransaction {
  val current=read()
  // Записи, изменённые во время HTTP-запроса, не затираются ответом сервера.
  val accounts=remote.accounts.filter{r->current.accounts.find{it.id==r.id}?.let{it.syncStatus==SyncStatus.SYNCED || it==sent.accounts.find{s->s.id==it.id}} ?: true}
  val transactions=remote.transactions.filter{r->current.transactions.find{it.id==r.id}?.let{it.syncStatus==SyncStatus.SYNCED || it==sent.transactions.find{s->s.id==it.id}} ?: true}
  val budgets=remote.budgets.filter{r->current.budgets.find{it.id==r.id}?.let{it.syncStatus==SyncStatus.SYNCED || it==sent.budgets.find{s->s.id==it.id}} ?: true}
  db.accounts().upsert(accounts.map{it.row().let{row->if(row.syncStatus=="DELETED")row.copy(syncStatus="DELETED_ACK")else row}});db.categories().upsert(remote.categories.map{it.row()});db.transactions().upsert(transactions.map{it.row().let{row->if(row.syncStatus=="DELETED")row.copy(syncStatus="DELETED_ACK")else row}});db.budgets().upsert(budgets.map{it.row().let{row->if(row.syncStatus=="DELETED")row.copy(syncStatus="DELETED_ACK")else row}});balances()
 } }
}
@Module @InstallIn(SingletonComponent::class) object DatabaseModule {
 @Provides @Singleton fun database(@ApplicationContext c:Context):FinPulseDatabase=Room.databaseBuilder(c,FinPulseDatabase::class.java,"finpulse.db").build()
 @Provides fun finance(r:RoomFinanceRepository):FinanceRepository=r
 @Provides fun settings(r:SettingsStore):SettingsRepository=r
}

@Singleton class RoomPages @Inject constructor(private val db:FinPulseDatabase):TransactionPages {
 override fun pages(query:ru.finpulse.model.Query)=Pager(PagingConfig(pageSize=50,enablePlaceholders=false)){db.transactions().paging(query.search,query.account,query.category)}.flow.map{data->data.map{it.model()}}
}
@Module @InstallIn(SingletonComponent::class) object PagesModule { @Provides fun pages(r:RoomPages):TransactionPages=r }

