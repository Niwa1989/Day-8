package ru.finpulse.app
import android.Manifest
import android.os.*
import android.content.Intent
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import ru.finpulse.model.SettingsRepository
import ru.finpulse.ui.*
import ru.finpulse.dashboard.*
import ru.finpulse.transactions.*
import ru.finpulse.budgets.*
import ru.finpulse.analytics.*
import ru.finpulse.settings.*
@Serializable data object Dashboard
@Serializable data object Transactions
@Serializable data object Budgets
@Serializable data object Analytics
@Serializable data object SettingsRoute
@AndroidEntryPoint class MainActivity:FragmentActivity() {
 @Inject lateinit var settings:SettingsRepository
 private var unlocked by mutableStateOf(false)
 private var error by mutableStateOf("")
 private val notifications=registerForActivityResult(ActivityResultContracts.RequestPermission()){}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
  setContent{val dark by settings.dark.collectAsState(false);FinPulseTheme(dark){Surface(Modifier.fillMaxSize()){if(unlocked)BottomBarNavHost()else Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){Text("FinPulse",style=MaterialTheme.typography.headlineLarge);Text("Подтвердите вход биометрией или PIN-кодом устройства");Text(error);Button(onClick={authenticate()}){Text("Разблокировать")};TextButton(onClick={startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))}){Text("Настроить блокировку устройства")}}}}
 }
 }
 override fun onStart(){super.onStart();if(!unlocked)authenticate()}
 override fun onStop(){unlocked=false;super.onStop()}
 private fun authenticate(){
  val flags=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
  // На API 26-29 поддержка комбинаций отличается; используем системный credential fallback.
  val manager=getSystemService(android.app.KeyguardManager::class.java)
  if(!manager.isDeviceSecure){error="Сначала задайте PIN, пароль или графический ключ в настройках Android";return}
  if(Build.VERSION.SDK_INT<30){
   @Suppress("DEPRECATION") val intent=manager.createConfirmDeviceCredentialIntent("FinPulse","Подтвердите вход")
   legacyUnlock.launch(intent);return
  }
  val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback(){
   override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){unlocked=true;error="";if(Build.VERSION.SDK_INT>=33)notifications.launch(Manifest.permission.POST_NOTIFICATIONS)}
   override fun onAuthenticationError(code:Int,message:CharSequence){error=message.toString()}
  })
  prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("FinPulse").setSubtitle("Вход в приложение").setAllowedAuthenticators(flags).build())
 }
 private val legacyUnlock=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){if(it.resultCode==RESULT_OK){unlocked=true;error=""}}
}
@Composable fun BottomBarNavHost(){
 val nav=rememberNavController();val entry by nav.currentBackStackEntryAsState();var adding by remember{mutableStateOf(false)}
 Scaffold(bottomBar={NavigationBar{
  val routes=listOf("Главная" to Dashboard,"Операции" to Transactions,"Бюджеты" to Budgets,"Аналитика" to Analytics)
  routes.forEachIndexed{index,(label,route)->NavigationBarItem(selected=entry?.destination?.route==route::class.qualifiedName,onClick={when(index){0->nav.navigate(Dashboard){launchSingleTop=true};1->nav.navigate(Transactions){launchSingleTop=true};2->nav.navigate(Budgets){launchSingleTop=true};else->nav.navigate(Analytics){launchSingleTop=true}}},icon={Text(listOf("⌂","≡","₽","◔")[index])},label={Text(label)})}
 }}){padding->Box(Modifier.padding(padding)){NavHost(nav,startDestination=Dashboard){
  composable<Dashboard>{DashboardScreen(onAdd={adding=true;nav.navigate(Transactions){launchSingleTop=true}},onSettings={nav.navigate(SettingsRoute)})}
  composable<Transactions>{TransactionsListScreen(adding,{adding=false})}
  composable<Budgets>{BudgetsScreen()};composable<Analytics>{AnalyticsScreen()}
  composable<SettingsRoute>{Column{TextButton(onClick={nav.popBackStack()}){Text("Назад")};Box(Modifier.weight(1f)){SettingsScreen()}}}
 }}}
}
