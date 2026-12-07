package com.vijin.autobot

data class MarketContext(val broker:String,val asset:String,val frame:Int,val expiry:Int)
object MarketReader {
    @Volatile var debug = ""
    private val unit=Regex("""(?i)(?<![A-Z0-9])(?:([SMH])\s*(\d{1,3})|(\d{1,3})\s*(sec(?:onds?)?|min(?:utes?)?|hours?|[smh]))(?![A-Z0-9])""")
    private fun duration(s:String,hm:Boolean=false):Int? {
        val clock=Regex("""^\s*(\d{1,2}):(\d{2})(?::(\d{2}))?\s*$""").matchEntire(s)
        if(clock!=null){
            val a=clock.groupValues[1].toInt(); val b=clock.groupValues[2].toInt()
            val c=clock.groupValues[3].toIntOrNull()
            if(b>=60 || (c!=null && c>=60)) return null
            return if(c==null) (if(hm) a*3600+b*60 else a*60+b) else a*3600+b*60+c
        }
        val m=unit.find(s)?:return null
        val n=(m.groupValues[2].ifEmpty{m.groupValues[3]}).toInt()
        val u=(m.groupValues[1].ifEmpty{m.groupValues[4]}).lowercase()
        return n*when(u.first()){'h'->3600;'m'->60;else->1}
    }
    fun parse(lines:List<String>):MarketContext? {
        val clean=lines.map{it.trim()}.filter{it.isNotEmpty()}
        val text=clean.joinToString("\n")
        val q=Regex("""(?i)\bquotex\b|\bqxbroker\b""").containsMatchIn(text)
        val p=Regex("""(?i)\bpocket\s*option\b""").containsMatchIn(text)
        val pocketLayout=Regex("""(?i)\bpending\s*trade\b""").containsMatchIn(text) && Regex("""(?i)\btimer\b""").containsMatchIn(text) && Regex("""(?i)\binvestment\b""").containsMatchIn(text)
        val quotexLayout=Regex("""(?i)\bup\b""").containsMatchIn(text) && Regex("""(?i)\bdown\b""").containsMatchIn(text) && Regex("""(?i)\binvestment\b""").containsMatchIn(text)
        val broker=when {q && !p -> "Quotex";p && !q -> "Pocket Option";!q && !p && pocketLayout && !quotexLayout -> "Pocket Option (layout)";!q && !p && quotexLayout && !pocketLayout -> "Quotex (layout)";else -> return null}
        val found=Regex("""(?im)\b([A-Z]{3})\s*/\s*([A-Z]{3})(?![A-Za-z])(\s*\(\s*(?:[O0]|[.…]|$)|\s+O(?:TC?)?(?![A-Za-z0-9]))?""").findAll(text).toList().also{ms->debug=ms.firstOrNull()?.let{text.substring(it.range.first,minOf(text.length,it.range.last+14)).replace("\n","|")}?:""}.map{Pair(it.groupValues[1].uppercase()+"/"+it.groupValues[2].uppercase(),it.groupValues[3].isNotEmpty())}.toList()
        val bases=found.map{it.first}.distinct()
        if(bases.size!=1)return null
        val assets=listOf(bases[0]+if(found.any{it.second}||Regex("""(?i)\bOTC\b""").containsMatchIn(text)||clean.any{Regex("""(?i)^(?:\(\s*(?:O|0|OT|OTC)[\s.…)]*|OTC)$""").matches(it)})" OTC" else "")
        val hm=broker.startsWith("Pocket")
        fun dur(s:String)=duration(s,hm)
        fun field(label:Regex):Int? {
            val values=clean.mapIndexedNotNull{i,line->
                val m=label.find(line)?:return@mapIndexedNotNull null
                val tail=line.substring(m.range.last+1).trim(' ',':','-')
                dur(tail).let{if(tail.isBlank())clean.getOrNull(i+1)?.let{x->dur(x)} else it}
            }.distinct()
            return values.singleOrNull()
        }
        val frame=field(Regex("""(?i)^(?:chart\s+)?(?:time\s*frame|candle\s*(?:period|time|interval)|chart\s*period)\b"""))?:0
        val rawExp=field(Regex("""(?i)^(?:trade\s*)?(?:expir(?:ation|y)|duration|timer|time)\b"""))?:0
        val expiry=if(rawExp in 5..3600) rawExp else 0
        val fr=if(frame in 5..3600) frame else 0
        return MarketContext(broker,assets.single(),fr,expiry)
    }
}
