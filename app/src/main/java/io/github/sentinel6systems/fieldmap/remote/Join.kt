package io.github.sentinel6systems.fieldmap.remote

import io.github.sentinel6systems.fieldmap.voice.VoiceQuality
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder

/**
 * A join code: the server owner presses Add Device and gets one, for one device, for ten
 * minutes. Eight letters and digits (Crockford's base 32), shown as two groups of four.
 * Never written to a log.
 */
object JoinCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val LENGTH = 8

    /** The code as the server takes it, or null when it can't be one. Dashes and spaces go; O reads as 0, I and L as 1. */
    fun normalize(typed: String): String? {
        val code = typed.uppercase().filter { it.isLetterOrDigit() }
            .map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.joinToString("")
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }
}

/** What the join page handed the app: `fieldmap://join?server=http://<host[:port]>&code=<code>` (the page's origin; the scheme may be left out). */
data class JoinLink(val server: String, val code: String) {
    companion object {
        const val SCHEME = "fieldmap"

        /** The link, or null when it is not a join link, its code can't be one, or its server is not an address. Where the server is: [local]. */
        fun parse(link: String): JoinLink? {
            val uri = try { URI(link) } catch (e: Exception) { return null }
            if (uri.scheme?.lowercase() != SCHEME || uri.host?.lowercase() != "join") return null
            val query = (uri.rawQuery ?: return null).split("&").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i) to try { URLDecoder.decode(part.substring(i + 1), "UTF-8") } catch (e: Exception) { return null }
            }.toMap()
            val server = query["server"]?.trim()?.takeIf { hostOf(it) != null } ?: return null
            val code = query["code"]?.let(JoinCode::normalize) ?: return null
            return JoinLink(server, code)
        }

        /** The host of `server` (`[http://]host[:port]`, nothing more), or null when it is not one. */
        fun hostOf(server: String): String? {
            val bare = server.removePrefix("http://").removePrefix("https://")
            if (bare.isEmpty() || bare.any { it.isWhitespace() || it == '/' || it == '@' || it == '?' || it == '#' }) return null
            val uri = try { URI("http://$bare/") } catch (e: Exception) { return null }
            if (uri.port != -1 && uri.port !in 1..65535) return null
            return uri.host?.lowercase()?.trim('[', ']')?.takeIf { it.isNotEmpty() }
        }

        /**
         * True when every address that `server`'s name stands for is on a local network: private,
         * link-local, or IPv6 unique local. A link from a page is never followed to a server on the
         * internet, whatever name the router gives the server. Looks the name up: not on the main thread.
         */
        fun local(server: String, lookUp: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): Boolean {
            val host = hostOf(server) ?: return false
            val addresses = try { lookUp(host) } catch (e: Exception) { return false }
            return addresses.isNotEmpty() && addresses.all(::localAddress)
        }

        fun localAddress(address: InetAddress): Boolean = address.isSiteLocalAddress || address.isLinkLocalAddress ||
            // IPv6 unique local addresses (fc00::/7), which Java does not count as site local.
            (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)
    }
}

/** What new devices start with, as the server owner chose. The person still chooses once, in setup. */
data class TeamDefaults(val sharing: Boolean, val pushToTalk: Boolean, val voiceQuality: VoiceQuality?) {
    companion object {
        fun from(o: JSONObject?): TeamDefaults = TeamDefaults(
            o?.optBoolean("sharing") == true, o?.optBoolean("pushToTalk") == true,
            VoiceQuality.of(o?.optString("voiceQuality")),
        )
    }

    fun toJson(): JSONObject = JSONObject().put("sharing", sharing).put("pushToTalk", pushToTalk)
        .put("voiceQuality", voiceQuality?.name?.lowercase().orEmpty())
}

/** The server's answer to a join: the pairing when remote connectivity is on (else why not), and the defaults. */
class JoinAnswer(val enrolment: Enrolment?, val reason: String, val defaults: TeamDefaults, val serverName: String) {
    companion object {
        /** `base` is the server's maps address, which the enrolment is kept under. Null when the answer is not one. */
        fun from(base: String, o: JSONObject): JoinAnswer? {
            if (!o.has("paired") || !o.has("defaults")) return null
            val paired = o.optBoolean("paired") && o.has("certificate") && o.has("ca")
            val enrolment = if (paired) Enrolment(base, o.optString("id"), o.getString("certificate"), o.getString("ca"),
                o.optString("gatewayName"), endpointsFrom(o.optJSONArray("endpoints")),
                // With the server's words about being reached from outside, for the Server screen at once.
                reach = o.optJSONObject("reach")?.optString("text").orEmpty(), netbird = netbirdFrom(o.optJSONObject("netbird"))) else null
            // Not paired: why, in the server's words ("Remote Connectivity is disabled on this server…").
            return JoinAnswer(enrolment, o.optString("text"), TeamDefaults.from(o.optJSONObject("defaults")),
                o.optJSONObject("server")?.optString("name").orEmpty())
        }
    }
}
