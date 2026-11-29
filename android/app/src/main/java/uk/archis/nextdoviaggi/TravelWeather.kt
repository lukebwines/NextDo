package uk.archis.nextdoviaggi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

@Composable
internal fun TravelWeatherCard(trip: TripPackage, base: String?, token: String, offline: Boolean, openSource: () -> Unit) {
    val scheme=MaterialTheme.colorScheme
    val enabled=!offline&&!base.isNullOrBlank()&&token.isNotBlank()
    val destination=trip.days.firstOrNull{it.str("date")>=LocalDate.now().toString()&&it.str("place").isNotBlank()}?.str("place")
        ?:trip.days.firstOrNull{it.str("place").isNotBlank()}?.str("place").orEmpty()
    var query by remember(trip.id){mutableStateOf(destination.take(120))}
    var places by remember(trip.id,token){mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by remember(trip.id,token){mutableStateOf<JSONObject?>(null)}
    var result by remember(trip.id,token){mutableStateOf<JSONObject?>(null)}
    var message by remember(trip.id,token){mutableStateOf("")}
    var busy by remember(trip.id,token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun display(n:Any?,unit:String):String=if(n is Number&&n.toDouble().isFinite()) n.toDouble().roundToInt().toString()+unit else "—"
    fun request(endpoint:String,body:JSONObject,onResult:(JSONObject)->Unit){
        val url=base?:return
        if(!enabled||busy)return
        busy=true;message=""
        scope.launch {
            try {
                val response=withContext(Dispatchers.IO){TravelApi(url).obj(endpoint,token,body)}
                onResult(response)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message?.take(200)?:"Servizio meteo non disponibile"}
            finally {busy=false}
        }
    }
    fun forecast(place:JSONObject){
        selected=place;result=null
        request("/weather/forecast",JSONObject().put("latitude",place.getDouble("latitude")).put("longitude",place.getDouble("longitude"))){result=it}
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=scheme.surface)){
        Column(Modifier.padding(17.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text("Meteo a destinazione",fontWeight=FontWeight.Bold,fontSize=18.sp)
            Text("Cerca una città: solo il nome cercato e le coordinate arrotondate vengono inviati a Open-Meteo.",color=scheme.onSurfaceVariant,fontSize=12.sp)
            if(!enabled) Text("Previsioni non disponibili offline. Collegati a NextDo per aggiornare.",color=scheme.onSurfaceVariant)
            else {
                OutlinedTextField(query,{query=it.take(120)},label={Text("Città di destinazione")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
                Button(onClick={
                    places=emptyList();selected=null;result=null
                    request("/weather/search",JSONObject().put("query",query.trim())){response->
                        places=response.arr("places")
                        if(places.isEmpty())message="Nessuna località trovata."
                    }
                },enabled=!busy&&query.trim().length>=2){Text("Cerca località")}
                places.forEach{place->OutlinedButton(onClick={forecast(place)},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(place.str("label"))}}
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotBlank())Text(message,color=scheme.error)
                result?.let{data->
                    val current=data.optJSONObject("current")?:JSONObject()
                    Text(display(current.opt("temperature"),"°C"),fontSize=34.sp,fontWeight=FontWeight.ExtraBold,color=scheme.primary)
                    Text(selected?.str("label").orEmpty(),fontWeight=FontWeight.Bold)
                    Text(current.str("condition")+" · "+current.str("time").replace('T',' ')+" (ora locale)",color=scheme.onSurfaceVariant,fontSize=12.sp)
                    Text("Aggiornato: "+ItalianDateTime.dateTime(data.str("updated_at")),color=scheme.onSurfaceVariant,fontSize=12.sp)
                    val days=data.arr("days").filter{it.str("date")>=trip.info.str("start")&&it.str("date")<=trip.info.str("end")}
                    if(days.isEmpty())Text("Le date del viaggio non rientrano ancora nelle previsioni disponibili.",color=scheme.onSurfaceVariant)
                    for(day in days){
                        HorizontalDivider(color=scheme.onSurfaceVariant.copy(alpha=.2f))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Column(Modifier.weight(1f)){
                                Text(ItalianDateTime.date(day.str("date")),fontWeight=FontWeight.SemiBold)
                                Text(day.str("condition"),fontSize=12.sp,color=scheme.onSurfaceVariant)
                            }
                            Column{
                                Text(display(day.opt("min"),"°")+" / "+display(day.opt("max"),"°"),color=scheme.primary,fontWeight=FontWeight.Bold)
                                Text("Pioggia: "+display(day.opt("rain"),"%"),fontSize=12.sp,color=scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                selected?.let{place->TextButton(onClick={forecast(place)},enabled=!busy){Text("Aggiorna previsioni")}}
            }
            TextButton(onClick=openSource){Text("Dati: Open-Meteo · CC BY 4.0",fontSize=12.sp)}
        }
    }
}
