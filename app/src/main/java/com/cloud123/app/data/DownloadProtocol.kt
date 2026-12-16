package com.cloud123.app.data

/** Range恢复契约：200重头写、206必须精确起点/总长/编码，不能把HTML或压缩响应追加到文件。 */
internal object DownloadProtocol {
    data class Body(val append: Boolean, val total: Long, val count: Long?)
    fun validate(code: Int, contentRange: String?, contentLength: Long, encoding: String?, offset: Long, expected: Long): Body {
        require(offset>=0 && expected>=0)
        require(encoding.isNullOrBlank() || encoding.equals("identity",true)) { "下载节点返回了不支持的压缩响应" }
        if(code==200) {
            require(expected==0L || contentLength<0 || contentLength==expected) { "下载节点文件长度与云端信息不一致" }
            require(expected>0 || contentLength>=0) { "云端文件大小未知且下载响应未提供长度，拒绝无界写入" }
            return Body(false,if(expected>0)expected else contentLength,contentLength.takeIf {it>=0})
        }
        require(code==206) { "下载失败（HTTP $code）" }
        val match=Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(contentRange.orEmpty()) ?: error("下载节点Range响应无效")
        val (start,end,total)=match.destructured
        val a=start.toLongOrNull() ?: error("Range起点无效");val z=end.toLongOrNull() ?: error("Range终点无效");val n=total.toLongOrNull() ?: error("Range总长无效")
        require(a==offset && z>=a && z<n && (expected==0L || n==expected) && z==n-1) { "下载节点Range范围或文件长度不一致" }
        require(expected>0 || n>0) { "下载节点未提供可确认的文件总长" }
        val length=z-a+1;require(contentLength<0 || contentLength==length)
        return Body(offset>0,n,length)
    }
    fun requireNewOutput(existingUris: Set<String>, createdUri: String) {
        require(createdUri.isNotBlank() && createdUri !in existingUris) { "文件提供方返回已有文件，未写入；请选择其他保存目录" }
    }
    fun availableName(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        for (number in 1..10_000) {
            val option = alternate(name, number)
            if (option !in existing) return option
        }
        error("保存目录同名文件过多")
    }
    fun verifyLegacy(input: java.io.InputStream, size: Long, md5: String, checkActive: () -> Unit): Boolean {
        val hash = java.security.MessageDigest.getInstance("MD5")
        if (digestStream(input, hash, size, checkActive) != size) return false
        return hash.digest().joinToString("") { "%02x".format(it) }.equals(md5, ignoreCase = true)
    }
    fun digestStream(input: java.io.InputStream, hash: java.security.MessageDigest, expected: Long, checkActive: () -> Unit): Long {
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            checkActive()
            val n = input.read(buffer)
            if (n < 0) return size
            require(expected < 0 || size <= expected - n) { "文件内容超过预期长度" }
            hash.update(buffer, 0, n)
            size += n
        }
    }
    fun safeSegment(name: String): String {
        val clean=name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"),"_").trim().trimEnd('.')
        return clean.take(180).takeIf {it.isNotBlank() && it !in listOf(".","..")} ?: "未命名"
    }
    fun alternate(name:String,number:Int):String {
        require(number in 1..10000)
        val dot=name.lastIndexOf('.');return if(dot>0) "${name.substring(0,dot)} ($number)${name.substring(dot)}" else "$name ($number)"
    }
}
