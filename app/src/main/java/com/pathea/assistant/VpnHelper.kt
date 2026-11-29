package com.pathea.assistant

import android.content.Context
import com.tim.openvpn.configuration.OpenVPNConfig
import com.tim.openvpn.service.OpenVPNService

/**
 * 一键连接 / 断开 OpenVPN。
 * LDAP 用户名密码通过内联 <auth-user-pass> 注入。
 */
object VpnHelper {

    fun connect(context: Context, username: String, password: String) {
        val base = readRawConfig(context)
        val simplified = simplifyForOpenVpn3(base)
        // 内联 <auth-user-pass> 注入凭据（OpenVPN 3 不调用 provide_creds，需直接写进配置）
        val config = simplified.replace(
            "auth-user-pass",
            "<auth-user-pass>\n$username\n$password\n</auth-user-pass>"
        )
        val ovpnConfig = OpenVPNConfig(
            configuration = config,
            username = username,
            password = password
        )
        OpenVPNService.startService(context, ovpnConfig)
    }

    fun disconnect(context: Context) {
        OpenVPNService.stopService(context)
    }

    private fun readRawConfig(context: Context): String {
        // 优先用服务器推送的配置，没有则用内置 raw 配置兜底
        return ConfigUpdater.updatedConfig(context)
            ?: context.resources.openRawResource(R.raw.pathea)
                .bufferedReader().use { it.readText() }
    }

    /**
     * 服务器推送的是完整配置（含 data-ciphers / tun-mtu / register-dns 等），
     * OpenVPN 3 不支持这些指令，需转换成简化形式。幂等：简化配置再转一次无副作用。
     */
    private fun simplifyForOpenVpn3(config: String): String {
        val dropPrefixes = listOf(
            "persist-key", "register-dns", "block-outside-dns",
            "tun-mtu", "data-ciphers-fallback"
        )
        val sb = StringBuilder()
        for (line in config.lines()) {
            val s = line.trim()
            when {
                s.startsWith("data-ciphers ") -> sb.append("cipher AES-256-GCM\n")
                s == "resolv-retry infinite" -> sb.append("resolv-retry 60\n")
                dropPrefixes.any { s.startsWith(it) } -> { /* 跳过不支持的指令 */ }
                else -> sb.append(line).append("\n")
            }
        }
        return sb.toString()
    }
}
