package com.cloud123.app.ui.resource

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import dalvik.system.InMemoryDexClassLoader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.PublicKey
import java.util.Base64
import java.security.Signature
import java.security.cert.CertificateFactory
import org.json.JSONObject

internal data class ResourcePackage(val id: String, val name: String, val description: String, val version: String, val code: Int)
// 旧插件的签名清单仍使用原名称，展示别名不参与签名和版本比较。
internal val ResourcePackage.displayName: String
    get() = if (id == "catalog") com.cloud123.app.core.ResourceSourcePrefs.DEFAULT_EXT_CATALOG_NAME else name

internal data class VerifiedResource(val info: ResourcePackage, val dex: ByteArray)
internal const val MAX_RESOURCE_BYTES = 16 * 1024 * 1024
internal fun readPackageBytes(stream: InputStream): ByteArray {
    val bytes = ByteArrayOutputStream()
    val chunk = ByteArray(32768)
    while (true) {
        val n = stream.read(chunk)
        if (n < 0) return bytes.toByteArray()
        require(bytes.size() + n <= MAX_RESOURCE_BYTES) { "单个插件不能超过 16 MB" }
        bytes.write(chunk, 0, n)
    }
}

internal fun verifyResourcePackage(bytes: ByteArray, key: PublicKey): VerifiedResource {
    require(bytes.size in 24..MAX_RESOURCE_BYTES) { "插件文件大小异常" }
    val input = DataInputStream(ByteArrayInputStream(bytes))
    require(input.readInt() == 0x59485031) { "请导入云合 .yhp 插件包" }
    val headerSize = input.readInt()
    require(headerSize in 2..8192 && headerSize < input.available() - 4) { "插件清单损坏" }
    val raw = ByteArray(headerSize).also { input.readFully(it) }
    val length = input.readInt()
    require(length in 112 until input.available()) { "插件内容不完整" }
    val signedLength = 12 + headerSize + length
    val verifier = Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
    verifier.initVerify(key)
    verifier.update(bytes, 0, signedLength)
    require(verifier.verify(bytes, signedLength, bytes.size - signedLength)) { "签名不匹配，已拒绝加载" }
    val json = JSONObject(raw.decodeToString())
    require(json.getInt("api") in 1..2) { "接口版本不兼容，请检查云合版本" }
    val info = ResourcePackage(json.getString("id"), json.getString("name"), json.getString("description"),
        json.getString("version"), json.getInt("versionCode"))
    require(info.id.matches(Regex("[a-z][a-z0-9]{1,39}")) && info.code > 0 && info.name.isNotBlank() && info.name.length <= 40 &&
        info.description.length <= 200 && info.version.length in 1..24) { "插件信息无效" }
    val dex = ByteArray(length).also { input.readFully(it) }
    require(dex.copyOfRange(0,4).decodeToString() == "dex\n") { "插件缺少可执行内容" }
    return VerifiedResource(info, dex)
}

internal object ResourcePluginStore {
    private val loaded = mutableMapOf<String, ResourcePlugin>()
    private fun dir(ctx: Context) = File(ctx.noBackupFilesDir, "resource_modules").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = AtomicFile(File(dir(ctx), "$id.yhp"))
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("yunhe_resource_modules", 0)
    @Suppress("DEPRECATION")
    private fun signer(ctx: Context): PublicKey {
        val pm = ctx.packageManager
        val signer = if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(ctx.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners.single()
        else pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures!!.single()
        return CertificateFactory.getInstance("X.509").generateCertificate(signer.toByteArray().inputStream()).publicKey
    }
    fun enabled(ctx: Context, id: String) = prefs(ctx).getBoolean("enabled_$id", true)
    fun toggle(ctx: Context, id: String, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("enabled_$id", enabled).apply()
        if (!enabled) synchronized(this) { loaded.remove(id) }
    }
    fun order(ctx: Context, ids: List<String>) = prefs(ctx).edit().putString("order", ids.joinToString(",")).apply()
    @Synchronized fun list(ctx: Context): List<ResourcePackage> {
        val key = signer(ctx)
        val order = prefs(ctx).getString("order", null).orEmpty()
            .ifBlank { "catalog,hgeme,lumen,mikan,magnet" }.split(',')
        return dir(ctx).listFiles().orEmpty().filter { it.name.endsWith(".yhp") }.mapNotNull { f ->
            runCatching { verifyResourcePackage(file(ctx, f.nameWithoutExtension).openRead().use(::readPackageBytes), key).info }
                .getOrNull()?.takeIf { it.id == f.nameWithoutExtension }
        }.sortedWith(compareBy<ResourcePackage> { order.indexOf(it.id).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }.thenBy { it.id })
    }
    private fun create(pkg: VerifiedResource): ResourcePlugin {
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(pkg.dex), ResourcePlugin::class.java.classLoader!!)
        val name = pkg.info.id.replaceFirstChar { it.uppercaseChar() } + "ResourcePlugin"
        val type = loader.loadClass("com.cloud123.app.ui.resource.$name")
        require(type.classLoader === loader && ResourcePlugin::class.java.isAssignableFrom(type)) { "插件入口无效" }
        return type.getDeclaredConstructor().newInstance() as ResourcePlugin
    }
    @Synchronized fun install(ctx: Context, bytes: ByteArray): ResourcePackage {
        val key = signer(ctx)
        val pkg = verifyResourcePackage(bytes, key)
        val id = pkg.info.id
        val disk = file(ctx,id)
        val old = if (disk.baseFile.exists()) disk.openRead().use(::readPackageBytes) else null
        if (old != null) {
            val previous = runCatching { verifyResourcePackage(old, key).info }.getOrNull()
            require(previous == null || pkg.info.code >= previous.code) { "已安装更新版本，未降级" }
            if (old.contentEquals(bytes)) return pkg.info
        }
        val instance = create(pkg)
        val stream = disk.startWrite()
        try { stream.write(bytes); disk.finishWrite(stream) }
        catch (e: Exception) { disk.failWrite(stream); throw e }
        loaded[id] = instance
        if (old == null) toggle(ctx,id,true)
        return pkg.info
    }
    @Synchronized fun packageNames(ctx: Context) = dir(ctx).listFiles().orEmpty()
        .filter { it.name.endsWith(".yhp") }.map { it.nameWithoutExtension }

    @Synchronized fun backup(ctx: Context): Map<String, String> {
        val key = signer(ctx)
        var size = 0L
        return dir(ctx).listFiles().orEmpty().filter { it.name.endsWith(".yhp") }.associate { f ->
            size += f.length()
            require(size <= 24L * 1024 * 1024) { "插件包过大，可在备份范围中取消插件包后再试" }
            val bytes = file(ctx, f.nameWithoutExtension).openRead().use(::readPackageBytes)
            val info = verifyResourcePackage(bytes, key).info
            require(info.id == f.nameWithoutExtension) { "插件标识不匹配" }
            info.id to Base64.getEncoder().encodeToString(bytes)
        }
    }

    // 所有包先验签。只补装或升级，其他插件以及本机较新版本不动。
    @Synchronized fun withRestoredPackages(ctx: Context, packages: Map<String, Any?>, restore: () -> Unit) {
        if (packages.isEmpty()) return restore()
        val key = signer(ctx)
        val changes = mutableMapOf<String, ByteArray>()
        val before = mutableMapOf<String, ByteArray?>()
        packages.forEach { (id, value) ->
            val bytes = Base64.getDecoder().decode(value as String)
            val incoming = verifyResourcePackage(bytes, key).info
            require(incoming.id == id) { "备份中的插件标识不匹配" }
            val disk = file(ctx, id)
            val old = if (disk.baseFile.exists()) disk.openRead().use(::readPackageBytes) else null
            if (old != null && (old.contentEquals(bytes) || verifyResourcePackage(old, key).info.code > incoming.code)) return@forEach
            before[id] = old
            changes[id] = bytes
        }
        fun write(id: String, data: ByteArray?) {
            val target = file(ctx, id)
            if (data == null) {
                target.delete()
                check(!target.baseFile.exists()) { "无法撤销插件写入" }
            } else {
                val out = target.startWrite()
                try { out.write(data); target.finishWrite(out) }
                catch (error: Exception) { target.failWrite(out); throw error }
            }
            loaded.remove(id)
        }
        val attempted = mutableListOf<String>()
        try {
            changes.forEach { (id, bytes) -> attempted.add(id); write(id, bytes) }
            restore()
        } catch (error: Exception) {
            attempted.asReversed().forEach { id ->
                try { write(id, before[id]) } catch (rollback: Exception) { error.addSuppressed(rollback) }
            }
            throw error
        }
    }

    @Synchronized fun load(ctx: Context, info: ResourcePackage): ResourcePlugin {
        require(enabled(ctx, info.id)) { "插件已停用" }
        return loaded.getOrPut(info.id) {
            val pkg = verifyResourcePackage(file(ctx,info.id).openRead().use(::readPackageBytes), signer(ctx))
            require(pkg.info == info) { "插件已更新，请重新打开" }
            create(pkg)
        }
    }
    @Synchronized fun remove(ctx: Context, id: String) {
        file(ctx,id).delete()
        check(!file(ctx,id).baseFile.exists()) { "卸载失败" }
        loaded.remove(id)
        prefs(ctx).edit().remove("enabled_$id").apply()
    }
}
