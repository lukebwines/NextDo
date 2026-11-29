package uk.archis.nextdoviaggi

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
        Column(Modifier.padding(17.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text("Meteo a destinazione",fontWeight=FontWeight.Bold,fontSize=18.sp)
            if(!enabled) Text("Previsioni non disponibili offline. Collegati a NextDo per aggiornare.",color=scheme.onSurfaceVariant)
            else {
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                result?.let{data->
                    val current=data.optJSONObject("current")?:JSONObject()
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Text(weatherSymbol(current.str("icon")),fontSize=40.sp)
                        Text(display(current.opt("temperature"),"°C"),fontSize=34.sp,fontWeight=FontWeight.ExtraBold,color=scheme.primary)
                        Column(Modifier.weight(1f)){
                            Text(selected?.str("label").orEmpty(),fontWeight=FontWeight.Bold)
                            Text(current.str("condition"),fontSize=12.sp,color=scheme.onSurfaceVariant)
                            Text(current.str("time").replace('T',' ')+" · ora locale",fontSize=11.sp,color=scheme.onSurfaceVariant)
                        }
                    }
                    val days=data.arr("days").filter{it.str("date")>=trip.info.str("start")&&it.str("date")<=trip.info.str("end")}
                    if(days.isEmpty())Text("Le date del viaggio non rientrano ancora nelle previsioni disponibili.",color=scheme.onSurfaceVariant)
                    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        for(day in days){
                            Card(Modifier.width(116.dp),shape=RoundedCornerShape(12.dp),colors=CardDefaults.cardColors(containerColor=scheme.surfaceVariant)){
                                Column(Modifier.padding(9.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                                    Text(ItalianDateTime.date(day.str("date")),fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                                    Text(weatherSymbol(day.str("icon")),fontSize=28.sp)
                                    Text(display(day.opt("min"),"°")+" / "+display(day.opt("max"),"°"),color=scheme.primary,fontWeight=FontWeight.Bold)
                                    Text(day.str("condition"),fontSize=11.sp,color=scheme.onSurfaceVariant)
                                    Text("Pioggia: "+display(day.opt("rain"),"%"),fontSize=11.sp,color=scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text("Aggiornato: "+ItalianDateTime.dateTime(data.str("updated_at")),color=scheme.onSurfaceVariant,fontSize=12.sp)
                }
                if(message.isNotBlank())Text(message,color=scheme.onSurfaceVariant,fontSize=13.sp)
                saved.filter{it.optDouble("latitude")!=selected?.optDouble("latitude")||it.optDouble("longitude")!=selected?.optDouble("longitude")}.forEach{place->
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
                TextButton(onClick={editing=!editing},enabled=!busy){Text(if(editing)"Chiudi ricerca" else "Cambia / aggiungi località")}
                selected?.let{place->
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        TextButton(onClick={scope.launch{runRequest{loadForecast(place)}}},enabled=!busy){Text("Aggiorna")}
                        TextButton(onClick={scope.launch{runRequest{
                            applyPreference(api(preference,JSONObject().put("clear",true)))
                            result=null;places=emptyList()
                        }}},enabled=!busy){Text("Disattiva meteo")}
                    }
                }
            }
            TextButton(onClick=openSource){Text("Dati: Open-Meteo · CC BY 4.0",fontSize=12.sp)}
        }
    }
}
