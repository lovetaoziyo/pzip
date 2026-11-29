package com.pathea.assistant

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 从服务器拉取加密的 .ovpn 配置，解密后写入本地，供 VpnHelper 使用。
 * 别人下载到文件也无法解密（没有密钥）。
 */
object ConfigUpdater {

    private const val CONFIG_URL = "https://www.patheagames.com/pathea/pathea.ovpn"
    private const val HEX_KEY = "fd43930fd7b3288b54d6868114ebdf76758f4e10d7fc83888081c4ab6f8ee91e"

    private val KEY: ByteArray by lazy { hexToBytes(HEX_KEY) }

    private fun configFile(context: Context): File = File(context.filesDir, "pathea.ovpn")
    private fun versionFile(context: Context): File = File(context.filesDir, "config-version.txt")

    /** 返回已更新的配置内容，没有则返回 null（用内置 raw 配置兜底） */
    fun updatedConfig(context: Context): String? {
        val f = configFile(context)
        return if (f.exists()) f.readText() else null
    }

    suspend fun checkUpdate(context: Context) = withContext(Dispatchers.IO) {
        try {
            val conn = URL(CONFIG_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            if (conn.responseCode != 200) return@withContext
            val text = conn.inputStream.bufferedReader().use { it.readText() }

            val lines = text.trim().split("\n")
            val m = Regex("^PATHEA-CONFIG v(\\d+)$").find(lines[0].trim()) ?: return@withContext
            val version = m.groupValues[1].toInt()
            if (version <= localVersion(context)) return@withContext

            val ovpn = decrypt(lines[1].trim()) ?: return@withContext
            if (ovpn.length < 10) return@withContext

            configFile(context).writeText(ovpn)
            versionFile(context).writeText(version.toString())
        } catch (e: Exception) {
            // 离线或服务器不可达，忽略
        }
    }

    private fun localVersion(context: Context): Int {
        return try {
            versionFile(context).readText().trim().toInt()
        } catch (e: Exception) {
            -1
        }
    }

    private fun decrypt(payloadBase64: String): String? {
        return try {
            val buf = Base64.decode(payloadBase64, Base64.NO_WRAP)
            val iv = buf.copyOfRange(0, 12)
            // ciphertext + tag（GCM 的 doFinal 会自动把末尾 16 字节当 tag）
            val enc = buf.copyOfRange(12, buf.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY, "AES"), GCMParameterSpec(128, iv))
            String(cipher.doFinal(enc), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
