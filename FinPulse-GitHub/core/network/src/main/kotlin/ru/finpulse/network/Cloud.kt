package ru.finpulse.network
import android.content.Context
import android.net.*
import android.security.keystore.*
import android.util.Base64
import androidx.work.*
import androidx.hilt.work.HiltWorker
import dagger.*
import dagger.assisted.*
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.*
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.*
import retrofit2.Retrofit
import retrofit2.http.*
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import ru.finpulse.model.*
@Serializable data class Credentials(val email:String,val password:String)
@Serializable data class AuthResponse(val token:String)
interface SyncApiService {
 @POST("auth/register") suspend fun register(@Body credentials:Credentials):AuthResponse
 @POST("auth/login") suspend fun login(@Body credentials:Credentials):AuthResponse
 @POST("sync") suspend fun sync(@Body data:Snapshot):Snapshot
}
@Singleton class TokenVault @Inject constructor(@ApplicationContext context:Context) {
 private val prefs=context.getSharedPreferences("cloud",Context.MODE_PRIVATE)
 private val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
 private fun key():javax.crypto.SecretKey {
  if(!store.containsAlias("finpulse_token")) KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("finpulse_token",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());generateKey() }
  return store.getKey("finpulse_token",null) as javax.crypto.SecretKey
 }
 fun save(token:String) {
  val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
  prefs.edit().putString("token",Base64.encodeToString(cipher.doFinal(token.toByteArray()),Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).apply()
 }
 fun token():String? { val value=prefs.getString("token",null)?:return null
  val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(prefs.getString("iv",null),Base64.NO_WRAP)))
  return String(cipher.doFinal(Base64.decode(value,Base64.NO_WRAP)))
 }
 var url:String
  get()=prefs.getString("url","http://10.0.2.2:8080/")!!
  set(value){prefs.edit().putString("url",value).apply()}
 var identity:String?
  get()=prefs.getString("identity",null)
  set(value){prefs.edit().putString("identity",value).apply()}
 fun clear(){prefs.edit().remove("token").remove("iv").apply()}
}
class AuthInterceptor(private val vault:TokenVault):Interceptor {
 override fun intercept(chain:Interceptor.Chain):Response {
  val token=vault.token();val request=chain.request().newBuilder()
  if(token!=null) request.header("Authorization","Bearer $token")
  return chain.proceed(request.build())
 }
}
@Singleton class NetworkMonitor @Inject constructor(@ApplicationContext context:Context) {
 private val connectivity=context.getSystemService(ConnectivityManager::class.java)
 val connected:Flow<Boolean> = kotlinx.coroutines.flow.callbackFlow {
  fun update(){trySend(connectivity.activeNetwork?.let{connectivity.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)}==true)}
  val callback=object:ConnectivityManager.NetworkCallback(){override fun onAvailable(network:Network){update()};override fun onLost(network:Network){update()}}
  connectivity.registerDefaultNetworkCallback(callback);update()
  awaitClose {connectivity.unregisterNetworkCallback(callback)}
 }
}
@Singleton class Cloud @Inject constructor(private val vault:TokenVault,@ApplicationContext private val context:Context):CloudSession {
 private val state=MutableStateFlow(if(vault.identity!=null) "Аккаунт: ${vault.identity}" else "Облако не подключено")
 override val status=state.asStateFlow()
 fun api():SyncApiService=Retrofit.Builder().baseUrl(vault.url).client(OkHttpClient.Builder().addInterceptor(AuthInterceptor(vault)).callTimeout(30,TimeUnit.SECONDS).build()).addConverterFactory(Json{ignoreUnknownKeys=true;encodeDefaults=true}.asConverterFactory("application/json".toMediaType())).build().create(SyncApiService::class.java)
 override suspend fun login(url:String,email:String,password:String,register:Boolean)=withContext(Dispatchers.IO) {
  require(password.length>=8 && email.contains('@')){"Укажите email и пароль от 8 символов"}
  val normalized=email.trim().lowercase()
  require(vault.identity==null || vault.identity==normalized){"На этой установке уже использован другой аккаунт. Для смены пользователя очистите данные приложения в настройках Android"}
  val parsed=url.toHttpUrlOrNull()?:error("Неверный адрес сервера")
  require(parsed.isHttps || parsed.host in listOf("10.0.2.2","localhost","127.0.0.1")){"Для удалённого сервера нужен HTTPS"}
  vault.url=if(url.endsWith('/'))url else "$url/"
  val credentials=Credentials(normalized,password)
  val answer=if(register)api().register(credentials)else api().login(credentials)
  vault.save(answer.token);vault.identity=normalized;state.value="Аккаунт: $normalized";sync()
 }
 override suspend fun logout(){vault.clear();state.value="Вы вышли из облака"}
 override fun sync(){WorkManager.getInstance(context).enqueueUniqueWork("cloud",ExistingWorkPolicy.APPEND_OR_REPLACE,OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build())}
 fun message(value:String){state.value=value}
 fun authorized()=vault.token()!=null
}
@HiltWorker class SyncWorker @AssistedInject constructor(@Assisted c:Context,@Assisted p:WorkerParameters,private val repository:FinanceRepository,private val cloud:Cloud):CoroutineWorker(c,p) {
 override suspend fun doWork():Result {
  if(!cloud.authorized())return Result.success()
  return try {val pending=repository.pending();val response=cloud.api().sync(pending);repository.merge(response,pending);cloud.message("Синхронизация завершена");Result.success()}
  catch(e:retrofit2.HttpException){cloud.message(if(e.code()==401)"Войдите в аккаунт повторно" else "Ошибка сервера: ${e.code()}");if(e.code()==401)Result.failure()else Result.retry()}
  catch(e:Exception){if(e is kotlinx.coroutines.CancellationException)throw e;cloud.message("Сеть недоступна, повторим позже");Result.retry()}
 }
}
@Singleton class Scheduler @Inject constructor(@ApplicationContext private val c:Context):SyncScheduler {
 override fun enqueue(){
  WorkManager.getInstance(c).enqueueUniqueWork("budgets",ExistingWorkPolicy.APPEND_OR_REPLACE,OneTimeWorkRequestBuilder<BudgetWorker>().build())
  WorkManager.getInstance(c).enqueueUniqueWork("cloud",ExistingWorkPolicy.APPEND_OR_REPLACE,OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
 }
}
@Module @InstallIn(SingletonComponent::class) object CloudModule {
 @Provides fun scheduler(s:Scheduler):SyncScheduler=s
 @Provides fun session(c:Cloud):CloudSession=c
}
