package uk.archis.nextdoviaggi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Device-local bounded log of notification submissions, never task content. */
internal object AlertHistory {
    data class Entry(val at:Long,val priority:String)
    private val lock=Any()
    private const val retention=30L*86400
    private const val limit=200
    private val priorities=setOf("low","normal","high","critical")
    private fun name(area:String):String {
        require(area=="work"||area=="personal")
        return "notice_history_"+area
    }
    private fun read(c:Context,area:String,now:Long):List<Entry> {
        val v=Vault(c,true)
        val file=name(area)
        if(!v.exists(file))return emptyList()
        val a=JSONArray(String(v.read(file),Charsets.UTF_8))
        return (0 until a.length()).mapNotNull{ i->
            val row=a.optJSONObject(i)?:return@mapNotNull null
            val at=row.optLong("at");val priority=row.optString("priority")
            if(at in (now-retention)..now && priority in priorities)Entry(at,priority) else null
        }.takeLast(limit)
    }
    fun entries(c:Context,area:String):List<Entry> = synchronized(lock){
        runCatching{read(c,area,System.currentTimeMillis()/1000).asReversed()}.getOrDefault(emptyList())
    }
    fun record(c:Context,area:String,priority:String){
        synchronized(lock){
            // A history error must never interrupt notification delivery.
            runCatching{
                val now=System.currentTimeMillis()/1000
                val rows=(read(c,area,now)+Entry(now,priority.takeIf{it in priorities}?:"normal")).takeLast(limit)
                val data=JSONArray()
                rows.forEach{data.put(JSONObject().put("at",it.at).put("priority",it.priority))}
                Vault(c,true).write(name(area),data.toString().toByteArray(Charsets.UTF_8))
            }
        }
    }
    fun clear(c:Context,area:String){synchronized(lock){runCatching{Vault(c,true).remove(name(area))}}}
}
