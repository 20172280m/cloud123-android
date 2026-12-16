package com.cloud123.app.data

/** 仅提取图标声明。二进制plist有深度/对象数/字符串预算，不实例化任意类。 */
internal object PlistIconNames {
    fun read(bytes: ByteArray): List<String> {
        require(bytes.size <= 2*1024*1024)
        val root = if (bytes.size >= 8 && bytes.copyOfRange(0,8).toString(Charsets.US_ASCII)=="bplist00") binary(bytes) else xml(bytes)
        val dict = root as? Map<*, *> ?: return emptyList()
        val primary = (dict["CFBundleIcons"] as? Map<*, *>)?.get("CFBundlePrimaryIcon") as? Map<*, *>
        return buildList {
            (dict["CFBundleIconFile"] as? String)?.let(::add)
            (dict["CFBundleIconName"] as? String)?.let(::add)
            for (owner in listOf(dict, primary)) (owner?.get("CFBundleIconFiles") as? List<*>)?.filterIsInstance<String>()?.let(::addAll)
        }.map(String::trim).filter { it.isNotEmpty() && it.length<=255 && '/' !in it && '\\' !in it && it !in listOf(".","..") }.distinct().take(32)
    }
    private fun binary(bytes: ByteArray): Any? {
        val b=BinaryView(bytes);require(b.size>=40)
        val trailer=b.size-32;val offsetSize=b.u8(trailer+6);val refSize=b.u8(trailer+7)
        require(offsetSize in listOf(1,2,4,8) && refSize in listOf(1,2,4,8))
        val count=b.be(trailer+8,8);val top=b.be(trailer+16,8);val table=b.be(trailer+24,8)
        require(count in 1..65536 && top in 0 until count && table>=8 && table+count*offsetSize<=trailer)
        val active=mutableSetOf<Long>();var remaining=8192;var stringBudget=1024*1024
        fun parse(id: Long,depth: Int): Any? {
            require(depth<=16 && --remaining>=0 && id in 0 until count && active.add(id)) { "plist对象图循环或过大" }
            try {
                val offset=b.be((table+id*offsetSize).toInt(),offsetSize);require(offset in 8 until table)
                var at=offset.toInt();val marker=b.u8(at++);val type=marker ushr 4
                var length=(marker and 15).toLong()
                if(type in listOf(4,5,6,10,13) && length==15L) {
                    val integer=b.u8(at++);require(integer ushr 4==1 && integer and 15<=3)
                    val width=1 shl (integer and 15);require(at+width<=table)
                    length=b.be(at,width);at+=width
                }
                require(length<=1024*1024)
                fun refs(n: Long) { require(n<=8192 && at.toLong()+n*refSize<=table) }
                return when(type) {
                    5,6 -> {
                        val n=length*(if(type==6)2 else 1);require(at+n<=table && n<=stringBudget);stringBudget-=n.toInt()
                        b.slice(at,n.toInt()).toString(if(type==6)Charsets.UTF_16BE else Charsets.US_ASCII)
                    }
                    10 -> { refs(length); (0 until length.toInt()).map { i -> parse(b.be(at+i*refSize,refSize),depth+1) } }
                    13 -> {
                        refs(length*2);val result=linkedMapOf<String,Any?>()
                        repeat(length.toInt()) { i ->
                            val key=parse(b.be(at+i*refSize,refSize),depth+1) as? String ?: error("plist字典键不是字符串")
                            require(!result.containsKey(key));result[key]=parse(b.be(at+(length.toInt()+i)*refSize,refSize),depth+1)
                        };result
                    }
                    else -> null // 与图标无关的数值、日期和data不读取、不执行。
                }
            } finally {active.remove(id)}
        }
        return parse(top,0)
    }
    /** plist的有限XML读取器。只识别dict/array/key/string，不解析DTD或外部实体。 */
    private fun xml(bytes: ByteArray): Any? {
        val text=when {
            bytes.size>=2 && bytes[0]==(-1).toByte() && bytes[1]==(-2).toByte() -> bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16LE)
            bytes.size>=2 && bytes[0]==(-2).toByte() && bytes[1]==(-1).toByte() -> bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16BE)
            else -> bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        }
        require(!text.contains("<!ENTITY",true) && !text.contains("<![CDATA[",true)) { "plist包含不支持的实体或CDATA" }
        val tokens=Regex("<!--[\\s\\S]*?-->|<\\?[\\s\\S]*?\\?>|<!DOCTYPE[^>]*>|<[^>]*>|[^<]+",RegexOption.IGNORE_CASE).findAll(text).map { it.value }.filterNot { it.startsWith("<?") || it.startsWith("<!") || it.isBlank() }.toList()
        require(tokens.size<=32768)
        var at=0
        fun unescape(s:String):String = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").replace(s) { m ->
            when(val entity=m.groupValues[1]) {
                "amp"->"&";"lt"->"<";"gt"->">";"quot"->"\"";"apos"->"'"
                else -> {
                    val cp=if(entity.startsWith("#x"))entity.substring(2).toIntOrNull(16) else entity.substring(1).toIntOrNull()
                    require(cp!=null && cp in 1..0x10ffff && cp !in 0xd800..0xdfff)
                    String(Character.toChars(cp))
                }
            }
        }
        fun value(depth:Int):Any? {
            require(depth<=16 && at<tokens.size)
            val token=tokens[at++]
            val tag=Regex("<([A-Za-z]+)(?:\\s[^>]*)?\\s*/?>").matchEntire(token)?.groupValues?.get(1)?.lowercase() ?: error("plist标签无效")
            val empty=token.endsWith("/>")
            if(tag=="dict") {
                val result=linkedMapOf<String,Any?>();if(empty)return result
                while(at<tokens.size && tokens[at]!="</dict>") {
                    require(tokens[at]=="<key>" || tokens[at]=="<key/>")
                    val key=value(depth+1) as? String ?: error("plist字典键无效")
                    require(!result.containsKey(key));result[key]=value(depth+1)
                }
                require(at<tokens.size && tokens[at++]=="</dict>");return result
            }
            if(tag=="array") {
                val result=mutableListOf<Any?>();if(empty)return result
                while(at<tokens.size && tokens[at]!="</array>")result+=value(depth+1)
                require(at<tokens.size && tokens[at++]=="</array>");return result
            }
            if(empty)return if(tag in listOf("key","string"))"" else null
            val content=StringBuilder()
            while(at<tokens.size && !tokens[at].startsWith("<"))content.append(tokens[at++])
            require(at<tokens.size && tokens[at++]=="</$tag>")
            return if(tag in listOf("key","string"))unescape(content.toString()) else null
        }
        if(tokens.firstOrNull()?.startsWith("<plist")==true)at++
        val result=value(0)
        if(at<tokens.size && tokens[at]=="</plist>")at++
        require(at==tokens.size)
        return result
    }
}

internal object MacInstallerIconPlan {
    fun plist(entries: List<RemoteZip.Entry>): RemoteZip.Entry? = entries.filter {
        it.name.equals("Contents/Info.plist",true) || it.name.endsWith("/Contents/Info.plist",true)
    }.minWithOrNull(compareBy<RemoteZip.Entry> { it.name.count { c->c=='/' } }.thenBy { it.name })

    fun icon(entries: List<RemoteZip.Entry>, plist: RemoteZip.Entry?, declaration: ByteArray?): RemoteZip.Entry? {
        val root=plist?.name?.dropLast("Contents/Info.plist".length)
            ?: entries.firstOrNull { it.name.contains("Contents/Resources/",true) }?.name?.let { name -> name.substring(0,name.indexOf("Contents/Resources/",ignoreCase=true)) }
            ?: return null
        val resourceRoot="${root}Contents/Resources/"
        val candidates=entries.filter { it.name.startsWith(resourceRoot,true) && it.name.substringAfterLast('.').lowercase() in listOf("icns","png") }
        val names=runCatching { declaration?.let(PlistIconNames::read).orEmpty() }.getOrDefault(emptyList())+listOf("AppIcon","Icon")
        for(name in names)for(candidate in if(name.endsWith(".icns",true) || name.endsWith(".png",true)) listOf(name) else listOf("$name.icns","$name.png",name)) {
            candidates.firstOrNull { it.name.equals(resourceRoot+candidate,true) }?.let {return it}
        }
        return candidates.filter { it.name.endsWith(".icns",true) }.minWithOrNull(compareBy<RemoteZip.Entry> {
            val relative=it.name.substring(resourceRoot.length)
            (if(relative.substringAfterLast('/').equals("AppIcon.icns",true))0 else 1000)+(if('/' !in relative)0 else 100)+relative.length
        }.thenBy { it.name })
    }
}
