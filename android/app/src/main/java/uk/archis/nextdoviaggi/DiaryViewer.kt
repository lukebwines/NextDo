package uk.archis.nextdoviaggi

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.Duration
import kotlin.math.*

private data class DiaryPoint(val lat:Double,val lon:Double)
private fun point(p:JSONObject?):DiaryPoint? {
    if(p==null)return null
    val lat=p.optDouble("lat");val lon=p.optDouble("lon")
    return if(lat.isFinite()&&lon.isFinite()&&lat in -90.0..90.0&&lon in -180.0..180.0) DiaryPoint(lat,lon) else null
}
private fun merc(p:DiaryPoint):Pair<Double,Double> {
    val lat=p.lat.coerceIn(-85.05112878,85.05112878)*PI/180
    return (p.lon+180)/360 to (1-asinh(tan(lat))/PI)/2
}
private data class DiaryFrame(val z:Int,val x:Int,val y:Int,val anchor:Double) {
    val n get()=1 shl z
    val tileX get()=((x%n)+n)%n
    fun project(p:DiaryPoint):Offset {
        val (a,b)=merc(p);val u=anchor+((a-anchor+1.5)%1)-.5
        return Offset(((u*n-x+1)*256).toFloat(),((b*n-y+1)*256).toFloat())
    }
}
private fun frame(points:List<DiaryPoint>):DiaryFrame? {
    if(points.isEmpty())return null
    val anchor=merc(points.first()).first
    val coords=points.map { val (x,y)=merc(it); (anchor+((x-anchor+1.5)%1)-.5) to y }
    val minX=coords.minOf{it.first};val maxX=coords.maxOf{it.first}
    val minY=coords.minOf{it.second};val maxY=coords.maxOf{it.second}
    val z=floor(log2(1/maxOf(1e-9,maxX-minX,maxY-minY))).toInt().coerceIn(0,18)
    val n=1 shl z
    return DiaryFrame(z,floor((minX+maxX)/2*n).toInt(),floor((minY+maxY)/2*n).toInt().coerceIn(0,n-1),anchor)
}
@Composable
fun DiaryViewer(t:TripPackage,data:JSONObject?,loadMap:((Int,Int,Int,(Bitmap)->Unit)->Unit)?,busy:Boolean) {
    var day by remember(t.id){mutableStateOf("")}
    val dates=(t.days.map{it.str("date")}+(data?.arr("visits")?:emptyList()).map{it.str("startTime").take(10)}+
        (data?.arr("activities")?:emptyList()).map{it.str("startTime").take(10)}).filter{it.isNotBlank()}.distinct().sorted()
    val match:(String)->Boolean={day.isBlank()||it.take(10)==day}
    val visits=(data?.arr("visits")?:emptyList()).filter{match(it.str("startTime"))}
    val acts=(data?.arr("activities")?:emptyList()).filter{match(it.str("startTime"))}
    val plans=t.days.filter{day.isBlank()||it.str("date")==day}.map{it.arr("route_points").mapNotNull{p->point(p)}}.filter{it.isNotEmpty()}
    val paths=mutableListOf<List<DiaryPoint>>()
    data?.optJSONArray("paths")?.let{a->for(i in 0 until a.length()){
        val group=a.optJSONArray(i)?:continue;var current=mutableListOf<DiaryPoint>()
        for(j in 0 until group.length()){
            val p=group.optJSONObject(j);val pt=point(p)
            if(p!=null&&pt!=null&&match(p.str("time")))current.add(pt)
            else if(current.isNotEmpty()){paths.add(current);current=mutableListOf()}
        }
        if(current.isNotEmpty())paths.add(current)
    }}
    val stops=visits.mapNotNull{point(it.optJSONObject("location"))}
    val ends=acts.flatMap{listOfNotNull(point(it.optJSONObject("first")),point(it.optJSONObject("last")))}
    val view=frame(plans.flatten()+paths.flatten()+stops+ends)
    var bitmap by remember(t.id,day,data,view){mutableStateOf<Bitmap?>(null)}
    var zoom by remember(t.id,day,data){mutableStateOf(1f)}
    var pan by remember(t.id,day,data){mutableStateOf(Offset.Zero)}
    var confirm by remember{mutableStateOf(false)}
    val distances=acts.mapNotNull{it.optDouble("distanceMeters").takeIf{v->v.isFinite()&&v>=0}}
    val minutes=acts.sumOf{a->try{Duration.between(OffsetDateTime.parse(a.str("startTime")),OffsetDateTime.parse(a.str("endTime"))).toMinutes().coerceAtLeast(0)}catch(_:Exception){0L}}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        TextButton(onClick={val i=dates.indexOf(day);day=if(i>0)dates[i-1] else ""},enabled=day.isNotEmpty()&&!busy){Text("‹")}
        Text(if(day.isBlank())"Tutto il viaggio" else ItalianDateTime.date(day))
        TextButton(onClick={val i=dates.indexOf(day);if(i<dates.lastIndex)day=dates[i+1]},enabled=dates.indexOf(day)<dates.lastIndex&&!busy){Text("›")}
    }
    if(dates.isNotEmpty())DateField("Filtra per giornata",day,{value->if(value.isBlank()||value in dates)day=value},enabled=!busy,clearable=true,fallback=ItalianDateTime.parseDate(dates.first())?:java.time.LocalDate.now(),min=ItalianDateTime.parseDate(dates.first()),max=ItalianDateTime.parseDate(dates.last()))
    Text(visits.size.toString()+" visite · "+acts.size+" spostamenti · "+plans.flatten().size+" tappe previste")
    Text((if(distances.isEmpty())"Distanza non disponibile" else String.format(java.util.Locale.ITALY,"%.1f km registrati",distances.sum()/1000))+" · "+minutes+" min negli spostamenti",fontSize=12.sp)
    if(view!=null){
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={zoom=(zoom*1.4f).coerceAtMost(12f)}){Text("+ Zoom")}
            TextButton(onClick={zoom=(zoom/1.4f).coerceAtLeast(.5f)}){Text("− Zoom")}
            TextButton(onClick={zoom=1f;pan=Offset.Zero}){Text("Centra")}
        }
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().background(Color(0xFF162C3F)).pointerInput(day,data){
            detectDragGestures{change,drag->change.consume();pan+=drag}
        }){
            val k=size.width/768f
            withTransform({translate(pan.x,pan.y);scale(zoom,zoom,center)}){
                bitmap?.let{drawImage(it.asImageBitmap(),dstOffset=IntOffset.Zero,dstSize=IntSize(size.width.toInt(),size.height.toInt()))}
                fun drawLine(points:List<DiaryPoint>,color:Color,dashed:Boolean){
                    val coords=points.map{view.project(it)*k}
                    if(coords.size==1)drawCircle(color,4f,coords.first())
                    else if(coords.isNotEmpty()){
                        val p=Path().apply{moveTo(coords.first().x,coords.first().y);coords.drop(1).forEach{lineTo(it.x,it.y)}}
                        drawPath(p,color,style=Stroke(width=3f,pathEffect=if(dashed)PathEffect.dashPathEffect(floatArrayOf(8f,5f)) else null))
                    }
                }
                plans.forEach{p->drawLine(p,Color(0xFF008B88),true);p.forEach{drawCircle(Color(0xFF008B88),5f,view.project(it)*k)}}
                paths.forEach{drawLine(it,Color(0xFFE58617),false)}
                stops.forEach{drawCircle(Color(0xFFFFBE55),6f,view.project(it)*k)}
                ends.forEach{drawCircle(Color(0xFFA5B4FC),3f,view.project(it)*k)}
            }
        }
        if(loadMap!=null)TextButton(onClick={confirm=true},enabled=!busy){Text("Carica cartografia Geoapify")}
        if(bitmap!=null)Text("Geoapify · © OpenMapTiles · © OpenStreetMap contributors",fontSize=10.sp)
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Caricare la cartografia?")},text={Text("Geoapify riceverà gli indici delle tessere dell’area, non la cronologia o le visite.")},
            confirmButton={TextButton(onClick={confirm=false;loadMap?.invoke(view.z,view.tileX,view.y){bitmap=it}}){Text("Carica")}},dismissButton={TextButton(onClick={confirm=false}){Text("Annulla")}})
        Text("Verde: tappe previste (collegamenti schematici). Arancione: percorso registrato. Giallo: visite. Lilla: estremi. Nessuna ricostruzione dei tratti mancanti.",fontSize=11.sp)
    }
    if(data==null)Text("Nessuna cronologia disponibile.")
    val events=(visits.map{it to "Visita"}+acts.map{it to "Spostamento"}).sortedBy{it.first.str("startTime")}
    for((v,label) in events.take(200)){
        HorizontalDivider()
        Text(label+" · "+ItalianDateTime.dateTime(v.str("startTime"),true))
        val location=point(v.optJSONObject("location"))
        Text(if(location!=null)location.lat.toString()+", "+location.lon else v.str("mode")+" · "+ItalianDateTime.dateTime(v.str("endTime"),true),fontSize=12.sp)
    }
    if(events.size>200)Text("Mostrati i primi 200 eventi: filtra per giorno.")
    if(day.isNotBlank()){
        t.days.firstOrNull{it.str("date")==day}?.arr("route_points")?.forEach{Text("Previsto: "+it.str("label"),fontSize=12.sp)}
        val note=t.state.optJSONObject("notes")?.str(day).orEmpty()
        if(note.isNotBlank())Text("Note: "+note)
    }
}

/** Map-first Roadmap, using saved positions and real server cartography. */
@Composable
fun RoadmapMap(locations:List<Pair<Int,JSONObject>>,loadMap:(suspend (Int,Int,Int)->Bitmap)?,busy:Boolean,selected:Int?,onSelect:(Int)->Unit){
    val stops=locations.mapNotNull{(index,location)->point(location)?.let{Triple(index,location,it)}}
    if(stops.isEmpty()){Text("Nessuna tappa con coordinate. Usa «Prepara mappa della giornata».",fontSize=13.sp);return}
    val identity=stops.map{it.first to it.third}
    fun distance(a:DiaryPoint,b:DiaryPoint):Double{
        val dLat=(b.lat-a.lat)*PI/180;val dLon=(b.lon-a.lon)*PI/180
        val h=sin(dLat/2).pow(2)+cos(a.lat*PI/180)*cos(b.lat*PI/180)*sin(dLon/2).pow(2)
        return 2*6371000*asin(sqrt(h.coerceIn(0.0,1.0)))
    }
    val groups=remember(identity){
        val result=mutableListOf<MutableList<Int>>()
        for((index,_,p) in stops){
            val existing=result.firstOrNull{g->g.any{n->distance(stops.first{it.first==n}.third,p)<250000}}
            if(existing!=null)existing.add(index) else result.add(mutableListOf(index))
        }
        result.map{it.toList()}
    }
    fun areaName(index:Int):String{
        val loc=stops.first{it.first==index}.second
        val raw=loc.str("geocoded_address").ifBlank{loc.str("address")}
        val parts=raw.split(",").map{it.trim()}.filter{it.isNotBlank()}
        return parts.drop(1).dropLast(1).map{it.replace(Regex("^\\d{4,6}\\s*"),"").replace(Regex("\\s+[A-Z]{2}$"),"").trim()}
            .filter{it.isNotBlank()&&!Regex("^[A-Z]{2}(?:\\s*\\d.*)?$").matches(it)&&!it.all(Char::isDigit)}
            .lastOrNull()?:loc.str("label").ifBlank{"Area"}
    }
    var area by remember(identity){mutableStateOf(-1)}
    val active=if(area in groups.indices)stops.filter{it.first in groups[area]} else stops
    val view=frame(active.map{it.third})?:return
    var bitmap by remember(view){mutableStateOf<Bitmap?>(null)}
    var mapError by remember(view){mutableStateOf(false)}
    var retry by remember(view){mutableIntStateOf(0)}
    var zoom by remember(view){mutableFloatStateOf(1f)}
    var pan by remember(view){mutableStateOf(Offset.Zero)}
    LaunchedEffect(view,loadMap!=null,retry){
        bitmap=null;mapError=false
        if(loadMap!=null)try{bitmap=loadMap(view.z,view.tileX,view.y)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){mapError=true}
    }
    LaunchedEffect(selected,identity){
        if(selected!=null&&area>=0&&selected !in groups.getOrElse(area){emptyList()}){
            area=groups.indexOfFirst{selected in it}
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        FilterChip(selected=area<0,onClick={area=-1},label={Text("Panoramica")})
        if(groups.size>1)groups.forEachIndexed{i,g->
            FilterChip(selected=area==i,onClick={area=i},label={Text(areaName(g.first()))})
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
        TextButton(onClick={zoom=(zoom*1.4f).coerceAtMost(12f)}){Text("+ Zoom")}
        TextButton(onClick={zoom=(zoom/1.4f).coerceAtLeast(.5f)}){Text("− Zoom")}
        TextButton(onClick={zoom=1f;pan=Offset.Zero}){Text("Centra")}
    }
    val density=LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().background(Color(0xFF162C3F))
        .pointerInput(view){detectDragGestures{change,drag->change.consume();pan+=Offset(drag.x/density.density,drag.y/density.density)}}){
        val side=maxWidth.value
        val centers=mutableListOf<Offset>()
        val markerPositions=active.map{(index,loc,p)->
            val projected=view.project(p)* (side/768f)
            val actual=(projected-Offset(side/2,side/2))*zoom+Offset(side/2,side/2)+pan
            var moved=actual;var attempt=0
            while(centers.any{(it-moved).getDistance()<42f}&&attempt<30){
                val angle=(index+attempt+1)*2.399963229728653
                val radius=44f+attempt*10f
                moved=actual+Offset((cos(angle)*radius).toFloat(),(sin(angle)*radius).toFloat());attempt++
            }
            centers.add(moved)
            Triple(actual,moved,index)
        }
        Canvas(Modifier.fillMaxSize()){
            val scale=density.density
            withTransform({translate(pan.x*scale,pan.y*scale);scale(zoom,zoom,center)}){
                bitmap?.let{drawImage(it.asImageBitmap(),dstOffset=IntOffset.Zero,dstSize=IntSize(size.width.toInt(),size.height.toInt()))}
            }
            for((actual,moved,_) in markerPositions)if(actual!=moved)
                drawLine(Color(0xFF24445B),actual*scale,moved*scale,strokeWidth=2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5f,4f)))
        }
        for((_,p,index) in markerPositions){
            val loc=active.first{it.first==index}.second
            if(p.x in -20f..(side+20f)&&p.y in -20f..(side+20f))Box(
                Modifier.offset((p.x-20).dp,(p.y-20).dp).size(40.dp)
                    .background(if(loc.optBoolean("reached"))Color(0xFF159765) else Color(0xFF1689D0),CircleShape)
                    .border(if(selected==index)3.dp else 2.dp,if(selected==index)Color(0xFFF6D46B) else Color.White,CircleShape)
                    .clickable{onSelect(index)}
                    .semantics{contentDescription="Indicatore "+index+": "+loc.str("label")},
                contentAlignment=Alignment.Center){Text(index.toString(),color=Color.White,fontWeight=FontWeight.Bold)}
        }
    }
    when{
        bitmap!=null->Text("Geoapify · © OpenMapTiles · © OpenStreetMap contributors",fontSize=10.sp)
        loadMap==null->Text("Coordinate salvate · cartografia non disponibile offline.",fontSize=11.sp)
        mapError->{Text("Cartografia non disponibile. Verifica la connessione o la chiave Geoapify.",fontSize=11.sp);TextButton(onClick={retry++},enabled=!busy){Text("Riprova cartografia")}}
        else->Text("Caricamento cartografia Geoapify…",fontSize=11.sp)
    }
    Text("Le posizioni numerate non rappresentano un percorso stradale.",fontSize=11.sp)
}
