package ru.finpulse.model
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.*
@Serializable enum class Currency { RUB, USD, EUR }
@Serializable enum class Kind { INCOME, EXPENSE, TRANSFER }
@Serializable enum class SyncStatus { SYNCED, PENDING, DELETED }
@Serializable data class Account(val id: String, val name: String, val opening: Long, val currency: Currency, val colorHex: String = "#466B56", val syncStatus: SyncStatus = SyncStatus.PENDING, val balance: Long = opening)
@Serializable data class Category(val id: String, val title: String, val type: Kind, val iconName: String = "circle", val colorHex: String = "#466B56")
@Serializable data class Transaction(val id: String, val accountId: String, val categoryId: String, val amount: Long, val type: Kind, val timestamp: Long, val note: String, val syncStatus: SyncStatus = SyncStatus.PENDING, val targetAccountId: String? = null)
@Serializable data class Budget(val id: String, val categoryId: String, val limitAmount: Long, val periodMonth: String, val notifyAtPercent: Int = 80, val currency: Currency = Currency.RUB, val syncStatus: SyncStatus = SyncStatus.PENDING)
@Serializable data class Snapshot(val accounts: List<Account> = emptyList(), val categories: List<Category> = emptyList(), val transactions: List<Transaction> = emptyList(), val budgets: List<Budget> = emptyList())
data class Query(val search: String = "", val account: String = "", val category: String = "")
data class Slice(val category: Category, val amount: Long)
data class Stats(val income: Long, val expense: Long, val slices: List<Slice>, val trend: List<Pair<String, Long>>)
interface FinanceRepository {
 val snapshot: Flow<Snapshot>
 suspend fun saveAccount(account: Account)
 suspend fun deleteAccount(id: String)
 suspend fun saveTransaction(transaction: Transaction)
 suspend fun deleteTransaction(id: String)
 suspend fun saveBudget(budget: Budget)
 suspend fun deleteBudget(id: String)
 suspend fun pending(): Snapshot
 suspend fun merge(remote: Snapshot, sent: Snapshot)
}
interface SettingsRepository {
 val dark: Flow<Boolean>
 suspend fun setDark(dark: Boolean)
}
interface SyncScheduler { fun enqueue() }
interface CloudSession {
 val status: Flow<String>
 suspend fun login(url: String, email: String, password: String, register: Boolean)
 suspend fun logout()
 fun sync()
}
object Money {
 fun parse(text: String): Long {
  require(Regex("[0-9]+([.,][0-9]{1,2})?").matches(text.trim())) { "Сумма: число с максимум двумя знаками после запятой" }
  return BigDecimal(text.trim().replace(',', '.')).movePointRight(2).longValueExact()
 }
 fun format(value: Long): String = BigDecimal.valueOf(value, 2).toPlainString()
}
fun Transaction.month(): String = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString().take(7)
fun Snapshot.balance(account: Account): Long = transactions.filter { it.syncStatus != SyncStatus.DELETED }.fold(account.opening) { total, t ->
 when { t.type == Kind.TRANSFER && t.targetAccountId == account.id -> Math.addExact(total, t.amount)
 t.accountId != account.id -> total
 t.type == Kind.INCOME -> Math.addExact(total, t.amount)
 else -> Math.subtractExact(total, t.amount) }
}
class CreateTransactionUseCase(private val repository: FinanceRepository) {
 suspend operator fun invoke(t: Transaction) { require(t.amount > 0) { "Сумма должна быть больше нуля" }; repository.saveTransaction(t) }
}
class GetBalanceSummaryUseCase {
 operator fun invoke(s: Snapshot): Map<Currency, Long> = s.accounts.filter { it.syncStatus != SyncStatus.DELETED }.groupBy { it.currency }.mapValues { (_, a) -> a.fold(0L) { sum, x -> Math.addExact(sum, s.balance(x)) } }
}
class FilterUseCase {
 operator fun invoke(rows: List<Transaction>, q: Query) = rows.filter { it.syncStatus != SyncStatus.DELETED && (q.account.isEmpty() || it.accountId == q.account) && (q.category.isEmpty() || it.categoryId == q.category) && it.note.contains(q.search, true) }.sortedByDescending { it.timestamp }
}
class CheckBudgetLimitUseCase {
 operator fun invoke(s: Snapshot, b: Budget): Pair<Long, Int> {
  val ids = s.accounts.filter { it.currency == b.currency }.map { it.id }.toSet()
  val spent = s.transactions.filter { it.syncStatus != SyncStatus.DELETED && it.type == Kind.EXPENSE && it.categoryId == b.categoryId && it.month() == b.periodMonth && it.accountId in ids }.fold(0L) { a, t -> Math.addExact(a, t.amount) }
  val level = if (spent >= b.limitAmount) 100 else if (BigDecimal.valueOf(spent).multiply(BigDecimal(100)) >= BigDecimal.valueOf(b.limitAmount).multiply(BigDecimal(b.notifyAtPercent))) b.notifyAtPercent else 0
  return spent to level
 }
}
class CalculateStatsUseCase {
 operator fun invoke(s: Snapshot, start: Long, endExclusive: Long, currency: Currency): Stats {
  val accounts=s.accounts.filter { it.currency == currency && it.syncStatus!=SyncStatus.DELETED }
  val ids=accounts.map { it.id }.toSet()
  val rows=s.transactions.filter { it.syncStatus != SyncStatus.DELETED && it.accountId in ids && it.timestamp >= start && it.timestamp < endExclusive && it.type != Kind.TRANSFER }
  fun total(kind: Kind) = rows.filter { it.type == kind }.fold(0L) { a,t -> Math.addExact(a,t.amount) }
  val slices=rows.filter { it.type == Kind.EXPENSE }.groupBy { it.categoryId }.mapNotNull { (id, list) -> s.categories.find { it.id == id }?.let { Slice(it, list.fold(0L) { a,t -> Math.addExact(a,t.amount) }) } }.sortedByDescending { it.amount }
  var remaining=accounts.fold(0L){total,a->Math.addExact(total,a.opening)}
  s.transactions.filter{it.syncStatus!=SyncStatus.DELETED&&it.accountId in ids&&it.type!=Kind.TRANSFER&&it.timestamp<start}.forEach{t->remaining=if(t.type==Kind.INCOME)Math.addExact(remaining,t.amount)else Math.subtractExact(remaining,t.amount)}
  val trend=rows.groupBy { it.month() }.toSortedMap().map { (month, list) ->
   list.forEach{t->remaining=if(t.type==Kind.INCOME)Math.addExact(remaining,t.amount)else Math.subtractExact(remaining,t.amount)}
   month to remaining
  }
  return Stats(total(Kind.INCOME),total(Kind.EXPENSE),slices,trend)
 }
}
class ExportCsvUseCase {
 operator fun invoke(s: Snapshot): String {
  fun quote(text: String) = "\"" + text.replace("\"", "\"\"") + "\""
  return "id,date,type,account,currency,category,amount,note\r\n" + s.transactions.filter { it.syncStatus != SyncStatus.DELETED }.joinToString("\r\n") { t ->
   val a=s.accounts.find { it.id == t.accountId }
   listOf(t.id,Instant.ofEpochMilli(t.timestamp).toString(),t.type.name,a?.name.orEmpty(),a?.currency?.name.orEmpty(),s.categories.find { it.id == t.categoryId }?.title.orEmpty(),Money.format(t.amount),t.note).joinToString(",") { quote(it) }
  }
 }
}


