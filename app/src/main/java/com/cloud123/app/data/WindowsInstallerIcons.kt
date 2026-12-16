package com.cloud123.app.data

import java.io.ByteArrayOutputStream

/** 有界随机读取，独立于网络层，供PE与CFB共享并用内存样本验证。 */
internal class InstallerRangeReader(
    val size: Long,
    private val fetch: suspend (Long, Long) -> ByteArray,
    private val byteLimit: Long = 64L * 1024 * 1024,
    private val requestLimit: Int = 512,
) {
    private var bytes = 0L
    private var requests = 0
    suspend fun read(offset: Long, count: Int): ByteArray {
        require(offset >= 0 && count >= 0 && count <= 32 * 1024 * 1024 && offset <= size - count) { "安装包资源越界" }
        if (count == 0) return byteArrayOf()
        require(++requests <= requestLimit && bytes + count <= byteLimit) { "安装包图标读取超过上限" }
        bytes += count
        return fetch(offset, offset + count - 1).also { require(it.size == count) { "安装包资源读取不完整" } }
    }
}

internal object WindowsInstallerIcons {
    suspend fun executable(reader: InstallerRangeReader): ByteArray {
        val dos = BinaryView(reader.read(0, 64))
        require(dos.le16(0) == 0x5a4d) { "EXE DOS签名无效" }
        val peOffset = dos.le32(60)
        require(peOffset in 64..65536 && peOffset <= reader.size - 24) { "EXE PE头偏移无效" }
        val coff = BinaryView(reader.read(peOffset, 24))
        require(coff.le32(0) == 0x4550L)
        val sections = coff.le16(6); val optionalSize = coff.le16(20)
        require(sections in 1..96 && optionalSize in 112..4096)
        val headers = BinaryView(reader.read(peOffset + 24, optionalSize + sections * 40))
        val directories = when (headers.le16(0)) { 0x10b -> 96; 0x20b -> 112; else -> error("不支持的PE格式") }
        require(optionalSize >= directories + 24 && headers.le32(directories - 4) >= 3)
        val rva = headers.le32(directories + 16); val size = headers.le32(directories + 20)
        require(rva > 0 && size in 16..32L*1024*1024) { "PE资源目录缺失或过大" }
        for (i in 0 until sections) {
            val p = optionalSize + i * 40
            val virtualAddress = headers.le32(p + 12)
            val rawSize = headers.le32(p + 16)
            if (rva >= virtualAddress && rva - virtualAddress < rawSize) {
                val delta = rva - virtualAddress
                require(size <= rawSize - delta) { "PE资源超出文件段" }
                val rawOffset = headers.le32(p + 20) + delta
                return resources(reader.read(rawOffset, size.toInt()), rva)
            }
        }
        error("EXE没有可用的资源段")
    }

    /** 资源偏移相对资源表，data entry的地址为RVA；仅遍历固定3层，拒绝循环。 */
    fun resources(bytes: ByteArray, rva: Long): ByteArray {
        val b = BinaryView(bytes)
        data class Entry(val id: Int?, val offset: Int, val directory: Boolean)
        var visitedEntries = 0
        fun directory(offset: Int): List<Entry> {
            b.check(offset, 16)
            val count = b.le16(offset + 12) + b.le16(offset + 14)
            require(count <= 4096 && visitedEntries + count <= 16384) { "PE资源目录过大" }
            visitedEntries += count; b.check(offset + 16, count * 8)
            return (0 until count).map { i ->
                val p = offset + 16 + i * 8; val name = b.le32(p); val target = b.le32(p + 4)
                Entry(if (name and 0x80000000L == 0L) (name and 0xffff).toInt() else null, (target and 0x7fffffff).toInt(), target and 0x80000000L != 0L)
            }
        }
        fun data(entry: Entry): ByteArray {
            require(!entry.directory); b.check(entry.offset, 16)
            val start = b.le32(entry.offset) - rva; val count = b.le32(entry.offset + 4)
            require(start >= 0 && count in 1..8L*1024*1024 && start <= b.size - count)
            return b.slice(start.toInt(), count.toInt())
        }
        fun leaves(entry: Entry): List<Entry> = if (entry.directory) directory(entry.offset).filterNot { it.directory } else listOf(entry)
        val root = directory(0)
        val groupType = root.firstOrNull { it.id == 14 && it.directory } ?: error("EXE缺少图标组")
        val iconType = root.firstOrNull { it.id == 3 && it.directory } ?: error("EXE缺少图标资源")
        val icons = directory(iconType.offset).associateBy { it.id }
        for (group in directory(groupType.offset).sortedBy { it.id ?: Int.MAX_VALUE }) {
            for (leaf in leaves(group)) {
                val image = runCatching {
                    val g = BinaryView(data(leaf))
                    require(g.le16(0) == 0 && g.le16(2) == 1)
                    val count = g.le16(4); require(count in 1..256); g.check(6, count * 14)
                    val candidates = (0 until count).sortedWith(compareByDescending<Int> { i ->
                        val p = 6 + i * 14; val w = g.u8(p).let { if (it == 0) 256 else it }; val h = g.u8(p+1).let { if (it == 0) 256 else it }; w*h
                    }.thenByDescending { g.le16(6 + it * 14 + 6) })
                    var found: ByteArray? = null
                    for (i in candidates) {
                        val p = 6 + i * 14; val icon = icons[g.le16(p + 12)] ?: continue
                        for (imageLeaf in leaves(icon)) {
                            val decoded = runCatching {
                                val raw = data(imageLeaf)
                                if (InstallerImages.isPng(raw)) InstallerImages.normalize(raw)
                                else InstallerImages.dib(raw, g.u8(p).let { if(it==0)256 else it }, g.u8(p+1).let { if(it==0)256 else it })
                            }.getOrNull()
                            if (decoded != null) { found = decoded; break }
                        }
                        if (found != null) break
                    }
                    found ?: error("图标组没有有效图像")
                }.getOrNull()
                if (image != null) return image
            }
        }
        error("EXE没有可解码的图标")
    }

    /** MSI为CFB复合文档。只读可达流，FAT/迷你FAT均验证长度和循环。 */
    suspend fun msi(reader: InstallerRangeReader): ByteArray {
        val h = BinaryView(reader.read(0, 512))
        require(h.slice(0,8).contentEquals(byteArrayOf(-48,-49,17,-32,-95,-79,26,-31))) { "MSI复合文档签名无效" }
        val version = h.le16(26)
        require(h.le16(28) == 0xfffe && ((version == 3 && h.le16(30) == 9) || (version == 4 && h.le16(30) == 12)) && h.le16(32) == 6)
        val sectorSize = 1 shl h.le16(30)
        val fatCount = h.int(44); val miniCount = h.int(64); val difatCount = h.int(72)
        require(fatCount in 1..(8*1024*1024/sectorSize) && miniCount in 0..(8*1024*1024/sectorSize) && difatCount in 0..2048 && h.int(56) == 4096)
        val sectorCount = reader.size / sectorSize - 1
        suspend fun sector(id: Long): ByteArray {
            require(id in 0 until sectorCount) { "CFB扇区越界" }
            return reader.read((id + 1) * sectorSize, sectorSize)
        }
        val fatIds = (0 until 109).map { h.le32(76+it*4) }.filter { it != 0xffffffffL }.toMutableList()
        var nextDifat = h.le32(68); val seenDifat = mutableSetOf<Long>()
        repeat(difatCount) {
            require(seenDifat.add(nextDifat)) { "CFB DIFAT循环" }
            val d = BinaryView(sector(nextDifat))
            fatIds += (0 until sectorSize/4-1).map { d.le32(it*4) }.filter { it != 0xffffffffL }
            nextDifat = d.le32(sectorSize-4)
            require(fatIds.size <= fatCount) { "CFB FAT数量异常" }
        }
        require(fatIds.size == fatCount && fatIds.toSet().size == fatIds.size && (difatCount == 0 || nextDifat == 0xfffffffeL)) { "CFB DIFAT损坏" }
        suspend fun readSectors(ids: List<Long>, limit: Int): ByteArray {
            require(ids.size.toLong()*sectorSize <= limit)
            val out = ByteArrayOutputStream()
            var i = 0
            while (i < ids.size) {
                val start = ids[i]; require(start in 0 until sectorCount)
                var end = i
                while (end+1 < ids.size && ids[end+1] == ids[end]+1) end++
                require(ids[end] < sectorCount)
                out.write(reader.read((start+1)*sectorSize, (end-i+1)*sectorSize)); i=end+1
            }
            return out.toByteArray()
        }
        fun table(bytes: ByteArray) = BinaryView(bytes).let { b -> LongArray(b.size/4) { b.le32(it*4) } }
        val fat = table(readSectors(fatIds,8*1024*1024))
        fun chain(start: Long, table: LongArray, limit: Int): List<Long> {
            val ids = mutableListOf<Long>(); val seen = mutableSetOf<Long>(); var id = start
            while (id != 0xfffffffeL) {
                require(id in 0 until table.size.toLong() && seen.add(id) && ids.size < limit) { "CFB扇区链损坏或过大" }
                ids += id; id=table[id.toInt()]
            }
            return ids
        }
        val directoryBytes = BinaryView(readSectors(chain(h.le32(48),fat,2*1024*1024/sectorSize),2*1024*1024))
        data class Stream(val type: Int, val left: Long, val right: Long, val child: Long, val start: Long, val size: Long)
        val streams = (0 until directoryBytes.size/128).map { i ->
            val p=i*128; val high=directoryBytes.le32(p+124); require(version==3 || high<=Int.MAX_VALUE)
            Stream(directoryBytes.u8(p+66),directoryBytes.le32(p+68),directoryBytes.le32(p+72),directoryBytes.le32(p+76),directoryBytes.le32(p+116),directoryBytes.le32(p+120) + if(version==3)0 else (high shl 32))
        }
        val root = streams.firstOrNull()?.takeIf { it.type==5 } ?: error("CFB缺少根存储")
        val reachable=mutableListOf<Stream>();val seen=mutableSetOf<Long>();val queue=java.util.ArrayDeque<Long>()
        if(root.child!=0xffffffffL)queue.add(root.child)
        while(queue.isNotEmpty()) {
            val id=queue.removeFirst(); require(id >= 0 && id < streams.size.toLong() && seen.add(id) && seen.size<=8192) { "CFB目录树损坏" }
            val s=streams[id.toInt()]; require(s.type==1 || s.type==2)
            if(s.type==2)reachable+=s else if(s.child!=0xffffffffL)queue.add(s.child)
            if(s.left!=0xffffffffL)queue.add(s.left);if(s.right!=0xffffffffL)queue.add(s.right)
        }
        val small=reachable.filter { it.size in 1..4095 }
        var mini=byteArrayOf();var miniFat=longArrayOf()
        if(small.isNotEmpty()) {
            require(root.size in 1..16L*1024*1024 && miniCount>0)
            val ids=chain(root.start,fat,16*1024*1024/sectorSize);require(ids.size.toLong()*sectorSize>=root.size)
            mini=readSectors(ids,16*1024*1024).copyOf(root.size.toInt())
            val miniIds=chain(h.le32(60),fat,miniCount);require(miniIds.size==miniCount)
            miniFat=table(readSectors(miniIds,8*1024*1024))
        }
        val candidates=mutableListOf<ByteArray>()
        fun accept(raw: ByteArray) {
            if(candidates.size>=16)return
            if(raw.size>=6 && BinaryView(raw).le32(0)==0x10000L || InstallerImages.isPng(raw)) {
                runCatching { InstallerImages.normalize(raw) }.getOrNull()?.let { candidates+=it }
            }
        }
        // 不假定MSI使用可打印流名，直接探测可达流，次数与读取总量均受限。
        for(s in small.take(128)) {
            val ids=chain(s.start,miniFat,((s.size+63)/64).toInt());require(ids.size*64>=s.size)
            val out=ByteArrayOutputStream()
            for(id in ids) {require(id*64<=mini.size-64);out.write(mini,(id*64).toInt(),64)}
            accept(out.toByteArray().copyOf(s.size.toInt()))
            if(candidates.size>=16)break
        }
        if(candidates.size<16)for(s in reachable.filter { it.size in 4096..8L*1024*1024 }.sortedBy { it.size }.take(48)) {
            val head=sector(s.start)
            if(BinaryView(head).le32(0)!=0x10000L && !InstallerImages.isPng(head))continue
            val ids=chain(s.start,fat,((s.size+sectorSize-1)/sectorSize).toInt());require(ids.size.toLong()*sectorSize>=s.size)
            accept(readSectors(ids,8*1024*1024).copyOf(s.size.toInt()))
            if(candidates.size>=16)break
        }
        return candidates.maxByOrNull { raw ->
            if(InstallerImages.isPng(raw) && raw.size>=24) BinaryView(raw).let { it.be(16,4)*it.be(20,4) } else 0L
        } ?: error("MSI没有可解码的图标")
    }
}
