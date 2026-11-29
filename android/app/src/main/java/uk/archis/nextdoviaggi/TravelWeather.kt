package uk.archis.nextdoviaggi

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

private fun weatherSymbol(icon:String):String=when(icon){
    "sun"->"☀️";"moon"->"🌙";"cloud-sun"->"⛅";"cloud-moon","cloud"->"☁️"
    "fog"->"🌫️";"drizzle"->"🌦️";"rain"->"🌧️";"snow"->"❄️";"storm"->"⛈️";else->"—"
}

@Composable
internal fun TravelWeatherCard(trip: TripPackage, base: String?, token: String, offline: Boolean, openSource: () -> Unit) {
    val scheme=MaterialTheme.colorScheme
    val enabled=!offline&&!base.isNullOrBlank()&&token.isNotBlank()
    val destination=trip.days.firstOrNull{it.str("date")>=LocalDate.now().toString()&&it.str("place").isNotBlank()}?.str("place")
        ?:trip.days.firstOrNull{it.str("place").isNotBlank()}?.str("place").orEmpty()
    val suggested=destination.split(Regex("\\s*(?:→|->|➝|⇒|⟶)\\s*")).last().trim().take(120)
    val preference="/trips/"+trip.id+"/weather-preference"
    var query by remember(trip.id){mutableStateOf(suggested)}
    var places by remember(trip.id,token){mutableStateOf<List<JSONObject>>(emptyList())}
    var saved by remember(trip.id,token){mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by remember(trip.id,token){mutableStateOf<JSONObject?>(null)}
    var result by remember(trip.id,token){mutableStateOf<JSONObject?>(null)}
    var message by remember(trip.id,token){mutableStateOf("")}
    var busy by remember(trip.id,token){mutableStateOf(false)}
    var editing by remember(trip.id,token){mutableStateOf(false)}
    var expanded by remember(trip.id,token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun display(n:Any?,unit:String):String=if(n is Number&&n.toDouble().isFinite()) n.toDouble().roundToInt().toString()+unit else "—"
    suspend fun api(endpoint:String,body:JSONObject?=null):JSONObject {
        val url=base?:error("NextDo non collegato")
        return withContext(Dispatchers.IO){TravelApi(url).obj(endpoint,token,body)}
    }
    fun applyPreference(p:JSONObject){
        selected=p.optJSONObject("selected")
        saved=p.arr("places")
        editing=selected==null
        expanded=false
    }
    suspend fun loadForecast(place:JSONObject){
        result=null
        result=api("/weather/forecast",JSONObject().put("latitude",place.getDouble("latitude")).put("longitude",place.getDouble("longitude")))
    }
    suspend fun runRequest(block:suspend ()->Unit){
        if(!enabled||busy)return
        busy=true;message=""
        try{block()}catch(e:CancellationException){throw e}
        catch(e:Exception){message=e.message?.take(200)?:"Servizio meteo non disponibile"}
        finally{busy=false}
    }
    suspend fun selectPlace(place:JSONObject){
        applyPreference(api(preference,place))
        places=emptyList()
        selected?.let{loadForecast(it)}
    }
    LaunchedEffect(trip.id,base,token,enabled){
        if(enabled)runRequest{
            applyPreference(api(preference))
            selected?.let{loadForecast(it)}
            if(selected==null)message="Conferma la città una sola volta."
        }
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=scheme.surface)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text("Meteo a destinazione",fontWeight=FontWeight.Medium,fontSize=12.sp,color=scheme.onSurfaceVariant)
            if(!enabled) Text("Previsioni non disponibili offline. Collegati a NextDo per aggiornare.",color=scheme.onSurfaceVariant)
            else {
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                result?.let{data->
                    val current=data.optJSONObject("current")?:JSONObject()
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(weatherSymbol(current.str("icon")),fontSize=28.sp)
                        Column(Modifier.weight(1f)){
                            Text(selected?.str("label").orEmpty(),fontWeight=FontWeight.Bold,fontSize=14.sp)
                            Text(current.str("condition"),fontSize=11.sp,color=scheme.onSurfaceVariant)
                        }
                        Text(display(current.opt("temperature"),"°C"),fontSize=26.sp,fontWeight=FontWeight.Bold,color=scheme.primary)
                    }
                    val days=data.arr("days").filter{it.str("date")>=trip.info.str("start")&&it.str("date")<=trip.info.str("end")}
                    val shown=days.ifEmpty{data.arr("days")}
                    if(days.isEmpty())Text("Date del viaggio fuori dalla previsione disponibile; prossimi giorni nella località.",fontSize=11.sp,color=scheme.onSurfaceVariant)
                    if(shown.isNotEmpty()){
                        HorizontalDivider(color=scheme.onSurfaceVariant.copy(alpha=.2f))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
                            for(day in shown.take(5)){
                                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                                    Text(ItalianDateTime.date(day.str("date")).take(5),fontSize=10.sp)
                                    Text(weatherSymbol(day.str("icon")),fontSize=20.sp)
                                    Text(display(day.opt("min"),"°")+"/"+display(day.opt("max"),"°"),color=scheme.primary,fontWeight=FontWeight.Medium,fontSize=11.sp,maxLines=1)
                                }
                            }
                        }
                        HorizontalDivider(color=scheme.onSurfaceVariant.copy(alpha=.2f))
                    }
                    if(expanded){
                        Text(current.str("time").replace('T',' ')+" · ora locale",fontSize=11.sp,color=scheme.onSurfaceVariant)
                        Text("Aggiornato: "+ItalianDateTime.dateTime(data.str("updated_at")),color=scheme.onSurfaceVariant,fontSize=11.sp)
                        for(day in shown){
                            Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                Text(ItalianDateTime.date(day.str("date")),fontSize=11.sp)
                                Text(weatherSymbol(day.str("icon")),fontSize=20.sp)
                                Column(Modifier.weight(1f)){
                                    Text(day.str("condition"),fontSize=11.sp)
                                    Text("Pioggia: "+display(day.opt("rain"),"%"),fontSize=10.sp,color=scheme.onSurfaceVariant)
                                }
                                Text(display(day.opt("min"),"°")+" / "+display(day.opt("max"),"°"),fontSize=12.sp,fontWeight=FontWeight.Medium)
                            }
                        }
                    }
                }
                if(message.isNotBlank())Text(message,color=scheme.onSurfaceVariant,fontSize=13.sp)
                if(editing) saved.filter{it.optDouble("latitude")!=selected?.optDouble("latitude")||it.optDouble("longitude")!=selected?.optDouble("longitude")}.forEach{place->
                    OutlinedButton(onClick={scope.launch{runRequest{selectPlace(place)}}},enabled=!busy){Text(place.str("label"))}
                }
                if(editing){
                    Text("Solo il nome cercato e le coordinate arrotondate vengono inviati a Open-Meteo.",color=scheme.onSurfaceVariant,fontSize=12.sp)
                    OutlinedTextField(query,{query=it.take(120)},label={Text("Città di destinazione")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
                    Button(onClick={scope.launch{runRequest{
                        places=api("/weather/search",JSONObject().put("query",query.trim())).arr("places")
                        if(places.size==1)selectPlace(places.first())
                        else message=if(places.isEmpty())"Nessuna località trovata." else "Seleziona la città corretta."
                    }}},enabled=!busy&&query.trim().length>=2){Text("Cerca località")}
                    places.forEach{place->OutlinedButton(onClick={scope.launch{runRequest{selectPlace(place)}}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(place.str("label"))}}
                }
                if(editing&&selected!=null){
                    TextButton(onClick={scope.launch{runRequest{
                        applyPreference(api(preference,JSONObject().put("clear",true)))
                        result=null;places=emptyList()
                    }}},enabled=!busy){Text("Disattiva meteo")}
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    if(result!=null)TextButton(onClick={expanded=!expanded},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)){Text(if(expanded)"Riduci previsioni" else "Previsioni complete",fontSize=12.sp)}
                    else Spacer(Modifier.weight(1f))
                    selected?.let{place->IconButton(onClick={scope.launch{runRequest{loadForecast(place)}}},enabled=!busy){Icon(Icons.Filled.Refresh,contentDescription="Aggiorna meteo",modifier=Modifier.size(18.dp))}}
                    IconButton(onClick={editing=!editing},enabled=!busy){Icon(Icons.Filled.Settings,contentDescription="Impostazioni meteo",modifier=Modifier.size(18.dp))}
                }
            }
            TextButton(onClick=openSource,contentPadding=PaddingValues(0.dp),modifier=Modifier.heightIn(min=24.dp)){Text("Open-Meteo · CC BY 4.0",fontSize=10.sp)}
        }
    }
}
