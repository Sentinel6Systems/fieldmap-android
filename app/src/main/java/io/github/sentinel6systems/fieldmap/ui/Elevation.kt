package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.server.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.sentinel6systems.fieldmap.offline.Box
import io.github.sentinel6systems.fieldmap.server.TileServer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * The server's elevation tiles (data/elevation.json, terrain-RGB), decoded on the phone. Tiles looked at are
 * kept in the cache folder; the tiles of Offline Areas are kept with the app's files, so that the shot's
 * terrain works without a connection where an area is downloaded. Also the magnetic model: the one the app
 * carries, or the server's newer one.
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

    /**
     * The source of the server at `base`; null when it has no elevation data. The copy kept on the phone is
     * used without asking the server (so that it works offline at once); `fresh` asks the server first.
     */
    suspend fun source(base: String, fresh: Boolean = false): Source? = withContext(Dispatchers.IO) {
        if (!fresh && base == this@Elevation.base && source != null) return@withContext source
        val saved = if (fresh) null else readSaved(base)
        val o = saved ?: runCatching { Http.call("${base}data/elevation.json", 6000).use { r -> if (r.code == 200) JSONObject(r.body!!.string()) else null } }.getOrNull()
            ?: readSaved(base) ?: return@withContext null
        val tiles = o.optJSONArray("tiles")?.optString(0).orEmpty().ifEmpty { return@withContext null }
        val about = (o.optString("attribution") + " " + o.optString("description") + " " + o.optString("name")).lowercase()
        val max = o.optInt("maxzoom", 12)
        val s = Source(tiles, o.optInt("minzoom", 8), max, o.optString("encoding") == "terrarium", "usgs" in about || "3dep" in about || max >= 13)
        File(kept(base), "elevation.json").apply { parentFile?.mkdirs() }.writeText(o.toString())
        this@Elevation.base = base
        source = s
        s
    }

    private fun readSaved(base: String) = runCatching { JSONObject(File(kept(base), "elevation.json").readText()) }.getOrNull()

    private fun serverId(base: String) = Integer.toHexString(base.hashCode())
    /** Tiles looked at: Android may clear these. */
    private fun dir(base: String) = File(context.cacheDir, "elevation/" + serverId(base))
    /** Tiles of Offline Areas, and the server's TileJSON: kept until the areas are deleted. */
    private fun kept(base: String) = File(context.filesDir, "elevation/" + serverId(base))
    private val index = File(context.filesDir, "elevation/areas.json")

    /** One decoded tile, from memory, the phone, or the server; null where the server has none. */
    suspend fun tile(base: String, s: Source, z: Int, x: Int, y: Int): FloatArray? = withContext(Dispatchers.IO) {
        val key = "$z/$x/$y"
        memory.get(key)?.let { return@withContext it }
        if (key in missing) return@withContext null
        val stored = File(kept(base), "$key.tile")
        val file = if (stored.isFile) stored else File(dir(base), "$key.tile")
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

    /**
     * A sampler at zoom z over a box (west, south, east, north), with its tiles fetched: for an area's
     * worth of heights, as the viewshed needs. `progress` is told how far the fetching is, 0 to 1.
     */
    suspend fun samplerOver(base: String, s: Source, z: Int, bounds: DoubleArray, progress: (Float) -> Unit = {}): Terrain.Sampler {
        val tiles = tilesOver(z, bounds)
        val got = HashMap<Pair<Int, Int>, FloatArray?>()
        for ((i, t) in tiles.withIndex()) { got[t] = tile(base, s, z, t.first, t.second); progress((i + 1f) / tiles.size) }
        return Terrain.Sampler(z) { x, y -> got[x to y] }
    }

    /** The tiles (x, y) at zoom z that heights over a box (west, south, east, north) need. */
    private fun tilesOver(z: Int, bounds: DoubleArray): List<Pair<Int, Int>> {
        val n = 1 shl z
        fun tx(lon: Double, add: Int) = Math.floorDiv(floor(Terrain.fx(lon, z)).toInt() + add, Terrain.TILE).coerceIn(0, n - 1)
        fun ty(lat: Double, add: Int) = Math.floorDiv(floor(Terrain.fy(lat, z)).toInt() + add, Terrain.TILE).coerceIn(0, n - 1)
        return (ty(bounds[3], 0)..ty(bounds[1], 1)).flatMap { y -> (tx(bounds[0], 0)..tx(bounds[2], 1)).map { x -> x to y } }
    }

    fun tileCount(z: Int, bounds: DoubleArray) = tilesOver(z, bounds).size

    /* ---------- with Offline Areas ---------- */

    /** The tiles (x, y) of a box at zoom z. */
    private fun tilesOf(box: Box, z: Int): List<Pair<Int, Int>> {
        val n = 1 shl z
        fun tx(lon: Double) = floor(Terrain.fx(lon, z) / Terrain.TILE).toInt().coerceIn(0, n - 1)
        fun ty(lat: Double) = floor(Terrain.fy(lat, z) / Terrain.TILE).toInt().coerceIn(0, n - 1)
        return (ty(box.north)..ty(box.south)).flatMap { y -> (tx(box.west)..tx(box.east)).map { x -> x to y } }
    }

    /** About how many bytes an area's elevation tiles take; 0 when the server has none. */
    suspend fun estimate(base: String, box: Box): Long {
        val s = source(base) ?: return 0
        val tiles = tilesOf(box, s.maxZoom)
        val sample = tiles.shuffled().take(4).map { (x, y) -> TileServer.size(url(s, s.maxZoom, x, y)) }.filter { it > 0 }
        return if (sample.isEmpty()) 0 else sample.average().toLong() * tiles.size
    }

    private fun url(s: Source, z: Int, x: Int, y: Int) = s.tiles.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")

    /**
     * Downloads an Offline Area's elevation tiles (at the finest zoom, the one the shot uses) and notes
     * which tiles the area has. `id` names the area; the same id again only adds what is missing.
     */
    suspend fun saveArea(base: String, id: String, box: Box): Int = withContext(Dispatchers.IO) {
        val s = source(base, fresh = true) ?: return@withContext 0
        val z = s.maxZoom
        val keys = ArrayList<String>()
        for ((x, y) in tilesOf(box, z)) {
            val key = "$z/$x/$y"
            val file = File(kept(base), "$key.tile")
            if (!file.isFile) {
                val bytes = runCatching { Http.call(url(s, z, x, y), 15000).use { r -> if (r.code == 200) r.body?.bytes() else null } }.getOrNull() ?: continue
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
            }
            keys += key
        }
        synchronized(index) {
            val all = readIndex()
            all.put(id, JSONObject().put("base", base).put("tiles", JSONArray(keys)))
            index.parentFile?.mkdirs()
            index.writeText(all.toString())
        }
        keys.size
    }

    /** An Offline Area was deleted: its elevation tiles go, unless another area has them too. */
    fun dropArea(id: String) = synchronized(index) {
        val all = readIndex()
        val gone = all.optJSONObject(id) ?: return@synchronized
        all.remove(id)
        index.writeText(all.toString())
        val base = gone.getString("base")
        for (key in Terrain.unshared(gone, all)) File(kept(base), "$key.tile").delete()
    }

    /** The bytes the areas' elevation tiles take on the phone. */
    fun storedBytes(): Long = File(context.filesDir, "elevation").walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun readIndex() = runCatching { JSONObject(index.readText()) }.getOrDefault(JSONObject())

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
