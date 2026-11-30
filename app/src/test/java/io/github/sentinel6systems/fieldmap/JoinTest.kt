package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.debug.LogFiles
import io.github.sentinel6systems.fieldmap.remote.JoinAnswer
import io.github.sentinel6systems.fieldmap.remote.JoinCode
import io.github.sentinel6systems.fieldmap.remote.JoinLink
import io.github.sentinel6systems.fieldmap.voice.VoiceQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

/** Joining a server with a join code: the code, the link from the join page, and the server's answer. */
class JoinTest {
    @Test fun codeIsNormalized() {
        assertEquals("K7Q4M2XD", JoinCode.normalize("k7q4-m2xd"))
        assertEquals("K7Q4M2XD", JoinCode.normalize(" K7Q4 M2XD "))
        // O reads as 0, I and L as 1 (Crockford).
        assertEquals("10K0K0K1", JoinCode.normalize("IOKOKOKL"))
        assertNull(JoinCode.normalize("K7Q4M2X"))
        assertNull(JoinCode.normalize("K7Q4M2XDD"))
        // U is not in the alphabet.
        assertNull(JoinCode.normalize("K7Q4M2XU"))
    }

    @Test fun linkFromTheJoinPage() {
        assertEquals(JoinLink("192.168.1.10", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?server=192.168.1.10&code=K7Q4-M2XD"))
        // As the join page sends it: its origin.
        assertEquals(JoinLink("http://192.168.1.10", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?server=http%3A%2F%2F192.168.1.10&code=K7Q4-M2XD"))
        // Where the server is, is looked at when joining (JoinLink.local).
        assertNotNull(JoinLink.parse("fieldmap://join?server=box.fritz.box&code=K7Q4-M2XD"))
        assertNull(JoinLink.parse("fieldmap://join?server=192.168.1.10%2Fx&code=K7Q4-M2XD"))
        assertEquals(JoinLink("192.168.1.10:8080", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?server=192.168.1.10%3A8080&code=k7q4m2xd"))
        assertEquals(JoinLink("fieldmap.lan", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?code=K7Q4M2XD&server=fieldmap.lan"))
        assertNotNull(JoinLink.parse("fieldmap://join?server=%5Bfd12%3A3456%3A789a%3A%3A1%5D&code=K7Q4M2XD"))
        // Not a join link, no code, a bad code, no server.
        assertNull(JoinLink.parse("fieldmap://open?server=192.168.1.10&code=K7Q4M2XD"))
        assertNull(JoinLink.parse("https://join?server=192.168.1.10&code=K7Q4M2XD"))
        assertNull(JoinLink.parse("fieldmap://join?server=192.168.1.10"))
        assertNull(JoinLink.parse("fieldmap://join?server=192.168.1.10&code=123"))
        assertNull(JoinLink.parse("fieldmap://join?code=K7Q4M2XD"))
    }

    @Test fun linkNeverLeadsToTheInternet() {
        // Addresses: no name to look up.
        assertTrue(JoinLink.local("10.0.0.5"))
        assertTrue(JoinLink.local("172.16.4.1"))
        assertTrue(JoinLink.local("http://192.168.1.10:80"))
        assertTrue(JoinLink.local("169.254.3.3"))
        assertTrue(JoinLink.local("[fd00::1]"))
        assertFalse(JoinLink.local("203.0.113.7"))
        assertFalse(JoinLink.local("http://203.0.113.7"))
        assertFalse(JoinLink.local("127.0.0.1"))
        assertFalse(JoinLink.local("[2001:db8::1]"))
        assertFalse(JoinLink.local("192.168.1.10/x"))
        assertFalse(JoinLink.local("user@192.168.1.10"))
        assertFalse(JoinLink.local(""))
        // Names: whatever the router calls the server, only where the name leads counts.
        val names = mapOf(
            "box.fritz.box" to listOf("192.168.178.20"), "box.localdomain" to listOf("10.1.2.3"), "fieldmap" to listOf("192.168.1.10"),
            "tak.example.com" to listOf("203.0.113.7"), "mixed.home" to listOf("192.168.1.10", "198.51.100.4"),
        )
        val lookUp = { host: String -> names[host]?.map { InetAddress.getByName(it) } ?: throw UnknownHostException(host) }
        assertTrue(JoinLink.local("http://box.fritz.box", lookUp))
        assertTrue(JoinLink.local("box.localdomain:8080", lookUp))
        assertTrue(JoinLink.local("fieldmap", lookUp))
        assertFalse(JoinLink.local("tak.example.com", lookUp))
        // One address on the internet is enough to refuse it.
        assertFalse(JoinLink.local("mixed.home", lookUp))
        assertFalse(JoinLink.local("unknown.lan", lookUp))
    }

    @Test fun theCodeNeverReachesTheDebugLog() {
        assertFalse(LogFiles.redact("fieldmap://join?server=192.168.1.10&code=K7Q4M2XD").contains("K7Q4M2XD"))
    }

    @Test fun answerPairedAndNot() {
        val paired = JoinAnswer.from("http://192.168.1.10/", JSONObject("""{"server":{"name":"fieldmap"},"paired":true,
            "id":"ab12cd34","name":"Pixel","certificate":"CERT","ca":"CA","gatewayName":"gw","endpoints":[{"host":"192.0.2.4","port":4443}],
            "defaults":{"sharing":true,"pushToTalk":false,"voiceQuality":"high"}}"""))!!
        assertEquals("http://192.168.1.10/", paired.enrolment!!.home)
        assertEquals("fieldmap", paired.serverName)
        assertEquals(4443, paired.enrolment!!.endpoints.single().port)
        assertTrue(paired.defaults.sharing)
        assertFalse(paired.defaults.pushToTalk)
        assertEquals(VoiceQuality.HIGH, paired.defaults.voiceQuality)
        val local = JoinAnswer.from("http://192.168.1.10/", JSONObject("""{"paired":false,
            "text":"Remote connectivity is disabled on the server.","defaults":{"sharing":false,"pushToTalk":true,"voiceQuality":"loud"}}"""))!!
        assertNull(local.enrolment)
        assertEquals("Remote connectivity is disabled on the server.", local.reason)
        assertTrue(local.defaults.pushToTalk)
        assertNull(local.defaults.voiceQuality)
        assertNull(JoinAnswer.from("http://192.168.1.10/", JSONObject("""{"error":"x"}""")))
    }
}
