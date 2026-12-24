package ru.finpulse.ui
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import ru.finpulse.model.*
@Composable fun FinPulseTheme(dark:Boolean,content:@Composable ()->Unit) { MaterialTheme(colorScheme=if(dark)darkColorScheme()else lightColorScheme(),content=content) }
@Composable fun AmountText(value:Long,currency:Currency) { Text("${Money.format(value)} ${currency.name}") }
@Composable fun CategoryIcon(category:Category) { Text(when(category.iconName){"transport"->"Т";else->category.title.take(1)}) }
@Composable fun Page(title:String,content:@Composable ColumnScope.()->Unit) {
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { Text(title,style=MaterialTheme.typography.headlineSmall);content() }
}
@Composable fun Field(label:String,value:String,onChange:(String)->Unit) { OutlinedTextField(value,onChange,label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=true) }
@Composable fun <T> Choice(label:String,values:List<T>,selected:T?,text:(T)->String,onSelect:(T)->Unit) {
 var expanded by remember { mutableStateOf(false) }
 Box { OutlinedButton(onClick={expanded=true}){Text("$label: ${selected?.let(text)?:"выбрать"}")}
 DropdownMenu(expanded,onDismissRequest={expanded=false}){values.forEach { item->DropdownMenuItem(text={Text(text(item))},onClick={onSelect(item);expanded=false}) }} }
}
@Composable fun NumPadView(value:String,onChange:(String)->Unit) {
 Column { Text(if(value.isEmpty())"0" else value,style=MaterialTheme.typography.headlineMedium)
 listOf(listOf("1","2","3"),listOf("4","5","6"),listOf("7","8","9"),listOf(",","0","⌫")).forEach { row->Row(Modifier.fillMaxWidth()){row.forEach{key->OutlinedButton(modifier=Modifier.weight(1f),onClick={if(key=="⌫")onChange(value.dropLast(1))else if(value.length<16 && (key!="," || ',' !in value && '.' !in value))onChange(value+key)}){Text(key)}}} }
}
}
open class FinanceViewModel(protected val repository:FinanceRepository):ViewModel() {
 val state=repository.snapshot.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),Snapshot())
 val message=MutableStateFlow("")
 fun action(block:suspend ()->Unit){viewModelScope.launch{try{block();message.value="Сохранено"}catch(e:Exception){if(e is kotlinx.coroutines.CancellationException)throw e;message.value=e.message?:"Ошибка"}}}
}
@Composable fun Message(vm:FinanceViewModel){val message by vm.message.collectAsState();if(message.isNotEmpty())Text(message)}
