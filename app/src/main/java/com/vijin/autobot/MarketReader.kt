package com.vijin.autobot

data class MarketContext(val broker:String,val asset:String,val frame:Int,val expiry:Int)
object MarketReader {
    @Volatile var debug = ""
    @Volatile var why = ""
    @Volatile var closeSec = -1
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
        why=""; closeSec=-1
        fun has(re:String)=Regex("(?i)"+re).containsMatchIn(text)
        val q=has("""\bquotex\b|\bqxbroker\b""")
        val p=has("""\bpocket\s*option\b""")
        val buySell=has("""\bbuy\b""")&&has("""\bsell\b""")
        val pocketCues=listOf(has("""\bpending\s*trade\b"""),has("""\btimer\b"""),has("""\binvestment\b"""),has("""\bpayout\b"""),has("""\bswitch\b"""),buySell).count{it}
        val quotexLayout=(has("""\bup\b""")&&has("""\bdown\b""")&&has("""\binvestment\b"""))||(has("""\bamount\b""")&&has("""\bprofit\b""")&&buySell)
        val found=Regex("""(?im)\b([A-Z]{3})\s*/\s*([A-Z]{3})(?![A-Za-z])(\s*\(\s*(?:[O0]|[.…]|$)|\s+O(?:TC?)?(?![A-Za-z0-9]))?""").findAll(text).toList().also{ms->debug=ms.firstOrNull()?.let{text.substring(it.range.first,minOf(text.length,it.range.last+14)).replace("\n","|")}?:""}.map{Pair(it.groupValues[1].uppercase()+"/"+it.groupValues[2].uppercase(),it.groupValues[3].isNotEmpty())}.toList()
        val bases=found.map{it.first}.distinct()
        if(bases.size!=1){why=if(bases.isEmpty())"no pair on screen" else "several pairs: "+bases.take(3).joinToString();return null}
        val broker=when{q&&!p->"Quotex";p&&!q->"Pocket Option";quotexLayout&&!has("""\bpending\s*trade\b""")->"Quotex (layout)";pocketCues>=2->"Pocket Option (layout)";else->{why="trade panel not read (Timer/Investment/Buy/Sell)";return null}}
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
        if(expiry==0){
            val tl=Regex("""(?i)^time\b(?!\s*frame)""")
            val vals=clean.mapIndexedNotNull{i,line->
                val m=tl.find(line)?:return@mapIndexedNotNull null
                val tail=line.substring(m.range.last+1).trim(' ',':','-')
                val v=if(tail.isBlank())(clean.getOrNull(i+1)?:"") else tail
                Regex("""^\s*(\d{1,2}):(\d{2})\s*$""").matchEntire(v)?.let{c->val a=c.groupValues[1].toInt();val b=c.groupValues[2].toInt();if(a<24&&b<60)a*3600+b*60 else null}
            }.distinct()
            closeSec=vals.singleOrNull()?:-1
        }
        return MarketContext(broker,assets.single(),fr,expiry)
    }
}
