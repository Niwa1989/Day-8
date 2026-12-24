package ru.finpulse.model
import org.junit.Assert.*
import org.junit.Test
class FinanceTest {
 private val a=Account("a","Карта",10000,Currency.RUB)
 private val c=Category("food","Продукты",Kind.EXPENSE)
 private fun t(id:String="t",amount:Long=1000,type:Kind=Kind.EXPENSE)=Transaction(id,"a","food",amount,type,java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),"Тест")
 @Test fun exactMoney(){assertEquals(123L,Money.parse("1,23"));assertEquals("1.23",Money.format(123))}
 @Test(expected=IllegalArgumentException::class) fun rejectFractionOfCent(){Money.parse("1.001")}
 @Test fun incomeExpenseAndDeletion(){val s=Snapshot(listOf(a),listOf(c),listOf(t(),t("i",2000,Kind.INCOME),t("d").copy(syncStatus=SyncStatus.DELETED)));assertEquals(11000L,s.balance(a))}
 @Test fun transferPreservesTotal(){val b=Account("b","Наличные",0,Currency.RUB);val s=Snapshot(listOf(a,b),listOf(c),listOf(t(type=Kind.TRANSFER).copy(targetAccountId="b")));assertEquals(9000L,s.balance(a));assertEquals(1000L,s.balance(b));assertEquals(10000L,GetBalanceSummaryUseCase()(s)[Currency.RUB])}
 @Test fun thresholds(){val b=Budget("b","food",10000,java.time.YearMonth.now().toString());val s=Snapshot(listOf(a),listOf(c),listOf(t(amount=8000)));assertEquals(80,CheckBudgetLimitUseCase()(s,b).second);assertEquals(100,CheckBudgetLimitUseCase()(s.copy(transactions=listOf(t(amount=10000))),b).second)}
 @Test fun currenciesNeverAddedTogether(){val b=Account("b","USD",200,Currency.USD);val sums=GetBalanceSummaryUseCase()(Snapshot(accounts=listOf(a,b)));assertEquals(10000L,sums[Currency.RUB]);assertEquals(200L,sums[Currency.USD])}
 @Test fun csvEscapesNotes(){val csv=ExportCsvUseCase()(Snapshot(listOf(a),listOf(c),listOf(t().copy(note="a,\"b\""))));assertTrue(csv.contains("\"a,\"\"b\"\"\""))}
 @Test fun analyticsExcludesTransfers(){val s=Snapshot(listOf(a),listOf(c),listOf(t(),t("x",5000,Kind.TRANSFER)));val stats=CalculateStatsUseCase()(s,0,Long.MAX_VALUE,Currency.RUB);assertEquals(1000L,stats.expense);assertEquals(1,stats.slices.size)}
}
