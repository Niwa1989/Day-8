package ru.finpulse.analytics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.finpulse.model.*
import ru.finpulse.ui.*
import java.time.*
@HiltViewModel class AnalyticsViewModel @Inject constructor(repository:FinanceRepository):FinanceViewModel(repository)
@Composable fun AnalyticsScreen(vm:AnalyticsViewModel=hiltViewModel()) {
 val s by vm.state.collectAsState();var start by remember{mutableStateOf(LocalDate.now().withDayOfMonth(1).toString())};var end by remember{mutableStateOf(LocalDate.now().toString())};var currency by remember{mutableStateOf(Currency.RUB)}
 val stats=try{val a=LocalDate.parse(start);val b=LocalDate.parse(end);require(!b.isBefore(a));CalculateStatsUseCase()(s,a.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),b.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),currency)}catch(e:Exception){null}
 Page("Аналитика") {
  Row { TextButton(onClick={start=LocalDate.now().minusDays(6).toString();end=LocalDate.now().toString()}){Text("Неделя")};TextButton(onClick={start=LocalDate.now().withDayOfMonth(1).toString();end=LocalDate.now().toString()}){Text("Месяц")} }
  Field("С YYYY-MM-DD",start){start=it};Field("По YYYY-MM-DD включительно",end){end=it};Choice("Валюта",Currency.entries,currency,{it.name}){currency=it}
  if(stats==null)Text("Укажите корректный период") else {
   Text("Доход: ${Money.format(stats.income)} ${currency}");Text("Расход: ${Money.format(stats.expense)} ${currency}")
   PieChartCanvas(stats.slices)
   Text("Категории по убыванию расходов")
   stats.slices.forEach{Text("${it.category.title}: ${Money.format(it.amount)} ${currency}")}
   Text("Доходы и расходы по месяцам")
   s.transactions.filter{it.syncStatus!=SyncStatus.DELETED&&it.type!=Kind.TRANSFER&&s.accounts.find{a->a.id==it.accountId}?.currency==currency}.groupBy{it.month()}.toSortedMap().forEach{(m,rows)->Text("$m: +${Money.format(rows.filter{it.type==Kind.INCOME}.sumOf{it.amount})} / -${Money.format(rows.filter{it.type==Kind.EXPENSE}.sumOf{it.amount})}")}
   Text("Остаток к концу месяца в выбранном периоде")
   stats.trend.forEach{(m,v)->Text("$m: ${Money.format(v)} ${currency}")}
  }
 }
}
@Composable fun PieChartCanvas(slices:List<Slice>) {
 var selected by remember(slices){mutableStateOf<Int?>(null)}
 val sum=slices.sumOf{it.amount}.toDouble()
 if(sum<=0){Text("Нет расходов за период");return}
 Canvas(Modifier.fillMaxWidth().height(210.dp).pointerInput(slices){detectTapGestures{point->
  val dx=point.x-size.width/2;val dy=point.y-size.height/2
  val radius=minOf(size.width,size.height)/2f
  if(dx*dx+dy*dy>radius*radius){selected=null;return@detectTapGestures}
  val angle=((Math.toDegrees(kotlin.math.atan2(dy.toDouble(),dx.toDouble()))+90+360)%360)
  var running=0.0;selected=slices.indices.firstOrNull{i->running+=slices[i].amount/sum*360;angle<running}
 }}) {
  var angle=-90f;val diameter=minOf(size.width,size.height)
  slices.forEach{slice->val sweep=(slice.amount/sum*360).toFloat();drawArc(Color(android.graphics.Color.parseColor(slice.category.colorHex)),angle,sweep,true,topLeft=androidx.compose.ui.geometry.Offset((size.width-diameter)/2,(size.height-diameter)/2),size=androidx.compose.ui.geometry.Size(diameter,diameter));angle+=sweep}
 }
 selected?.let{i->Text("${slices[i].category.title}: ${String.format(java.util.Locale.ROOT,"%.1f",slices[i].amount/sum*100)}%")}
}
