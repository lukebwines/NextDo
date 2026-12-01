package uk.archis.nextdoviaggi

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.*
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import java.util.Locale

internal enum class NextDoArea(val subtitle:String) {
    HOME("DASHBOARD"), WORK("PROFESSIONALE"), PERSONAL("PERSONALE"), TRIPS("PERSONALE · VIAGGI"), SETTINGS("IMPOSTAZIONI")
}
private val ShellPanel:Color @Composable get()=MaterialTheme.colorScheme.surface
private val ShellMuted:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
private val ShellWhite:Color @Composable get()=MaterialTheme.colorScheme.onSurface
private val WorkBlue:Color @Composable get()=if(MaterialTheme.colorScheme.primary==Color(0xFF68C9BC)) Color(0xFF68C9BC) else Color(0xFF83B6FF)
private val PrivateTeal:Color @Composable get()=MaterialTheme.colorScheme.primary
private val ShellSand:Color @Composable get()=MaterialTheme.colorScheme.secondary

@Composable
internal fun NextDoNavigation(area:NextDoArea,enabled:Boolean,open:(NextDoArea)->Unit) {
    val destinations=listOf(
        Triple(NextDoArea.HOME,"Home",Icons.Default.Home),
        Triple(NextDoArea.WORK,"Lavoro",Icons.Default.Work),
        Triple(NextDoArea.PERSONAL,"Personale",Icons.Default.Person),
        Triple(NextDoArea.SETTINGS,"Impostazioni",Icons.Default.Settings))
    NavigationBar(containerColor=ShellPanel) {
        destinations.forEach{(target,label,icon)->
            val selected=area==target||(area==NextDoArea.TRIPS&&target==NextDoArea.PERSONAL)
            val accent=if(target==NextDoArea.WORK)WorkBlue else PrivateTeal
            NavigationBarItem(selected=selected,enabled=enabled,onClick={open(target)},
                icon={Icon(icon,label)},label={Text(label,style=MaterialTheme.typography.labelSmall,maxLines=2,textAlign=androidx.compose.ui.text.style.TextAlign.Center)},
                colors=NavigationBarItemDefaults.colors(indicatorColor=accent.copy(alpha=.18f),selectedIconColor=accent,selectedTextColor=accent,unselectedIconColor=ShellMuted,unselectedTextColor=ShellMuted))
        }
    }
}
@Composable
private fun ShellCard(title:String,subtitle:String,icon:ImageVector,accent:Color,enabled:Boolean=true,action:(()->Unit)?=null,content:@Composable ColumnScope.()->Unit={}) {
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=ShellPanel)){
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth().then(if(action!=null)Modifier.clickable(enabled=enabled,onClick=action) else Modifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(accent.copy(alpha=.13f)),contentAlignment=Alignment.Center){
                    Icon(icon,null,Modifier.size(25.dp),tint=accent)
                }
                Column(Modifier.weight(1f)){
                    Text(title,color=ShellWhite,fontWeight=FontWeight.Bold,fontSize=20.sp)
                    Text(subtitle,color=ShellMuted,fontSize=12.sp,lineHeight=17.sp)
                }
                if(action!=null)Icon(Icons.Default.ChevronRight,"Apri "+title,tint=accent)
            }
            content()
        }
    }
}
@Composable
private fun StatusTile(label:String,icon:ImageVector,accent:Color,modifier:Modifier=Modifier,value:String="—",enabled:Boolean=true,onClick:(()->Unit)?=null) {
    Column(modifier.clip(RoundedCornerShape(15.dp)).background(accent.copy(alpha=.08f)).then(if(onClick!=null)Modifier.clickable(enabled=enabled,onClick=onClick) else Modifier).padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Icon(icon,null,tint=accent)
        Text(label,color=ShellWhite,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
        Text(value,color=ShellMuted,fontSize=23.sp)
    }
}
@Composable
internal fun NextDoDashboard(enabled:Boolean,connected:Boolean,hasOffline:Boolean,agenda:WorkAgenda?,workConnected:Boolean,workBusy:Boolean,workError:String,openWork:(String)->Unit,onDetail:(Long)->Unit,onRefresh:()->Unit,onCreate:(String,String)->Unit,open:(NextDoArea)->Unit) {
    Text("La tua dashboard",fontSize=29.sp,fontWeight=FontWeight.ExtraBold,color=ShellWhite)
    Text(ItalianDateTime.date(LocalDate.now()),color=ShellMuted,fontSize=14.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={openWork("week")},enabled=enabled,modifier=Modifier.weight(1f)) {
            Icon(Icons.Default.CalendarToday,null,Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Agenda settimanale")
        }
        OutlinedButton(onClick={open(NextDoArea.TRIPS)},enabled=enabled,modifier=Modifier.weight(1f)) {
            Icon(Icons.Default.Flight,null,Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Viaggi")
        }
    }
    agenda?.let { data ->
        val todayCount=data.items.count { it.kind!="note"&&it.day==data.today }
        TextButton(onClick={openWork("today")},enabled=enabled&&!workBusy) {
            Text(if(todayCount==0) "Agenda di oggi" else "Oggi · $todayCount impegni",color=WorkBlue)
        }
    }
    if(agenda!=null){
        val today=runCatching{LocalDate.parse(agenda.today)}.getOrDefault(LocalDate.now())
        EleganceCalendar(agenda.items.filter{it.kind!="note"}.map{t->EleganceCalendarItem(t.day,t.title,t.kind,t.status=="review"){onDetail(t.id)}},today,enabled&&!workBusy,onCreate=if(agenda.canCreate)onCreate else null)
        EleganceWorkProgress(agenda.copy(items=agenda.items.filter{it.kind!="note"}),openWork,enabled&&!workBusy)
    }
    ShellCard("Professionale","Agenda, scadenze e appuntamenti",Icons.Default.Work,WorkBlue,enabled,{open(NextDoArea.WORK)}) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            StatusTile("Scadenze",Icons.Default.Event,WorkBlue,Modifier.weight(1f),agenda?.items?.count{it.kind=="task"}?.toString()?:"—",enabled){openWork("tasks")}
            StatusTile("Appuntamenti",Icons.Default.CalendarToday,WorkBlue,Modifier.weight(1f),agenda?.items?.count{it.kind=="appointment"}?.toString()?:"—",enabled){openWork("appointments")}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            StatusTile("Urgenti",Icons.Default.Warning,ShellSand,Modifier.weight(1f),agenda?.items?.count{it.urgent}?.toString()?:"—",enabled){openWork("urgent")}
            StatusTile("Da verificare",Icons.Default.FactCheck,WorkBlue,Modifier.weight(1f),agenda?.items?.count{it.kind!="note"&&it.status=="review"}?.toString()?:"—",enabled){openWork("review")}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            StatusTile("Da fare",Icons.Default.Checklist,WorkBlue,Modifier.weight(1f),agenda?.items?.count{it.kind!="note"&&it.status=="todo"}?.toString()?:"—",enabled){openWork("todo")}
            StatusTile("Senza data",Icons.Default.EventBusy,ShellSand,Modifier.weight(1f),agenda?.items?.count{it.kind!="note"&&it.day.isBlank()}?.toString()?:"—",enabled){openWork("undated")}
        }
        if(workError.isNotBlank())Text(workError,color=ShellSand,fontSize=12.sp)
        if(workConnected)TextButton(onClick=onRefresh,enabled=!workBusy&&enabled){Text("Aggiorna agenda")}
        Text(when{workBusy->"Aggiornamento agenda…";agenda!=null->"Ultima sincronizzazione: "+ItalianDateTime.dateTime(agenda.updated);workConnected->"Agenda non disponibile. Apri Lavoro per riprovare.";else->"Associa l’area professionale. I trattini non indicano assenza di impegni."},color=ShellMuted,fontSize=12.sp)
        agenda?.let{data->
            val entries=orderedWork(data.items.filter{it.kind!="note"})
            HorizontalDivider(color=ShellMuted.copy(alpha=.2f))
            Text("Attività aperte · "+entries.size,color=WorkBlue,fontWeight=FontWeight.Bold)
            if(entries.isEmpty())Text("Nessuna attività aperta",color=ShellMuted,fontSize=13.sp)
            var limit by androidx.compose.runtime.remember{androidx.compose.runtime.mutableIntStateOf(20)}
            for(t in entries.take(limit)){
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled=enabled&&!workBusy){onDetail(t.id)}.padding(vertical=8.dp,horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(t.title,color=ShellWhite,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                        Text((if(t.kind=="appointment")"Appuntamento" else "Attività")+" · "+t.timeLabel+" · "+statusName(t.status)+(if(t.overdue)if(t.kind=="appointment")" · Trascorso" else " · Scaduta" else ""),color=if(t.overdue||t.status=="review"||t.urgent)ShellSand else ShellMuted,fontSize=11.sp)
                    }
                    Icon(Icons.Default.ChevronRight,"Apri dettaglio",tint=WorkBlue)
                }
            }
            if(entries.size>limit)TextButton(onClick={limit+=20}){Text("Mostra altre "+minOf(20,entries.size-limit)+" voci")}
        }
        OutlinedButton(onClick={openWork("notes")},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("Note professionali",color=WorkBlue)}
        OutlinedButton(onClick={openWork("all")},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("Tutte le attività",color=WorkBlue)}
    }
    ShellCard("Personale","Il tuo spazio riservato",Icons.Default.Person,PrivateTeal,enabled,{open(NextDoArea.PERSONAL)}) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Icon(Icons.Default.Flight,null,tint=PrivateTeal)
            Column(Modifier.weight(1f)){
                Text("Viaggi",fontWeight=FontWeight.SemiBold,color=ShellWhite)
                Text(when{connected->"Archivio online";hasOffline->"Copia offline disponibile";else->"Collega o sblocca Viaggi"},fontSize=12.sp,color=ShellMuted)
            }
            TextButton(onClick={open(NextDoArea.TRIPS)},enabled=enabled){Text("Apri")}
        }
    }
}
@Composable
internal fun PersonalLanding(enabled:Boolean,appearance:JSONObject?,connected:Boolean,problem:String,photoPending:Boolean,save:(JSONObject)->Unit,choosePhoto:()->Unit,uploadPhoto:()->Unit,items:List<JSONObject>?,openItems:(String)->Unit,alertsEnabled:Boolean,toggleAlerts:()->Unit,openTransfers:()->Unit,editItem:(JSONObject)->Unit,openTrips:()->Unit) {
    val theme=appearance?.optString("theme","dark")?:"dark"
    val palette=appearance?.optString("palette","ocean")?:"ocean"
    val background=appearance?.optString("background","gradient")?:"gradient"
    val light=theme=="light"
    val accent=when(palette){"forest"->Color(0xFF9EE0A3);"sunset"->Color(0xFFFFD49A);"lavender"->Color(0xFFCBBaff);else->PrivateTeal}
    val start=when(palette){"forest"->Color(0xFF183F37);"sunset"->Color(0xFF663A55);"lavender"->Color(0xFF39376D);else->if(PrivateTeal==Color(0xFF68C9BC)) Color(0xFF243B38) else Color(0xFF163651)}
    val end=when(palette){"forest"->Color(0xFF44784B);"sunset"->Color(0xFFB26B45);"lavender"->Color(0xFF7463A7);else->if(PrivateTeal==Color(0xFF68C9BC)) Color(0xFF42645C) else Color(0xFF176E71)}
    val cardColor=if(light)Color.White else ShellPanel
    val textColor=if(light)Color(0xFF172B3D) else ShellWhite
    val muted=if(light)Color(0xFF475569) else ShellMuted
    val jpeg=appearance?.optString("photo","")?.takeIf{it!="null"}.orEmpty()
    val bitmap=remember(jpeg,background){if(background=="photo"&&jpeg.length<=650000&&jpeg.isNotBlank())runCatching{val bytes=Base64.decode(jpeg,Base64.DEFAULT);BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()}.getOrNull()else null}
    var customize by remember { mutableStateOf(false) }
    var selectedTheme by remember(theme){mutableStateOf(theme)}
    var selectedPalette by remember(palette){mutableStateOf(palette)}
    var selectedBackground by remember(background){mutableStateOf(background)}
    Box(Modifier.fillMaxWidth().height(if(bitmap==null) 92.dp else 128.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(start,if(background=="plain")start else end)))){
        bitmap?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop);Box(Modifier.fillMaxSize().background(Color(0x99071526))) }
        Text("Area personale",Modifier.align(Alignment.BottomStart).padding(18.dp),color=Color.White,fontSize=26.sp,fontWeight=FontWeight.Bold)
    }
    for((key,title,icon) in listOf(
        Triple("task","Attività e promemoria",Icons.Default.Checklist),
        Triple("deadline","Scadenze",Icons.Default.Event),
        Triple("appointment","Appuntamenti",Icons.Default.CalendarToday),
        Triple("note","Note personali",Icons.Default.Description),
        Triple("trips","Viaggi",Icons.Default.Flight))){
        val subset=items?.filter{it.str("kind")==key&&it.str("status")!="done"}
        val subtitle=if(key=="trips")"Itinerari, prenotazioni, PDF, guide e Diario di bordo" else subset?.let{if(key=="note")it.size.toString()+" note" else it.size.toString()+" aperti · "+it.count{x->x.str("status")=="review"}+" da verificare"}?:"Agenda non disponibile"
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=cardColor)){
            Row(Modifier.fillMaxWidth().clickable(enabled=enabled){if(key=="trips")openTrips() else openItems(key)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(start),contentAlignment=Alignment.Center){Icon(icon,null,tint=accent)}
                Column(Modifier.weight(1f)){Text(title,color=textColor,fontWeight=FontWeight.Bold,fontSize=17.sp);Text(subtitle,color=muted,fontSize=13.sp)}
                Icon(Icons.Default.ChevronRight,"Apri "+title,tint=if(light)start else accent)
            }
        }
    }
    if(items!=null&&connected){
        EleganceCalendar(items.filter{it.str("status")!="done"&&it.str("due_at").take(10).matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))}.map{x->
            EleganceCalendarItem(x.str("due_at").take(10),x.str("title"),x.str("kind"),x.str("status")=="review"){editItem(x)}
        },enabled=enabled,onCreate={kind,day->editItem(JSONObject().put("kind",kind).put("due_at",day))},personal=true)
    }
    Card(colors=CardDefaults.cardColors(containerColor=cardColor),shape=RoundedCornerShape(18.dp)){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            TextButton(onClick={customize=!customize},enabled=enabled){Text(if(customize)"Chiudi personalizzazione" else "Personalizza il tuo spazio",color=if(light)start else accent)}
            if(problem.isNotBlank())Text(problem,color=muted,fontSize=12.sp)
            if(customize){
                if(!connected)Text("Collega e sblocca Viaggi per sincronizzare le preferenze.",color=muted,fontSize=13.sp)
                Text("Tema",color=textColor,fontWeight=FontWeight.SemiBold)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    for((key,label) in listOf("dark" to "Scuro","light" to "Chiaro"))FilterChip(selectedTheme==key,{selectedTheme=key},{Text(label)},enabled=enabled&&connected)
                }
                Text("Colore",color=textColor,fontWeight=FontWeight.SemiBold)
                for(row in listOf(listOf("ocean" to "Oceano","forest" to "Bosco"),listOf("sunset" to "Tramonto","lavender" to "Lavanda"))){
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){for((key,label) in row)FilterChip(selectedPalette==key,{selectedPalette=key},{Text(label)},enabled=enabled&&connected)}
                }
                Text("Sfondo",color=textColor,fontWeight=FontWeight.SemiBold)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for((key,label) in listOf("gradient" to "Sfumatura","plain" to "Tinta unita"))FilterChip(selectedBackground==key,{selectedBackground=key},{Text(label)},enabled=enabled&&connected)
                }
                if(jpeg.isNotBlank())FilterChip(selectedBackground=="photo",{selectedBackground="photo"},{Text("Fotografia")},enabled=enabled&&connected)
                Button(onClick={save(JSONObject().put("theme",selectedTheme).put("palette",selectedPalette).put("background",selectedBackground))},enabled=enabled&&connected,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=Color(0xFF10212B))){Text("Salva aspetto")}
                OutlinedButton(onClick=choosePhoto,enabled=enabled&&connected,modifier=Modifier.fillMaxWidth()){Text("Scegli fotografia",color=if(light)start else accent)}
                if(photoPending)Button(onClick=uploadPhoto,enabled=enabled&&connected,modifier=Modifier.fillMaxWidth()){Text("Carica fotografia selezionata")}
                if(jpeg.isNotBlank())TextButton(onClick={save(JSONObject().put("clear_photo",true))},enabled=enabled&&connected){Text("Rimuovi fotografia",color=if(light)start else accent)}
                TextButton(onClick={save(JSONObject().put("theme","dark").put("palette","ocean").put("background","gradient").put("clear_photo",true))},enabled=enabled&&connected){Text("Ripristina aspetto",color=if(light)start else accent)}
            }
        }
    }
    Card(colors=CardDefaults.cardColors(containerColor=cardColor),shape=RoundedCornerShape(18.dp)){
        Column(Modifier.fillMaxWidth().padding(16.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("Promemoria personali",Modifier.weight(1f),color=textColor,fontWeight=FontWeight.Bold)
                Switch(checked=alertsEnabled,onCheckedChange={toggleAlerts()},enabled=enabled&&(connected||alertsEnabled))
            }
            Text("Avvisi riservati anche offline dopo la sincronizzazione. Gli orari sono indicativi e dipendono da Android.",color=muted,fontSize=12.sp)
        }
    }
    TextButton(onClick=openTransfers,enabled=enabled&&connected){Text("Sposta / riclassifica impegni sul web",color=PrivateTeal)}
}

private val privateAgendaNames = mapOf("task" to "Attività e promemoria", "deadline" to "Scadenze", "appointment" to "Appuntamenti", "note" to "Note personali")

@Composable
internal fun PrivateAgendaScreen(kind:String,items:List<JSONObject>?,appearance:JSONObject?,enabled:Boolean,problem:String,back:()->Unit,refresh:()->Unit,edit:(JSONObject)->Unit,complete:(JSONObject)->Unit,reschedule:(JSONObject)->Unit){
    val light=appearance?.optString("theme")=="light"
    val panel=if(light)Color.White else ShellPanel
    val ink=if(light)Color(0xFF172B3D) else ShellWhite
    val muted=if(light)Color(0xFF475569) else ShellMuted
    val accent=if(light)Color(0xFF176E71) else PrivateTeal
    var query by remember(kind){mutableStateOf("")}
    var filter by remember(kind){mutableStateOf("all")}
    TextButton(onClick=back){Text("← Area personale")}
    Text(privateAgendaNames[kind].orEmpty(),color=ShellWhite,fontSize=28.sp,fontWeight=FontWeight.Bold)
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Button(onClick={edit(JSONObject().put("kind",kind))},enabled=enabled){Text("+ Nuovo")}
        OutlinedButton(onClick=refresh,enabled=enabled){Text("Aggiorna")}
    }
    if(problem.isNotBlank())Text(problem,color=ShellSand)
    if(items==null)Text("Agenda non disponibile. Verifica il collegamento a NextDo.",color=ShellMuted)
    else {
        OutlinedTextField(query,{query=it},label={Text(if(kind=="note")"Cerca note" else "Cerca impegni")},singleLine=true,modifier=Modifier.fillMaxWidth())
        if(kind!="note")Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            for((value,label) in listOf("all" to "Tutti", "open" to "Aperti", "done" to "Completati")){
                FilterChip(filter==value,{filter=value},{Text(label)})
            }
        }
        val rows=items.filter{item ->
            val done=item.str("status")=="done"
            item.str("kind")==kind && (filter=="all" || (filter=="done")==done) &&
                (item.str("title").contains(query.trim(),ignoreCase=true) || item.str("description").contains(query.trim(),ignoreCase=true))
        }
        if(rows.isEmpty())Text("Nessun elemento.",color=ShellMuted)
        for(item in rows){
            val status=when(item.str("status")){"review"->"Da verificare";"done"->"Completato";else->"Da fare"}
            Card(Modifier.fillMaxWidth().clickable(enabled=enabled){edit(item)},colors=CardDefaults.cardColors(containerColor=panel),shape=RoundedCornerShape(18.dp)){
                Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(item.str("title"),color=ink,fontWeight=FontWeight.Bold,fontSize=17.sp)
                        if(kind=="note")Text(item.str("description").take(160),color=muted,fontSize=13.sp)
                        else {
                            Text(ItalianDateTime.dateTime(item.str("due_at")).takeIf{it.isNotBlank()&&it!="null"}?:"Senza data",color=muted,fontSize=13.sp)
                            Text(status,color=accent,fontSize=12.sp)
                        }
                        if(kind!="note"&&item.str("status")!="done"&&item.str("id").isNotBlank())TextButton(onClick={reschedule(item)},enabled=enabled){Text("Riprogramma",color=accent)}
                        if(item.str("recurrence") !in listOf("","none"))Text("Ricorrente",color=muted,fontSize=12.sp)
                        if(item.str("snoozed_until").let{it.isNotBlank()&&it!="null"})Text("Rinviato: "+ItalianDateTime.dateTime(item.str("snoozed_until")),color=muted,fontSize=12.sp)
                    }
                    if(kind!="note"&&item.str("status")!="done"&&item.str("id").isNotBlank())IconButton(onClick={
                        complete(item)
                    },enabled=enabled){Icon(Icons.Default.Check,"Completa",tint=accent)}
                    Icon(Icons.Default.ChevronRight,"Apri",tint=accent)
                }
            }
        }
    }
}

@Composable
internal fun PrivateItemEditor(item:JSONObject,appearance:JSONObject?,enabled:Boolean,error:String,save:(String,JSONObject)->Unit,delete:(String)->Unit,snooze:(String,Int)->Unit,attachments:@Composable ()->Unit,close:()->Unit){
    val kind=item.str("kind")
    val isNote=kind=="note"
    val quick=item.optBoolean("_quick_reschedule")
    val light=appearance?.optString("theme")=="light"
    var remove by remember(item){mutableStateOf(false)}
    val id=item.optString("id","")
    var title by remember(item){mutableStateOf(item.str("title"))}
    var desc by remember(item){mutableStateOf(item.str("description"))}
    var type by remember(item){mutableStateOf(item.str("kind").ifBlank{kind})}
    var day by remember(item){mutableStateOf(item.str("due_at").takeIf{it!="null"}.orEmpty().take(10).ifBlank{if(id.isBlank()&&kind!="task"&&!isNote)LocalDate.now().toString() else ""})}
    var time by remember(item){mutableStateOf(item.str("due_at").takeIf{it.length>=16}.orEmpty().drop(11).take(5))}
    var status by remember(item){mutableStateOf(item.str("status").ifBlank{"todo"})}
    var priority by remember(item){mutableStateOf(item.str("priority").ifBlank{"normal"})}
    var recurrence by remember(item){mutableStateOf(item.str("recurrence").ifBlank{"none"})}
    val reviewedUndated=id.isNotBlank()&&item.str("status") in listOf("review","done")&&item.str("due_at").let{it.isBlank()||it=="null"}
    val validDate=day.isBlank()||runCatching{LocalDate.parse(day);true}.getOrDefault(false)
    val validTime=time.isBlank()||(day.isNotBlank()&&runCatching{java.time.LocalTime.parse(time);time.length==5}.getOrDefault(false))
    val creationTitle=when(kind){"note"->"Nuova nota personale";"deadline"->"Nuova scadenza";"appointment"->"Nuovo appuntamento";else->"Nuova attività o promemoria"}
    var advanced by remember(item){mutableStateOf(id.isNotBlank())}
    val initialDay=remember(item){day}
    val initialTime=remember(item){time}
    val changed=title!=item.str("title")||desc!=item.str("description")||type!=kind||day!=initialDay||time!=initialTime||status!=item.str("status").ifBlank{"todo"}||priority!=item.str("priority").ifBlank{"normal"}||recurrence!=item.str("recurrence").ifBlank{"none"}
    var discard by remember(item){mutableStateOf(false)}
    val cancel:()->Unit={if(enabled){if(changed)discard=true else close()}}
    AlertDialog(onDismissRequest=cancel,title={Text(if(quick)"Riprogramma impegno" else if(id.isBlank())creationTitle else if(isNote)"Modifica nota personale" else "Modifica impegno")},text={
        Column(Modifier.heightIn(max=470.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(quick)Text(title) else OutlinedTextField(title,{title=it},label={Text("Titolo")},singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth())
            if(isNote)OutlinedTextField(desc,{desc=it},label={Text("Testo della nota")},minLines=5,enabled=enabled,modifier=Modifier.fillMaxWidth())
            if(!isNote)DateField("Data",day,{day=it;if(it.isBlank())time=""},enabled=enabled,clearable=!quick&&(type=="task"||status=="review"||(status=="done"&&reviewedUndated)),appearance=PickerAppearance(light,appearance?.optString("palette").orEmpty()))
            if(!isNote)TimeField("Ora facoltativa",time,{time=it},enabled=enabled&&day.isNotBlank(),appearance=PickerAppearance(light,appearance?.optString("palette").orEmpty()))
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
            if(id.isNotBlank()&&!quick)attachments()
            if(isNote&&id.isNotBlank())TextButton(onClick={remove=true},enabled=enabled){Text("Elimina nota")}
            if(!isNote&&!quick)TextButton(onClick={advanced=!advanced}){Text(if(advanced)"Nascondi impostazioni avanzate" else "Impostazioni avanzate")}
            if(!isNote&&!quick&&advanced){
            for((k,label) in privateAgendaNames.filterKeys{it!="note"})FilterChip(selected=type==k,onClick={type=k},label={Text(label)},enabled=enabled)
            if(type=="task"&&day.isNotBlank()){
                Text("Ripetizione")
                for((k,label) in listOf("none" to "Mai","daily" to "Ogni giorno","weekly" to "Ogni settimana","monthly" to "Ogni mese","yearly" to "Ogni anno"))FilterChip(selected=recurrence==k,onClick={recurrence=k},label={Text(label)})
            }
            for((k,label) in listOf("review" to "Da verificare","todo" to "Da fare","done" to "Completato"))FilterChip(selected=status==k,onClick={status=k},label={Text(if(item.str("status")=="review"&&k=="todo")"Conferma" else if(item.str("status")=="review"&&k=="done")"Conferma e completa" else label)})
            for((k,label) in listOf("low" to "Bassa","normal" to "Normale","high" to "Alta","urgent" to "Urgente"))FilterChip(selected=priority==k,onClick={priority=k},label={Text(label)})
            OutlinedTextField(desc,{desc=it},label={Text("Descrizione / email originale")},minLines=3,enabled=enabled,modifier=Modifier.fillMaxWidth())
            if(id.isNotBlank()&&item.str("kind")=="task"&&item.str("status")!="done"){
                Text("Rinvia promemoria")
                for((minutes,label) in listOf(10 to "10 minuti",30 to "30 minuti",60 to "1 ora",1440 to "24 ore",0 to "Annulla rinvio"))TextButton(onClick={snooze(id,minutes);close()},enabled=enabled){Text(label)}
            }
            if(id.isNotBlank())TextButton(onClick={remove=true},enabled=enabled){Text("Elimina")}
            }
        }
    },confirmButton={TextButton(enabled=enabled&&title.isNotBlank()&&validDate&&validTime&&(if(quick)day.isNotBlank() else isNote||type=="task"||status=="review"||day.isNotBlank()||(status=="done"&&reviewedUndated)),onClick={
        val due=if(isNote)JSONObject.NULL else ItalianDateTime.storedDue(item.str("due_at"),day,time)?:JSONObject.NULL
        if(quick)save(id,JSONObject().put("due_at",due).put("expected_due",item.opt("due_at")?:JSONObject.NULL))
        else save(id,JSONObject().put("title",title).put("description",desc).put("kind",type).put("due_at",due).put("status",status).put("priority",priority).put("recurrence",if(type=="task"&&day.isNotBlank())recurrence else "none").put("expected_due",item.opt("due_at")?:JSONObject.NULL))
    }){Text(if(quick)"Salva nuova data" else if(item.str("status")=="review"&&status=="done")"Conferma e completa" else if(item.str("status")=="review"&&status=="todo")"Conferma" else "Salva")}},dismissButton={TextButton(onClick=cancel,enabled=enabled){Text("Annulla")}})
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("Annullare le modifiche?")},text={Text("Le modifiche non salvate andranno perse.")},confirmButton={TextButton(onClick={discard=false;close()}){Text("Abbandona")}},dismissButton={TextButton(onClick={discard=false}){Text("Continua")}})
    if(remove)AlertDialog(onDismissRequest={remove=false},title={Text("Eliminare l'impegno?")},confirmButton={TextButton(onClick={remove=false;delete(id);close()},enabled=enabled){Text("Elimina")}},dismissButton={TextButton(onClick={remove=false}){Text("Annulla")}})
}
