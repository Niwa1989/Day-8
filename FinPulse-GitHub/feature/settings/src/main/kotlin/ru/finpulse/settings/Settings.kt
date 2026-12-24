package ru.finpulse.settings
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.finpulse.model.*
import ru.finpulse.ui.*
@HiltViewModel class SettingsViewModel @Inject constructor(repository:FinanceRepository,val settings:SettingsRepository,val cloud:CloudSession):FinanceViewModel(repository) {
 fun save(a:Account)=action{repository.saveAccount(a)}
 fun delete(id:String)=action{repository.deleteAccount(id)}
 fun dark(value:Boolean)=action{settings.setDark(value)}
 fun auth(url:String,email:String,password:String,register:Boolean)=action{cloud.login(url,email,password,register)}
 fun logout()=action{cloud.logout()}
 fun export(context:Context,uri:android.net.Uri)=action{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(("\uFEFF"+ExportCsvUseCase()(state.value)).toByteArray(Charsets.UTF_8))}?:error("Не удалось открыть файл")}}
}
@Composable fun SettingsScreen(vm:SettingsViewModel=hiltViewModel()) {
 val s by vm.state.collectAsState();val dark by vm.settings.dark.collectAsState(false);val status by vm.cloud.status.collectAsState("Облако не подключено")
 var show by remember{mutableStateOf(false)};var edit by remember{mutableStateOf<Account?>(null)}
 val context=LocalContext.current;val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){uri->uri?.let{vm.export(context,it)}}
 Page("Настройки") {
  Text("Темная тема");Switch(dark,{vm.dark(it)})
  Text("Счета",style=MaterialTheme.typography.titleMedium)
  s.accounts.filter{it.syncStatus!=SyncStatus.DELETED}.forEach{a->Text("${a.name}: ${Money.format(a.balance)} ${a.currency}");TextButton(onClick={edit=a;show=true}){Text("Изменить")};TextButton(onClick={vm.delete(a.id)}){Text("Удалить")}}
  Button(onClick={edit=null;show=true}){Text("+ Счет")}
  Button(onClick={exporter.launch("finpulse.csv")}){Text("Экспорт CSV")}
  Text(status);AuthScreen{url,email,password,register->vm.auth(url,email,password,register)}
  OutlinedButton(onClick={vm.cloud.sync()}){Text("Синхронизировать")};TextButton(onClick={vm.logout()}){Text("Выйти из облака")};Message(vm)
 }
 if(show) {
  var name by remember{mutableStateOf(edit?.name.orEmpty())};var amount by remember{mutableStateOf(edit?.let{Money.format(it.opening)}?:"0")};var currency by remember{mutableStateOf(edit?.currency?:Currency.RUB)};var error by remember{mutableStateOf("")}
  AlertDialog(onDismissRequest={show=false},title={Text("Счет")},text={Column{Field("Название",name){name=it};Field("Начальный остаток",amount){amount=it};Choice("Валюта",Currency.entries,currency,{it.name}){currency=it};Text(error)}},confirmButton={TextButton(onClick={try{require(name.isNotBlank());val value=Money.parse(amount);vm.save(Account(edit?.id?:java.util.UUID.randomUUID().toString(),name,value,currency));show=false}catch(e:Exception){error=e.message?:"Проверьте поля"}}){Text("Сохранить")}},dismissButton={TextButton(onClick={show=false}){Text("Отмена")}})
 }
}
@Composable fun AuthScreen(login:(String,String,String,Boolean)->Unit) {
 var url by remember{mutableStateOf("http://10.0.2.2:8080/")};var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")}
 Field("Сервер",url){url=it};Field("Email",email){email=it}
 OutlinedTextField(password,{password=it},label={Text("Пароль")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
 TextButton(onClick={login(url,email,password,false);password=""}){Text("Войти")};TextButton(onClick={login(url,email,password,true);password=""}){Text("Зарегистрироваться")}
}
