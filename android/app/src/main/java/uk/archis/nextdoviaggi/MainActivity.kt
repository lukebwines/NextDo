package uk.archis.nextdoviaggi

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class MainActivity : ComponentActivity() {
    private var eleganceStyle by mutableStateOf(false)
    private val Navy get() = if(eleganceStyle) Color(0xFF101619) else Color(0xFF0B1726)
    private val Panel get() = if(eleganceStyle) Color(0xFF20282B) else Color(0xFF172B3D)
    private val Teal get() = if(eleganceStyle) Color(0xFF68C9BC) else Color(0xFF69E0D2)
    private val Sand get() = if(eleganceStyle) Color(0xFFE8DCC6) else Color(0xFFFFD49A)
    private val Muted get() = if(eleganceStyle) Color(0xFFB7C3C1) else Color(0xFFADC1D2)
    private val White get() = if(eleganceStyle) Color(0xFFF6F2E9) else Color(0xFFF3F8FC)
    private lateinit var vault: Vault
    private var locked by mutableStateOf(true)
    private var area by mutableStateOf(NextDoArea.HOME)
    private var personalAppearance by mutableStateOf<JSONObject?>(null)
    private var appearanceError by mutableStateOf("")
    private var privateAgenda by mutableStateOf<List<JSONObject>?>(null)
    private var privateSection by mutableStateOf("")
    private var privateEditor by mutableStateOf<JSONObject?>(null)
    private var showCreateMenu by mutableStateOf(false)
    private var workCreateKind by mutableStateOf<String?>(null)
    private var workCreateDay by mutableStateOf("")
    private fun openWorkCreate(kind:String,day:String=""){
        if(locked||workBusy||workAgenda?.canCreate!=true)return
        workError="";workCreateDay=day;workCreateKind=kind;showCreateMenu=false
    }
    private var workEdit by mutableStateOf<JSONObject?>(null)
    private var workCompleted by mutableStateOf<List<WorkItem>?>(null)
    private var privateProblem by mutableStateOf("")
    private var privateAlertsEnabled by mutableStateOf(false)
    private var openPersonalNotice by mutableStateOf(false)
    private fun togglePrivateAlerts(){
        val cfg=connection
        val s=session
        if(privateAlertsEnabled){
            PrivateAlerts.disable(this);privateAlertsEnabled=false
            if(cfg!=null&&s.isNotBlank())task({TravelApi(cfg.str("url")).obj("/private-alerts/disable",s,JSONObject())}){}
        }else{
            if(!WorkAlerts.permission(this)){if(android.os.Build.VERSION.SDK_INT>=33)notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);return}
            if(cfg==null||s.isBlank())return
            task({
                val r=TravelApi(cfg.str("url")).obj("/private-alerts/enable",s,JSONObject())
                PrivateAlerts.enable(this,cfg.str("url"),r.str("token"),r.optDouble("expires").toLong())
            }){privateAlertsEnabled=PrivateAlerts.enabled(this)}
        }
    }
    private fun refreshPrivateAgenda(){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank())return
        task({TravelApi(cfg.getString("url")).obj("/items",s).arr("items")}){privateAgenda=it;privateProblem="";PrivateAlerts.kick(this)}
    }
    private fun savePrivateItem(id:String,body:JSONObject){persistPrivateItem(id,body,false)}
    private fun reschedulePrivateItem(id:String,body:JSONObject){persistPrivateItem(id,body,true)}
    private fun persistPrivateItem(id:String,body:JSONObject,quick:Boolean){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank())return
        task({
            val api=TravelApi(cfg.getString("url"))
            api.obj("/items"+(if(id.isBlank())"" else "/"+segment(id))+(if(quick)"/reschedule" else ""),s,body)
            try {
                api.obj("/items",s).arr("items")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }){
            privateEditor=null
            privateAgenda=it
            privateProblem=if(it==null) "Impegno salvato. Aggiorna per ricaricare l’elenco." else ""
            PrivateAlerts.kick(this)
        }
    }
    private fun snoozePrivateItem(id:String,minutes:Int){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank()||id.isBlank())return
        task({
            val api=TravelApi(cfg.getString("url"))
            api.obj("/items/"+segment(id)+"/snooze",s,JSONObject().put("minutes",minutes))
            api.obj("/items",s).arr("items")
        }){privateAgenda=it;privateProblem="";PrivateAlerts.kick(this)}
    }
    private fun deletePrivateItem(id:String){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank()||id.isBlank())return
        task({
            val api=TravelApi(cfg.getString("url"))
            api.obj("/items/"+segment(id)+"/delete",s,JSONObject())
            api.obj("/items",s).arr("items")
        }){privateAgenda=it;privateProblem="";PrivateAlerts.kick(this)}
    }
    private data class AttachmentTarget(val owner:String,val itemId:String,val title:String,val expires:Long)
    private var attachmentTarget by mutableStateOf<AttachmentTarget?>(null)
    private var pendingAttachment by mutableStateOf<Uri?>(null)
    private var itemAttachments by mutableStateOf<JSONObject?>(null)
    private var attachmentMessage by mutableStateOf("")
    private var reopenAttachmentEditor by mutableStateOf(false)

    private val privateAttachmentPicker=registerForActivityResult(ActivityResultContracts.GetContent()){uri->
        pendingAttachment=uri
        reopenAttachmentEditor=uri!=null
        if(uri==null)attachmentTarget=null
    }

    private fun choosePrivateAttachment(item:JSONObject){
        val cfg=connection?:return
        attachmentTarget=AttachmentTarget(timelineOwner(cfg),item.str("id"),item.str("title"),
            android.os.SystemClock.elapsedRealtime()+5*60*1000)
        pendingAttachment=null
        privateAttachmentPicker.launch("*/*")
    }

    private fun matchingAttachment(item:JSONObject,cfg:JSONObject):Boolean {
        val target=attachmentTarget?:return false
        return target.owner==timelineOwner(cfg)&&target.itemId==item.str("id")&&target.title==item.str("title")&&
            android.os.SystemClock.elapsedRealtime()<target.expires
    }

    private fun updatePrivateAttachment(itemId:String,action:(TravelApi,String,String)->Unit){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank()||busy)return
        val path="/items/"+segment(itemId)+"/attachments"
        task({
            val api=TravelApi(cfg.str("url"))
            action(api,s,path)
            api.obj(path,s)
        }){itemAttachments=it}
    }

    private fun uploadPrivateAttachment(item:JSONObject){
        val uri=pendingAttachment?:return
        val cfg=connection?:return
        if(!matchingAttachment(item,cfg))return
        updatePrivateAttachment(item.str("id")){api,s,path->
            val name=contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                ?.use{if(it.moveToFirst())it.getString(0) else null}?:error("Nome del file non disponibile")
            val bytes=contentResolver.openInputStream(uri)?.use{readLimited(it,5*1024*1024)}
                ?:error("File non disponibile")
            api.call(path,s,upload=TravelUpload(name,bytes))
            // The upload succeeded even if reloading the list requires another attempt.
            withContextOnMainAfterUpload(uri)
        }
    }

    private fun withContextOnMainAfterUpload(uri:Uri){
        runOnUiThread {
            if(pendingAttachment==uri){pendingAttachment=null;attachmentTarget=null;attachmentMessage="Allegato caricato"}
        }
    }

    private fun openPrivateAttachment(itemId:String,attachment:JSONObject?,preview:Boolean){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank()||busy)return
        val path="/items/"+segment(itemId)+"/attachments/"+(attachment?.str("id")?:"export")
        val name=attachment?.str("name")?:"allegati-nextdo.zip"
        val mime=attachment?.str("mime")?:"application/zip"
        if(preview){
            task({
                val bytes=TravelApi(cfg.str("url")).call(path,s)
                val page=renderPage(bytes,0)
                Triple(bytes,page.first,page.second)
            }){(bytes,count,image)->pdf=bytes;pdfName=name;pdfMessage="";pageCount=count;pageBitmap=image}
        }else{
            task({
                val bytes=TravelApi(cfg.str("url")).call(path+"?download=true",s)
                PdfExport.downloadFile(this,name,mime,bytes)
            }){attachmentMessage="File salvato in Download/NextDo"}
        }
    }

    @Composable private fun PrivateAttachments(item:JSONObject){
        val id=item.str("id")
        var deleting by remember(id){mutableStateOf<JSONObject?>(null)}
        val metadata=itemAttachments
        val enabled=!busy
        Text("Allegati",style=MaterialTheme.typography.titleMedium)
        if(attachmentMessage.isNotBlank())Text(attachmentMessage)
        if(metadata!=null){
            val format=java.text.NumberFormat.getNumberInstance(java.util.Locale.ITALIAN).apply{maximumFractionDigits=1}
            val used=format.format(metadata.optLong("used")/(1024.0*1024))
            val limit=format.format(metadata.optLong("limit")/(1024.0*1024))
            Text("$used di $limit MB utilizzati nell’Area Personale",style=MaterialTheme.typography.bodySmall)
            for(attachment in metadata.arr("items")){
                Text(attachment.str("name"),fontWeight=FontWeight.SemiBold)
                if(attachment.str("mime")=="application/pdf"){
                    OutlinedButton(onClick={openPrivateAttachment(id,attachment,true)},enabled=enabled){Text("Apri PDF")}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    TextButton(onClick={openPrivateAttachment(id,attachment,false)},enabled=enabled){Text("Scarica")}
                    TextButton(onClick={deleting=attachment},enabled=enabled){Text("Elimina")}
                }
            }
            if(metadata.arr("items").isNotEmpty())
                TextButton(onClick={openPrivateAttachment(id,null,false)},enabled=enabled){Text("Esporta allegati ZIP")}
        }
        OutlinedButton(onClick={updatePrivateAttachment(id){_,_,_->}},enabled=enabled){Text("Aggiorna allegati")}
        OutlinedButton(onClick={choosePrivateAttachment(item)},enabled=enabled){Text("Scegli file")}
        if(pendingAttachment!=null&&connection?.let{matchingAttachment(item,it)}==true){
            Button(onClick={uploadPrivateAttachment(item)},enabled=enabled){Text("Carica file selezionato")}
        }
        deleting?.let{attachment->
            AlertDialog(onDismissRequest={deleting=null},title={Text("Eliminare l’allegato?")},
                text={Text(attachment.str("name"))},
                confirmButton={TextButton(onClick={
                    deleting=null
                    updatePrivateAttachment(id){api,s,path->api.call(path+"/"+attachment.str("id"),s,delete=true)}
                },enabled=enabled){Text("Elimina")}},
                dismissButton={TextButton(onClick={deleting=null}){Text("Annulla")}})
        }
    }

    private var appearancePhoto by mutableStateOf<Uri?>(null)
    private var appearancePhotoOwner=""
    private val appearancePicker=registerForActivityResult(ActivityResultContracts.GetContent()){uri->
        appearancePhoto=uri
    }
    private fun chooseAppearancePhoto(){
        val cfg=connection?:return
        if(locked||session.isBlank()||busy)return
        appearancePhotoOwner=timelineOwner(cfg);appearancePhoto=null
        appearancePicker.launch("image/*")
    }
    private fun savePersonalAppearance(body:JSONObject){
        val cfg=connection?:return
        val s=session
        if(locked||s.isBlank())return
        task({TravelApi(cfg.getString("url")).obj("/appearance",s,body)}){personalAppearance=it;appearanceError=""}
    }
    private fun uploadAppearancePhoto(){
        val cfg=connection?:return
        val uri=appearancePhoto?:return
        val s=session
        if(locked||s.isBlank()||appearancePhotoOwner!=timelineOwner(cfg))return
        task({
            val raw=contentResolver.openInputStream(uri)?.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(8192)
                var count=input.read(buffer)
                while(count!=-1){require(out.size()+count<=5*1024*1024){"Foto oltre 5 MB"};out.write(buffer,0,count);count=input.read(buffer)}
                out.toByteArray()
            }?:error("Fotografia non disponibile")
            TravelApi(cfg.getString("url")).obj("/appearance/photo",s,JSONObject().put("image",Base64.encodeToString(raw,Base64.NO_WRAP)))
        }){personalAppearance=it;appearancePhoto=null;appearancePhotoOwner="";appearanceError=""}
    }
    private var workFilter by mutableStateOf("all")
    private var allowWorkScreenshots by mutableStateOf(true)
    private var allowPersonalScreenshots by mutableStateOf(true)
    private var allowTravelScreenshots by mutableStateOf(false)
    private var foreground by mutableStateOf(false)
    private fun updateCaptureProtection(){
        val allowed=foreground&&!locked&&android.os.Build.VERSION.SDK_INT>=33&&when(area){
            NextDoArea.HOME,NextDoArea.WORK -> allowWorkScreenshots
            NextDoArea.PERSONAL -> allowPersonalScreenshots
            NextDoArea.TRIPS -> allowTravelScreenshots
            NextDoArea.SETTINGS -> false
        }
        if(allowed)window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private var workConnection by mutableStateOf<JSONObject?>(null)
    private var workAgenda by mutableStateOf<WorkAgenda?>(null)
    private var workDetail by mutableStateOf<JSONObject?>(null)
    private var workError by mutableStateOf("")
    private var workBusy by mutableStateOf(false)
    private var alertsEnabled by mutableStateOf(false)
    private var alarmOptions by mutableStateOf(AlarmOptions())
    private var fullScreenAllowed by mutableStateOf(false)
    private var exactAlarmAllowed by mutableStateOf(false)
    private val ringtonePicker=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        if(result.resultCode==RESULT_OK){
            @Suppress("DEPRECATION")
            val uri=result.data?.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if(uri!=null&&uri.scheme=="content")saveAlarmOptions(alarmOptions.copy(sound="custom",custom=uri.toString()))
        }
    }
    private var alertPermission by mutableStateOf(false)
    private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ alertPermission=WorkAlerts.permission(this) }
    private var availableUpdate by mutableStateOf<TravelUpdate?>(null)
    private var updateBusy by mutableStateOf(false)
    private var updateMessage by mutableStateOf("")
    private var showUpdateNotes by mutableStateOf(false)
    private fun checkUpdates(manual: Boolean = false) {
        if (updateBusy) return
        updateBusy = true; updateMessage = ""
        lifecycleScope.launch {
            try {
                availableUpdate = withContext(Dispatchers.IO) { AppUpdates.check(this@MainActivity) }
                if (manual && availableUpdate == null) updateMessage = "Nessun aggiornamento disponibile"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (manual) updateMessage = "Impossibile verificare gli aggiornamenti. Riprova con una connessione Internet."
            } finally { updateBusy = false }
        }
    }
    private fun installUpdate() {
        val update = availableUpdate ?: return
        if (updateBusy) return
        if (!packageManager.canRequestPackageInstalls()) {
            updateMessage = "Autorizza NextDo a installare app da questa fonte, poi torna qui e riprova."
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + packageName)))
            } catch (_: Exception) {
                updateMessage = "Apri Impostazioni Android e autorizza l’installazione da NextDo."
            }
            return
        }
        updateBusy = true; updateMessage = ""
        lifecycleScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { AppUpdates.download(this@MainActivity, update) }
                val uri = FileProvider.getUriForFile(this@MainActivity, packageName + ".updates", apk)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { updateMessage = e.message?.take(200) ?: "Aggiornamento non riuscito" }
            finally { updateBusy = false }
        }
    }
    private var authenticating by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf("")
    private var connection by mutableStateOf<JSONObject?>(null)
    private var session by mutableStateOf("")
    private var travelAuthState by mutableStateOf(TravelAuthState.PIN_REQUIRED)
    private var trips by mutableStateOf<List<JSONObject>>(emptyList())
    private var current by mutableStateOf<TripPackage?>(null)
    private var pendingZip by mutableStateOf<Uri?>(null)
    private var zipScope = ""
    private var editor by mutableStateOf<TravelEditor?>(null)
    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) pendingZip = uri
    }
    private var offline by mutableStateOf(false)
    private var offlineMeta by mutableStateOf<JSONObject?>(null)
    private var offlineSyncBusy by mutableStateOf(false)
    private var offlineSyncStatus by mutableStateOf("")
    private var offlineOpenedStamp by mutableStateOf("")
    private var offlineLastChecked by mutableStateOf("")
    private val offlineGuard=Any()
    private var offlineSyncGeneration=0
    private fun readOfflineMeta(cfg:JSONObject?):JSONObject? {
        if(cfg==null)return null
        return synchronized(offlineGuard){
            if(vault.exists(OFFLINE_FILE)) OfflineSnapshot.decode(vault.read(OFFLINE_FILE),timelineOwner(cfg)).meta
            else if(vault.exists("offline_meta")&&vault.exists("offline")) JSONObject(String(vault.read("offline_meta"),Charsets.UTF_8))
            else null
        }
    }
    private fun clearOfflineFiles(){
        synchronized(offlineGuard){
            vault.remove(OFFLINE_FILE);vault.remove("offline");vault.remove("offline_meta")
        }
    }
    private var section by mutableStateOf("Home")
    // Only retain the picker URI, not the raw history, across the normal app lock.
    private var timelineFile by mutableStateOf<Uri?>(null)
    private var timelineTrip = ""
    private var timelineScope = ""
    private val timelinePicker=registerForActivityResult(ActivityResultContracts.GetContent()){uri->
        timelineFile=uri
    }
    private fun timelineOwner(cfg:JSONObject)=java.security.MessageDigest.getInstance("SHA-256")
        .digest((cfg.str("url")+"\n"+cfg.str("token")).toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}

    private var selectedDay by mutableStateOf("")
    private var pdf by mutableStateOf<ByteArray?>(null)
    private var pdfName by mutableStateOf("")
    private var pdfMessage by mutableStateOf("")
    private var pageCount by mutableStateOf(0)
    private var pageBitmap by mutableStateOf<Bitmap?>(null)
    @Volatile private var epoch = 0
    private var authCancel: CancellationSignal? = null
    private val authHandler = Handler(Looper.getMainLooper())
    private val autoLock = Runnable { lockLocal() }
    private val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    private data class ResumeResult(val token:String="",val trips:List<JSONObject> = emptyList(),val error:String="",val authState:TravelAuthState=TravelAuthState.PIN_REQUIRED)
    private fun resumeServer(cfg:JSONObject):ResumeResult {
        val remembered=cfg.optString("remember_token")
        if(remembered.isBlank()) return ResumeResult()
        return try {
            val api=TravelApi(cfg.getString("url"))
            val response=try {
                api.obj("/resume",cfg.getString("token"),JSONObject().put("remember_token",remembered))
            } catch(e:TravelHttpException) {
                val state=resumeFailure(e.status,e.detail)
                return ResumeResult(error=when(state){
                    TravelAuthState.PIN_REQUIRED -> "L’autorizzazione del telefono deve essere confermata di nuovo."
                    TravelAuthState.REPAIR_REQUIRED -> "Dispositivo scaduto o non più autorizzato. Associalo nuovamente dal Web."
                    else -> "Connessione automatica non riuscita. Riprova senza reinserire il PIN."
                },authState=state)
            }
            val s=response.getString("session_token")
            ResumeResult(s,api.trips(s),authState=TravelAuthState.CONNECTED)
        } catch(e:Exception) {
            ResumeResult(error="Connessione automatica non riuscita. Verifica la rete e riprova.",authState=TravelAuthState.RETRY)
        }
    }
    private fun retryServer() {
        val cfg=connection ?: return
        task({resumeServer(cfg)}) { r -> session=r.token;trips=r.trips;error=r.error;travelAuthState=r.authState }
    }
    private data class DeviceUnlockData(val cfg:JSONObject?,val meta:JSONObject?,val resumed:ResumeResult,val work:JSONObject?,val offlineProblem:String="")
    private fun finishDeviceUnlock() {
        task({
            val cfg = if (vault.exists("connection")) JSONObject(String(vault.read("connection"), Charsets.UTF_8)) else null
            val metaResult=runCatching{readOfflineMeta(cfg)}
            val meta=metaResult.getOrNull()
            val work=if(vault.exists("work_connection")) JSONObject(String(vault.read("work_connection"),Charsets.UTF_8)) else null
            DeviceUnlockData(cfg,meta,if(cfg!=null)resumeServer(cfg) else ResumeResult(),work,if(metaResult.isFailure)"Copia offline non leggibile. Nessun file è stato cancellato; scarica una nuova copia." else "")
        }) { (cfg, meta, resumed, work, offlineProblem) ->
            workConnection=work
            offlineSyncStatus=offlineProblem
            connection = cfg; offlineMeta = meta; locked = false; session=resumed.token; trips=resumed.trips; error=resumed.error;travelAuthState=resumed.authState
            updateCaptureProtection()
            authHandler.removeCallbacks(autoLock)
            authHandler.postDelayed(autoLock, 300_000L)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openPersonalNotice=intent.getBooleanExtra("personal_notice",false)
        java.io.File(cacheDir,"receipt-capture").deleteRecursively()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        window.isNavigationBarContrastEnforced = false
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if(android.os.Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false)
        allowWorkScreenshots=getPreferences(MODE_PRIVATE).getBoolean("allow_work_screenshots",true)
        allowPersonalScreenshots=getPreferences(MODE_PRIVATE).getBoolean("allow_personal_screenshots",true)
        allowTravelScreenshots=getPreferences(MODE_PRIVATE).getBoolean("allow_travel_screenshots",false)
        vault = Vault(this)
        checkUpdates()
        WorkAlerts.channels(this)
        refreshAlertStatus()
        // Any leftovers from an interrupted PDF render are local and deleted on startup.
        cacheDir.listFiles()?.filter { it.name.startsWith("travel-pdf-") }?.forEach { it.delete() }
        PdfExport.cleanup(this)
        eleganceStyle=getPreferences(MODE_PRIVATE).getBoolean("elegance_dynamic_style",false)
        setContent {
            val scheme = if(eleganceStyle) darkColorScheme(primary = Teal, onPrimary = Navy, background = Navy, surface = Panel,
                onSurface = White, onBackground = White, secondary = Sand, onSecondary = Navy, surfaceVariant = Color(0xFF283335), onSurfaceVariant = Muted, outline = Color(0xFF536261), outlineVariant = Color(0xFF364343))
                else darkColorScheme(primary = Teal, onPrimary = Navy, background = Navy, surface = Panel,
                onSurface = White, onBackground = White, secondary = Sand, onSurfaceVariant = Muted)
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = Navy) { App() }
            }
        }
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        if(intent.getBooleanExtra("personal_notice",false))openPersonalNotice=true
    }
    override fun onResume() {
        super.onResume()
        foreground=true;updateCaptureProtection()
        refreshAlertStatus()
        if(alertsEnabled)WorkAlerts.kick(this)
        privateAlertsEnabled=PrivateAlerts.enabled(this)
        if(privateAlertsEnabled)PrivateAlerts.kick(this)
    }
    private fun refreshAlertStatus(){
        alertPermission=WorkAlerts.permission(this)
        alertsEnabled=WorkAlerts.enabled(this)
        alarmOptions=CriticalAlarm.options(this)
        fullScreenAllowed=CriticalAlarm.fullScreenAllowed(this)
        exactAlarmAllowed=CriticalAlarm.exactAllowed(this)
    }
    private fun saveAlarmOptions(o:AlarmOptions){CriticalAlarm.save(this,o);alarmOptions=o}
    private fun alarmSettings(action:String){try{startActivity(Intent(action,Uri.parse("package:"+packageName)))}catch(_:Exception){workError="Impostazione non disponibile su questo dispositivo."}}
    override fun onPause(){
        foreground=false;updateCaptureProtection()
        super.onPause()
    }
    override fun onStop() {
        super.onStop()
        if (!authenticating) lockLocal()
    }
    private fun lockLocal() {
        synchronized(offlineGuard){epoch++}
        offlineSyncGeneration++;offlineSyncBusy=false;offlineSyncStatus="";offlineOpenedStamp="";offlineLastChecked=""
        authHandler.removeCallbacks(autoLock)
        val pending = authCancel
        authCancel = null
        authenticating = false
        pending?.cancel()
        locked = true; busy = false; connection = null; session = ""; trips = emptyList();travelAuthState=TravelAuthState.PIN_REQUIRED
        personalAppearance=null;appearanceError="";privateAgenda=null;privateSection="";privateProblem="";privateEditor=null;itemAttachments=null;attachmentMessage="";showCreateMenu=false;workCreateKind=null;workEdit=null;workCompleted=null
        workConnection=null;workAgenda=null;workDetail=null;workError="";workBusy=false
        editor = null; current = null; offlineMeta = null; offline = false; pendingExpenses=emptyList();queueProblem=""; closePdf(); error = ""
        section = "Home"; area=NextDoArea.HOME;workFilter="all";updateCaptureProtection()
    }
    private fun deviceUnlock() {
        if (authenticating || busy) return
        val bm = getSystemService(BiometricManager::class.java)
        when (bm.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                error = "Configura un’impronta digitale o il blocco schermo nelle impostazioni del telefono."
                return
            }
            else -> { error = "Autenticazione sicura non disponibile. Controlla il blocco schermo."; return }
        }
        val signal = CancellationSignal()
        authCancel = signal
        authenticating = true
        error = ""
        val prompt = BiometricPrompt.Builder(this)
            .setTitle("NextDo")
            .setSubtitle("Sblocca l’applicazione")
            .setDescription("Usa l’impronta digitale o il metodo di blocco del telefono.")
            .setAllowedAuthenticators(authenticators)
            .setConfirmationRequired(false)
            .build()
        try {
            prompt.authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (authCancel !== signal) return
                    authCancel = null
                    authenticating = false
                    finishDeviceUnlock()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (authCancel !== signal) return
                    authCancel = null
                    authenticating = false
                    error = if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED) "Sblocco annullato" else errString.toString()
                }
                override fun onAuthenticationFailed() {
                    // The system prompt remains open; never unlock on a failed match.
                }
            })
        } catch (e: Exception) {
            authCancel = null; authenticating = false
            error = "Impossibile avviare l’autenticazione Android"
        }
    }
    override fun onDestroy() {
        clearReceipt()
        lockLocal()
        super.onDestroy()
    }
    private fun <T> task(work: () -> T, done: (T) -> Unit) {
        if (busy) return
        val started = epoch
        busy = true; error = ""
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { work() }
                if (started == epoch) done(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (started == epoch) error = when(e) {
                    is android.security.keystore.UserNotAuthenticatedException -> "Autenticazione telefono scaduta. Blocca e sblocca l’app."
                    else -> e.message?.take(250) ?: "Operazione non riuscita"
                }
            } finally { if (started == epoch) busy = false }
        }
    }
    private fun connect(base: String, code: String, replacing:Boolean=false) {
        if(offlineSyncBusy)return
        task({
            val a = TravelApi(base)
            val r = a.obj("/pair", data = JSONObject().put("code", code.trim()).put("label", "Android " + android.os.Build.MODEL.take(60)))
            val cfg = JSONObject().put("url", base.trim()).put("token", r.getString("device_token"))
            if(replacing){PrivateAlerts.disable(this);clearOfflineFiles()}
            vault.write("connection", cfg.toString().toByteArray())
            cfg
        }) { connection = it;travelAuthState=TravelAuthState.PIN_REQUIRED;if(replacing){offlineMeta=null;pendingZip=null;zipScope="";timelineFile=null;timelineScope="";timelineTrip=""} }
    }
    private fun unlockServer(pin: String) {
        val cfg = connection ?: return
        task({
            val api = TravelApi(cfg.getString("url"))
            val response = api.obj("/unlock", cfg.getString("token"), JSONObject().put("pin", pin).put("remember",true))
            val s = response.getString("session_token")
            val updated=JSONObject(cfg.toString())
            val remembered=response.optString("remember_token")
            if(remembered.isNotBlank()) {
                updated.put("remember_token",remembered)
                vault.write("connection",updated.toString().toByteArray())
            }
            Triple(s, api.trips(s),updated)
        }) { (s, list, updated) -> connection=updated;session = s; trips = list; offline = false;travelAuthState=TravelAuthState.CONNECTED }
    }
    private fun canEdit() = !locked && !offline && session.isNotBlank() && current?.revision?.let { it >= 0 } == true
    private fun importZip() {
        val uri = pendingZip ?: return
        val cfg = connection ?: return
        val s = session
        if(s.isBlank() || zipScope != timelineOwner(cfg)) return
        task({
            val bytes = contentResolver.openInputStream(uri)?.use { readLimited(it, 32 * 1024 * 1024) }
                ?: error("Impossibile leggere lo ZIP")
            val api = TravelApi(cfg.getString("url"))
            val result = api.importZip(s, bytes)
            Pair(result.getString("id"), api.trips(s))
        }) { (_, list) -> pendingZip=null; trips=list }
    }
    private fun submitEditor(e: TravelEditor, values: JSONObject) {
        if(e.kind=="expense"&&offline){queueOfflineExpense(e,values);return}
        val cfg = connection ?: return
        val s = session
        if(s.isBlank() || offline || locked) return
        if(e.kind == "new") {
            task({
                val api=TravelApi(cfg.getString("url"))
                api.obj("/trips",s,values)
                api.trips(s)
            }) { list -> trips=list; editor=null }
        } else {
            val t=current ?: return
            if(t.revision != e.revision || t.id != e.tripId) { error="Ricarica il viaggio";return }
            val payload=JSONObject().put("revision",e.revision).put("kind",e.kind).put("fields",values)
            if(e.kind=="booking"){
                values.remove("_template_id")?.let{payload.put("template_id",it)}
                values.remove("_specific_fields")?.let{payload.put("specific_fields",it)}
            }
            e.target.keys().forEach { k -> payload.put(k,e.target.get(k)) }
            task({
                val api=TravelApi(cfg.getString("url"))
                val r=api.obj("/trips/"+segment(t.id)+"/edit",s,payload)
                TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates"))) to api.trips(s)
            }) { (updated,list) -> current=updated;trips=list;editor=null }
        }
    }
    private fun edit(kind:String, data:JSONObject, target:JSONObject=JSONObject()) {
        val t=current ?: return
        if(!canEdit()&&!(kind=="expense"&&offline&&!locked&&!target.has("index")))return
        if(kind!="booking"){
            val choices=if(kind=="expense")mapOf(
                "status" to listOf("Da verificare" to "Da verificare","Pagata" to "Pagata","Da sostenere" to "Da sostenere"),
                "booking_id" to (listOf("" to "Nessuna")+t.bookings.map{it.str("id") to it.str("title")}),
                "doc" to (listOf("" to "Nessuna")+documentMap(t).map{it.key to it.value})
            )else emptyMap()
            editor=TravelEditor(kind,t.id,t.revision,data,target,choices=choices);return
        }
        val cfg=connection?:return;val s=session
        task({
            try{bookingCatalog(TravelApi(cfg.str("url")).obj("/booking-templates",s).optJSONArray("templates"))}
            catch(e:TravelHttpException){if(e.status==404)emptyList() else throw e}
        }){catalog->
            if(current?.id==t.id){current=current?.copy(templates=catalog);editor=TravelEditor(kind,t.id,t.revision,data,target,catalog)}
        }
    }
    private fun selectTrip(id: String) {
        val cfg = connection ?: return
        val s = session
        task({
            val r = TravelApi(cfg.getString("url")).obj("/trips/" + segment(id), s)
            TripPackage(r.getJSONObject("manifest"), r.optJSONObject("state") ?: JSONObject(), emptyMap(), r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }) { openTrip(it, false) }
    }
    private fun openTrip(t: TripPackage, cached: Boolean) {
        area=NextDoArea.TRIPS; current = t; offline = cached; section = "Home"; updateCaptureProtection()
        loadExpenseQueue(t.id)
        val cfg=connection
        if(receiptTarget!=null&&(cfg==null||receiptTarget?.first!=timelineOwner(cfg)||receiptTarget?.second!=t.id||receiptTarget?.third?.first!=t.revision))clearReceipt()
        selectedDay = t.days.firstOrNull { it.str("date") >= LocalDate.now().toString() }?.str("date")
            ?: t.days.firstOrNull()?.str("date").orEmpty()
    }
    private fun syncOffline(id:String,manual:Boolean=false,replace:Boolean=false) {
        val cfg=connection?:return
        val s=session
        if(locked||!foreground||s.isBlank()||busy||offlineSyncBusy||editor!=null||pdf!=null)return
        val previous=offlineMeta
        if(!manual&&previous?.str("id")!=id)return
        if(previous!=null&&previous.str("id")!=id&&!replace)return
        val owner=timelineOwner(cfg)
        val started=epoch;val generation=++offlineSyncGeneration
        offlineSyncBusy=true;offlineSyncStatus="Controllo aggiornamenti…"
        lifecycleScope.launch {
            try {
                val result=withContext(Dispatchers.IO){
                    val api=TravelApi(cfg.str("url"))
                    if(!manual){
                        val remote=api.obj("/trips/"+segment(id)+"/offline-state?include_catalog=true",s)
                        require(remote.str("id")==id&&remote.optInt("revision",-1)>=0){"Versione server non valida"}
                        if(!requiresOfflineDownload(previous?.str("snapshot").orEmpty(),remote.str("snapshot")))return@withContext null
                    }
                    val downloaded=OfflineSnapshot.download(api,s,id,owner,requireVersion=!manual)
                    val encoded=downloaded.encode()
                    synchronized(offlineGuard){
                        // Reject a late result after app lock, logout or a new device association.
                        require(started==epoch){"Sessione locale scaduta"}
                        val storedCfg=JSONObject(String(vault.read("connection"),Charsets.UTF_8))
                        require(timelineOwner(storedCfg)==owner){"Associazione cambiata"}
                        // Archive and metadata are one encrypted AtomicFile, never two independent writes.
                        vault.write(OFFLINE_FILE,encoded)
                        // Keep legacy files until the new atomic write has fully succeeded.
                        vault.remove("offline");vault.remove("offline_meta")
                    }
                    downloaded.meta
                }
                if(started==epoch&&generation==offlineSyncGeneration&&!locked&&session==s){
                    if(result!=null)offlineMeta=result
                    offlineLastChecked=java.time.OffsetDateTime.now().toString()
                    offlineSyncStatus=if((result?:previous)?.str("snapshot").orEmpty().isBlank())"Copia salvata; controllo versione non supportato dal server" else "Copia aggiornata"
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(started==epoch&&generation==offlineSyncGeneration&&!locked){
                    offlineSyncStatus=when(e){
                        is TravelHttpException->if(e.status==401)"Autorizzazione scaduta: riconnetti NextDo. Copia precedente conservata." else "Controllo non riuscito (HTTP ${e.status}). Copia precedente conservata."
                        else->"Aggiornamento non riuscito. L’eventuale copia precedente è conservata."
                    }
                }
            }finally{if(started==epoch&&generation==offlineSyncGeneration)offlineSyncBusy=false}
        }
    }
    private fun downloadTrip(replace:Boolean=false) {
        val t=current?:return
        syncOffline(t.id,manual=true,replace=replace)
    }
    private fun openOffline() {
        val cfg=connection?:return
        val legacySaved=offlineMeta?.str("saved").orEmpty()
        task({
            val (modern,raw)=synchronized(offlineGuard){
                if(vault.exists(OFFLINE_FILE))true to vault.read(OFFLINE_FILE) else false to vault.read("offline")
            }
            if(modern){
                val snapshot=OfflineSnapshot.decode(raw,timelineOwner(cfg))
                snapshot.trip() to snapshot.meta.str("saved")
            }else TripPackage.parse(raw) to legacySaved
        }) { (trip,saved) -> offlineOpenedStamp=saved;openTrip(trip,true) }
    }
    private fun forget() {
        if(offlineSyncBusy)return
        PrivateAlerts.disable(this);privateAlertsEnabled=false
        timelineFile=null;timelineTrip="";timelineScope=""
        pendingZip=null;zipScope="";clearReceipt();pendingExpenses=emptyList();attachmentTarget=null;pendingAttachment=null;reopenAttachmentEditor=false
        task({ synchronized(offlineGuard){vault.clear()} }) { lockLocal() }
    }
    private fun viewPdf(name: String) {
        val t = current ?: return
        val cfg = connection
        val s = session
        val cached = offline
        task({
            val bytes = if(cached) t.docs[name] ?: error("PDF non disponibile offline") else {
                require(cfg != null && s.isNotBlank()) { "Sblocca NextDo" }
                TravelApi(cfg.getString("url")).call("/trips/" + segment(t.id) + "/documents/" + segment(name), s)
            }
            val image = renderPage(bytes, 0)
            Triple(bytes, image.first, image.second)
        }) { (bytes, count, bmp) -> pdf = bytes; pdfName = name; pdfMessage = ""; pageCount = count; pageBitmap = bmp }
    }
    private fun renderPage(bytes: ByteArray, index: Int): Pair<Int,Bitmap> {
        val tmp = File.createTempFile("travel-pdf-", ".pdf", cacheDir)
        try {
            tmp.writeBytes(bytes)
            val fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            tmp.delete()
            PdfRenderer(fd).use { renderer ->
                require(index in 0 until renderer.pageCount)
                renderer.openPage(index).use { p ->
                    val scale = minOf(2200f / p.width, 3000f / p.height, 4.0f)
                    val bmp = Bitmap.createBitmap(maxOf(1,(p.width*scale).toInt()), maxOf(1,(p.height*scale).toInt()), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return renderer.pageCount to bmp
                }
            }
        } finally { tmp.delete() }
    }
    private fun exportPdf(action: String) {
        val bytes = pdf ?: return
        val name = pdfName
        if (locked || busy) return
        pdfMessage = ""
        if (action == "download") {
            task({ PdfExport.download(this, name, bytes) }) { pdfMessage = "PDF salvato in Download/NextDo." }
        } else {
            task({ PdfExport.externalCopy(this, name, bytes) }) { uri ->
                try {
                    val intent = if (action == "share") Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                    else Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                    intent.clipData = android.content.ClipData.newRawUri("PDF", uri)
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(intent, if (action == "share") "Condividi PDF" else "Apri PDF con"))
                } catch (_: Exception) { error = "Nessuna applicazione compatibile disponibile." }
            }
        }
    }
    private fun launchExternal(url:String,maps:Boolean=false){
        try {
            val intent=Intent(Intent.ACTION_VIEW,Uri.parse(url))
            if(maps)try{startActivity(Intent(intent).setPackage("com.google.android.apps.maps"));return}catch(_:Exception){}
            startActivity(intent)
        }catch(_:Exception){error="Applicazione esterna non disponibile"}
    }
    private fun openAssistant(){
        if(locked)return
        val w=workConnection;val travel=connection;val token=session
        if(w==null&&(travel==null||token.isBlank())){error="Collega NextDo online; il link Work si imposta sul web.";return}
        task({
            if(w!=null)TravelApi(w.str("url")).obj("/work/assistant-link",w.str("token"))
            else TravelApi(travel!!.str("url")).obj("/assistant-link",token)
        }){result->
            val link=result.str("url")
            if(link.isBlank()){error="Configura la conversazione ChatGPT Work nelle Impostazioni web di NextDo.";return@task}
            val uri=Uri.parse(link)
            if(uri.scheme=="https"&&uri.encodedAuthority=="chatgpt.com"&&uri.query==null&&uri.fragment==null)launchExternal(link)
            else error="Collegamento ChatGPT non valido"
        }
    }
    private fun mapQuery(b:JSONObject):String {
        val lat = b.optDouble("lat"); val lon = b.optDouble("lon")
        return when {
            lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 -> "$lat,$lon"
            b.str("address").isNotBlank() -> b.str("address")
            else -> b.str("place")
        }
    }
    private fun navigate(b:JSONObject,directions:Boolean=false){
        val q=mapQuery(b);val explicit=b.str("map")
        val url=when {
            q.isNotBlank()&&directions -> "https://www.google.com/maps/dir/?api=1&destination="+Uri.encode(q)+"&dir_action=navigate"
            q.isNotBlank() -> "https://www.google.com/maps/search/?api=1&query="+Uri.encode(q)
            !directions&&explicit.startsWith("https://") -> explicit
            else -> return
        }
        launchExternal(url,q.isNotBlank())
    }
    @Composable private fun MapActions(b:JSONObject){
        if(mapQuery(b).isNotBlank()||b.str("map").startsWith("https://"))Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={navigate(b)}){Text("Apri in Maps")}
            if(mapQuery(b).isNotBlank())TextButton(onClick={navigate(b,true)}){Text("Naviga")}
        }
    }
    private fun closePdf() { pdf = null; pdfName = ""; pageBitmap = null; pageCount = 0; pdfMessage = "" }

    private fun <T> workTask(run:()->T,done:(T)->Unit){
        if(locked||workBusy)return
        val started=epoch
        workBusy=true;workError=""
        lifecycleScope.launch {
            try {
                val value=withContext(Dispatchers.IO){run()}
                if(started==epoch&&!locked)done(value)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(started==epoch&&!locked){workAgenda=null;workCompleted=null;workDetail=null;workError=e.message?.take(200)?:"Connessione professionale non riuscita"}}
            finally{if(started==epoch)workBusy=false}
        }
    }
    private fun pairWork(url:String,code:String){
        workTask({
            val cfg=WorkApi(url).pair(code)
            vault.write("work_connection",cfg.toString().toByteArray())
            cfg
        }){workConnection=it;workAgenda=null;refreshAlertStatus()}
    }
    private fun refreshWork(includeCompleted:Boolean=false){
        val cfg=workConnection?:return
        val reloadArchive=includeCompleted && workCompleted!=null
        workTask({
            val api=WorkApi(cfg.getString("url"))
            val token=cfg.getString("token")
            api.agenda(token) to if(reloadArchive) api.agenda(token,completed=true).items else null
        }){(open,completed)->
            workAgenda=open
            if(reloadArchive && area==NextDoArea.WORK)workCompleted=completed
        }
    }
    private fun refreshWorkCompleted(){
        val cfg=workConnection?:return
        workTask({WorkApi(cfg.getString("url")).agenda(cfg.getString("token"),completed=true).items}){workCompleted=it}
    }
    private fun changeWork(change:(WorkApi,String)->Unit){
        val cfg=workConnection?:return
        val reloadArchive=workCompleted!=null
        workTask({
            val api=WorkApi(cfg.getString("url"))
            val token=cfg.getString("token")
            change(api,token)
            try {
                api.agenda(token) to if(reloadArchive) api.agenda(token,completed=true).items else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }){result->
            workEdit=null;workDetail=null
            workAgenda=result?.first;workCompleted=result?.second
            if(result==null)workError="Modifica salvata. Aggiorna per ricaricare l’agenda."
            WorkAlerts.kick(this)
        }
    }
    private fun createWork(body:JSONObject){
        val cfg=workConnection?:return
        workTask({
            val api=WorkApi(cfg.getString("url"))
            val token=cfg.getString("token")
            api.create(token,body)
            try {
                api.agenda(token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }){
            workCreateKind=null
            workAgenda=it
            if(it==null)workError="Impegno salvato. Aggiorna per ricaricare l’agenda."
            WorkAlerts.kick(this)
        }
    }
    private fun ackWork(id:Long,revision:String){
        val cfg=workConnection?:return
        workTask({
            val api=WorkApi(cfg.getString("url"))
            api.acknowledge(cfg.getString("token"),id,revision)
            WorkAlerts.kick(this)
            api.agenda(cfg.getString("token"))
        }){workAgenda=it}
    }
    private fun reviewWork(detail:JSONObject,action:String){
        val cfg=workConnection?:return
        if(workBusy)return
        workTask({
            val api=WorkApi(cfg.getString("url"))
            api.review(cfg.getString("token"),detail.getLong("id"),detail.str("revision"),action)
            WorkAlerts.kick(this)
            api.agenda(cfg.getString("token"))
        }){workAgenda=it;workDetail=null}
    }
    private fun loadWorkDetail(id:Long){
        val cfg=workConnection?:return
        workTask({WorkApi(cfg.getString("url")).detail(cfg.getString("token"),id)}){if(area==NextDoArea.WORK||area==NextDoArea.HOME)workDetail=it}
    }
    private fun disconnectWork(){
        val cfg=workConnection?:return
        workTask({
            WorkAlerts.disable(this)
            val revoked=try{WorkApi(cfg.getString("url")).revoke(cfg.getString("token"));true}catch(_:Exception){false}
            vault.remove("work_connection")
            revoked
        }){revoked->workConnection=null;workAgenda=null;workCompleted=null;workDetail=null;refreshAlertStatus();workError=if(revoked)"" else "Dati locali rimossi. Revoca il dispositivo anche dal web."}
    }
    private fun openArea(next:NextDoArea) {
        if(locked || busy) return
        privateEditor=null;showCreateMenu=false;workCreateKind=null;workEdit=null;workCompleted=null
        closePdf(); current=null; editor=null; offline=false; section="Home"; error=""
        area=next
        if(next!=NextDoArea.PERSONAL)privateSection=""
        if(next==NextDoArea.WORK)workFilter="all"
        workDetail=null;updateCaptureProtection()
    }
    private fun backArea() {
        if(busy)return
        when {
            pdf!=null -> closePdf()
            current!=null && section!="Home" -> {section="Home"}
            current!=null -> openArea(NextDoArea.TRIPS)
            area==NextDoArea.TRIPS -> openArea(NextDoArea.PERSONAL)
            area==NextDoArea.PERSONAL&&privateSection.isNotBlank() -> {privateSection=""}
            area!=NextDoArea.HOME -> openArea(NextDoArea.HOME)
        }
    }
    @Composable private fun App() {
        // Only while the app is unlocked and visible; never introduce a background travel credential.
        LaunchedEffect(locked,foreground,session,offlineMeta?.str("id"),area){
            if(!locked&&foreground&&offlineMeta!=null&&connection!=null){
                while(true){
                    if(!busy&&!offlineSyncBusy&&editor==null&&pdf==null){
                        val id=offlineMeta?.str("id").orEmpty()
                        if(session.isNotBlank()&&current!=null&&pendingExpenses.isNotEmpty())current?.let{syncExpenseQueue(it)}
                        else if(session.isNotBlank()&&id.isNotBlank())syncOffline(id)
                        else if(travelAuthState==TravelAuthState.RETRY&&connection?.str("remember_token").orEmpty().isNotBlank())retryServer()
                    }
                    kotlinx.coroutines.delay(60000)
                }
            }
        }
        LaunchedEffect(locked,foreground,session,current?.id){
            if(!locked&&foreground&&session.isNotBlank()&&pendingExpenses.isNotEmpty())current?.let{syncExpenseQueue(it)}
        }
        LaunchedEffect(locked,busy,openPersonalNotice){
            if(!locked&&!busy&&openPersonalNotice){
                openArea(NextDoArea.PERSONAL);openPersonalNotice=false
            }
        }
        LaunchedEffect(locked,area,session){
            if(!locked&&area==NextDoArea.PERSONAL&&session.isNotBlank()){
                val cfg=connection
                val s=session
                val started=epoch
                if(cfg!=null)try{
                    val values=withContext(Dispatchers.IO){TravelApi(cfg.getString("url")).obj("/items",s).arr("items")}
                    if(started==epoch&&!locked&&session==s){privateAgenda=values;privateProblem=""}
                }catch(e:CancellationException){throw e}catch(_:Exception){if(started==epoch&&!locked){privateAgenda=null;privateProblem="Agenda personale non disponibile"}}
            }
        }
        LaunchedEffect(locked,area,session,connection){
            if(!locked&&area==NextDoArea.PERSONAL&&session.isNotBlank()){
                val cfg=connection
                val s=session
                val started=epoch
                if(cfg!=null){
                    try {
                        val pref=withContext(Dispatchers.IO){TravelApi(cfg.getString("url")).obj("/appearance",s)}
                        if(started==epoch&&!locked&&session==s){personalAppearance=pref;appearanceError=""}
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){if(started==epoch&&!locked){appearanceError="Personalizzazione non disponibile. Verifica il collegamento a NextDo."}}
                }
            }
        }
        LaunchedEffect(locked,foreground,area,workConnection){
            if(!locked&&foreground&&(area==NextDoArea.HOME||area==NextDoArea.WORK)&&workConnection!=null){
                while(true){refreshWork();kotlinx.coroutines.delay(30000)}
            }
        }
        LaunchedEffect(locked,session,reopenAttachmentEditor,foreground){
            val cfg=connection
            val wanted=attachmentTarget
            if(!locked&&foreground&&session.isNotBlank()&&cfg!=null&&wanted!=null&&reopenAttachmentEditor){
                if(wanted.owner!=timelineOwner(cfg)||android.os.SystemClock.elapsedRealtime()>=wanted.expires){
                    attachmentTarget=null;pendingAttachment=null;reopenAttachmentEditor=false
                }else{
                    val started=epoch
                    val token=session
                    try{
                        val items=withContext(Dispatchers.IO){TravelApi(cfg.str("url")).obj("/items",token).arr("items")}
                        if(started==epoch&&!locked&&session==token){
                            reopenAttachmentEditor=false
                            val item=items.find{matchingAttachment(it,cfg)}
                            if(item==null){attachmentTarget=null;pendingAttachment=null}
                            else if(privateEditor?.str("id")!=wanted.itemId){
                                openArea(NextDoArea.PERSONAL);privateSection=item.str("kind");privateAgenda=items;privateEditor=item
                            }
                        }
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){if(started==epoch&&!locked){reopenAttachmentEditor=false;error="Riapri l’impegno per caricare il file selezionato."}}
                }
            }
        }
        LaunchedEffect(locked,session,privateEditor?.str("id")){
            itemAttachments=null;attachmentMessage=""
            val cfg=connection
            val id=privateEditor?.str("id").orEmpty()
            if(!locked&&session.isNotBlank()&&cfg!=null&&id.isNotBlank()){
                val token=session
                try{
                    val data=withContext(Dispatchers.IO){TravelApi(cfg.str("url")).obj("/items/"+segment(id)+"/attachments",token)}
                    if(!locked&&session==token&&privateEditor?.str("id")==id)itemAttachments=data
                }catch(e:CancellationException){throw e}
                catch(_:Exception){if(!locked&&session==token)attachmentMessage="Allegati non disponibili. Usa Aggiorna allegati."}
            }
        }
        val t = current
        BackHandler(enabled=!locked&&(t!=null||area!=NextDoArea.HOME||pdf!=null)){backArea()}
        if(!locked && (area==NextDoArea.WORK||area==NextDoArea.HOME)) workDetail?.let { detail ->
            WorkDetailDialog(detail,workBusy,{directions->navigate(detail,directions)},{action->reviewWork(detail,action)},
                {workEdit=detail;workDetail=null;workError=""},
                {action,courseId->changeWork { api,token->api.action(token,detail.getLong("id"),detail.str("revision"),action,courseId) }},
                {workEdit=JSONObject(detail.toString()).put("_quick_reschedule",true);workDetail=null;workError=""}){if(!workBusy)workDetail=null}
        }
        if(!locked)workEdit?.let { detail ->
            WorkEditDialog(detail,workBusy,workError,{body->changeWork { api,token->
                if(detail.optBoolean("_quick_reschedule"))api.reschedule(token,detail.getLong("id"),body)
                else api.edit(token,detail.getLong("id"),body)
            }}){workDetail=JSONObject(detail.toString()).apply{remove("_quick_reschedule")};workEdit=null;workError=""}
        }
        if(!locked && pdf != null) {
            PdfScreen()
            return
        }
        if(!locked && session.isNotBlank()) privateEditor?.let { item ->
            PrivateItemEditor(item,personalAppearance,!busy,error,{id,body->if(item.optBoolean("_quick_reschedule"))reschedulePrivateItem(id,body) else savePrivateItem(id,body)},::deletePrivateItem,::snoozePrivateItem,{PrivateAttachments(item)}){privateEditor=null;error=""}
        }
        if(!locked)workCreateKind?.let { kind ->
            WorkCreateDialog(kind,workBusy,workError,::createWork,workCreateDay){workCreateKind=null;workCreateDay="";workError=""}
        }
        if(!locked) editor?.let { e -> TravelEditDialog(e,busy,error,{editor=null;error=""},{submitEditor(e,it)}) }
        Scaffold(containerColor = Navy,
            topBar = {
                Surface(color = Navy) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=18.dp, vertical=12.dp), verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(if(eleganceStyle) Teal.copy(alpha=.16f) else Teal), contentAlignment=Alignment.Center) {
                            Icon(Icons.Default.DoneAll, contentDescription=null, tint=if(eleganceStyle) Teal else Navy)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            if(eleganceStyle) Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("Next", color=White, fontWeight=FontWeight.ExtraBold, fontSize=22.sp)
                                Text("Do", color=Teal, fontWeight=FontWeight.ExtraBold, fontSize=22.sp)
                            } else Text("NextDo", color=White, fontWeight=FontWeight.ExtraBold, fontSize=20.sp)
                            Text(if(locked) "ACCESSO PROTETTO" else area.subtitle, color=if(area==NextDoArea.WORK&&!locked) (if(eleganceStyle) Sand else Color(0xFF83B6FF)) else Teal, fontSize=10.sp, fontWeight=FontWeight.Bold)
                        }
                        if(!locked && area in listOf(NextDoArea.HOME,NextDoArea.PERSONAL,NextDoArea.WORK,NextDoArea.TRIPS)) {
                            Box {
                                IconButton(onClick={showCreateMenu=true},enabled=!busy) {
                                    Icon(Icons.Default.Add,"Nuovo impegno",tint=Teal)
                                }
                                DropdownMenu(expanded=showCreateMenu,onDismissRequest={showCreateMenu=false}) {
                                  if(area!=NextDoArea.WORK){
                                    if(session.isBlank()) {
                                        DropdownMenuItem(text={Text("Autorizza l’Area personale")},onClick={openArea(NextDoArea.TRIPS)})
                                    } else {
                                        for((kind,label) in listOf("deadline" to "Nuova scadenza personale", "appointment" to "Nuovo appuntamento personale", "task" to "Nuova attività o promemoria", "note" to "Nuova nota personale")) {
                                            DropdownMenuItem(text={Text(label)},onClick={
                                                if(area==NextDoArea.HOME)openArea(NextDoArea.PERSONAL)
                                                showCreateMenu=false
                                                error=""
                                                privateEditor=JSONObject().put("kind",kind)
                                            })
                                        }
                                    }
                                  }
                                  if(area!=NextDoArea.PERSONAL&&area!=NextDoArea.TRIPS){
                                    if(workAgenda?.canCreate==true){
                                        for((kind,label) in listOf("task" to "Nuova scadenza / attività di lavoro", "appointment" to "Nuovo appuntamento di lavoro", "note" to "Nuova nota professionale")){
                                            DropdownMenuItem(text={Text(label)},onClick={
                                                if(area==NextDoArea.HOME)openArea(NextDoArea.WORK)
                                                showCreateMenu=false
                                                workError=""
                                                openWorkCreate(kind)
                                            })
                                        }
                                    }else if(area==NextDoArea.WORK){
                                        DropdownMenuItem(text={Text("Abilita la creazione in NextDo Web")},onClick={
                                            showCreateMenu=false
                                            workConnection?.str("url")?.takeIf{it.isNotBlank()}?.let{launchExternal(it)}
                                        },enabled=workConnection!=null)
                                    }
                                  }
                                }
                            }
                        }
                        if (!locked && (t!=null || area!=NextDoArea.HOME)) IconButton(onClick={backArea()},enabled=!busy) { Icon(Icons.Default.ArrowBack,"Indietro") }
                        if (!locked) IconButton(onClick={lockLocal()}) { Icon(Icons.Default.Lock,"Blocca") }
                    }
                }
            },
            bottomBar = {
              Column {
                if(t != null && !locked && pdf == null) NavigationBar(containerColor=Panel) {
                    listOf("Home","Oggi","Prenota","PDF","Guide","Diario").forEach { label ->
                        val image = when(label) {
                            "Home" -> Icons.Default.Home
                            "Oggi" -> Icons.Default.CalendarToday
                            "Prenota" -> Icons.Default.ConfirmationNumber
                            "PDF" -> Icons.Default.Folder
                            "Diario" -> Icons.Default.Place
                            else -> Icons.Default.Book
                        }
                        NavigationBarItem(selected=section==label,onClick={section=label},enabled=!busy,icon={Icon(image,label)},label={Text(if(label=="Oggi")"Roadmap" else label,fontSize=11.sp)},
                            colors=NavigationBarItemDefaults.colors(indicatorColor=Teal.copy(alpha=.20f),selectedIconColor=Teal,selectedTextColor=Teal,unselectedIconColor=Muted,unselectedTextColor=Muted))
                    }
                } else if(!locked && pdf==null) NextDoNavigation(area,!busy){openArea(it)}
              }
            }) { padding ->
            val scroll=key(area,t?.id,section,pdf!=null){rememberScrollState()}
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(16.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
                UpdatePanel()
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color=Teal)
                if (error.isNotBlank()) Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF432E37))) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(error,Modifier.weight(1f),color=White,fontSize=13.sp)
                        TextButton(onClick={error=""}) { Text("Chiudi") }
                    }
                }
                when {
                    locked -> LockedScreen()
                    t != null -> {
                        if (offline) Pill("OFFLINE · copia scaricata",Sand)
                        when(section) {
                            "Home" -> {
                                if(canEdit()) Action("Modifica dati viaggio",!busy){edit("trip",t.info)}
                                Home(t)
                            }
                            "Oggi" -> DayScreen(t)
                            "Prenota" -> BookingScreen(t)
                            "PDF" -> Documents(t)
                            "Guide" -> Guides(t)
                            "Diario" -> TimelineScreen(t)
                            "Budget" -> BudgetScreen(t)
                        }
                    }
                    area==NextDoArea.TRIPS -> ConnectionScreen()
                    area==NextDoArea.WORK -> WorkScreen(workConnection!=null,workAgenda,workBusy,workError,connection?.str("url").orEmpty(),{url,code->pairWork(url,code)},{refreshWork(includeCompleted=true)},{id->loadWorkDetail(id)},{disconnectWork()},{id,rev->ackWork(id,rev)},workFilter,workCompleted,::refreshWorkCompleted,{kind,day->openWorkCreate(kind,day)})
                    area==NextDoArea.PERSONAL -> {
                        if(privateSection.isBlank())PersonalLanding(
                            !busy,personalAppearance,session.isNotBlank()&&personalAppearance!=null,appearanceError,
                            appearancePhoto!=null&&connection?.let{timelineOwner(it)==appearancePhotoOwner}==true,
                            {savePersonalAppearance(it)},{chooseAppearancePhoto()},{uploadAppearancePhoto()},
                            privateAgenda,{privateSection=it},privateAlertsEnabled,{togglePrivateAlerts()}, {connection?.str("url")?.takeIf{it.isNotBlank()}?.let{launchExternal(it)}},{item->error="";privateEditor=item}){openArea(NextDoArea.TRIPS)}
                        else PrivateAgendaScreen(privateSection,privateAgenda,personalAppearance,session.isNotBlank()&&!busy,privateProblem,{privateSection=""},{refreshPrivateAgenda()},
                            {item->error="";privateEditor=item},
                            {item->savePrivateItem(item.str("id"),JSONObject().put("status","done").put("expected_due",item.opt("due_at")?:JSONObject.NULL))},
                            {item->error="";privateEditor=JSONObject(item.toString()).put("_quick_reschedule",true)})
                    }
                    area==NextDoArea.SETTINGS -> SettingsLanding()
                    else -> NextDoDashboard(!busy,session.isNotBlank(),offlineMeta!=null,workAgenda,workConnection!=null,workBusy,workError,{filter->openArea(NextDoArea.WORK);workFilter=filter},{id->loadWorkDetail(id)},{refreshWork()},{kind,day->openWorkCreate(kind,day)}){openArea(it)}
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    private fun enableWorkAlerts(){
        val cfg=workConnection?:return
        if(!WorkAlerts.permission(this)){alertPermission=false;return}
        workTask({
            val result=TravelApi(cfg.getString("url")).obj("/work/alerts/enable",cfg.getString("token"),JSONObject())
            WorkAlerts.enable(this,cfg.getString("url"),result.getString("alert_token"),result.getDouble("expires").toLong())
        }){refreshAlertStatus()}
    }
    private fun disableWorkAlerts(){
        val cfg=workConnection
        workTask({
            WorkAlerts.disable(this)
            if(cfg!=null)try{TravelApi(cfg.getString("url")).obj("/work/alerts/disable",cfg.getString("token"),JSONObject());true}catch(_:Exception){false} else false
        }){revoked->refreshAlertStatus();if(!revoked)workError="Avvisi locali disattivati. Per revocare la credenziale sul server, disassocia il dispositivo dal web."}
    }
    @Composable private fun SettingsLanding() {
        Text("Impostazioni",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        TravelCard("Applicazione","NextDo "+packageManager.getPackageInfo(packageName,0).versionName) {
            Text("Un’unica app · aree separate",color=Muted)
            Action("Verifica aggiornamenti",!updateBusy&&!busy){checkUpdates(true)}
        }
        TravelCard("Aspetto","Scegli lo stile dell’app. La preferenza resta su questo dispositivo.") {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Elegance Dynamic",fontWeight=FontWeight.SemiBold)
                    Text(if(eleganceStyle) "Elegance Dynamic attivo" else "Stile NextDo classico",color=Muted,fontSize=12.sp)
                }
                Switch(checked=eleganceStyle,onCheckedChange={
                    eleganceStyle=it
                    getPreferences(MODE_PRIVATE).edit().putBoolean("elegance_dynamic_style",it).apply()
                })
            }
        }
        TravelCard("Assistente ChatGPT Work","Un’unica conversazione, configurata nelle impostazioni web dello stesso account.") {
            val base=workConnection?.str("url")?:connection?.str("url")
            Action("Apri ChatGPT Work",!busy){openAssistant()}
            if(!base.isNullOrBlank())Action("Configura sul web",!busy){launchExternal(base)}
            Text("L’accesso a Work richiede Internet. Non vengono trasferiti PIN, documenti o credenziali.",color=Muted,fontSize=12.sp)
        }
        TravelCard("Sicurezza","Accesso protetto dal dispositivo; blocco in background e dopo cinque minuti.") {
            Action("Blocca applicazione",!busy){lockLocal()}
            if(android.os.Build.VERSION.SDK_INT>=33){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("Consenti screenshot in Home e Lavoro")
                        Text("Le catture possono contenere dati riservati.",color=Muted,fontSize=12.sp)
                    }
                    Switch(checked=allowWorkScreenshots,onCheckedChange={allowWorkScreenshots=it;getPreferences(MODE_PRIVATE).edit().putBoolean("allow_work_screenshots",it).apply();updateCaptureProtection()})
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("Consenti screenshot in Personale")
                        Text("Consente le catture nella pagina personale.",color=Muted,fontSize=12.sp)
                    }
                    Switch(checked=allowPersonalScreenshots,onCheckedChange={allowPersonalScreenshots=it;getPreferences(MODE_PRIVATE).edit().putBoolean("allow_personal_screenshots",it).apply();updateCaptureProtection()})
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("Consenti screenshot in Viaggi")
                        Text("Attiva solo se necessario: le catture possono contenere prenotazioni e documenti riservati.",color=Muted,fontSize=12.sp)
                    }
                    Switch(checked=allowTravelScreenshots,onCheckedChange={allowTravelScreenshots=it;getPreferences(MODE_PRIVATE).edit().putBoolean("allow_travel_screenshots",it).apply();updateCaptureProtection()})
                }
                Text("Schermata bloccata, impostazioni e anteprime delle app recenti restano protette.",color=Muted,fontSize=12.sp)
            } else Text("Screenshot protetti su Android 12 e precedenti per tutelare le anteprime delle app recenti.",color=Muted,fontSize=12.sp)
        }
        TravelCard("Associazioni","Il collegamento Viaggi rimane distinto dall’autorizzazione professionale.") {
            Text(if(connection!=null)"Viaggi: dispositivo associato" else "Viaggi: non associato",color=Muted)
            Action("Gestisci connessione e archivio Viaggi",!busy){openArea(NextDoArea.TRIPS)}
            Text(if(workConnection!=null)"Professionale: associato" else "Professionale: non associato",color=Muted,fontSize=12.sp)
            Action("Gestisci agenda professionale",!busy){openArea(NextDoArea.WORK)}
        }
        var showHistory by remember{mutableStateOf(false)}
        var historyArea by remember{mutableStateOf("work")}
        TravelCard("Storico notifiche di questo dispositivo","Invii registrati localmente, senza titoli, descrizioni o identificativi degli impegni.") {
            Action("Storico professionale",!busy&&workConnection!=null){historyArea="work";showHistory=true}
            Action("Storico personale",!busy&&session.isNotBlank()){historyArea="personal";showHistory=true}
            Text("Ultimi 30 giorni, massimo 200 eventi per area. Non certifica la visualizzazione o l’ascolto.",color=Muted,fontSize=12.sp)
        }
        if(showHistory&&((historyArea=="work"&&workConnection!=null)||(historyArea=="personal"&&session.isNotBlank()))) {
            val rows=remember(historyArea,showHistory){AlertHistory.entries(this,historyArea)}
            AlertDialog(onDismissRequest={showHistory=false},title={Text(if(historyArea=="work")"Storico professionale" else "Storico personale")},text={
                Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())){
                    if(rows.isEmpty())Text("Nessuna notifica registrata.")
                    for(row in rows){
                        Text(java.time.Instant.ofEpochSecond(row.at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                        Text(when(row.priority){"critical"->"Allarme critico";"high"->"Priorità alta";"low"->"Silenziosa";else->"Promemoria"},color=Muted,fontSize=12.sp)
                        HorizontalDivider()
                    }
                }
            },confirmButton={TextButton(onClick={showHistory=false}){Text("Chiudi")}})
        }
        TravelCard("Notifiche professionali","Avvisi generici, senza titoli o descrizioni. I promemoria funzionano anche con l’app chiusa, nei limiti di Android.") {
            if(workError.isNotBlank())Text(workError,color=Sand,fontSize=12.sp)
            Text(if(alertPermission)"Autorizzazione Android concessa" else "Autorizzazione Android mancante",color=Muted)
            if(!alertPermission)Action("Consenti notifiche",!workBusy){
                if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
            }
            Text(if(alertsEnabled)"Avvisi attivati" else "Avvisi disattivati",color=Teal,fontWeight=FontWeight.SemiBold)
            if(!alertsEnabled)Action("Attiva avvisi in background",workConnection!=null&&alertPermission&&!workBusy){enableWorkAlerts()}
            else {
                Text("Le notifiche critiche si ripetono fino alla presa visione sul telefono. La presa visione viene sincronizzata con il web e non completa l’attività.",fontSize=12.sp,color=Muted)
                Text("Gli allarmi critici possono essere silenziati senza confermare la presa visione.",fontSize=12.sp,color=Muted)
                Action("Disattiva avvisi",!workBusy){disableWorkAlerts()}
                TextButton(onClick={WorkAlerts.kick(this@MainActivity);refreshAlertStatus()}){Text("Sincronizza avvisi ora")}
            }
            Text("Scadenze: 24 ore prima e al termine. Appuntamenti con orario: anche 1 ora e 15 minuti prima. Se manca l’orario, promemoria alle 09:00 (fuso NextDo). Urgenze e voci da verificare segnalate anche senza data.",color=Muted,fontSize=12.sp)
            Text("Push Firebase se configurato e registrato; controllo periodico ogni 15 minuti come riserva. Il risparmio energetico può ritardare gli avvisi.",color=Sand,fontSize=12.sp)
            Text(if(WorkPush.active(this@MainActivity))"Push: registrato" else "Push: non ancora registrato (configura Firebase sul web e sincronizza gli avvisi).",fontSize=12.sp,color=Muted)
            val pending=WorkAlerts.pendingCount(this@MainActivity)
            if(pending>0)Text("Prese visione in attesa di sincronizzazione: "+pending,color=Sand,fontSize=12.sp)
            TextButton(onClick={startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}){Text("Suoni e vibrazione in Android")}
        }
        CriticalAlarmSettings()
    }
    @Composable private fun CriticalAlarmSettings(){
        TravelCard("Allarmi critici","Suono prolungato, ripetizione e schermata dedicata. Rispetta volume, canali e Non disturbare di Android.") {
            Text("Suoneria",fontWeight=FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                FilterChip(selected=alarmOptions.sound=="alarm",onClick={saveAlarmOptions(alarmOptions.copy(sound="alarm"))},label={Text("Sveglia")})
                FilterChip(selected=alarmOptions.sound=="siren",onClick={saveAlarmOptions(alarmOptions.copy(sound="siren"))},label={Text("Sirena")})
            }
            FilterChip(selected=alarmOptions.sound=="custom",onClick={
                try{ringtonePicker.launch(Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,android.media.RingtoneManager.TYPE_ALARM)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT,true)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE,"Suoneria allarme NextDo"))}
                catch(_:Exception){workError="Selettore suoneria non disponibile"}
            },label={Text("Scegli suoneria…")})
            Text("Durata del suono",fontWeight=FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                for(n in listOf(10,30,60))FilterChip(selected=alarmOptions.duration==n,onClick={saveAlarmOptions(alarmOptions.copy(duration=n))},label={Text("$n s")})
            }
            Text("Ripetizione fino alla presa visione",fontWeight=FontWeight.Bold)
            for(group in listOf(listOf(1,5,10),listOf(15,30,60))){
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for(n in group)FilterChip(selected=alarmOptions.repeat==n,onClick={saveAlarmOptions(alarmOptions.copy(repeat=n))},label={Text("$n min")})
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Vibrazione prolungata",Modifier.weight(1f));Switch(checked=alarmOptions.vibrate,onCheckedChange={saveAlarmOptions(alarmOptions.copy(vibrate=it))})
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Schermata allarme e risveglio",Modifier.weight(1f));Switch(checked=alarmOptions.screen,onCheckedChange={saveAlarmOptions(alarmOptions.copy(screen=it))})
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Notifica persistente",Modifier.weight(1f));Switch(checked=alarmOptions.persistent,onCheckedChange={saveAlarmOptions(alarmOptions.copy(persistent=it))})
            }
            if(android.os.Build.VERSION.SDK_INT>=34&&alarmOptions.screen&&!fullScreenAllowed){
                Text("Schermo intero non autorizzato: resta il banner Android.",color=Sand,fontSize=12.sp)
                Action("Consenti schermata allarme"){alarmSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)}
            }
            if(android.os.Build.VERSION.SDK_INT>=31&&!exactAlarmAllowed){
                Text("Allarmi esatti non autorizzati: la ripetizione può essere ritardata.",color=Sand,fontSize=12.sp)
                Action("Autorizza allarmi e promemoria"){alarmSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)}
            }
            Text("Se Android non consente l’audio prolungato in background, resta la notifica sonora normale. Gli intervalli sono indicativi in modalità risparmio energia.",color=Muted,fontSize=12.sp)
            Action("Prova allarme critico",alertPermission){WorkAlerts.test(this@MainActivity)}
            TextButton(onClick={startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName).putExtra(Settings.EXTRA_CHANNEL_ID,CriticalAlarm.CHANNEL))}){Text("Impostazioni canale allarmi Android")}
        }
    }
    @Composable private fun UpdatePanel() {
        val update = availableUpdate
        if (update != null) {
            TravelCard("Aggiornamento disponibile", "NextDo " + update.version) {
                if (showUpdateNotes && update.notes.isNotBlank()) Text(update.notes, color=Muted, fontSize=13.sp)
                TextButton(onClick={showUpdateNotes=!showUpdateNotes}) { Text(if(showUpdateNotes) "Nascondi novità" else "Novità della versione") }
                Action(if(updateBusy) "Attendi…" else "Scarica e installa", !updateBusy && !busy) { installUpdate() }
            }
        }
        if (updateMessage.isNotBlank()) Text(updateMessage, color=Sand, fontSize=12.sp)
        if (updateBusy) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Teal)
        if (locked || (current == null && area==NextDoArea.HOME)) TextButton(onClick={checkUpdates(true)}, enabled=!updateBusy) { Text("Verifica aggiornamenti") }
    }
    @Composable private fun Pill(text: String, color: Color=Teal) {
        Text(text, Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha=.14f)).padding(horizontal=12.dp, vertical=6.dp),
            color=color, fontSize=11.sp, fontWeight=FontWeight.SemiBold)
    }
    @Composable private fun TravelCard(title: String, subtitle: String="", content: @Composable ColumnScope.() -> Unit) {
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel),border=if(eleganceStyle) androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF364343)) else null) {
            Column(Modifier.padding(17.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text(title,color=White,fontWeight=FontWeight.Bold,fontSize=18.sp)
                if(subtitle.isNotBlank()) Text(subtitle,color=Muted,fontSize=13.sp,lineHeight=19.sp)
                content()
            }
        }
    }
    @Composable private fun Action(text: String, enabled: Boolean=!busy, onClick: () -> Unit) {
        Button(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(15.dp)) { Text(text,fontWeight=FontWeight.SemiBold) }
    }
    @Composable private fun TimelineScreen(t:TripPackage) {
        var saved by remember(t.id){mutableStateOf(t.timeline)}
        var loaded by remember(t.id){mutableStateOf(offline)}
        var from by remember(t.id){mutableStateOf(t.info.str("start"))}
        var to by remember(t.id){mutableStateOf(t.info.str("end"))}
        var preview by remember(t.id){mutableStateOf<JSONObject?>(null)}
        var result by remember(t.id){mutableStateOf("")}
        var confirm by remember{mutableStateOf(false)}
        val cfg=connection
        val file=timelineFile?.takeIf{cfg!=null&&timelineTrip==t.id&&timelineScope==timelineOwner(cfg)}
        LaunchedEffect(t.id,offline) {
            if(!offline && cfg!=null && session.isNotBlank()) {
                val s=session
                task({TravelApi(cfg.getString("url")).obj("/trips/"+segment(t.id)+"/timeline",s)}){saved=it.optJSONObject("data");loaded=true}
            }
        }
        val mapLoader:((Int,Int,Int,(Bitmap)->Unit)->Unit)?=if(!offline && cfg!=null && session.isNotBlank()) { z,x,y,done ->
            val s=session
            task({ val raw=TravelApi(cfg.getString("url")).call("/trips/"+segment(t.id)+"/timeline/map/$z/$x/$y",s,limit=4*1024*1024);BitmapFactory.decodeByteArray(raw,0,raw.size) ?: error("Mappa non valida") }){done(it)}
        } else null
        TravelCard("Cronologia salvata",if(offline) "Copia offline: aggiorna il download per le ultime modifiche." else "Storico privato sul Raspberry") {
            if(!offline && cfg!=null) Action("Aggiorna diario",!busy&&session.isNotBlank()) {
                val s=session;task({TravelApi(cfg.getString("url")).obj("/trips/"+segment(t.id)+"/timeline",s)}){saved=it.optJSONObject("data");loaded=true}
            }
            if(!loaded) Text("Caricamento o storico non ancora disponibile",color=Muted)
            DiaryViewer(t,saved,mapLoader,busy)
        }
        if(offline)return
        TravelCard("Diario di bordo","Importa la cronologia esportata da Google Maps. Nessuna registrazione GPS aggiuntiva.") {
            DateField("Dal",from,{from=it;preview=null},enabled=!busy)
            DateField("Al (incluso)",to,{to=it;preview=null},enabled=!busy)
            Text("Le date seguono il fuso presente nei singoli eventi di Google. Gli eventi a cavallo dei limiti vengono esclusi; i punti del percorso vengono filtrati singolarmente.",color=Muted,fontSize=12.sp)
            Action("Scegli file JSON",!busy&&cfg!=null){
                preview=null;timelineFile=null;timelineTrip=t.id;timelineScope=timelineOwner(cfg!!)
                timelinePicker.launch("*/*")
            }
            Text(if(file!=null)"File selezionato. Puoi analizzarlo." else "Dopo la scelta del file, se richiesto, sblocca l’app e riapri questo viaggio e Diario.",color=Muted,fontSize=12.sp)
            Action("Analizza sul telefono",!busy&&file!=null){
                val uri=file ?: return@Action
                val a=from;val b=to
                preview=null;result=""
                task({
                    try{contentResolver.openInputStream(uri)?.use{TimelineImport.parse(it,a,b)}?:error("File non leggibile")}
                    catch(e:Exception){throw IllegalArgumentException(if(e is IllegalArgumentException)e.message?.takeIf{it in listOf("Intervallo non valido","Troppi dati: seleziona un periodo più breve","Formato Cronologia Google non supportato","Nessuno spostamento compatibile nell’intervallo","Archivio troppo grande")} ?: "File o date non validi" else "Impossibile leggere la cronologia")}
                }){preview=it}
            }
            preview?.let{p->
                val paths=p.getJSONArray("paths")
                val points=(0 until paths.length()).sumOf{paths.getJSONArray(it).length()}
                Text(ItalianDateTime.date(p.getString("from"))+" — "+ItalianDateTime.date(p.getString("to")),color=Teal)
                Text("Visite: "+p.getJSONArray("visits").length()+" · Spostamenti: "+p.getJSONArray("activities").length()+" · Punti: "+points)
                for(v in p.arr("visits").take(5))Text(ItalianDateTime.dateTime(v.str("startTime"),true)+" · "+v.getJSONObject("location").optDouble("lat")+", "+v.getJSONObject("location").optDouble("lon"),color=Muted,fontSize=12.sp)
                Text("Il file originale e gli altri periodi non vengono inviati. Un nuovo import sostituisce il diario precedente di questo viaggio.",color=Sand,fontSize=12.sp)
                Action("Conferma e sincronizza",!busy&&cfg!=null&&session.isNotBlank()){confirm=true}
            }
            if(result.isNotBlank())Text(result,color=Teal)
            if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("Salvare la cronologia filtrata?")},text={Text("Il diario precedente di questo viaggio verrà sostituito. Il file originale non viene inviato.")},
                confirmButton={TextButton(onClick={
                    confirm=false;val p=preview;val c=connection;val s=session
                    if(p!=null&&c!=null&&s.isNotBlank())task({
                        require(p.toString().toByteArray(Charsets.UTF_8).size<=5*1024*1024){"Importazione troppo grande"}
                        TravelApi(c.getString("url")).obj("/trips/"+segment(t.id)+"/timeline",s,p)
                    }){preview=null;timelineFile=null;saved=p;loaded=true;result="Cronologia salvata."}
                }){Text("Salva")}},dismissButton={TextButton(onClick={confirm=false}){Text("Annulla")}})
        }
    }
    @Composable private fun LockedScreen() {
        Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(if(eleganceStyle) listOf(Color(0xFF28423F),Color(0xFF1D302F),Panel) else listOf(Color(0xFF1B5271),Color(0xFF163E4B),Panel))), contentAlignment=Alignment.Center) {
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Fingerprint,null,Modifier.size(64.dp),tint=Teal)
                Text("La tua organizzazione.",color=White,fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
                Text("Professionale e personale, in un unico spazio.",color=Muted,fontSize=12.sp)
                Action("Sblocca NextDo",!busy&&!authenticating) { deviceUnlock() }
                Text("Impronta digitale o blocco schermo",color=Muted,fontSize=12.sp)
            }
        }
        Text("Accesso protetto da Android. Blocco automatico quando esci dall’app o dopo 5 minuti dallo sblocco. I dati Viaggi offline restano cifrati.",color=Muted,fontSize=13.sp)
    }
    @Composable private fun ConnectionScreen() {
        var url by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var erase by remember { mutableStateOf(false) }
        var repairConfirm by remember { mutableStateOf(false) }
        var repairCode by remember { mutableStateOf("") }
        val cfg = connection
        Text("Viaggi",fontSize=26.sp,fontWeight=FontWeight.ExtraBold,color=White)
        if(cfg==null) {
            TravelCard("Collega NextDo","Da NextDo Web: Area personale → Viaggi → App Android. Genera un codice monouso.") {
                OutlinedTextField(url,{url=it},label={Text("URL HTTPS di NextDo")},singleLine=true,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(code,{code=it},label={Text("Codice associazione")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                Action("Associa dispositivo",!busy&&url.isNotBlank()&&code.isNotBlank()) { val c=code;code="";connect(url,c) }
            }
        } else if(session.isBlank()) {
            when(travelAuthState) {
                TravelAuthState.PIN_REQUIRED -> TravelCard("Autorizza il telefono","Il PIN serve solo per la prima autorizzazione o se quella precedente non è più valida. Dopo basta lo sblocco Android.") {
                    OutlinedTextField(pin,{pin=it.filter(Char::isDigit).take(12)},label={Text("PIN NextDo (4–12 cifre)")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),singleLine=true)
                    Action("Autorizza",!busy&&pin.length in 4..12) { val p=pin;pin="";unlockServer(p) }
                }
                TravelAuthState.REPAIR_REQUIRED -> TravelCard("Associazione non più valida","Genera un nuovo codice di associazione dal Web. La copia offline già presente resta consultabile finché non la cancelli.") {
                    OutlinedTextField(code,{code=it},label={Text("Nuovo codice associazione")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                    Action("Associa nuovamente",!busy&&!offlineSyncBusy&&code.isNotBlank()) {
                        val c=code;code=""
                        // A replacement association may belong to a different account.
                        // Clear the prior offline copy only after an explicit confirmation.
                        repairCode=c
                        repairConfirm=true
                    }
                    if(repairConfirm)AlertDialog(onDismissRequest={repairConfirm=false;repairCode=""},title={Text("Rinnova associazione?")},text={Text("La copia offline precedente sarà rimossa dopo la nuova associazione riuscita, per non mescolare account. I viaggi sul server restano invariati.")},
                        confirmButton={TextButton(onClick={val c=repairCode;repairConfirm=false;repairCode="";connect(cfg.str("url"),c,true)}){Text("Conferma")}},dismissButton={TextButton(onClick={repairConfirm=false;repairCode=""}){Text("Annulla")}})
                }
                else -> TravelCard("Connessione automatica","Il telefono è già autorizzato. Non è necessario inserire nuovamente il PIN.") {
                    Action("Riprova connessione",!busy){retryServer()}
                    Text("Se sei senza rete, apri la copia offline qui sotto.",color=Muted,fontSize=12.sp)
                }
            }
        } else {
            Text("I tuoi viaggi",fontSize=26.sp,fontWeight=FontWeight.ExtraBold,color=White)
            Action("Nuovo viaggio", !busy) { editor=TravelEditor("new") }
            Action("Seleziona itinerario ZIP", !busy) {
                pendingZip=null
                zipScope=timelineOwner(cfg)
                zipPicker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))
            }
            if(pendingZip!=null && zipScope==timelineOwner(cfg)) TravelCard("Itinerario selezionato","Il file verrà importato nel tuo archivio privato sul Raspberry. Un viaggio esistente non sarà sovrascritto.") {
                Action("Conferma importazione", !busy) { importZip() }
                TextButton(onClick={pendingZip=null},enabled=!busy){Text("Annulla")}
            }
            if(trips.isEmpty()) Text("Nessun viaggio disponibile",color=Muted)
            for (item in trips) TravelCard(item.str("title"),ItalianDateTime.date(item.str("start"))+"  —  "+ItalianDateTime.date(item.str("end"))) {
                Action("Apri viaggio") { selectTrip(item.str("id")) }
            }
            TextButton(onClick={session="";trips=emptyList();retryServer()},enabled=!busy&&!offlineSyncBusy) { Text("Riconnetti") }
        }
        offlineMeta?.let { meta ->
            TravelCard("Disponibile offline",meta.str("title")+" · "+meta.optInt("pdfs")+" PDF") {
                Pill("NESSUNA CONNESSIONE NECESSARIA")
                Text("Ultimo download: "+ItalianDateTime.dateTime(meta.str("saved")),color=Muted,fontSize=12.sp)
                OfflineSyncInfo()
                if(session.isNotBlank())Action("Controlla aggiornamenti",!busy&&!offlineSyncBusy){syncOffline(meta.str("id"))}
                Action("Apri copia offline") { openOffline() }
            }
        }
        if(offlineMeta==null&&offlineSyncStatus.isNotBlank())Text(offlineSyncStatus,color=Sand,fontSize=12.sp)
        if(cfg!=null || offlineMeta!=null) TextButton(onClick={erase=true},enabled=!busy&&!offlineSyncBusy) { Text("Disassocia e cancella dati locali",color=Sand) }
        if(erase) AlertDialog(onDismissRequest={erase=false},title={Text("Cancellare i dati locali?")},text={Text("La copia offline e l’associazione verranno eliminate. I viaggi su NextDo non saranno modificati. Revoca il dispositivo anche dal web.")},
            confirmButton={TextButton(onClick={erase=false;forget()}){Text("Cancella")}},dismissButton={TextButton(onClick={erase=false}){Text("Annulla")}})
    }
    @Composable private fun Hero(t: TripPackage) {
        val cover = t.manifest.optJSONObject("cover")?.str("jpeg").orEmpty()
        val bmp = remember(cover) { try { if(cover.isBlank()) null else Base64.decode(cover,Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it,0,it.size) } } catch(_:Exception){null} }
        val info = t.info
        val countdown = try {
            val now=LocalDate.now(); val start=LocalDate.parse(info.str("start"));val end=LocalDate.parse(info.str("end"))
            when { now<start -> ChronoUnit.DAYS.between(now,start).toString()+" giorni alla partenza";now<=end -> "In viaggio";else -> "Viaggio concluso" }
        } catch(_:Exception) { "Il tuo viaggio" }
        Box(Modifier.fillMaxWidth().height(258.dp).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(if(eleganceStyle) listOf(Color(0xFF345854),Color(0xFF20282B),Color(0xFF806653)) else listOf(Color(0xFF245D78),Color(0xFF132D42),Color(0xFF91714B))))) {
            if(bmp!=null) Image(bmp.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,if(eleganceStyle) Color(0xE6101619) else Color(0xD90B1726)))))
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Pill(countdown,Sand)
                Text(info.str("title"),fontSize=32.sp,fontWeight=FontWeight.ExtraBold,color=White,lineHeight=34.sp)
                Text(info.str("subtitle"),color=White,fontSize=13.sp)
                Text(ItalianDateTime.date(info.str("start"))+" — "+ItalianDateTime.date(info.str("end")),color=Muted,fontSize=12.sp)
            }
        }
    }
    @Composable private fun OfflineSyncInfo(){
        if(offlineSyncBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(offlineSyncStatus.ifBlank{if(session.isBlank())"Copia locale · non verificata online" else "Controllo automatico quando NextDo è raggiungibile"},color=Muted,fontSize=12.sp)
        if(offlineLastChecked.isNotBlank())Text("Ultimo controllo riuscito: "+ItalianDateTime.dateTime(offlineLastChecked),color=Muted,fontSize=12.sp)
    }
    @Composable private fun Home(t: TripPackage) {
        Hero(t)
        if(eleganceStyle) {
            EleganceCountdown(t)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric(t.days.size.toString(),"Roadmap",Modifier.weight(1f)){section="Oggi"}
                Metric(t.bookings.size.toString(),"Prenotazioni",Modifier.weight(1f)){section="Prenota"}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric(documentMap(t).size.toString(),"Documenti",Modifier.weight(1f)){section="PDF"}
                Metric("Budget","Spese di viaggio",Modifier.weight(1f)){section="Budget"}
            }
        }
        if(eleganceStyle){
            EleganceBudget(t){section="Budget"}
            TravelWeatherCard(t,connection?.str("url"),session,offline){launchExternal("https://open-meteo.com/")}
            EleganceTimeline(t){day->selectedDay=day;section="Oggi"}
        }else TravelCard("Budget e spese",t.manifest.optJSONObject("budget")?.let{it.str("currency")+" "+it.str("amount")} ?: "Organizza spese previste e pagate"){
            Action("Apri budget"){section="Budget"}
        }
        val policies=t.bookings.filter{b->bookingModel(b,t.templates).id=="insurance"||((b.str("kind").isBlank()||b.str("kind")=="other")&&inferBookingKind("",b.str("type"),emptyList())=="insurance")}
        val emergencyGuides=t.guides.filter{g->Regex("emergenz|emergency|consolat|consulat|ambasciat|embassy",RegexOption.IGNORE_CASE).containsMatchIn(g.str("category")+" "+g.str("title"))}
        if(policies.isNotEmpty()||emergencyGuides.isNotEmpty())TravelCard("Assicurazione ed emergenze",if(offline)"Dati e documenti della copia offline" else "Polizze e recapiti salvati nel viaggio"){
            for(b in policies){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Icon(Icons.Default.Shield,null,tint=Teal);Text(b.str("title"),fontWeight=FontWeight.Bold)}
                if(b.str("ref").isNotBlank())Text("Riferimento: "+b.str("ref"),color=Sand)
                if(b.str("date").isNotBlank())Text(ItalianDateTime.temporalText(b.str("date")),color=Muted)
                for(key in listOf("lines","fields")){
                    val a=b.optJSONArray(key)?:continue
                    for(i in 0 until a.length())a.optJSONArray(i)?.let{pair->if(pair.optString(1).isNotBlank())Text(pair.optString(0)+": "+pair.optString(1),color=White,fontSize=13.sp)}
                }
                bookingDocuments(b).forEach{(name,label)->Action(label,!busy){viewPdf(name)}}
            }
            for(g in emergencyGuides){
                Text(g.str("title"),fontWeight=FontWeight.Bold)
                if(g.str("summary").isNotBlank())Text(g.str("summary"),color=Muted,fontSize=13.sp)
                val items=g.optJSONArray("items")
                if(items!=null)for(i in 0 until items.length())items.optJSONArray(i)?.let{Text(it.optString(0)+": "+it.optString(1),fontSize=13.sp)}
                if(g.str("doc").isNotBlank())Action("Apri guida PDF",!busy){viewPdf(g.str("doc"))}
            }
            Text("Verifica i recapiti e le procedure nelle fonti originali. NextDo mostra solo le informazioni salvate.",color=Muted,fontSize=12.sp)
            Action("Tutte le prenotazioni"){section="Prenota"}
        }
        if(!eleganceStyle) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric(t.days.size.toString(),"Giornate",Modifier.weight(1f)){section="Oggi"}
                Metric(t.bookings.size.toString(),"Prenotazioni",Modifier.weight(1f)){section="Prenota"}
                Metric(documentMap(t).size.toString(),"PDF",Modifier.weight(1f)){section="PDF"}
            }
        }

        if(!eleganceStyle)TravelWeatherCard(t,connection?.str("url"),session,offline){launchExternal("https://open-meteo.com/")}
        val next=t.days.firstOrNull{it.str("date")==selectedDay}
        TravelCard("La prossima tappa",next?.let { listOf(ItalianDateTime.date(it.str("date")),it.str("place"),it.str("headline")).filter{v->v.isNotBlank()}.joinToString(" · ") } ?: "Programma da definire") {
            Action("Apri Roadmap") { section="Oggi" }
        }
        if(!offline) TravelCard("Porta il viaggio con te","Scarica itinerari, guide, foto e PDF in un unico archivio cifrato. Una sola copia offline alla volta.") {
            var replace by remember { mutableStateOf(false) }
            if(offlineMeta?.str("id")==t.id){
                Pill("COPIA OFFLINE PRESENTE")
                Text("Ultimo download: "+ItalianDateTime.dateTime(offlineMeta?.str("saved").orEmpty()),color=Muted,fontSize=12.sp)
            }
            OfflineSyncInfo()
            Action("Scarica / aggiorna offline",!busy&&!offlineSyncBusy) {
                if(offlineMeta!=null&&offlineMeta?.str("id")!=t.id)replace=true else downloadTrip()
            }
            if(replace) AlertDialog(onDismissRequest={replace=false},title={Text("Sostituire il viaggio offline?")},text={Text("La copia offline precedente sarà sostituita. L’archivio centrale non cambia.")},confirmButton={TextButton(onClick={replace=false;downloadTrip(true)}){Text("Sostituisci")}},dismissButton={TextButton(onClick={replace=false}){Text("Annulla")}})
        }
        else {
            Text("Copia offline in sola lettura. Si aggiorna automaticamente quando l’app è sbloccata e NextDo è raggiungibile.",color=Muted,fontSize=12.sp)
            OfflineSyncInfo()
            if(offlineMeta?.str("id")==t.id&&offlineMeta?.str("saved")!=offlineOpenedStamp)Action("Apri copia aggiornata",!busy&&!offlineSyncBusy){openOffline()}
            if(session.isNotBlank())Action("Controlla aggiornamenti",!busy&&!offlineSyncBusy){syncOffline(t.id)}
        }
    }
    @Composable private fun Metric(value:String,label:String,modifier:Modifier,onClick:()->Unit) {
        Column(modifier.clip(RoundedCornerShape(18.dp)).background(Panel).clickable(onClick=onClick).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(value,color=Teal,fontSize=25.sp,fontWeight=FontWeight.ExtraBold);Text(label,color=Muted,fontSize=11.sp)
        }
    }
    private fun roadmapLocation(t:TripPackage,p:JSONObject):JSONObject? {
        if(p.str("booking_id").isBlank()&&p.str("location_id").isBlank())return p
        val b=t.bookings.firstOrNull{it.str("id")==p.str("booking_id")}?:return null
        if(Regex("annullat|cancellat|cancelled",RegexOption.IGNORE_CASE).containsMatchIn(b.str("status")))return null
        return b.arr("locations").firstOrNull{it.str("id")==p.str("location_id")}
    }
    private fun roadmapEdit(t:TripPackage,day:String,action:String,fields:JSONObject){
        if(!canEdit()||busy)return
        val cfg=connection?:return
        val token=session
        task({
            val body=JSONObject(fields.toString()).put("revision",t.revision).put("date",day).put("action",action)
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/roadmap-edit",token,body)
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){updated->current=updated}
    }
    private fun roadmapProgress(t:TripPackage,day:String,p:JSONObject){
        if(!canEdit()||busy)return
        val cfg=connection?:return
        val token=session
        task({
            val body=JSONObject().put("revision",t.revision).put("date",day).put("id",p.str("id")).put("reached",!p.optBoolean("reached"))
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/roadmap-progress",token,body)
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){updated->current=updated}
    }
    private fun bookingPrice(value:String):JSONObject?{
        val pattern=Regex("""(?:(US\x24|USD|EUR|€|GBP|CHF|CAD|AUD)\s*(\d{1,8}(?:[.,]\d{1,2})?)|(\d{1,8}(?:[.,]\d{1,2})?)\s*(US\x24|USD|EUR|€|GBP|CHF|CAD|AUD))(?:\s*(?:[-–·]\s*)?(?:pagat[oaie]|da pagare|da sostenere))?""",RegexOption.IGNORE_CASE)
        val match=pattern.matchEntire(value.trim())?:return null
        val raw=(match.groupValues[1].ifBlank{match.groupValues[4]}).uppercase()
        val currency=when(raw){"US"+36.toChar()->"USD";"€"->"EUR";else->raw}
        val amount=match.groupValues[2].ifBlank{match.groupValues[3]}.replace(',','.')
        if((amount.toDoubleOrNull()?:return null)>10000000)return null
        return JSONObject().put("amount",amount).put("currency",currency).put("status","Da verificare")
    }
    private fun bookingDates(value:String):List<String>{
        val months=listOf("gennaio","febbraio","marzo","aprile","maggio","giugno","luglio","agosto","settembre","ottobre","novembre","dicembre")
        val dates=mutableSetOf<String>()
        fun add(y:String,m:Int,d:String){try{dates.add(LocalDate.of(y.toInt(),m,d.toInt()).toString())}catch(_:Exception){}}
        val text=value.lowercase()
        Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""").findAll(text).forEach{a->add(a.groupValues[1],a.groupValues[2].toInt(),a.groupValues[3])}
        Regex("""\b(\d{1,2})/(\d{1,2})/(\d{4})\b""").findAll(text).forEach{a->add(a.groupValues[3],a.groupValues[2].toInt(),a.groupValues[1])}
        val month=months.joinToString("|")
        Regex("""\b(\d{1,2})(?:\s*[-–—]\s*(\d{1,2}))?\s+($month)\s+(\d{4})\b""").findAll(text).forEach{a->
            val m=months.indexOf(a.groupValues[3])+1
            add(a.groupValues[4],m,a.groupValues[1])
            if(a.groupValues[2].isNotBlank())add(a.groupValues[4],m,a.groupValues[2])
        }
        return dates.sorted()
    }
    private fun bookingDayEntries(t:TripPackage,d:JSONObject):List<Pair<JSONObject,List<String>>>{
        return t.bookings.mapNotNull{b->
            val kind=bookingModel(b,t.templates).id
            if(kind in listOf("insurance","esim")||Regex("annullat|cancellat|cancelled",RegexOption.IGNORE_CASE).containsMatchIn(b.str("status")))return@mapNotNull null
            val pairs=when(kind){
                "hotel"->listOf("Check-in" to """^check[\s-]*in$""","Check-out" to """^check[\s-]*out$""")
                "car"->listOf("Ritiro" to "^ritiro$","Riconsegna" to "^riconsegna$")
                "parking"->listOf("Ingresso" to "^ingresso$","Uscita" to "^uscita$")
                else->emptyList()
            }
            val fields=mutableListOf<Pair<String,String>>()
            for(key in listOf("lines","fields")){
                val a=b.optJSONArray(key)?:continue
                for(i in 0 until a.length()){val pair=a.optJSONArray(i)?:continue;fields.add(pair.optString(0) to pair.optString(1))}
            }
            val dates=bookingDates(b.str("date"))
            val actions=mutableListOf<String>()
            val segments=b.arr("flight_segments")
            if(kind=="flight"&&segments.isNotEmpty()){
                for(f in segments)if(f.str("date")==d.str("date"))actions.add("Partenza "+f.str("number")+" · "+f.str("from")+" → "+f.str("to"))
            }
            for((i,pair) in pairs.withIndex()){
                val explicit=fields.filter{Regex(pair.second,RegexOption.IGNORE_CASE).matches(it.first.trim())}.flatMap{bookingDates(it.second)}.distinct()
                val day=if(explicit.size==1)explicit[0] else if(explicit.isEmpty()&&dates.size==2)dates[i] else null
                if(day==d.str("date"))actions.add(pair.first)
            }
            if(actions.isEmpty()&&!(kind=="flight"&&segments.isNotEmpty())&&dates.size==1&&dates[0]==d.str("date"))actions.add("Prenotazione")
            if(actions.isEmpty())null else b to actions.toList()
        }
    }
    private fun reconcileBooking(t:TripPackage,kind:String,index:Int,booking:JSONObject,day:String=""){
        if(!canEdit()||busy)return
        val cfg=connection?:return
        val token=session
        task({
            val body=JSONObject().put("revision",t.revision).put("kind",kind).put("index",index).put("booking_id",booking.str("id")).put("date",day)
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/reconcile-booking",token,body)
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){current=it}
    }
    @Composable private fun ReconcileBookingPicker(t:TripPackage,booking:JSONObject,kind:String,rows:List<JSONObject>,day:String=""){
        val key=if(kind=="event")"bid" else "booking_id"
        val available=rows.withIndex().filter{it.value.str(key).isBlank()}
        if(!canEdit()||available.isEmpty())return
        var opened by remember(t.id,t.revision,booking.str("id"),kind,day){mutableStateOf(false)}
        TextButton(onClick={opened=true},enabled=!busy){Text(if(kind=="event")"Collega evento esistente" else "Collega spesa esistente")}
        if(opened)AlertDialog(onDismissRequest={opened=false},title={Text("Collega a "+booking.str("title"))},text={
            Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){
                Text("Seleziona la voce corrispondente. Nessun testo o importo verrà modificato.",color=Muted)
                for((index,row) in available){
                    val label=if(kind=="event")listOf(row.str("time"),row.str("title")).filter{it.isNotBlank()}.joinToString(" · ") else listOf(row.str("title"),row.str("currency"),row.str("amount")).joinToString(" · ")
                    TextButton(onClick={opened=false;reconcileBooking(t,kind,index,booking,day)},enabled=!busy){Text(label)}
                }
            }
        },confirmButton={TextButton(onClick={opened=false}){Text("Annulla")}})
    }
    @Composable private fun BookingSchedule(t:TripPackage,d:JSONObject){
        val linked=d.arr("events").map{it.str("bid")}.toSet()
        val pending=bookingDayEntries(t,d).filter{it.first.str("id") !in linked}
        if(pending.isNotEmpty()){
            Text("Prenotazioni della giornata",fontSize=20.sp,fontWeight=FontWeight.Bold)
            Text("Ricavate automaticamente dalle prenotazioni.",color=Muted)
            for((b,actions) in pending)TravelCard(b.str("title"),actions.joinToString(" / ")+" · "+b.str("date")){
                val locations=b.arr("locations")
                if(locations.isNotEmpty())locations.forEach{Location(it)} else MapActions(b)
                var expanded by remember(t.id,d.str("date"),b.str("id")){mutableStateOf(false)}
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Nascondi documenti" else "Documenti e dettagli")}
                if(expanded)bookingDocuments(b).forEach{(name,label)->Action(label){viewPdf(name)}}
                ReconcileBookingPicker(t,b,"event",d.arr("events"),d.str("date"))
            }
        }
    }
    private fun suggestedDestinations(t:TripPackage,d:JSONObject):List<Triple<JSONObject,JSONObject,List<String>>>{
        val entries=bookingDayEntries(t,d).toMutableList()
        for(e in d.arr("events")){
            val booking=t.bookings.firstOrNull{it.str("id")==e.str("bid")}?:continue
            if(entries.none{it.first.str("id")==booking.str("id")}&&bookingModel(booking,t.templates).id !in listOf("insurance","esim")&&!Regex("annullat|cancellat|cancelled",RegexOption.IGNORE_CASE).containsMatchIn(booking.str("status")))entries.add(booking to emptyList())
        }
        val points=d.arr("route_points")
        val seen=mutableSetOf<String>()
        val suggestions=mutableListOf<Triple<JSONObject,JSONObject,List<String>>>()
        for((booking,actions) in entries){
            val kind=bookingModel(booking,t.templates).id
            val locations=booking.arr("locations")
            var selected=locations.filter{bookingDates(it.str("time"))==listOf(d.str("date"))}
            if(selected.isEmpty()&&locations.size==1&&bookingDates(locations[0].str("time")).isEmpty()&&kind !in listOf("flight","train"))selected=locations
            if(selected.isEmpty()&&kind in listOf("flight","train","car","parking"))selected=locations.filter{loc->bookingDates(loc.str("time")).isEmpty()&&actions.any{it.equals(loc.str("role").trim(),ignoreCase=true)}}
            if(selected.isEmpty()&&locations.isEmpty()&&kind !in listOf("flight","train")&&mapQuery(booking).isNotBlank())selected=listOf(JSONObject().put("label",booking.str("title")).put("address",booking.str("place")).put("map",booking.str("map")))
            for(loc in selected){
                if(points.any{it.str("booking_id")==booking.str("id")&&(loc.str("id").isBlank()||it.str("location_id")==loc.str("id"))})continue
                if(mapQuery(loc).isBlank()&&loc.str("map").isBlank())continue
                if(seen.add(booking.str("id")+"|"+loc.str("id")))suggestions.add(Triple(booking,loc,actions))
            }
        }
        return suggestions
    }
    @Composable private fun SuggestedDestinations(t:TripPackage,d:JSONObject){
        val suggestions=suggestedDestinations(t,d)
        if(suggestions.isNotEmpty())TravelCard("Destinazioni dalle prenotazioni","Disponibili senza ricopiare indirizzi. Ordine delle tappe da confermare."){
            for((booking,loc,actions) in suggestions){
                if(actions.isNotEmpty())Text(actions.joinToString(" / "),color=Muted)
                Location(loc)
                if(canEdit()&&loc.str("id").isNotBlank())Action("Aggiungi alla sequenza",!busy){
                    roadmapEdit(t,d.str("date"),"add",JSONObject().put("booking_id",booking.str("id")).put("location_id",loc.str("id")))
                }
            }
        }
    }
    @Composable private fun RoadmapStops(t:TripPackage,d:JSONObject){
        val points=d.arr("route_points")
        val next=points.firstOrNull{!it.optBoolean("reached")&&roadmapLocation(t,it)!=null}
        val destination=next?.let{roadmapLocation(t,it)}
        TravelCard("Prossima destinazione",destination?.str("label")?:if(points.isEmpty())"Aggiungi le destinazioni dalle prenotazioni alla sequenza." else "Nessuna tappa disponibile da raggiungere."){
            if(destination!=null){
                Text(destination.str("address"),color=Muted)
                MapActions(destination)
            }
        }
        for((i,p) in points.withIndex()){
            val loc=roadmapLocation(t,p)
            TravelCard("${i+1}. "+(loc?.str("label")?:p.str("label")),when{p.optBoolean("reached")->"Raggiunta";p===next->"Prossima tappa";else->"Da raggiungere"}){
                if(loc!=null)Location(loc) else Text("Luogo collegato non disponibile o prenotazione annullata. Verifica la tappa.",color=Sand)
                if(canEdit()){
                    Action(if(p.optBoolean("reached"))"Segna da raggiungere" else "Segna raggiunta",!busy){roadmapProgress(t,d.str("date"),p)}
                    var confirmRemove by remember(t.id,d.str("date"),p.str("id")){mutableStateOf(false)}
                    Row {
                        IconButton(onClick={roadmapEdit(t,d.str("date"),"move",JSONObject().put("id",p.str("id")).put("delta",-1))},enabled=!busy&&i>0){Icon(Icons.Default.KeyboardArrowUp,"Sposta prima")}
                        IconButton(onClick={roadmapEdit(t,d.str("date"),"move",JSONObject().put("id",p.str("id")).put("delta",1))},enabled=!busy&&i<points.lastIndex){Icon(Icons.Default.KeyboardArrowDown,"Sposta dopo")}
                        TextButton(onClick={confirmRemove=true},enabled=!busy){Text("Rimuovi",color=Sand)}
                    }
                    if(confirmRemove)AlertDialog(onDismissRequest={confirmRemove=false},title={Text("Rimuovere la tappa?")},text={Text("La prenotazione e il luogo salvato restano disponibili.")},confirmButton={TextButton(onClick={confirmRemove=false;roadmapEdit(t,d.str("date"),"remove",JSONObject().put("id",p.str("id")))}){Text("Rimuovi")}},dismissButton={TextButton(onClick={confirmRemove=false}){Text("Annulla")}})
                }
            }
        }
        var editBooking by remember(t.id,d.str("date")){mutableStateOf<String?>(null)}
        var editLocation by remember(t.id,d.str("date")){mutableStateOf<String?>(null)}
        var editFields by remember(t.id,d.str("date")){mutableStateOf<Map<String,String>>(emptyMap())}
        var resetCoordinates by remember(t.id,d.str("date")){mutableStateOf(false)}
        val fields=listOf("label" to "Nome","address" to "Indirizzo","role" to "Ruolo","code" to "Codice","time" to "Data / ora","notes" to "Note")
        fun openLocation(booking:JSONObject,loc:JSONObject?){
            editBooking=booking.str("id");editLocation=loc?.str("id")
            editFields=fields.associate{(k,_)->k to (loc?.str(k)?:when(k){"label"->booking.str("title");"address"->booking.str("place");"role"->"Tappa";else->""})}
            resetCoordinates=false
        }
        var expanded by remember(t.id,d.str("date")){mutableStateOf(false)}
        TravelCard("Tutti i luoghi del viaggio"){
            TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Nascondi luoghi" else "Mostra luoghi")}
            if(expanded)for(booking in t.bookings){
                Text(booking.str("title"),fontWeight=FontWeight.Bold)
                val locations=booking.arr("locations")
                if(locations.isNotEmpty())locations.forEach{loc->
                    Location(loc)
                    if(canEdit())TextButton(onClick={openLocation(booking,loc)},enabled=!busy){Text("Correggi luogo · "+loc.str("label"))}
                } else MapActions(booking)
                if(canEdit())TextButton(onClick={openLocation(booking,null)},enabled=!busy&&locations.size<30){Text("+ Luogo")}
            }
        }
        if(editBooking!=null)AlertDialog(onDismissRequest={editBooking=null},title={Text(if(editLocation==null)"Aggiungi luogo" else "Correggi luogo")},text={
            Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                for((k,label) in fields)OutlinedTextField(value=editFields[k].orEmpty(),onValueChange={editFields=editFields+(k to it)},label={Text(label)},singleLine=k!="notes")
                if(editLocation!=null)Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=resetCoordinates,onCheckedChange={resetCoordinates=it})
                    Text("Cerca nuovamente le coordinate")
                }
                Text("I dati originali della prenotazione restano invariati. Dopo il salvataggio, usa Prepara mappa della giornata.",fontSize=12.sp)
            }
        },confirmButton={TextButton(onClick={
            val body=JSONObject().put("booking_id",editBooking).put("fields",JSONObject(editFields)).put("reset_geo",resetCoordinates)
            editLocation?.let{body.put("location_id",it)}
            roadmapEdit(t,d.str("date"),if(editLocation==null)"add_location" else "edit_location",body);editBooking=null
        },enabled=!busy&&editFields["label"].orEmpty().isNotBlank()&&editFields.values.all{it.length<=500}){Text("Salva luogo")}},dismissButton={TextButton(onClick={editBooking=null}){Text("Annulla")}})
    }
    @Composable private fun RoadmapTools(t:TripPackage,d:JSONObject){
        val date=d.str("date")
        val points=d.arr("route_points")
        val resolved=points.mapNotNull{roadmapLocation(t,it)}
        val modes=listOf("drive" to "Auto","walk" to "A piedi","bicycle" to "Bicicletta")
        val mode=d.str("route_mode").ifBlank{"drive"}
        var newStop by remember(t.id,date){mutableStateOf(false)}
        var manualId by remember(t.id,date){mutableStateOf<String?>(null)}
        var name by remember(t.id,date){mutableStateOf("")}
        var address by remember(t.id,date){mutableStateOf("")}
        var saved by remember(t.id,date){mutableStateOf(false)}
        var routeResult by remember(t.id,date,t.revision){mutableStateOf<JSONObject?>(null)}
        val farApart=resolved.withIndex().any{(i,p)->resolved.drop(i+1).any{q->
            val lat1=p.optDouble("lat");val lon1=p.optDouble("lon")
            val lat2=q.optDouble("lat");val lon2=q.optDouble("lon")
            if(!lat1.isFinite()||!lat2.isFinite()||!lon1.isFinite()||!lon2.isFinite())false else {
                val a=Math.toRadians(lat2-lat1);val b=Math.toRadians(lon2-lon1)
                val h=kotlin.math.sin(a/2)*kotlin.math.sin(a/2)+kotlin.math.cos(Math.toRadians(lat1))*kotlin.math.cos(Math.toRadians(lat2))*kotlin.math.sin(b/2)*kotlin.math.sin(b/2)
                2*6371000*kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0,1.0)))>250000
            }
        }}
        val routeReady=points.size in 2..15&&points.size==resolved.size&&resolved.all{it.optDouble("lat").isFinite()&&it.optDouble("lon").isFinite()}&&!farApart
        TravelCard("Organizzazione e calcolo percorso"){
            if(canEdit()){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    modes.forEach{(value,label)->FilterChip(selected=mode==value,onClick={roadmapEdit(t,date,"mode",JSONObject().put("mode",value))},label={Text(label,fontSize=11.sp)},enabled=!busy)}
                }
                Action("+ Nuova tappa",!busy&&points.size<30){manualId=null;name="";address="";newStop=true}
                TextButton(onClick={saved=true},enabled=!busy&&points.size<30){Text("Aggiungi luogo già salvato")}
                points.filter{it.str("booking_id").isBlank()&&it.str("location_id").isBlank()}.forEach{p->
                    TextButton(onClick={manualId=p.str("id");name=p.str("label");address=p.str("address");newStop=true},enabled=!busy){Text("Modifica · "+p.str("label"))}
                }
            }
            Text(if(farApart)"Le tappe appartengono ad aree geografiche distanti. Organizza percorsi terrestri separati." else "Calcola solo per spostamenti terrestri compatibili.",color=Muted,fontSize=12.sp)
            if(canEdit())Action("Calcola distanza e tempi",routeReady&&!busy){
                val cfg=connection?:return@Action;val token=session
                task({TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/roadmap-route",token,JSONObject().put("date",date).put("revision",t.revision))}){routeResult=it}
            }
            routeResult?.let{result->
                Text(String.format(java.util.Locale.ITALY,"%.1f km · %.0f min",result.optDouble("distance_m")/1000,result.optDouble("duration_s")/60),fontWeight=FontWeight.Bold)
                Text(result.str("source")+" · non comprende soste o traffico in tempo reale.",fontSize=12.sp,color=Muted)
                result.arr("legs").forEachIndexed{i,leg->Text((resolved.getOrNull(i)?.str("label")?:"")+" → "+(resolved.getOrNull(i+1)?.str("label")?:"")+String.format(java.util.Locale.ITALY," · %.1f km · %.0f min",leg.optDouble("distance_m")/1000,leg.optDouble("duration_s")/60),fontSize=12.sp)}
            }
        }
        if(newStop)AlertDialog(onDismissRequest={newStop=false},title={Text(if(manualId==null)"Nuova tappa" else "Modifica tappa")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(value=name,onValueChange={name=it},label={Text("Nome")},singleLine=true)
                OutlinedTextField(value=address,onValueChange={address=it},label={Text("Indirizzo")})
                Text("Usa Prepara mappa della giornata per individuare le coordinate.",fontSize=12.sp)
            }
        },confirmButton={TextButton(onClick={
            val fields=JSONObject().put("label",name.trim()).put("address",address.trim())
            manualId?.let{fields.put("id",it)}
            roadmapEdit(t,date,if(manualId==null)"add_manual" else "edit_manual",fields);newStop=false
        },enabled=!busy&&name.isNotBlank()&&name.length<=500&&address.length<=500){Text("Salva tappa")}},
          dismissButton={TextButton(onClick={newStop=false}){Text("Annulla")}})
        if(saved)AlertDialog(onDismissRequest={saved=false},title={Text("Seleziona un luogo salvato")},text={
            Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())){
                t.bookings.filterNot{Regex("annullat|cancellat|cancelled",RegexOption.IGNORE_CASE).containsMatchIn(it.str("status"))}.forEach{booking->
                    booking.arr("locations").filterNot{loc->points.any{it.str("booking_id")==booking.str("id")&&it.str("location_id")==loc.str("id")}}.forEach{loc->
                        TextButton(onClick={saved=false;roadmapEdit(t,date,"add",JSONObject().put("booking_id",booking.str("id")).put("location_id",loc.str("id")))},enabled=!busy){Text(booking.str("title")+" · "+loc.str("label"))}
                    }
                }
            }
        },confirmButton={TextButton(onClick={saved=false}){Text("Chiudi")}})
    }
    @Composable private fun DailyRoadmapMap(t:TripPackage,d:JSONObject){
        val date=d.str("date")
        val points=d.arr("route_points")
        val positions=points.mapIndexedNotNull{index,p->roadmapLocation(t,p)?.let{index+1 to JSONObject(it.toString()).put("reached",p.optBoolean("reached"))}}
        val reached=points.count{it.optBoolean("reached")}
        val next=points.indexOfFirst{!it.optBoolean("reached")&&roadmapLocation(t,it)!=null}
        var selectedId by remember(t.id,date){mutableStateOf("")}
        val selected=points.indexOfFirst{it.str("id")==selectedId}.takeIf{it>=0}?:next.takeIf{it>=0}?:points.indices.firstOrNull()
        val chosen=selected?.let{points[it]}
        val chosenLoc=chosen?.let{roadmapLocation(t,it)}
        var organize by remember(t.id,date){mutableStateOf(false)}
        var preview by remember(t.id,date,t.revision){mutableStateOf<JSONObject?>(null)}
        var notice by remember(t.id,date){mutableStateOf("")}
        val cfg=connection
        val token=session
        val loader:(suspend (Int,Int,Int)->Bitmap)?=if(!offline&&cfg!=null&&token.isNotBlank()){z,x,y->
            withContext(Dispatchers.IO){
                val raw=TravelApi(cfg.str("url")).call("/trips/"+segment(t.id)+"/timeline/map/"+z+"/"+x+"/"+y,token,limit=4*1024*1024)
                BitmapFactory.decodeByteArray(raw,0,raw.size)?:error("Mappa non valida")
            }
        }else null
        fun applyPreview(p:JSONObject,choices:List<Int>){
            if(cfg==null||!canEdit()||busy)return
            val rows=p.arr("rows")
            task({
                val body=JSONObject().put("preview",p.str("preview")).put("choices",JSONArray(choices))
                val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/roadmap-apply",token,body)
                TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
            }){updated->
                if(current?.id==t.id){current=updated;preview=null;notice="Mappa aggiornata. "+rows.count{it.arr("results").isEmpty()}.let{if(it>0)"$it destinazioni da verificare." else "Tutte le destinazioni individuate."}}
            }
        }
        TravelCard("Mappa della giornata",ItalianDateTime.date(date)+" · "+d.str("place")){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Metric("$reached/${points.size}","Tappe raggiunte",Modifier.weight(1f)){if(reached>0)selectedId=points.first{it.optBoolean("reached")}.str("id")}
                Metric("${points.size-reached}","Da raggiungere",Modifier.weight(1f)){if(next>=0)selectedId=points[next].str("id")}
            }
            if(next>=0)Text("Prossima destinazione: "+(roadmapLocation(t,points[next])?.str("label")?:points[next].str("label")),color=Teal,fontWeight=FontWeight.Bold)
            if(canEdit()){
                Action("Prepara mappa della giornata",!busy){
                    if(cfg==null)return@Action
                    val refs=JSONArray()
                    suggestedDestinations(t,d).forEach{(booking,loc,_)->refs.put(JSONObject().put("booking_id",booking.str("id")).put("location_id",loc.str("id")))}
                    task({
                        TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/roadmap-prepare",token,JSONObject().put("revision",t.revision).put("date",date).put("destinations",refs))
                    }){result->if(current?.id==t.id&&selectedDay==date)preview=result}
                }
                Text("Gli indirizzi da geolocalizzare e gli indici cartografici sono inviati a Geoapify tramite il server.",fontSize=11.sp,color=Muted)
            }
            if(notice.isNotBlank())Text(notice,color=Teal,fontSize=12.sp)
            if(offline)Text("Copia offline: tappe e coordinate dell'ultimo download, senza cartografia online o modifiche.",fontSize=12.sp,color=Muted)
            RoadmapMap(positions,loader,busy,selected?.plus(1)){index->
                points.getOrNull(index-1)?.let{selectedId=it.str("id")}
            }
            if(chosen!=null){
                HorizontalDivider()
                Text("Destinazione selezionata",fontSize=13.sp,color=Muted)
                Text("${selected!!+1}. "+(chosenLoc?.str("label")?:chosen.str("label")),fontSize=20.sp,fontWeight=FontWeight.Bold,color=White)
                if(chosenLoc!=null){
                    Text(chosenLoc.str("geocoded_address").ifBlank{chosenLoc.str("address")},color=Muted)
                    MapActions(chosenLoc)
                }else Text("Luogo collegato non disponibile.",color=Sand)
                Text(if(chosen.optBoolean("reached"))"Raggiunta" else "Da raggiungere",color=if(chosen.optBoolean("reached"))Color(0xFF42D69B) else Muted)
                if(canEdit())Action(if(chosen.optBoolean("reached"))"Segna da raggiungere" else "Segna raggiunta",!busy){selectedId=chosen.str("id");roadmapProgress(t,date,chosen)}
            }
            Text("Elenco tappe",fontWeight=FontWeight.Bold,color=White)
            points.forEachIndexed{index,p->
                val loc=roadmapLocation(t,p)
                val label=loc?.str("label")?:p.str("label")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if(selected==index)Color(0xFF24577B) else Color(0xFF19374E)).clickable{selectedId=p.str("id")}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(20.dp)).background(if(p.optBoolean("reached"))Color(0xFF159765) else Color(0xFF1689D0)),contentAlignment=Alignment.Center){Text("${index+1}",color=Color.White,fontWeight=FontWeight.Bold)}
                    Column(Modifier.weight(1f).padding(horizontal=9.dp)){
                        Text(label,color=White,fontWeight=FontWeight.SemiBold)
                        Text(if(p.optBoolean("reached"))"Raggiunta" else if(loc==null||!loc.optDouble("lat").isFinite()||!loc.optDouble("lon").isFinite())"Coordinate da verificare" else "Da raggiungere",color=Muted,fontSize=12.sp)
                    }
                    if(p.optBoolean("reached"))Icon(Icons.Default.CheckCircle,"Raggiunta",tint=Color(0xFF42D69B))
                }
            }
            TextButton(onClick={organize=!organize}){Text(if(organize)"Chiudi organizzazione tappe" else "Organizza tappe")}
        }
        if(organize){RoadmapStops(t,d);RoadmapTools(t,d);SuggestedDestinations(t,d)}
        val pending=preview
        if(pending!=null){
            val rows=pending.arr("rows")
            val ambiguous=rows.any{it.arr("results").size>1}
            val choices=remember(pending){mutableStateListOf<Int>().apply{addAll(rows.map{when(it.arr("results").size){0->-1;1->0;else->-2}})}}
            LaunchedEffect(pending,busy){if(!busy&&!ambiguous){preview=null;applyPreview(pending,choices.toList())}}
            if(ambiguous)AlertDialog(onDismissRequest={preview=null},title={Text("Conferma località ambigue")},text={
                Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())){
                    Text("Scegli soltanto i risultati ambigui. Le coordinate già confermate restano invariate.")
                    rows.forEachIndexed{i,row->
                        val results=row.arr("results")
                        if(results.size>1){
                            Text(row.str("label"),fontWeight=FontWeight.Bold)
                            results.forEachIndexed{j,result->
                                Row(Modifier.fillMaxWidth().clickable{choices[i]=j},verticalAlignment=Alignment.CenterVertically){
                                    RadioButton(selected=choices[i]==j,onClick={choices[i]=j})
                                    Text(result.str("address"),fontSize=13.sp)
                                }
                            }
                        }else if(results.isEmpty())Text(row.str("label")+" · Non individuata",color=Sand)
                    }
                }
            },confirmButton={TextButton(onClick={applyPreview(pending,choices.toList());preview=null},enabled=!busy&&choices.none{it==-2}){Text("Conferma e salva mappa")}},
              dismissButton={TextButton(onClick={preview=null}){Text("Annulla")}})
        }
    }
    private fun explicitClock(value:String):Int?{
        val matches=Regex("""(?:^|[\sT])([01]?\d|2[0-3]):([0-5]\d)(?=$|[\s:–—-])""").findAll(value.trim()).toList()
        if(matches.size!=1)return null
        return matches[0].groupValues[1].toInt()*60+matches[0].groupValues[2].toInt()
    }
    private fun orderedEvents(events:List<JSONObject>):List<IndexedValue<JSONObject>>{
        val rows=events.withIndex().toList()
        val timed=rows.filter{explicitClock(it.value.str("time"))!=null}.sortedWith(compareBy<IndexedValue<JSONObject>>{explicitClock(it.value.str("time"))?:0}.thenBy{it.index})
        var i=0
        return rows.map{if(explicitClock(it.value.str("time"))==null)it else timed[i++]}
    }
    @Composable private fun DayScreen(t: TripPackage) {
        Text("Roadmap",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            val i=t.days.indexOfFirst{it.str("date")==selectedDay}
            IconButton(onClick={if(i>0)selectedDay=t.days[i-1].str("date")},enabled=!busy&&i>0){Icon(Icons.Default.ArrowBack,"Giorno precedente")}
            Text(ItalianDateTime.date(selectedDay).ifBlank{"Nessuna giornata"},Modifier.weight(1f),color=Teal,fontSize=19.sp,fontWeight=FontWeight.Bold)
            IconButton(onClick={if(i>=0&&i<t.days.lastIndex)selectedDay=t.days[i+1].str("date")},enabled=!busy&&i>=0&&i<t.days.lastIndex){Icon(Icons.Default.ArrowForward,"Giorno successivo")}
        }
        val d=t.days.firstOrNull{it.str("date")==selectedDay}?:return
        if(canEdit()) {
            Action("Modifica giornata",!busy){edit("day",d,JSONObject().put("date",selectedDay))}
            Action("Aggiungi evento",!busy){edit("event",JSONObject(),JSONObject().put("date",selectedDay))}
        }
        TravelCard(d.str("headline").ifBlank{d.str("place").ifBlank{"Giornata"}},d.str("description")) {
            Photo(t.manifest.optJSONObject("travel_photos")?.optJSONObject("day:"+selectedDay))
            if(d.str("place").isNotBlank())Pill(d.str("place"))
        }
        DailyRoadmapMap(t,d)
        BookingSchedule(t,d)
        Text("Programma della giornata",fontSize=20.sp,fontWeight=FontWeight.Bold)
        for((eventIndex,e) in orderedEvents(d.arr("events"))) {
            val booking=t.bookings.firstOrNull{it.str("id")==e.str("bid")}
            val guide=t.guides.firstOrNull{it.str("id")==e.str("gid")}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Column(Modifier.width(55.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(ItalianDateTime.temporalText(e.str("time")).ifBlank{"·"},color=Sand,fontSize=13.sp,fontWeight=FontWeight.Bold)
                    Box(Modifier.padding(top=6.dp).size(8.dp).clip(RoundedCornerShape(10.dp)).background(Teal))
                    Box(Modifier.padding(top=4.dp).width(2.dp).height(60.dp).background(Teal.copy(alpha=.3f)))
                }
                Column(Modifier.weight(1f)) {
                    TravelCard(booking?.str("title")?:e.str("title"),e.str("details")) {
                        if(booking!=null){
                            Text("Prenotazione collegata · "+booking.str("date")+" · "+booking.str("status"),color=Muted)
                            if(e.str("title")!=booking.str("title"))Text("Evento originale: "+e.str("title"),color=Muted)
                        }
                        if(canEdit()) TextButton(onClick={edit("event",e,JSONObject().put("date",selectedDay).put("index",eventIndex))},enabled=!busy){Text("Modifica evento")}
                        if(e.optBoolean("warning")) Pill("ATTENZIONE",Sand)
                        if(booking!=null){
                            if(booking.arr("locations").isNotEmpty())booking.arr("locations").forEach{Location(it)} else MapActions(booking)
                        }
                        val documents=booking?.let{bookingDocuments(it)}?:emptyList()
                        if(documents.isNotEmpty()||(guide!=null&&guide.str("doc").isNotBlank())){
                            var expanded by remember(t.id,selectedDay,eventIndex){mutableStateOf(false)}
                            TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Nascondi documenti" else "Documenti e guide")}
                            if(expanded){
                                documents.forEach{(name,label)->Action(label){viewPdf(name)}}
                                if(guide!=null&&guide.str("doc").isNotBlank())Action("PDF guida"){viewPdf(guide.str("doc"))}
                            }
                        }
                    }
                }
            }
        }
        val checks=d.optJSONArray("checks")
        if(checks!=null&&checks.length()>0)TravelCard("Checklist","Stato sincronizzato, in sola lettura") {
            val done=t.state.optJSONObject("checks")?.optJSONArray(selectedDay)
            for(i in 0 until checks.length()) {
                val checked=done!=null&&(0 until done.length()).any{done.optInt(it,-1)==i}
                Row(verticalAlignment=Alignment.CenterVertically) { Icon(if(checked)Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,null,tint=if(checked)Teal else Muted);Spacer(Modifier.width(8.dp));Text(checks.optString(i),fontSize=13.sp) }
            }
        }
        t.state.optJSONObject("notes")?.str(selectedDay)?.takeIf{it.isNotBlank()}?.let { TravelCard("Note della giornata",it){} }
    }
    @Composable private fun Photo(img:JSONObject?) {
        val raw=img?.str("jpeg").orEmpty()
        val bitmap=remember(raw){try{if(raw.isEmpty())null else Base64.decode(raw,Base64.DEFAULT).let{BitmapFactory.decodeByteArray(it,0,it.size)}}catch(_:Exception){null}}
        bitmap?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop) }
        img?.str("credit")?.takeIf{it.isNotBlank()}?.let{Text(it,color=Muted,fontSize=10.sp)}
    }
    @Composable private fun Location(b:JSONObject) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Default.Place,null,tint=Teal)
            Column(Modifier.weight(1f)) { Text(b.str("label").ifBlank{b.str("place")},fontWeight=FontWeight.SemiBold,color=White);Text(b.str("geocoded_address").ifBlank{b.str("address")},color=Muted,fontSize=12.sp) }
        }
        MapActions(b)
    }
    private fun bookingDocuments(b:JSONObject):List<Pair<String,String>> {
        val docs=linkedMapOf<String,String>()
        val primary=b.str("doc")
        if(primary.isNotBlank())docs[primary]=b.str("doc_label").ifBlank{if(b.optBoolean("original"))"Documento originale" else "Documento già presente"}
        b.arr("attachments").forEach{a->
            val name=a.str("file")
            if(name.isNotBlank())docs.putIfAbsent(name,a.str("label").ifBlank{name})
        }
        return docs.entries.map{it.key to it.value}
    }
    @Composable private fun BookingActions(b:JSONObject) {
        bookingDocuments(b).forEach{(name,label)->Action(label){viewPdf(name)}}
        if(b.arr("locations").isNotEmpty())b.arr("locations").forEach{Location(it)}
        else MapActions(b)
    }
    @Composable private fun FlightResult(r:JSONObject) {
        Text(r.str("state"),fontWeight=FontWeight.SemiBold,color=White)
        if(r.str("arrival_state").isNotBlank())Text(r.str("arrival_state"),color=White)
        if(r.optBoolean("needs_identity"))Text("Aggiungi le singole tratte tramite Gestisci tratte.",color=Sand)
        for((label,k) in listOf("Partenza" to "departure","Arrivo" to "arrival")){
            val x=r.optJSONObject(k)?:continue
            val times=listOf("Programmato" to "scheduled","Stimato" to "estimated","Effettivo" to "actual").mapNotNull{(l,key)->
                x.str(key).takeIf{it.length>=16}?.let{l+" "+it.substring(8,10)+"/"+it.substring(5,7)+"/"+it.substring(0,4)+" "+it.substring(11,16)}
            }
            if(times.isNotEmpty())Text(label+" · "+times.joinToString(" · "),color=Muted,fontSize=13.sp)
            val gate=listOf(x.str("terminal").takeIf{it.isNotBlank()}?.let{"Terminal "+it},x.str("gate").takeIf{it.isNotBlank()}?.let{"Gate "+it}).filterNotNull()
            if(gate.isNotEmpty())Text(gate.joinToString(" · "),color=Muted,fontSize=13.sp)
        }
        val at=r.str("checked_at")
        if(at.isNotBlank()){
            val formatted=runCatching{java.time.OffsetDateTime.parse(at).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))}.getOrDefault(at)
            Text("Consultato "+formatted+if(r.optBoolean("cached"))" · Cache" else "",color=Muted,fontSize=12.sp)
        }
    }
    @Composable private fun FlightStatusCard(t:TripPackage,b:JSONObject) {
        val bid=b.str("id")
        val explicit=b.has("flight_segments")
        val saved=b.arr("flight_segments")
        val segments:List<JSONObject?> = if(explicit)saved else listOf(null)
        var opened by remember(t.id,bid){mutableStateOf(false)}
        var editing by remember(t.id,bid,t.revision){mutableStateOf(false)}
        var suggestions by remember(t.id,bid,t.revision){mutableStateOf<List<JSONObject>>(emptyList())}
        var suggestionNotice by remember(t.id,bid,t.revision){mutableStateOf("")}
        var imported by remember(t.id,bid,t.revision){mutableStateOf(false)}
        var requested by remember(t.id,bid){mutableStateOf(-1)}
        var refresh by remember(t.id,bid){mutableStateOf(0)}
        var results by remember(t.id,bid,t.revision){mutableStateOf<Map<Int,JSONObject>>(emptyMap())}
        var loading by remember(t.id,bid){mutableStateOf(false)}
        var problem by remember(t.id,bid){mutableStateOf("")}
        val online=!offline&&session.isNotBlank()&&connection!=null&&!locked
        Action(if(opened)"Chiudi stato volo" else "Apri prenotazione · Stato volo",!busy){opened=!opened;if(opened){requested=-1;refresh=0;imported=false}}
        LaunchedEffect(opened,online,t.id,bid,t.revision,session){
            if(!opened||!online||explicit||imported)return@LaunchedEffect
            val cfg=connection?:return@LaunchedEffect
            val auth=session
            val started=epoch
            loading=true;problem="";suggestionNotice=""
            try{
                val data=withContext(Dispatchers.IO){
                    TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/bookings/"+segment(bid)+"/flight-suggestions",auth,JSONObject().put("revision",t.revision))
                }
                if(started!=epoch||locked||session!=auth)return@LaunchedEffect
                suggestions=data.arr("segments")
                if(data.optBoolean("pdf_skipped"))suggestionNotice="Alcuni PDF non erano leggibili o superavano il limite di estrazione."
                else if(suggestions.isEmpty())suggestionNotice="Nessuna tratta riconosciuta con sufficiente precisione."
                imported=true;editing=true
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(started==epoch&&!locked&&session==auth){suggestionNotice="Importazione automatica non riuscita. Puoi completare le tratte manualmente.";imported=true;editing=true}}
            finally{loading=false}
        }
        LaunchedEffect(opened,refresh,online,t.id,bid,t.revision,session,editing){
            if(!opened||!online||editing||!explicit)return@LaunchedEffect
            val cfg=connection?:return@LaunchedEffect
            val auth=session
            val started=epoch
            loading=true;problem=""
            try{
                val indices=if(requested>=0)listOf(requested) else segments.indices.toList()
                var delayNext=false
                for(i in indices){
                    if(i !in segments.indices||started!=epoch||locked||session!=auth)break
                    if(delayNext)kotlinx.coroutines.delay(10000L)
                    if(started!=epoch||locked||session!=auth)break
                    val payload=JSONObject().put("force",refresh>0)
                    if(explicit)payload.put("segment",i).put("revision",t.revision)
                    val data=withContext(Dispatchers.IO){
                        TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/bookings/"+segment(bid)+"/flight-status",auth,payload)
                    }
                    if(started!=epoch||locked||session!=auth)break
                    results=results+(i to data)
                    delayNext=data.str("checked_at").isNotBlank()&&!data.optBoolean("cached")
                    if(data.str("state") in setOf("Servizio temporaneamente non disponibile","Attendere prima di un nuovo controllo"))break
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(started==epoch)problem="Verifica non riuscita. Ricarica le tratte o consulta la compagnia."}
            finally{loading=false}
        }
        if(opened){
            Text("Stato dei voli · Sperimentale",fontWeight=FontWeight.Bold,color=Teal)
            if(!online)Text("Stato non disponibile offline.",color=Muted)
            if(loading)Text(if(explicit)"Consultazione Airportia in corso…" else "Rilevamento automatico delle tratte…",color=Muted)
            if(problem.isNotBlank())Text(problem,color=Sand)
            Action("Gestisci tratte",canEdit()&&!busy&&!loading){editing=true}
            for((i,f) in segments.withIndex()){
                TravelCard(if(f==null)"Stato volo" else f.str("number")+" · "+f.str("from")+" → "+f.str("to"),if(f==null)"" else ItalianDateTime.temporalText(f.str("date"))){
                    if(online)results[i]?.let{FlightResult(it)}?:Text("Stato non ancora consultato",color=Muted)
                    Action(if(explicit)"Controlla volo" else "Conferma tratte",online&&!loading&&!busy){if(explicit){requested=i;refresh++}else editing=true}
                }
            }
            if(segments.size>1)Action("Controlla tutti i voli",online&&!loading&&!busy){requested=-1;refresh++}
            TextButton(onClick={launchExternal("https://www.airportia.com/")}){Text("Fonte: Airportia")}
            Text("Dati indicativi. Verifica con la compagnia. Nessun controllo in background.",color=Muted,fontSize=12.sp)
        }
        if(editing&&opened){
            val rows=remember(t.id,bid,t.revision){mutableStateListOf<Map<String,String>>().apply{
                if(explicit)saved.forEach{f->add(listOf("number","date","from","to").associateWith{f.str(it)})}
                else if(suggestions.isNotEmpty())suggestions.forEach{f->add(listOf("number","date","from","to").associateWith{f.str(it)})}
                else add(emptyMap())
            }}
            AlertDialog(onDismissRequest={if(!busy)editing=false},
                title={Text("Gestisci tratte aeree")},
                text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(if(explicit)"Modifica le tratte già salvate." else "NextDo ha cercato automaticamente le tratte nella prenotazione e nei PDF collegati. Conferma o completa i dati rilevati.",color=Muted)
                    if(!explicit&&suggestionNotice.isNotBlank())Text(suggestionNotice,color=Sand)
                    Text("Data locale di partenza e codici IATA. I PDF restano invariati.",color=Muted)
                    for(i in rows.indices){
                        Text("Tratta "+(i+1),fontWeight=FontWeight.Bold)
                        for((k,label) in listOf("number" to "Numero volo","from" to "Partenza (IATA)","to" to "Arrivo (IATA)")){
                            OutlinedTextField(rows[i][k].orEmpty(),{v->rows[i]=rows[i]+(k to v.uppercase(java.util.Locale.ROOT))},label={Text(label)},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                        }
                        DateField("Data locale di partenza",rows[i]["date"].orEmpty(),{v->rows[i]=rows[i]+("date" to v)},enabled=!busy)
                        TextButton(onClick={rows.removeAt(i)},enabled=!busy){Text("Elimina tratta")}
                        HorizontalDivider()
                    }
                    Action("+ Aggiungi tratta",rows.size<8&&!busy){rows.add(emptyMap())}
                }},
                confirmButton={TextButton(onClick={
                    val cfg=connection?:return@TextButton
                    val auth=session
                    if(!canEdit()||busy||current?.revision!=t.revision)return@TextButton
                    val array=JSONArray()
                    rows.forEach{row->val f=JSONObject();listOf("number","date","from","to").forEach{k->f.put(k,row[k].orEmpty().trim())};array.put(f)}
                    task({
                        val payload=JSONObject().put("revision",t.revision).put("segments",array)
                        val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/bookings/"+segment(bid)+"/flight-segments",auth,payload)
                        TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
                    }){current=it;editing=false;requested=-1;refresh=0}
                },enabled=!busy){Text("Salva tratte")}},
                dismissButton={TextButton(onClick={editing=false},enabled=!busy){Text("Annulla")}})
        }
    }
    @Composable private fun BookingScreen(t:TripPackage) {
        Text("Le tue prenotazioni",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        if(canEdit()) Action("Aggiungi prenotazione",!busy){edit("booking",JSONObject())}
        for(b in t.bookings)TravelCard(b.str("title"),listOf(b.str("type"),ItalianDateTime.temporalText(b.str("date")),b.str("place")).filter{it.isNotBlank()}.joinToString(" · ")) {
            val model=bookingModel(b,t.templates)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(bookingIcon(model.icon),null,tint=Teal);Text(model.label,color=Teal,fontWeight=FontWeight.SemiBold)
            }
            if(canEdit()) TextButton(onClick={edit("booking",b,JSONObject().put("id",b.str("id")))},enabled=!busy){Text("Modifica prenotazione")}
            Photo(t.manifest.optJSONObject("travel_photos")?.optJSONObject("booking:"+b.str("id")))
            if(b.str("status").isNotBlank())Pill(b.str("status"))
            if(b.str("ref").isNotBlank())Text("Riferimento: "+b.str("ref"),color=Sand,fontSize=13.sp)
            if(b.str("price").isNotBlank())Text(b.str("price"),color=Teal,fontWeight=FontWeight.Bold)
            for(key in listOf("lines","fields")) {
                val a=b.optJSONArray(key)?:continue
                for(i in 0 until a.length())a.optJSONArray(i)?.let{Text(it.optString(0)+": "+ItalianDateTime.fieldValue(it.optString(0),it.optString(1)),fontSize=13.sp,color=Muted)}
            }
            if(model.id=="flight")FlightStatusCard(t,b)
            BookingActions(b)
        }
    }
    private fun documentMap(t:TripPackage):Map<String,String> {
        val docs=linkedMapOf<String,String>()
        t.guides.forEach{if(it.str("doc").isNotBlank())docs[it.str("doc")]=it.str("title")}
        t.manifest.arr("documents").forEach{if(it.str("file").isNotBlank())docs[it.str("file")]=it.str("title")}
        t.manifest.arr("expenses").forEach{if(it.str("doc").isNotBlank())docs[it.str("doc")]=it.str("title")}
        t.bookings.forEach{b->bookingDocuments(b).forEach{(name,label)->docs[name]=b.str("title")+" · "+label}}
        t.docs.keys.forEach{docs.putIfAbsent(it,it)}
        return docs
    }
    private var pendingExpenses by mutableStateOf<List<JSONObject>>(emptyList())
    private var queueProblem by mutableStateOf("")
    private fun readExpenseQueue():List<JSONObject>{
        if(!vault.exists("expense_queue"))return emptyList()
        return JSONObject(String(vault.read("expense_queue"),Charsets.UTF_8)).arr("entries")
    }
    private fun writeExpenseQueue(rows:List<JSONObject>){
        if(rows.isEmpty())vault.remove("expense_queue")
        else vault.write("expense_queue",JSONObject().put("entries",org.json.JSONArray().apply{rows.forEach{put(it)}}).toString().toByteArray(Charsets.UTF_8))
    }
    private fun loadExpenseQueue(id:String){
        val cfg=connection?:return
        try{
            val owner=timelineOwner(cfg)
            pendingExpenses=synchronized(offlineGuard){readExpenseQueue()}.filter{it.str("owner")==owner&&it.str("trip")==id}
            queueProblem=""
        }catch(e:Exception){pendingExpenses=emptyList();queueProblem="Coda cifrata non leggibile. Nessun dato è stato cancellato."}
    }
    private fun queueOfflineExpense(e:TravelEditor,values:JSONObject){
        val cfg=connection?:return
        val t=current?:return
        if(locked||!offline||busy||t.id!=e.tripId||e.target.has("index")||queueProblem.isNotBlank())return
        val owner=timelineOwner(cfg);val started=epoch
        val normalized=JSONObject(values.toString())
        for(k in listOf("currency","base_currency"))normalized.put(k,normalized.str(k).trim().uppercase(java.util.Locale.ROOT))
        for(k in listOf("amount","base_amount"))normalized.put(k,normalized.str(k).trim().replace(',','.'))
        val amount=normalized.str("amount").toBigDecimalOrNull()
        val base=normalized.str("base_amount").toBigDecimalOrNull()
        fun valid(n:java.math.BigDecimal?)=n!=null&&n.signum()>=0&&n<=java.math.BigDecimal("10000000")&&n.scale()<=2
        if(normalized.str("title").isBlank()||!valid(amount)||!Regex("[A-Z]{3}").matches(normalized.str("currency"))||
            (normalized.str("base_amount").isNotBlank()||normalized.str("base_currency").isNotBlank())&&(!valid(base)||!Regex("[A-Z]{3}").matches(normalized.str("base_currency")))){
            error="Importo, valuta o descrizione non validi";return
        }
        // References are chosen from the cached trip; unresolved references never overwrite server data.
        task({
            synchronized(offlineGuard){
                require(started==epoch){"Sessione scaduta"}
                val rows=readExpenseQueue()
                require(rows.size<100){"Coda locale piena: sincronizzare prima di aggiungere altre spese"}
                val entry=JSONObject().put("owner",owner).put("trip",t.id).put("id",java.util.UUID.randomUUID().toString().replace("-","")).put("fields",normalized)
                writeExpenseQueue(rows+entry)
            }
        }){loadExpenseQueue(t.id);editor=null}
    }
    private fun syncExpenseQueue(t:TripPackage){
        val cfg=connection?:return
        val s=session
        if(locked||!foreground||s.isBlank()||busy||offlineSyncBusy||editor!=null||pdf!=null||pendingExpenses.isEmpty())return
        val owner=timelineOwner(cfg);val started=epoch
        val rows=pendingExpenses.toList()
        val payload=JSONObject().put("entries",org.json.JSONArray().apply{rows.forEach{put(JSONObject().put("id",it.str("id")).put("fields",it.getJSONObject("fields")))}})
        task({
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/expenses/sync",s,payload)
            val a=r.getJSONArray("accepted")
            val accepted=(0 until a.length()).map{a.getString(it)}.toSet()
            require(accepted==rows.map{it.str("id")}.toSet()){"Conferma sincronizzazione incompleta"}
            synchronized(offlineGuard){
                require(started==epoch){"Sessione scaduta"}
                writeExpenseQueue(readExpenseQueue().filterNot{it.str("owner")==owner&&it.str("trip")==t.id&&it.str("id") in accepted})
            }
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){updated->
            if(current?.id==t.id){
                // Switch to the fresh authoritative server view rather than mixing revisions and cached PDFs.
                current=updated;offline=false;loadExpenseQueue(t.id)
            }
        }
    }
    private fun discardExpenseQueueEntry(t:TripPackage,id:String){
        val cfg=connection?:return;val owner=timelineOwner(cfg);val started=epoch
        if(locked||busy)return
        task({synchronized(offlineGuard){require(started==epoch){"Sessione scaduta"};writeExpenseQueue(readExpenseQueue().filterNot{it.str("owner")==owner&&it.str("trip")==t.id&&it.str("id")==id})}}){loadExpenseQueue(t.id)}
    }
    private fun budgetOperation(t:TripPackage,action:String,body:JSONObject) {
        val cfg=connection?:return
        val s=session
        if(!canEdit()||busy||current?.id!=t.id||current?.revision!=t.revision)return
        task({
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/expenses/"+action,s,body.put("revision",t.revision))
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){current=it}
    }
    private var cameraFile:java.io.File?=null
    private var cameraUri:Uri?=null
    private fun clearReceipt(){
        cameraUri?.let{try{revokeUriPermission(it,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)}catch(_:Exception){}}
        cameraFile?.delete();cameraFile=null;cameraUri=null;receiptUri=null;receiptTarget=null
    }
    private val receiptCamera=registerForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val uri=cameraUri
        if(ok&&uri!=null&&cameraFile?.length()?.let{it>0}==true){
            receiptUri=uri
            try{revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)}catch(_:Exception){}
        }else clearReceipt()
    }
    private fun captureReceipt(t:TripPackage,index:Int){
        val cfg=connection?:return
        if(!canEdit()||busy)return
        clearReceipt()
        try{
            val dir=java.io.File(cacheDir,"receipt-capture").apply{mkdirs()}
            val file=java.io.File.createTempFile("receipt-",".jpg",dir);cameraFile=file
            val uri=androidx.core.content.FileProvider.getUriForFile(this,"uk.archis.nextdoviaggi.updates",file);cameraUri=uri
            receiptTarget=Triple(timelineOwner(cfg),t.id,t.revision to index)
            receiptCamera.launch(uri)
        }catch(e:Exception){clearReceipt();error="Fotocamera non disponibile"}
    }
    private var receiptTarget:Triple<String,String,Pair<Int,Int>>?=null
    private var receiptUri by mutableStateOf<Uri?>(null)
    private val receiptPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        receiptUri=uri
        if(uri==null)receiptTarget=null
    }
    private fun chooseReceipt(t:TripPackage,index:Int) {
        val cfg=connection?:return
        if(!canEdit()||busy)return
        clearReceipt();receiptTarget=Triple(timelineOwner(cfg),t.id,t.revision to index)
        receiptPicker.launch(arrayOf("application/pdf","image/jpeg","image/png","image/webp"))
    }
    private fun uploadReceipt(t:TripPackage,index:Int) {
        val cfg=connection?:return
        val uri=receiptUri?:return
        val target=receiptTarget?:return
        val s=session
        if(!canEdit()||busy||target!=Triple(timelineOwner(cfg),t.id,t.revision to index))return
        task({
            val raw=contentResolver.openInputStream(uri)?.use { input ->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                var n=input.read(buffer)
                while(n!=-1){require(out.size()+n<=10*1024*1024){"Ricevuta oltre 10 MB"};out.write(buffer,0,n);n=input.read(buffer)}
                out.toByteArray()
            }?:error("Ricevuta non disponibile")
            val r=TravelApi(cfg.str("url")).obj("/trips/"+segment(t.id)+"/expenses/receipt",s,JSONObject().put("revision",t.revision).put("index",index).put("content",Base64.encodeToString(raw,Base64.NO_WRAP)))
            TripPackage(r.getJSONObject("manifest"),r.getJSONObject("state"),emptyMap(),r.getInt("revision"),templates=bookingCatalog(r.optJSONArray("templates")))
        }){current=it;clearReceipt()}
    }
    @Composable private fun BudgetScreen(t:TripPackage) {
        Text("Budget e spese",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        var deleteIndex by remember(t.id,t.revision){mutableStateOf<Int?>(null)}
        var discardId by remember(t.id){mutableStateOf<String?>(null)}
        var convertConfirm by remember(t.id,t.revision){mutableStateOf(false)}
        val cfg=connection
        val b=t.manifest.optJSONObject("budget")
        val expenses=t.manifest.arr("expenses")
        val currency=b?.str("currency").orEmpty()
        val limit=b?.str("amount")?.toBigDecimalOrNull()
        fun money(v:java.math.BigDecimal)=v.setScale(2).toPlainString()
        val converted=expenses.map{e->
            when{
                e.str("currency")==currency -> e.str("amount").toBigDecimalOrNull()
                e.str("base_currency")==currency -> e.str("base_amount").toBigDecimalOrNull()
                else -> null
            }
        }
        val committed=converted.filterNotNull().fold(java.math.BigDecimal.ZERO){acc,n->acc+n}
        val missing=converted.count{it==null}
        TravelCard("Budget complessivo",if(limit!=null)currency+" "+money(limit) else "Non impostato"){
            if(limit!=null){
                Text("Spese e impegni conteggiati: "+currency+" "+money(committed))
                Text((if(missing>0)"Residuo parziale: " else "Residuo: ")+currency+" "+money(limit-committed))
                if(committed>limit)Text("ATTENZIONE: budget superato",color=Sand)
                if(missing>0)Text(missing.toString()+" spese senza controvalore nella valuta del budget, escluse dal calcolo.",color=Muted)
            }
            if(canEdit()){
                Action("Imposta / modifica budget",!busy){edit("budget",b?:JSONObject().put("currency","EUR"))}
                if(limit!=null&&missing>0)Action("Completa cambi mancanti (BCE)",!busy){convertConfirm=true}
            }
        }
        TravelCard("Spese e impegni per valuta","Importi originali, senza sommare automaticamente i prezzi delle prenotazioni"){
            fun line(rows:List<JSONObject>)=rows.groupBy{it.str("currency")}.entries.joinToString(" · "){(cur,list)->
                cur+" "+money(list.mapNotNull{it.str("amount").toBigDecimalOrNull()}.fold(java.math.BigDecimal.ZERO){acc,n->acc+n})
            }.ifBlank{"—"}
            Text("Totale: "+line(expenses))
            Text("Pagate: "+line(expenses.filter{it.str("status")=="Pagata"}))
            Text("Da sostenere: "+line(expenses.filter{it.str("status")=="Da sostenere"}))
            Text("Da verificare: "+line(expenses.filter{it.str("status") !in listOf("Pagata","Da sostenere")}))
            if(canEdit()){
                Action("Aggiungi spesa / ricevuta",!busy){edit("expense",JSONObject().put("currency",currency.ifBlank{"EUR"}).put("status","Da verificare"))}
                Action("Spesa rapida pagata",!busy){edit("expense",JSONObject().put("_quick",true).put("currency",currency.ifBlank{"EUR"}).put("status","Pagata").put("date",LocalDate.now().toString()))}
            }
            if(offline){
                Text("Archivio offline in sola lettura; puoi accodare nuove spese cifrate sul telefono.",color=Muted)
                Action("Registra spesa offline",!busy&&queueProblem.isBlank()){edit("expense",JSONObject().put("_quick",true).put("currency",currency.ifBlank{"EUR"}).put("status","Pagata").put("date",LocalDate.now().toString()))}
            }
        }
        val linkedBookings=expenses.map{it.str("booking_id")}.toSet()
        val unlinkedBookings=t.bookings.filter{it.str("price").isNotBlank()&&it.str("id") !in linkedBookings&&!Regex("annullat|cancellat|cancelled",RegexOption.IGNORE_CASE).containsMatchIn(it.str("status"))}
        if(unlinkedBookings.isNotEmpty())TravelCard("Importi delle prenotazioni da riconciliare","Importi originali non sommati ai totali per evitare duplicazioni o cambi presunti."){
            for(booking in unlinkedBookings){
                Text(booking.str("title")+" · "+booking.str("price"))
                ReconcileBookingPicker(t,booking,"expense",expenses)
                var confirmNew by remember(t.id,t.revision,booking.str("id")){mutableStateOf(false)}
                val registerAmount={
                    val proposal=(bookingPrice(booking.str("price"))?:JSONObject().put("amount","").put("currency","").put("status","Da verificare"))
                    proposal.put("title",booking.str("title")).put("category",booking.str("type")).put("booking_id",booking.str("id")).put("doc",booking.str("doc"))
                    edit("expense",proposal)
                }
                if(canEdit())Action("Registra importo",!busy){if(expenses.any{it.str("booking_id").isBlank()})confirmNew=true else registerAmount()}
                if(confirmNew)AlertDialog(onDismissRequest={confirmNew=false},title={Text("Nuova spesa?")},text={Text("Verifica che l’importo non sia già registrato. Puoi collegare una spesa esistente senza duplicarla.")},confirmButton={TextButton(onClick={confirmNew=false;registerAmount()}){Text("Prosegui")}},dismissButton={TextButton(onClick={confirmNew=false}){Text("Annulla")}})
            }
        }
        if(queueProblem.isNotBlank())Text(queueProblem,color=Sand)
        if(pendingExpenses.isNotEmpty())TravelCard("Spese da sincronizzare",pendingExpenses.size.toString()+" voci locali · non ancora incluse nei totali del server"){
            for(row in pendingExpenses){
                val fields=row.getJSONObject("fields")
                Text(fields.str("title")+" · "+fields.str("currency")+" "+fields.str("amount"))
                TextButton(onClick={discardId=row.str("id")},enabled=!busy){Text("Scarta voce locale",color=Sand)}
            }
            Action("Sincronizza ora",session.isNotBlank()&&!busy&&!offlineSyncBusy){syncExpenseQueue(t)}
        }
        discardId?.let{id->AlertDialog(onDismissRequest={discardId=null},title={Text("Scartare la voce locale?")},text={Text("Se era già stata ricevuta dal server, la spesa registrata non sarà cancellata.")},confirmButton={TextButton(onClick={discardId=null;discardExpenseQueueEntry(t,id)}){Text("Scarta")}},dismissButton={TextButton(onClick={discardId=null}){Text("Annulla")}})}
        if(limit!=null&&committed.signum()>0)TravelCard("Ripartizione per categoria",if(missing>0)"Importi convertiti · parziale" else currency){
            val categories=expenses.mapIndexedNotNull{index,e->converted[index]?.let{e.str("category").ifBlank{"Altro"} to it}}.groupBy({it.first},{it.second}).mapValues{(_,list)->list.fold(java.math.BigDecimal.ZERO){acc,n->acc+n}}.entries.sortedByDescending{it.value}
            for((name,value) in categories){
                Text(name+" · "+currency+" "+money(value))
                LinearProgressIndicator(progress={ (value.toDouble()/committed.toDouble()).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth(),color=Teal)
            }
        }
        expenses.forEachIndexed{index,e->
            TravelCard(e.str("title"),listOf(ItalianDateTime.date(e.str("date")),e.str("currency")+" "+e.str("amount"),e.str("category"),e.str("status").ifBlank{"Da verificare"}).filter{it.isNotBlank()}.joinToString(" · ")){
                t.bookings.firstOrNull{it.str("id")==e.str("booking_id")}?.let{Text("Prenotazione: "+it.str("title"))}
                if(e.str("notes").isNotBlank())Text(e.str("notes"))
                if(e.str("doc").isNotBlank())Action("Apri ricevuta"){viewPdf(e.str("doc"))}
                if(e.str("fx_source").isNotBlank())Text(e.str("fx_source")+" · "+ItalianDateTime.date(e.str("fx_date")),color=Muted)
                if(canEdit()){
                    Action("Modifica",!busy){edit("expense",JSONObject(e.toString()).apply{if(str("status").isBlank())put("status","Da verificare")},JSONObject().put("index",index))}
                    Action("Fotografa scontrino",!busy){captureReceipt(t,index)}
                    Action("Seleziona ricevuta PDF o foto",!busy){chooseReceipt(t,index)}
                    if(cfg!=null&&receiptUri!=null&&receiptTarget==Triple(timelineOwner(cfg),t.id,t.revision to index)){
                        Text("Ricevuta selezionata. Conferma il caricamento.",color=Muted)
                        Action("Carica ricevuta",!busy){uploadReceipt(t,index)}
                        TextButton(onClick={clearReceipt()}){Text("Annulla ricevuta")}
                    }
                    TextButton(onClick={deleteIndex=index},enabled=!busy){Text("Elimina spesa",color=Sand)}
                }
            }
        }
        deleteIndex?.let{index->AlertDialog(onDismissRequest={deleteIndex=null},title={Text("Eliminare la spesa?")},text={Text("La ricevuta resta nell’archivio documenti.")},confirmButton={TextButton(onClick={deleteIndex=null;budgetOperation(t,"delete",JSONObject().put("index",index))}){Text("Elimina")}},dismissButton={TextButton(onClick={deleteIndex=null}){Text("Annulla")}})}
        if(convertConfirm)AlertDialog(onDismissRequest={convertConfirm=false},title={Text("Cambio BCE indicativo")},text={Text("Applica il tasso di riferimento più recente solo alle spese senza controvalore. Non include commissioni bancarie.")},confirmButton={TextButton(onClick={convertConfirm=false;budgetOperation(t,"convert",JSONObject())}){Text("Converti")}},dismissButton={TextButton(onClick={convertConfirm=false}){Text("Annulla")}})
        Action("Torna alla panoramica"){section="Home"}
    }
    @Composable private fun Documents(t:TripPackage) {
        Text("Documenti e voucher",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        if(offline)Pill("PDF DISPONIBILI OFFLINE")
        documentMap(t).forEach{(name,title)->
            TravelCard(title.ifBlank{name},name){Action("Visualizza PDF"){viewPdf(name)}}
        }
    }
    @Composable private fun Guides(t:TripPackage) {
        Text("Guide pratiche",fontSize=26.sp,fontWeight=FontWeight.ExtraBold)
        for(g in t.guides)TravelCard(g.str("title"),g.str("summary")){
            if(g.str("category").isNotBlank())Pill(g.str("category"))
            val a=g.optJSONArray("items")
            if(a!=null)for(i in 0 until a.length())a.optJSONArray(i)?.let{Text(it.optString(0)+": "+it.optString(1),fontSize=13.sp,color=Muted)}
            if(g.str("doc").isNotBlank())Action("Apri guida PDF"){viewPdf(g.str("doc"))}
        }
    }
    @Composable private fun PdfScreen() {
        val bytes = pdf ?: return
        key(bytes) {
            NextDoPdfViewer(window=window, name=pdfName, count=pageCount, firstPage=pageBitmap,
                render={index -> renderPage(bytes,index).second}, busy=busy, message=pdfMessage, error=error,
                onClose={if(!busy)closePdf()}, onExport={exportPdf(it)}, onDismissMessage={pdfMessage="";error=""})
        }
    }
}
