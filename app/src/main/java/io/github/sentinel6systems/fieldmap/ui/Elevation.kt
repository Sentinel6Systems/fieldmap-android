package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.server.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URI
import kotlin.math.atan
import kotlin.math.sqrt

/**
 * The server's elevation tiles (data/elevation.json, terrain-RGB): fetched once, kept on the phone in the
 * cache folder, decoded on the phone. Also the magnetic model: the one the app carries, or the server's newer one.
 */
class Elevation(private val context: Context) {
    /** What the server's elevation source is: where its tiles are, their zooms, and what data it was built from. */
    class Source(val tiles: String, val minZoom: Int, val maxZoom: Int, val terrarium: Boolean, val usgs: Boolean) {
        /** Published vertical accuracy of the data, m: Copernicus GLO-30 < 4 m (LE90, product spec); USGS 3DEP 1/3" taken as 2 m. */
        val heightError get() = if (usgs) 2.0 else 4.0
        val name get() = if (usgs) "USGS 3DEP, bare ground, about 10 m" else "Copernicus GLO-30, a surface model at 30 m"
        fun angleError(distance: Double) = atan(heightError * sqrt(2.0) / distance)
    }

    private var base: String? = null
    private var source: Source? = null
    private val memory = object : LruCache<String, FloatArray>(48) {}
    private val missing = HashSet<String>()

    /** The source of the server at `base`, read once per server; null when it has no elevation data or does not answer. */
    suspend fun source(base: String): Source? = withContext(Dispatchers.IO) {
        if (base == this@Elevation.base && source != null) return@withContext source
        val o = runCatching { Http.call("${base}data/elevation.json", 6000).use { r -> if (r.code == 200) JSONObject(r.body!!.string()) else null } }.getOrNull()
            ?: readSaved(base) ?: return@withContext null
        val tiles = o.optJSONArray("tiles")?.optString(0).orEmpty().ifEmpty { return@withContext null }
        val about = (o.optString("attribution") + " " + o.optString("description") + " " + o.optString("name")).lowercase()
        val max = o.optInt("maxzoom", 12)
        val s = Source(tiles, o.optInt("minzoom", 8), max, o.optString("encoding") == "terrarium", "usgs" in about || "3dep" in about || max >= 13)
        File(dir(base), "elevation.json").apply { parentFile?.mkdirs() }.writeText(o.toString())
        this@Elevation.base = base
        source = s
        s
    }

    private fun readSaved(base: String) = runCatching { JSONObject(File(dir(base), "elevation.json").readText()) }.getOrNull()

    private fun dir(base: String) = File(context.cacheDir, "elevation/" + Integer.toHexString(base.hashCode()))

    /** One decoded tile, from memory, the phone, or the server; null where the server has none. */
    suspend fun tile(base: String, s: Source, z: Int, x: Int, y: Int): FloatArray? = withContext(Dispatchers.IO) {
        val key = "$z/$x/$y"
        memory.get(key)?.let { return@withContext it }
        if (key in missing) return@withContext null
        val file = File(dir(base), "$key.tile")
        val bytes = if (file.isFile) file.readBytes() else runCatching {
            Http.call(s.tiles.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y"), 8000).use { r ->
                if (r.code == 200) r.body?.bytes() else { if (r.code == 204 || r.code == 404) missing += key; null }
            }
        }.getOrNull()?.also { file.parentFile?.mkdirs(); file.writeBytes(it) } ?: return@withContext null
        val opts = BitmapFactory.Options().apply { inPremultiplied = false }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@withContext null
        if (bmp.width != Terrain.TILE || bmp.height != Terrain.TILE) return@withContext null
        val px = IntArray(Terrain.TILE * Terrain.TILE)
        bmp.getPixels(px, 0, Terrain.TILE, 0, 0, Terrain.TILE, Terrain.TILE)
        bmp.recycle()
        Terrain.decode(px, s.terrarium).also { memory.put(key, it) }
    }

    /** A sampler at the source's finest zoom, with the tiles these points need already fetched. */
    suspend fun sampler(base: String, s: Source, points: List<Pair<Double, Double>>): Terrain.Sampler {
        val z = s.maxZoom
        val got = HashMap<Pair<Int, Int>, FloatArray?>()
        for ((x, y) in Terrain.tilesFor(points, z)) got[x to y] = tile(base, s, z, x, y)
        return Terrain.Sampler(z) { x, y -> got[x to y] }
    }

    /* ---------- the magnetic model ---------- */

    private val bundled by lazy { Magnetic.fromCof(context.assets.open("ballistics/WMM2025.COF").bufferedReader().readText()) }
    private var served: Magnetic? = null
    private var servedFrom: String? = null

    /** The model for today: the server's when it is newer than the one the app carries (as the print tool does). */
    suspend fun magnetic(base: String?): Magnetic = withContext(Dispatchers.IO) {
        if (base != null && base != servedFrom) {
            servedFrom = base
            val origin = runCatching { URI(base).let { "${it.scheme}://${it.authority}" } }.getOrNull()
            served = origin?.let { o -> runCatching { Http.call("$o/map/wmm/wmm.json", 5000).use { r -> if (r.code == 200) Magnetic.fromJson(r.body!!.string()) else null } }.getOrNull() }
                ?.takeIf { it.end.isAfter(bundled.end) }
        }
        served ?: bundled
    }
}
