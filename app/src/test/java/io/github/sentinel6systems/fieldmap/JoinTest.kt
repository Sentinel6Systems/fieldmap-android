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
        assertEquals("K7Q4-M2XD", JoinCode.show("K7Q4M2XD"))
    }

    @Test fun linkFromTheJoinPage() {
        assertEquals(JoinLink("192.168.1.10", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?server=192.168.1.10&code=K7Q4-M2XD"))
        // As the join page sends it: its origin.
        assertEquals(JoinLink("http://192.168.1.10", "K7Q4M2XD"), JoinLink.parse("fieldmap://join?server=http%3A%2F%2F192.168.1.10&code=K7Q4-M2XD"))
        assertNull(JoinLink.parse("fieldmap://join?server=http%3A%2F%2F203.0.113.7&code=K7Q4-M2XD"))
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
        assertTrue(JoinLink.localServer("10.0.0.5"))
        assertTrue(JoinLink.localServer("172.16.4.1"))
        assertTrue(JoinLink.localServer("192.168.1.10:80"))
        assertTrue(JoinLink.localServer("169.254.3.3"))
        assertTrue(JoinLink.localServer("[fd00::1]"))
        assertTrue(JoinLink.localServer("fieldmap"))
        assertTrue(JoinLink.localServer("box.local"))
        assertTrue(JoinLink.localServer("box.home.arpa"))
        assertFalse(JoinLink.localServer("203.0.113.7"))
        assertFalse(JoinLink.localServer("tak.example.com"))
        assertFalse(JoinLink.localServer("[2001:db8::1]"))
        assertFalse(JoinLink.localServer("192.168.1.10/x"))
        assertFalse(JoinLink.localServer("user@192.168.1.10"))
        assertFalse(JoinLink.localServer(""))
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
