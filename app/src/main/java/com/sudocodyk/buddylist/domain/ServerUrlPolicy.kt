package com.sudocodyk.buddylist.domain

/**
 * Decides when the BlueBubbles server may be reached over plain http://.
 *
 * Every BlueBubbles request carries the server password (as the "password" query parameter and in the
 * Socket.IO handshake), so plain http is only allowed to addresses that never leave Cody's own network:
 * loopback, private LAN ranges, link-local, Tailscale (100.64.0.0/10, fd7a:115c:a1e0::/48, *.ts.net)
 * and local names (*.local, *.lan, *.home.arpa, *.internal, single-label hostnames).
 * Anything else must use https://.
 */
object ServerUrlPolicy {
    const val HTTPS_REQUIRED =
        "For your security, Buddy List only uses plain http:// for servers on your home network (like http://192.168.1.20:1234) or Tailscale. " +
            "This server is on the public internet, so use its https:// address instead (ngrok, Cloudflare and zrok links all have one)."

    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".localdomain", ".localhost", ".ts.net")

    /** Hosts that must always use https (public tunnels), regardless of anything else. */
    private val PUBLIC_TUNNEL_SUFFIXES = listOf(
        "ngrok.io", "ngrok.app", "ngrok-free.app", "ngrok.dev", "ngrok-free.dev",
        "trycloudflare.com", "zrok.io", "share.zrok.io", "loca.lt", "serveo.net",
    )

    /** True when [rawHost] is a loopback / private / link-local / Tailscale address or a local-only name. */
    fun isLocalHost(rawHost: String?): Boolean {
        var host = rawHost?.trim()?.lowercase()?.trimEnd('.') ?: return false
        if (host.isEmpty()) return false
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length - 1)
        if (PUBLIC_TUNNEL_SUFFIXES.any { host == it || host.endsWith(".$it") }) return false
        if (host == "localhost") return true
        parseIpv4(host)?.let { return isPrivateIpv4(it) }
        if (host.contains(':')) return isPrivateIpv6(host)
        if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
        // A single-label name ("codys-mac") only resolves through the local network's own DNS.
        if (!host.contains('.') && host.all { it.isLetterOrDigit() || it == '-' } && host.any { it.isLetter() }) return true
        return false
    }

    /** null when Buddy List may talk to [scheme]://[host]; otherwise the message to show. */
    fun cleartextError(scheme: String?, host: String?): String? {
        val s = scheme?.lowercase() ?: return "That server address doesn't look right."
        return when (s) {
            "https", "wss" -> null
            "http", "ws" -> if (isLocalHost(host)) null else HTTPS_REQUIRED
            else -> "That server address doesn't look right."
        }
    }

    fun allowsCleartext(host: String?): Boolean = isLocalHost(host)

    // ---- IP helpers --------------------------------------------------------------------------

    fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
            val v = p.toInt()
            if (v > 255) return null
            out[i] = v
        }
        return out
    }

    fun isPrivateIpv4(ip: IntArray): Boolean {
        val (a, b) = ip[0] to ip[1]
        return a == 127 ||                       // loopback 127.0.0.0/8
            a == 10 ||                           // 10.0.0.0/8 (also the emulator host 10.0.2.2)
            (a == 172 && b in 16..31) ||         // 172.16.0.0/12
            (a == 192 && b == 168) ||            // 192.168.0.0/16
            (a == 169 && b == 254) ||            // link-local 169.254.0.0/16
            (a == 100 && b in 64..127)           // CGNAT / Tailscale 100.64.0.0/10
    }

    fun isPrivateIpv6(host: String): Boolean {
        val h = host.substringBefore('%') // zone id (fe80::1%wlan0)
        if (h == "::1") return true
        // IPv4-mapped (::ffff:192.168.1.2)
        if (h.startsWith("::ffff:")) return parseIpv4(h.removePrefix("::ffff:"))?.let { isPrivateIpv4(it) } ?: false
        val first = h.substringBefore(':')
        if (first.isEmpty() || first.length > 4 || !first.all { it.isDigit() || it in 'a'..'f' }) return false
        val v = first.toInt(16)
        return (v and 0xfe00) == 0xfc00 ||  // unique local fc00::/7 (Tailscale uses fd7a:115c:a1e0::/48)
            (v and 0xffc0) == 0xfe80        // link-local fe80::/10
    }

    /** True when [rawHost] is a Tailscale MagicDNS name or Tailscale CGNAT/ULA IP. */
    fun isTailscaleHost(rawHost: String?): Boolean {
        var host = rawHost?.trim()?.lowercase()?.trimEnd('.') ?: return false
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length - 1)
        if (host.endsWith(".ts.net")) return true
        parseIpv4(host)?.let { return it[0] == 100 && it[1] in 64..127 }
        if (host.startsWith("fd7a:115c:a1e0:")) return true
        return false
    }

    /**
     * Non-blocking warning text for Settings when a non-LAN plain http:// URL is entered.
     * Returns null when the URL is empty, uses https://, is on Tailscale, or is a home LAN address.
     */
    fun offLanHttpWarning(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        val scheme = when {
            lower.startsWith("https://") -> "https"
            lower.startsWith("http://") -> "http"
            else -> return null
        }
        val afterScheme = trimmed.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = if (authority.startsWith("[")) authority.substringBefore("]") + "]" else authority.substringBefore(':')
        if (scheme == "https") return null
        if (isLocalHost(host)) return null
        return "Unencrypted off-LAN connection: plain http:// outside your home Wi-Fi exposes your BlueBubbles password. Switch to https:// or connect over Tailscale (*.ts.net / 100.x.y.z) before EPCOT."
    }

    /** Short status badge describing the configured server URL's transport security. */
    fun transportLabel(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        val afterScheme = trimmed.substringAfter("://", trimmed)
        val authority = afterScheme.substringBefore('/').substringBefore('?')
        val host = if (authority.startsWith("[")) authority.substringBefore("]") + "]" else authority.substringBefore(':')
        return when {
            isTailscaleHost(host) -> "Encrypted via Tailscale"
            lower.startsWith("https://") -> "Encrypted via HTTPS"
            lower.startsWith("http://") && isLocalHost(host) -> "Home LAN only (http://)"
            lower.startsWith("http://") -> "Unencrypted off-LAN (http://)"
            else -> null
        }
    }
}
