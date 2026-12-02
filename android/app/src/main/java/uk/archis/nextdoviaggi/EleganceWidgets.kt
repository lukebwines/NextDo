package uk.archis.nextdoviaggi

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.Instant
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter
import java.math.BigDecimal
import java.util.Locale

@Composable
internal fun EleganceCountdown(t:TripPackage){
    val scheme=MaterialTheme.colorScheme
    val target=remember(t.id,t.revision){
        val labels=setOf("data e ora di partenza","data e ora partenza","departure datetime","partenza programmata")
        t.bookings.filter{bookingModel(it,t.templates).id=="flight"}.flatMap{b->
            listOf("lines","fields").flatMap{k->
                val a=b.optJSONArray(k)
                (0 until (a?.length()?:0)).mapNotNull{i->
                    val p=a?.optJSONArray(i)
                    if(p!=null&&p.optString(0).trim().lowercase(Locale.ROOT) in labels){
                        val v=p.optString(1).trim()
                        if(v.take(10)==t.info.str("start"))runCatching{OffsetDateTime.parse(v).toInstant()}.getOrNull() else null
                    }else null
                }
            }
        }.distinct().singleOrNull()
    }
    var now by remember{mutableStateOf(Instant.now())}
    LaunchedEffect(target){while(true){now=Instant.now();delay(60_000)}}
    val days=runCatching{ChronoUnit.DAYS.between(LocalDate.now(),LocalDate.parse(t.info.str("start")))}.getOrDefault(0)
    val minutes=target?.let{Duration.between(now,it).seconds.coerceAtLeast(0).let{seconds->(seconds+59)/60}}
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Text("Countdown",fontWeight=FontWeight.Bold)
            if(minutes!=null&&minutes>0){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf(minutes/1440 to "giorni",minutes%1440/60 to "ore",minutes%60 to "min").forEach{(n,label)->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant).padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(n.toString(),fontSize=24.sp,fontWeight=FontWeight.Bold,color=scheme.primary);Text(label,fontSize=12.sp)
                        }
                    }
                }
                Text("Orario da prenotazione con fuso esplicito",fontSize=12.sp,color=scheme.onSurfaceVariant)
            }else if(days>0){
                Text("$days giorni",fontSize=29.sp,fontWeight=FontWeight.Bold,color=scheme.primary)
                Text("Alla data di partenza · orario non verificato",fontSize=12.sp,color=scheme.onSurfaceVariant)
            }else Text(when{LocalDate.now().toString()>t.info.str("end")->"Viaggio concluso";days==0L->"Giorno della partenza";else->"In viaggio"})
        }
    }
}

@Composable
internal fun EleganceBudget(t:TripPackage,open:()->Unit){
    val scheme=MaterialTheme.colorScheme
    val b=t.manifest.optJSONObject("budget")
    val limit=b?.str("amount")?.toBigDecimalOrNull()
    val currency=b?.str("currency").orEmpty()
    val expenses=t.manifest.arr("expenses")
    val converted=expenses.map{e->when{
        e.str("currency")==currency->e.str("amount").toBigDecimalOrNull()
        e.str("base_currency")==currency->e.str("base_amount").toBigDecimalOrNull()
        else->null
    }}
    val committed=converted.filterNotNull().fold(BigDecimal.ZERO){acc,n->acc+n}
    val missing=converted.count{it==null}
    fun money(v:BigDecimal)=currency+" "+v.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString()
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text("Budget e spese",fontWeight=FontWeight.Bold,fontSize=18.sp)
            if(limit!=null&&limit.signum()>0){
                val ratio=(committed.toDouble()/limit.toDouble()).coerceAtLeast(0.0)
                val color=if(committed>limit)scheme.error else scheme.primary
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    Box(Modifier.size(104.dp),contentAlignment=Alignment.Center){
                        CircularProgressIndicator(progress={ratio.coerceAtMost(1.0).toFloat()},modifier=Modifier.fillMaxSize(),color=color,trackColor=scheme.surfaceVariant,strokeWidth=9.dp)
                        Text(java.math.BigDecimal.valueOf(ratio*100).setScale(0,java.math.RoundingMode.HALF_UP).toPlainString()+"%",fontWeight=FontWeight.Bold,fontSize=19.sp)
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text("Budget: "+money(limit),fontSize=12.sp)
                        Text((if(missing>0)"Residuo parziale: " else "Residuo: ")+money(limit-committed),fontWeight=FontWeight.Bold)
                        Text("Impegni registrati: "+money(committed),fontSize=12.sp,color=scheme.onSurfaceVariant)
                    }
                }
                if(missing>0)Text("$missing spese senza cambio: escluse dal calcolo.",fontSize=12.sp,color=scheme.onSurfaceVariant)
                if(committed>limit)Text("Budget superato.",color=scheme.error)
            }else Text("Budget non impostato",color=scheme.onSurfaceVariant)
            Button(onClick=open){Text("Apri budget")}
        }
    }
}

@Composable
internal fun EleganceTimeline(t:TripPackage,open:(String)->Unit){
    val scheme=MaterialTheme.colorScheme
    val all=t.days.sortedBy{it.str("date")}
    val upcoming=all.filter{it.str("date")>=LocalDate.now().toString()}
    val rows=upcoming.ifEmpty{all}.take(5)
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Timeline del viaggio",fontWeight=FontWeight.Bold,fontSize=18.sp)
            if(rows.isEmpty())Text("Itinerario non ancora definito.",color=scheme.onSurfaceVariant)
            for(d in rows){
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant).clickable{open(d.str("date"))}.padding(12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.width(3.dp).height(36.dp).background(scheme.primary))
                    Text(ItalianDateTime.date(d.str("date")),fontSize=12.sp,color=scheme.primary)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(listOf(d.str("place"),d.str("headline")).filter{it.isNotBlank()}.joinToString(" · ").ifBlank{"Programma da definire"},fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                        t.bookings.filter{it.str("date").take(10)==d.str("date")}.forEach{b->
                            Text(listOf(b.str("type"),b.str("title")).filter{it.isNotBlank()}.joinToString(" · "),fontSize=12.sp,color=scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

internal data class EleganceCalendarItem(val day:String,val title:String,val kind:String,val review:Boolean,val open:()->Unit)

@Composable
internal fun EleganceCalendar(items:List<EleganceCalendarItem>,today:LocalDate=LocalDate.now(),enabled:Boolean=true,onCreate:((String,String)->Unit)?=null,personal:Boolean=false){
    val scheme=MaterialTheme.colorScheme
    var month by remember(today){mutableStateOf(today.withDayOfMonth(1))}
    var selected by remember(today){mutableStateOf(today)}
    val start=month.minusDays((month.dayOfWeek.value-1).toLong())
    val byDate=items.groupBy{it.day}
    val ink=scheme.onSurface
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ITALIAN)),Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=18.sp)
                TextButton(onClick={month=month.minusMonths(1)},enabled=enabled,contentPadding=PaddingValues(3.dp)){Text("‹",fontSize=22.sp)}
                TextButton(onClick={month=month.plusMonths(1)},enabled=enabled,contentPadding=PaddingValues(3.dp)){Text("›",fontSize=22.sp)}
            }
            Row(Modifier.fillMaxWidth()){listOf("L","M","M","G","V","S","D").forEach{w->Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(w,fontSize=11.sp,color=scheme.onSurfaceVariant)}}}
            repeat(6){week->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                    repeat(7){i->
                        val d=start.plusDays((week*7+i).toLong())
                        val events=byDate[d.toString()].orEmpty()
                        val active=d==selected
                        Column(Modifier.weight(1f).heightIn(min=44.dp).clip(RoundedCornerShape(8.dp)).background(if(active)scheme.primary.copy(alpha=.20f) else if(events.isNotEmpty())scheme.surfaceVariant else Color.Transparent).clickable(enabled=enabled){selected=d;month=d.withDayOfMonth(1)}.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(d.dayOfMonth.toString(),fontWeight=if(active||d==today)FontWeight.Bold else FontWeight.Normal,color=if(d.month!=month.month)scheme.onSurfaceVariant else ink,fontSize=13.sp)
                            Row(horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                if(events.any{it.kind=="appointment"})Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(scheme.primary))
                                if(events.any{it.kind!="appointment"&&!it.review})Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFC061)))
                                if(events.any{it.review})Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFFB99DFF)))
                            }
                        }
                    }
                }
            }
            Text("Appuntamenti · Scadenze/attività · Da verificare",fontSize=10.sp,color=scheme.onSurfaceVariant)
            HorizontalDivider()
            Text(ItalianDateTime.date(selected),fontWeight=FontWeight.SemiBold)
            if(onCreate!=null){
                TextButton(onClick={onCreate(if(personal)"deadline" else "task",selected.toString())},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text(if(personal)"+ Nuova scadenza" else "+ Nuova scadenza / attività")}
                TextButton(onClick={onCreate("appointment",selected.toString())},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("+ Nuovo appuntamento")}
                if(personal)TextButton(onClick={onCreate("task",selected.toString())},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("+ Nuova attività o promemoria")}
            }
            val rows=byDate[selected.toString()].orEmpty()
            if(rows.isEmpty())Text("Nessun impegno aperto.",fontSize=12.sp,color=scheme.onSurfaceVariant)
            rows.forEach{item->TextButton(onClick=item.open,enabled=enabled,modifier=Modifier.fillMaxWidth()){Text(item.title)}}
        }
    }
}

@Composable
internal fun EleganceWorkProgress(agenda:WorkAgenda,open:(String)->Unit,enabled:Boolean){
    val scheme=MaterialTheme.colorScheme
    val total=agenda.items.size
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Stato delle attività aperte",fontWeight=FontWeight.Bold,fontSize=18.sp)
            for((status,label) in listOf("todo" to "Da fare","doing" to "In corso","waiting" to "In attesa","review" to "Da verificare")){
                val count=agenda.items.count{it.status==status}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,fontSize=13.sp);Text(count.toString(),fontWeight=FontWeight.Bold)}
                LinearProgressIndicator(progress={count.toFloat()/total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth(),color=scheme.primary)
            }
            Text("Solo impegni aperti ricevuti dal server.",fontSize=12.sp,color=scheme.onSurfaceVariant)
            HorizontalDivider()
            Text("Avanzamento progetti",fontWeight=FontWeight.Bold)
            val projects=agenda.projects
            if(projects==null)Text("Riepilogo progetti non disponibile: aggiorna NextDo Web.",fontSize=12.sp,color=scheme.onSurfaceVariant)
            else if(projects.isEmpty())Text("Nessun progetto attivo accessibile.",fontSize=12.sp,color=scheme.onSurfaceVariant)
            else for(p in projects){
                Text(p.title,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                Text(if(p.total>0) p.done.toString()+" / "+p.total+" completate" else "Nessuna attività",fontSize=12.sp,color=scheme.onSurfaceVariant)
                if(p.total>0)LinearProgressIndicator(progress={ (p.done.toFloat()/p.total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth(),color=scheme.primary)
            }
            TextButton(onClick={open("all")},enabled=enabled){Text("Apri agenda")}
        }
    }
}
