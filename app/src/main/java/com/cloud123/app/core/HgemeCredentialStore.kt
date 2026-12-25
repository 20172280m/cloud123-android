package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 挂了站点账号密码本机保存：
 * - 用户名存普通偏好，密码使用 AndroidKeyStore 的 AES-GCM 密钥加密后再落盘；
 * - 换节点打开登录页时由 WebView 自动填入，不参与任何网络上传或跨设备同步。
 */
object HgemeCredentialStore {
    private const val PREFS = "cloud123_hgeme_credentials"
    private const val KEY_USER = "username"
    private const val KEY_PASS = "pwd_v1"
    private const val KEY_ALIAS = "hgeme_credential_alias_v1"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun prefsOrNull(): SharedPreferences? = if (::prefs.isInitialized) prefs else null

    fun loadUsername(): String = prefsOrNull()?.getString(KEY_USER, "").orEmpty().trim()

    fun hasSaved(): Boolean = loadCredentials() != null

    fun loadCredentials(): Pair<String, String>? {
        val p = prefsOrNull() ?: return null
        val user = p.getString(KEY_USER, "").orEmpty().trim()
        val enc = p.getString(KEY_PASS, "").orEmpty()
        if (user.isBlank() || enc.isBlank()) return null
        val pass = runCatching { decrypt(enc) }.getOrNull() ?: return null
        if (pass.isBlank()) return null
        return user to pass
    }

    fun save(username: String, password: String): Boolean {
        val p = prefsOrNull() ?: return false
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isBlank()) return false
        return runCatching {
            val encrypted = encrypt(password)
            p.edit().putString(KEY_USER, cleanUser).putString(KEY_PASS, encrypted).apply()
            revision += 1
            true
        }.getOrDefault(false)
    }

    fun clear() {
        prefsOrNull()?.edit()?.remove(KEY_USER)?.remove(KEY_PASS)?.apply()
        revision += 1
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv:$body"
    }

    private fun decrypt(encoded: String): String? {
        val parts = encoded.split(':')
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val body = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}

/**
 * 生成登录页自动填表脚本：
 * - 兼容站点 Vue 受控输入（通过原生 value setter + input/change 事件同步状态）；
 * - 表单晚挂载时会在约 6 秒内重试；
 * - 返回值 "filled" 表示已填入，"pending" 表示仍在等待表单出现。
 */
internal fun buildHgemeAutofillScript(username: String, password: String): String {
    val userJson = JSONObject.quote(username)
    val passJson = JSONObject.quote(password)
    return "(function(){" +
        "var u=$userJson,p=$passJson,tries=0;" +
        "function setv(el,v){if(el.value===v)return;" +
        "var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');" +
        "if(d&&d.set){d.set.call(el,v)}else{el.value=v}" +
        "el.dispatchEvent(new Event('input',{bubbles:true}));" +
        "el.dispatchEvent(new Event('change',{bubbles:true}))}" +
        "function fill(){var iu=document.querySelector('input[name=\"username\"],input[name=\"email\"],input[autocomplete=\"username\"]');" +
        "var ip=document.querySelector('input[name=\"password\"],input[type=\"password\"]');" +
        "if(!iu||!ip){if(tries++<20)setTimeout(fill,300);return false}" +
        "setv(iu,u);setv(ip,p);return true}" +
        "return fill()?'filled':'pending'})();"
}
