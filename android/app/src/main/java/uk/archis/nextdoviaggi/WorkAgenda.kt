package uk.archis.nextdoviaggi

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class WorkItem(val id:Long,val title:String,val kind:String,val priority:String,val status:String,val day:String,val instant:String,val overdue:Boolean,val revision:String,val acknowledged:Boolean,val description:String="") {
    val urgent get()=kind!="note"&&(priority=="high"||priority=="critical")
    val timeLabel get()=if(day.isBlank())"Data da definire" else ItalianDateTime.date(day)+(if(instant.isNotBlank())" · "+ItalianDateTime.dateTime(instant).substringAfter(" ",instant) else if(kind=="appointment")" · orario da definire" else "")
}
internal data class WorkProjectSummary(val title:String,val total:Int,val done:Int)
internal data class WorkAgenda(val items:List<WorkItem>,val today:String,val weekStart:String,val timezone:String,val updated:String,val name:String,val projects:List<WorkProjectSummary>?=null,val canCreate:Boolean=false)
internal class WorkApi(private val base:String){
    private val api=TravelApi(base)
    fun pair(code:String):JSONObject {
        val result=api.obj("/work/pair",data=JSONObject().put("code",code.trim()).put("label","Android "+android.os.Build.MODEL.take(60)))
        return JSONObject().put("url",base.trim()).put("token",result.getString("device_token"))
    }
    fun agenda(token:String,completed:Boolean=false):WorkAgenda {
        val items=mutableListOf<WorkItem>();var after=0L;var first:JSONObject?=null
        do {
            val page=api.obj("/work/agenda?after=$after&completed=$completed&include_notes=true",token)
            if(first==null)first=page
            for(t in page.arr("items")){
                items.add(WorkItem(t.getLong("id"),t.str("title"),t.str("kind"),t.str("priority"),t.str("status"),t.str("day"),t.str("instant"),t.optBoolean("overdue"),t.str("revision"),t.optBoolean("acknowledged"),t.str("description")))
            }
            if(page.isNull("next_after"))break
            val next=page.getLong("next_after")
            require(next>after&&items.size<=20000){"Agenda troppo grande: sincronizzazione incompleta"}
            after=next
        }while(true)
        val p=first?:error("Agenda non disponibile")
        val projects=if(p.has("projects"))p.arr("projects").map{WorkProjectSummary(it.str("title"),it.optInt("total"),it.optInt("done"))}else null
        return WorkAgenda(items,p.str("today"),p.str("week_start"),p.str("timezone"),p.str("updated_at"),p.str("display_name"),projects,p.optBoolean("can_create"))
    }
    fun create(token:String,body:JSONObject)=api.obj("/work/agenda",token,body)
    fun edit(token:String,id:Long,body:JSONObject)=api.obj("/work/agenda/$id/edit",token,body)
    fun reschedule(token:String,id:Long,body:JSONObject)=api.obj("/work/agenda/$id/reschedule",token,body)
    fun action(token:String,id:Long,revision:String,action:String,courseId:Long?)=
        api.obj("/work/agenda/$id/action",token,JSONObject().put("revision",revision).put("action",action).apply {
            courseId?.let { put("course_id",it) }
        })
    fun acknowledge(token:String,id:Long,revision:String)=api.obj("/work/agenda/"+id+"/ack",token,JSONObject().put("revision",revision))
    fun review(token:String,id:Long,revision:String,action:String)=api.obj("/work/agenda/"+id+"/review",token,JSONObject().put("revision",revision).put("action",action))
    fun detail(token:String,id:Long)=api.obj("/work/agenda/"+id,token)
    fun revoke(token:String)=api.obj("/work/revoke",token,JSONObject())
}
private val Blue:Color @Composable get()=if(MaterialTheme.colorScheme.primary==Color(0xFF68C9BC)) Color(0xFF68C9BC) else Color(0xFF83B6FF)
private val SandWork:Color @Composable get()=MaterialTheme.colorScheme.secondary
private val MutedWork:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
private val PanelWork:Color @Composable get()=MaterialTheme.colorScheme.surface
private val RedWork=Color(0xFFFF9595)
internal fun workMatches(t:WorkItem,filter:String):Boolean=when{
    filter=="notes"->t.kind=="note"
    t.kind=="note"->filter=="done"
    else->when(filter){
    "tasks"->t.kind=="task"
    "appointments"->t.kind=="appointment"
    "todo"->t.status=="todo"
    "doing","waiting"->t.status==filter
    "urgent"->t.urgent
    "review"->t.status=="review"
    "late"->t.overdue&&t.kind=="task"
    "past"->t.overdue&&t.kind=="appointment"
    "undated"->t.day.isBlank()
    else->true
    }
}
internal fun orderedWork(items:List<WorkItem>)=items.sortedWith(compareBy<WorkItem>{if(it.overdue)0 else if(it.urgent)1 else if(it.status=="review")2 else 3}.thenBy{it.day.ifBlank{"9999"}}.thenBy{it.instant}.thenBy{it.id})
internal fun statusName(value:String)=when(value){"review"->"Da verificare";"todo"->"Da fare";"doing"->"In corso";"waiting"->"In attesa";"done"->"Completata";else->value}
private fun priorityName(value:String)=when(value){"critical"->"Critica";"high"->"Alta";"low"->"Bassa";else->"Normale"}
@Composable
private fun WorkCard(title:String,action:(()->Unit)?=null,body:@Composable ColumnScope.()->Unit){
    Card(Modifier.fillMaxWidth().then(if(action!=null)Modifier.clickable(onClick=action) else Modifier),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=PanelWork)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(title,color=Blue,fontWeight=FontWeight.Bold,fontSize=18.sp)
            body()
        }
    }
}
@Composable
internal fun WorkScreen(connected:Boolean,agenda:WorkAgenda?,busy:Boolean,error:String,defaultUrl:String,onPair:(String,String)->Unit,onRefresh:()->Unit,onDetail:(Long)->Unit,onDisconnect:()->Unit,onAck:(Long,String)->Unit,initialFilter:String="all",completedItems:List<WorkItem>?=null,loadCompleted:()->Unit={},onCreate:(String,String)->Unit={_,_->}){
    var url by remember(defaultUrl){mutableStateOf(defaultUrl)}
    var code by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    var filter by remember(initialFilter){mutableStateOf(initialFilter)}
    var chosen by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    var offset by remember{mutableIntStateOf(0)}
    var showStatusFilter by remember{mutableStateOf(false)}
    var showCalendar by remember(initialFilter){mutableStateOf(initialFilter=="week")}
    var visible by remember(filter,chosen,offset){mutableIntStateOf(50)}
    Text("Agenda professionale",fontSize=27.sp,fontWeight=FontWeight.ExtraBold)
    if(error.isNotBlank())Text(error,color=RedWork,fontSize=13.sp)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(!connected){
        WorkCard("Associazione dedicata"){
            Text("In NextDo Web, dalla Dashboard, apri NextDo Android · Professionale e genera un codice monouso. L’associazione Viaggi non viene modificata.",color=MutedWork,fontSize=13.sp)
            OutlinedTextField(url,{url=it},label={Text("URL HTTPS NextDo")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(code,{code=it},label={Text("Codice monouso")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!busy,modifier=Modifier.fillMaxWidth())
            Button(onClick={val v=code;code="";onPair(url,v)},enabled=!busy&&url.isNotBlank()&&code.isNotBlank()){Text("Associa Professionale")}
        }
        return
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        OutlinedButton(onClick=onRefresh,enabled=!busy){Text("Aggiorna")}
        TextButton(onClick={confirm=true},enabled=!busy){Text("Disassocia",color=SandWork)}
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Disassociare Professionale?")},text={Text("L’associazione professionale verrà rimossa. Viaggi resta invariato.")},confirmButton={TextButton(onClick={confirm=false;onDisconnect()}){Text("Disassocia")}},dismissButton={TextButton(onClick={confirm=false}){Text("Annulla")}})
    if(agenda==null){if(!busy&&error.isBlank())Text("Agenda non disponibile. Usa Aggiorna per riprovare.",color=MutedWork);return}
    Text(agenda.name+" · "+agenda.timezone,color=MutedWork,fontSize=13.sp)
    Text("Aggiornata: "+ItalianDateTime.dateTime(agenda.updated),color=MutedWork,fontSize=12.sp)
    val monday=LocalDate.parse(agenda.weekStart).plusWeeks(offset.toLong())
    val sunday=monday.plusDays(6)
    val items=agenda.items
    fun inWeek(t:WorkItem)=t.kind!="note"&&t.day.isNotBlank()&&t.day>=monday.toString()&&t.day<=sunday.toString()
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(filter!="done",{filter="all";chosen=""},{Text("Aperti")})
        FilterChip(filter=="done",{filter="done";loadCompleted()},{Text("Completati")},enabled=!busy)
    }
    OutlinedTextField(query,{query=it},label={Text("Cerca nell’agenda")},singleLine=true,modifier=Modifier.fillMaxWidth())
    if(filter!="done") {
        Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)) {
                TextButton(onClick={showStatusFilter=true}){Text("Filtri")}
                DropdownMenu(expanded=showStatusFilter,onDismissRequest={showStatusFilter=false}) {
                    for ((value,label) in listOf(
                        "all" to "Tutti gli aperti", "today" to "Oggi", "todo" to "Da fare",
                        "doing" to "In corso", "waiting" to "In attesa", "review" to "Da verificare",
                        "tasks" to "Scadenze e attività", "appointments" to "Appuntamenti", "notes" to "Note professionali",
                        "urgent" to "Urgenti", "late" to "Scadute", "past" to "Appuntamenti trascorsi",
                        "undated" to "Senza data"
                    )) {
                        DropdownMenuItem(text={Text(label)},onClick={filter=value;chosen="";showStatusFilter=false})
                    }
                }
            }
            TextButton(onClick={showCalendar=!showCalendar}){
                Text(if(showCalendar)"Nascondi calendario" else "Mostra calendario")
            }
        }
        if(showCalendar)WorkCard("Settimana"){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                IconButton(onClick={offset--;chosen="";filter="week"}){Icon(Icons.Default.KeyboardArrowLeft,"Settimana precedente")}
                Text(ItalianDateTime.date(monday)+" – "+ItalianDateTime.date(sunday),fontSize=13.sp)
                IconButton(onClick={offset++;chosen="";filter="week"}){Icon(Icons.Default.KeyboardArrowRight,"Settimana successiva")}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
                for(i in 0L..6L){
                    val d=monday.plusDays(i);val ds=d.toString();val count=items.count{it.kind!="note"&&it.day==ds}
                    TextButton(onClick={chosen=if(chosen==ds)"" else ds;filter="week"},modifier=Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if(chosen==ds||ds==agenda.today)Blue.copy(alpha=.17f) else if(Blue==Color(0xFF68C9BC)) MaterialTheme.colorScheme.surfaceVariant else Color(0xFF203449)),contentPadding=PaddingValues(0.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally){
                            Text(d.format(DateTimeFormatter.ofPattern("EEE",Locale.ITALIAN)).take(3),fontSize=9.sp)
                            Text(d.dayOfMonth.toString(),fontWeight=FontWeight.Bold,fontSize=14.sp)
                            Text(count.toString(),color=MutedWork,fontSize=10.sp)
                        }
                    }
                }
            }
            DateField("Vai a una data",chosen,{value->chosen=value;filter="week";if(value.isNotBlank())offset=java.time.temporal.ChronoUnit.WEEKS.between(LocalDate.parse(agenda.weekStart),LocalDate.parse(value).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))).toInt()},clearable=true,fallback=monday)
            TextButton(onClick={offset=0;chosen="";filter="week"}){Text("Torna alla settimana corrente")}
            if(agenda.canCreate&&chosen.isNotBlank()){
                TextButton(onClick={onCreate("task",chosen)},enabled=!busy){Text("+ Nuova scadenza / attività")}
                TextButton(onClick={onCreate("appointment",chosen)},enabled=!busy){Text("+ Nuovo appuntamento")}
            }
        }
    }
    val label=when(filter){"done"->"Archivio · Completati";"today"->"Impegni di oggi";"doing"->"In corso";"waiting"->"In attesa";"tasks"->"Scadenze e attività";"appointments"->"Appuntamenti";"notes"->"Note professionali";"todo"->"Da fare";"urgent"->"Urgenti";"review"->"Da verificare";"late"->"Scadute";"past"->"Appuntamenti trascorsi";"all"->"Tutte le voci aperte";"undated"->"Senza data";else->ItalianDateTime.date(chosen).ifBlank{"Scadenze e appuntamenti della settimana"}}
    val shown=orderedWork((if(filter=="done")completedItems.orEmpty() else items).filter{item ->
        val matchesFilter=when(filter){
            "week"->inWeek(item)&&(chosen.isBlank()||item.day==chosen)
            "today"->item.kind!="note"&&item.day==agenda.today
            else->workMatches(item,filter)
        }
        matchesFilter && (item.title.contains(query.trim(),ignoreCase=true)||item.description.contains(query.trim(),ignoreCase=true))
    })
    Text(label+" · "+shown.size,fontSize=18.sp,fontWeight=FontWeight.Bold)
    if(shown.isEmpty()){
        val emptyLabel=when {
            filter!="done" || completedItems!=null -> "Nessuna voce in questo filtro."
            busy -> "Caricamento dei completati…"
            else -> "Seleziona Completati per ricaricare l’archivio."
        }
        Text(emptyLabel,color=MutedWork)
    }
    for(t in shown.take(visible)){
        WorkCard(t.title,if(!busy){{onDetail(t.id)}} else null){
            if(t.kind=="note")Text(t.description.take(160).ifBlank{"Nota professionale"},color=MutedWork,fontSize=13.sp) else Text((if(t.kind=="appointment")"Appuntamento" else "Scadenza")+" · "+t.timeLabel,color=MutedWork,fontSize=13.sp)
            Text(statusName(t.status)+" · Priorità "+priorityName(t.priority)+(if(t.overdue)if(t.kind=="task")" · Scaduta" else " · Trascorso" else ""),color=if(t.overdue)RedWork else if(t.urgent||t.status=="review")SandWork else Blue,fontSize=12.sp)
            if(t.acknowledged)Text("Presa visione sincronizzata",color=Blue,fontSize=12.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                TextButton(onClick={onDetail(t.id)},enabled=!busy){Text("Apri dettaglio")}
                if(t.kind!="note"&&t.status!="done"&&!t.acknowledged)TextButton(onClick={onAck(t.id,t.revision)},enabled=!busy){Text("Presa visione")}
            }
        }
    }
    if(visible<shown.size)OutlinedButton(onClick={visible+=50}){Text("Mostra altre voci")}
    Text("Presa visione sincronizzata; non modifica lo stato dell’attività.",color=MutedWork,fontSize=12.sp)
}

@Composable
internal fun WorkCreateDialog(kind:String,busy:Boolean,error:String,save:(JSONObject)->Unit,initialDay:String="",close:()->Unit){
    val appointment=kind=="appointment"
    val note=kind=="note"
    val requestId=remember(kind){java.util.UUID.randomUUID().toString().replace("-","")}
    var title by remember(kind){mutableStateOf("")}
    var date by remember(kind,initialDay){mutableStateOf(initialDay)}
    var time by remember(kind){mutableStateOf("")}
    var description by remember(kind){mutableStateOf("")}
    var priority by remember(kind){mutableStateOf("normal")}
    var recurrence by remember(kind){mutableStateOf("none")}
    var reminder by remember(kind){mutableStateOf(false)}
    var advanced by remember(kind){mutableStateOf(false)}
    AlertDialog(
        onDismissRequest={if(!busy)close()},
        title={Text(if(note)"Nuova nota professionale" else if(appointment)"Nuovo appuntamento di lavoro" else "Nuova scadenza / attività di lavoro")},
        text={Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(title,{title=it},label={Text("Titolo")},singleLine=true,enabled=!busy)
            if(note)OutlinedTextField(description,{description=it},label={Text("Testo della nota")},minLines=4,enabled=!busy) else DateField("Data",date,{date=it;if(it.isBlank()){time="";recurrence="none";reminder=false}},enabled=!busy,clearable=!appointment)
            if(!note)TimeField("Ora facoltativa",time,{time=it},enabled=!busy&&date.isNotBlank())
            if(error.isNotBlank())Text(error,color=RedWork)
            if(!note)TextButton(onClick={advanced=!advanced},enabled=!busy){Text(if(advanced)"Nascondi impostazioni avanzate" else "Impostazioni avanzate")}
            if(!note&&advanced){
                OutlinedTextField(description,{description=it},label={Text("Descrizione")},enabled=!busy)
                Text("Priorità")
                for(value in listOf("low","normal","high","critical"))FilterChip(priority==value,{priority=value},{Text(priorityName(value))},enabled=!busy)
                if(date.isNotBlank()){
                    Text("Ricorrenza")
                    for((value,label) in listOf("none" to "Mai","daily" to "Ogni giorno","weekly" to "Ogni settimana","monthly" to "Ogni mese","yearly" to "Ogni anno")){
                        FilterChip(recurrence==value,{recurrence=value},{Text(label)},enabled=!busy)
                    }
                    FilterChip(reminder,{reminder=!reminder},{Text("Promemoria un’ora prima")},enabled=!busy)
                }
            }
        }},
        confirmButton={TextButton(enabled=!busy&&title.isNotBlank()&&title.length<=250&&description.length<=20000&&(!appointment||date.isNotBlank()),onClick={
            val due=if(note)JSONObject.NULL else ItalianDateTime.storedDue("",date,time)?:JSONObject.NULL
            val reminders=org.json.JSONArray()
            if(reminder)reminders.put(60)
            save(JSONObject().put("request_id",requestId).put("kind",kind).put("title",title.trim()).put("description",description)
                .put("due_at",due).put("priority",priority).put("recurrence",recurrence).put("reminders",reminders))
        }){Text("Salva")}},
        dismissButton={TextButton(onClick=close,enabled=!busy){Text("Annulla")}}
    )
}
@Composable
internal fun WorkDetailDialog(detail:JSONObject,busy:Boolean,onMap:(Boolean)->Unit,onReview:(String)->Unit,onEdit:()->Unit,onAction:(String,Long?)->Unit,onReschedule:()->Unit,close:()->Unit){
    var confirmComplete by remember(detail){mutableStateOf(false)}
    var confirmDelete by remember(detail){mutableStateOf(false)}
    AlertDialog(onDismissRequest=close,title={Text(detail.str("title"))},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(statusName(detail.str("status"))+" · "+priorityName(detail.str("priority")))
            if(detail.str("kind")!="note")Text(ItalianDateTime.dateTime(detail.str("due_at"),true).ifBlank{"Data da definire"},color=MutedWork)
            if(detail.str("kind")=="appointment"&&detail.str("address").isNotBlank()){
                Text(detail.str("address"),color=MutedWork)
                Row{TextButton(onClick={onMap(false)}){Text("Apri in Maps")};TextButton(onClick={onMap(true)}){Text("Naviga")}}
            }
            Text(detail.str("description").take(12000).ifBlank{"Nessuna descrizione"})
            if(detail.str("description").length>12000)Text("Descrizione lunga: consulta il testo completo sul web.",fontSize=12.sp)
            if(detail.optBoolean("can_edit")){
                OutlinedButton(onClick=onEdit,enabled=!busy){Text("Modifica")}
                if(detail.str("kind")!="note"&&detail.str("status")!="done")OutlinedButton(onClick=onReschedule,enabled=!busy){Text("Riprogramma")}
                TextButton(onClick={confirmDelete=true},enabled=!busy){Text("Elimina")}
            }
            if(detail.optBoolean("can_toggle")){
                val done=detail.str("status")=="done"
                Button(onClick={onAction(if(done)"reopen" else "complete",null)},enabled=!busy){Text(if(done)"Riapri" else "Completa")}
            }
            for(course in detail.arr("courses")){
                val done=course.optInt("done")==1
                OutlinedButton(onClick={onAction(if(done)"reopen_course" else "complete_course",course.getLong("id"))},enabled=!busy){
                    Text((if(done)"Riapri " else "Completa ")+course.str("code"))
                }
            }
            if(detail.str("status")=="review"){
                if(detail.optBoolean("can_confirm_review"))Button(onClick={onReview("confirm")},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Conferma")}
                if(detail.optBoolean("can_complete_review"))Button(onClick={confirmComplete=true},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Conferma e completa")}
            }
        }
    },confirmButton={TextButton(onClick=close){Text("Chiudi")}})
    if(confirmDelete)AlertDialog(onDismissRequest={confirmDelete=false},title={Text("Eliminare l’impegno?")},
        text={Text("Verranno eliminati anche gli allegati associati.")},confirmButton={TextButton(onClick={confirmDelete=false;onAction("delete",null)},enabled=!busy){Text("Elimina")}},
        dismissButton={TextButton(onClick={confirmDelete=false}){Text("Annulla")}})
    if(confirmComplete)AlertDialog(onDismissRequest={confirmComplete=false},title={Text("Confermare e completare?")},text={Text("La voce sarà confermata e chiusa in un solo passaggio.")},confirmButton={TextButton(onClick={confirmComplete=false;onReview("complete")},enabled=!busy){Text("Conferma e completa")}},dismissButton={TextButton(onClick={confirmComplete=false}){Text("Annulla")}})
}

@Composable
internal fun WorkEditDialog(detail:JSONObject,busy:Boolean,error:String,save:(JSONObject)->Unit,close:()->Unit){
    val original=detail.str("due_at")
    val initialDate=original.take(10)
    val initialTime=original.drop(11).take(5)
    var title by remember(detail){mutableStateOf(detail.str("title"))}
    var description by remember(detail){mutableStateOf(detail.str("description"))}
    var date by remember(detail){mutableStateOf(initialDate)}
    var time by remember(detail){mutableStateOf(initialTime)}
    var priority by remember(detail){mutableStateOf(detail.str("priority"))}
    val quick=detail.optBoolean("_quick_reschedule")
    val note=detail.str("kind")=="note"
    val allowEmpty=!quick&&(detail.str("kind")!="appointment" || detail.str("status")=="review" || initialDate.isBlank())
    val changed=title!=detail.str("title")||description!=detail.str("description")||date!=initialDate||time!=initialTime||priority!=detail.str("priority")
    var discard by remember(detail){mutableStateOf(false)}
    val cancel:()->Unit={if(!busy){if(changed)discard=true else close()}}
    AlertDialog(
        onDismissRequest=cancel,title={Text(if(quick)"Riprogramma impegno" else "Modifica impegno professionale")},
        text={Column(Modifier.heightIn(max=450.dp).verticalScroll(rememberScrollState())){
            if(error.isNotBlank())Text(error,color=RedWork)
            if(quick)Text(detail.str("title")) else OutlinedTextField(title,{title=it},label={Text("Titolo")},singleLine=true,enabled=!busy)
            if(!note)DateField("Data",date,{date=it;if(it.isBlank())time=""},enabled=!busy,clearable=allowEmpty)
            if(!note)TimeField("Ora",time,{time=it},enabled=!busy&&date.isNotBlank())
            if(!quick){
                OutlinedTextField(description,{description=it},label={Text("Descrizione")},enabled=!busy)
                for(value in listOf("low","normal","high","critical"))FilterChip(priority==value,{priority=value},{Text(priorityName(value))},enabled=!busy)
            }
        }},
        confirmButton={TextButton(enabled=!busy&&title.isNotBlank()&&title.length<=250&&description.length<=50000&&(note||allowEmpty||date.isNotBlank()),onClick={
            val due=if(note)detail.opt("due_at")?:JSONObject.NULL else ItalianDateTime.storedDue(original,date,time)?:JSONObject.NULL
            val body=JSONObject().put("revision",detail.str("revision")).put("due_at",due)
            if(!quick)body.put("title",title.trim()).put("description",description).put("priority",priority)
            save(body)
        }){Text("Salva")}},
        dismissButton={TextButton(onClick=cancel,enabled=!busy){Text("Annulla")}}
    )
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("Annullare le modifiche?")},
        text={Text("Le modifiche non salvate andranno perse.")},
        confirmButton={TextButton(onClick={discard=false;close()}){Text("Abbandona")}},
        dismissButton={TextButton(onClick={discard=false}){Text("Continua")}})
}
