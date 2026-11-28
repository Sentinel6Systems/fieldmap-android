package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.data.PlannedRoute
import io.github.sentinel6systems.fieldmap.data.RouteType
import io.github.sentinel6systems.fieldmap.geo.Routes
import io.github.sentinel6systems.fieldmap.server.RouteService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class RouteServiceTest {
    // fieldmap-server's web/nginx.conf and pi/nginx/routing-nginx.conf take only requests like these.
    private val setting = "lonlats=[^&]+|profile=(car-vario|hiking-mountain|trekking)|format=geojson|v=[0-9]{1,20}|alternativeidx=[0-3]|" +
        "profile:(avoid_motorways|use_offroad|consider_town|iswet)=1|profile:(allow_steps=0|shortest_way=1)|profile:vmax=[0-9]{2,3}|" +
        "profile:SAC_scale_limit=[1-6]|nogos=-?[0-9.]{1,12},-?[0-9.]{1,12},[0-9]{1,6}(%7[Cc]-?[0-9.]{1,12},-?[0-9.]{1,12},[0-9]{1,6})*|" +
        "polygons=-?[0-9.]{1,12}(,-?[0-9.]{1,12})+(%7[Cc]-?[0-9.]{1,12}(,-?[0-9.]{1,12})+)*|" +
        "polylines=-?[0-9.]{1,12}(,-?[0-9.]{1,12})+(%7[Cc]-?[0-9.]{1,12}(,-?[0-9.]{1,12})+)*"
    private val serverTakes = Regex("^($setting)(&($setting))*$")
    private val lonlats = Regex("^-?[0-9.]{1,12},-?[0-9.]{1,12}((\\||%7[Cc])-?[0-9.]{1,12},-?[0-9.]{1,12}){1,29}$")

    private val a = 38.840911 to -105.044307
    private val b = 38.85 to -105.0

    @Test
    fun `a leg is asked as the map in the browser asks it`() {
        val q = RouteService.query(a, b, "car-vario", emptyMap(), "20261128")
        assertEquals("lonlats=-105.044307,38.840911%7C-105,38.85&profile=car-vario&v=20261128&format=geojson", q)
        assertTrue(serverTakes.matches(q))
    }

    @Test
    fun `Route Options, Way and avoid areas are settings the server takes`() {
        val avoid = listOf(
            Marker("m", 38.845, -105.02, "M", "#ff0000", group = "Closed"),
            Marker("x", 38.846, -105.03, "X", "#ff0000", group = "Closed", endLat = 38.847, endLon = -105.031),
        )
        for (type in listOf(RouteType.DRIVING, RouteType.WALKING, RouteType.BICYCLE)) for (o in Routes.OPTIONS[type].orEmpty() + Routes.DIFFICULTY) {
            if (o.key.isEmpty()) continue
            val r = PlannedRoute(listOf(a, b), type = type, options = listOf(o.key), alternative = 2, avoid = "Closed")
            val ask = Routes.ask(r, avoid, emptyList())!!
            val q = RouteService.query(a, b, ask.profile, ask.params, "1")
            assertTrue("${type.name} ${o.key}: $q", serverTakes.matches(q))
            assertTrue(q.contains("&alternativeidx=2") && q.contains("&nogos=") && q.contains("&polylines="))
            assertTrue(lonlats.matches(q.substringAfter("lonlats=").substringBefore("&")))
        }
    }

    @Test
    fun `numbers have six decimals at most and no exponent`() {
        assertEquals("-105.044307", RouteService.r6(-105.0443071))
        assertEquals("0.000001", RouteService.r6(0.000001))
        assertEquals("12", RouteService.r6(12.0))
        assertEquals("-0.5", RouteService.r6(-0.5))
        assertEquals("-105.04431", Routes.r5(-105.0443071))
        assertEquals("0", Routes.decimals(-0.0000001, 6))
    }

    @Test
    fun `the line comes from the GeoJSON answer as lat to lon`() {
        val text = """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"track-length":"812"},
            "geometry":{"type":"LineString","coordinates":[[-105.04,38.84,1900],[-105.03,38.845,1910],[-105.0,38.85,1920]]}}]}"""
        assertEquals(listOf(38.84 to -105.04, 38.845 to -105.03, 38.85 to -105.0), RouteService.readLine(text))
        assertNull(RouteService.readLine("""{"features":[]}"""))
        assertNull(RouteService.readLine("operation killed by thread-priority-watchdog"))
    }

    @Test
    fun `the routing data's date and file names`() {
        assertEquals("20261128103000", RouteService.made("""{"made":"2026-11-28T10:30:00Z","files":[]}"""))
        assertEquals("0", RouteService.made("""{"files":[]}"""))
        assertEquals("W110_N35.rd5", RouteService.fileFor(a))
        assertEquals("E5_S5.rd5", RouteService.fileFor(-0.1 to 5.2))
        assertEquals("W5_N0.rd5", RouteService.fileFor(0.0 to -0.1))
    }

    @Test
    fun `a server's answer, no way and no answer`() {
        val asked = ArrayList<String>()
        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        // A small server: the routing data's date, and a line for every profile but trekking.
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val c = try { socket.accept() } catch (e: Exception) { break }
                c.use {
                    val path = it.getInputStream().bufferedReader().readLine().orEmpty().split(" ").getOrElse(1) { "" }
                    var extra = ""
                    val (code, body) = when {
                        path.startsWith("/routing/index.json") -> 200 to """{"made":"2026-11-28T10:30:00Z","files":[]}"""
                        path.startsWith("/routing/route?") -> {
                            synchronized(asked) { asked += path.substringAfter("?") }
                            when {
                                // The route service's no way (its nginx.conf), the remote gateway (no route service), the service down, a cut-off answer.
                                path.contains("trekking") -> { extra = "X-Route-No-Way: 1\r\n"; 404 to "" }
                                path.contains("car-vario&v") && path.contains("lonlats=1,") -> 404 to "not here"
                                path.contains("profile:iswet") -> 503 to ""
                                path.contains("profile:allow_steps") -> 200 to "{\"features\":["
                                else -> 200 to """{"features":[{"geometry":{"type":"LineString","coordinates":[[-105.04,38.84],[-105.0,38.85]]}}]}"""
                            }
                        }
                        else -> 404 to ""
                    }
                    val bytes = body.toByteArray()
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\n${extra}Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
        val home = "http://127.0.0.1:${socket.localPort}/"
        try {
            val service = RouteService()
            val got = service.leg(home, a, b, "car-vario", mapOf("profile:avoid_motorways" to "1"))
            assertTrue(got is RouteService.Answer.Line)
            assertEquals(listOf(38.84 to -105.04, 38.85 to -105.0), (got as RouteService.Answer.Line).line)
            assertTrue(asked[0], asked[0].contains("&profile:avoid_motorways=1&v=20261128103000&format=geojson"))
            assertTrue(service.leg(home, a, b, "trekking", emptyMap()) === RouteService.Answer.NoWay)
            // Only that answer is kept as no way: anything else is asked again later.
            assertTrue("404 without the header", service.leg(home, 1.0 to 1.0, b, "car-vario", emptyMap()) === RouteService.Answer.NoAnswer)
            assertTrue("503", service.leg(home, a, b, "hiking-mountain", mapOf("profile:iswet" to "1")) === RouteService.Answer.NoAnswer)
            assertTrue("cut off", service.leg(home, a, b, "hiking-mountain", mapOf("profile:allow_steps" to "0")) === RouteService.Answer.NoAnswer)
            assertEquals("20261128103000", service.askVersion(home))
        } finally { socket.close() }
        assertTrue(RouteService().leg(home, a, b, "car-vario", emptyMap()) === RouteService.Answer.NoAnswer)
    }
}
