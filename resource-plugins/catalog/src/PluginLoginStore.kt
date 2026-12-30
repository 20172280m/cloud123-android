package com.cloud123.app.ui.resource

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.cloud123.app.data.ExtSourcePlugin
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 同一个插件更换站点、端口或登录路径时，禁止沿用之前的密码。 */
internal class PluginLoginTarget private constructor(val pluginId: String, val origin: String, val path: String) {
    val storageId: String get() = "v1|${pluginId.length}|$pluginId|$origin|$path"
    fun matches(url: String): Boolean = origin == pluginOrigin(url) && path == loginPath(url)

    companion object {
        private fun loginPath(url: String): String? = runCatching {
            val uri = URI(url)
            val path = uri.rawPath.orEmpty().trimEnd('/')
            require(path.startsWith('/') && path.isNotBlank() && !path.contains('%') && !path.contains("//"))
            require(uri.normalize().rawPath == uri.rawPath)
            path
        }.getOrNull()

        fun create(id: String, site: String, login: String): PluginLoginTarget? {
            val origin = pluginOrigin(site)
            if (id.isBlank() || !origin.startsWith("https://") || pluginOrigin(login) != origin) return null
            return PluginLoginTarget(id, origin, loginPath(login) ?: return null)
        }

        fun forPlugin(plugin: ExtSourcePlugin): PluginLoginTarget? {
            val site = plugin.webBaseUrl.ifBlank { plugin.baseUrl }
            val configured = JSONObject(plugin.rawJson).optJSONObject("account")?.optString("loginPath").orEmpty()
            return create(plugin.id, site, pluginAccountUrl(site, configured, "login"))
        }
    }
}

/** 不作为 data class，避免日志或异常字符串包含账号和密码。 */
internal class PluginLogin(val username: String, val password: String)

internal object PluginLoginStore {
    private const val ALIAS = "cloud123_plugin_login_v1"
    private const val STORE = "plugin_private_login"
    private const val CIPHER = "AES/GCM/NoPadding"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    fun has(ctx: Context, target: PluginLoginTarget) = prefs(ctx).contains(target.storageId)

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, store.provider).run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    internal fun seal(secretKey: SecretKey, target: PluginLoginTarget, entry: PluginLogin): String {
        require(entry.username.isNotBlank() && entry.password.isNotEmpty())
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        cipher.updateAAD(target.storageId.toByteArray())
        val bytes = JSONObject().put("user", entry.username.trim()).put("password", entry.password).toString().toByteArray()
        return try {
            val encoder = Base64.getEncoder()
            encoder.encodeToString(cipher.iv) + ":" + encoder.encodeToString(cipher.doFinal(bytes))
        } finally { bytes.fill(0) }
    }

    internal fun unseal(secretKey: SecretKey, target: PluginLoginTarget, value: String): PluginLogin {
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(value.substringBefore(':'))
        require(iv.size == 12)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(target.storageId.toByteArray())
        val bytes = cipher.doFinal(decoder.decode(value.substringAfter(':')))
        return try {
            val json = JSONObject(bytes.decodeToString())
            PluginLogin(json.getString("user"), json.getString("password"))
        } finally { bytes.fill(0) }
    }

    @Synchronized fun save(ctx: Context, target: PluginLoginTarget, entry: PluginLogin) {
        val sealed = seal(key(true), target, entry)
        check(prefs(ctx).edit().putString(target.storageId, sealed).commit())
    }
    @Synchronized fun read(ctx: Context, target: PluginLoginTarget): PluginLogin? {
        val sealed = prefs(ctx).getString(target.storageId, null) ?: return null
        return unseal(key(false), target, sealed)
    }
    @Synchronized fun remove(ctx: Context, target: PluginLoginTarget) {
        check(prefs(ctx).edit().remove(target.storageId).commit())
    }
}
