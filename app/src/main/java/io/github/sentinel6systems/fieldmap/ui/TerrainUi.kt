package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.Radio
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import io.github.sentinel6systems.fieldmap.ballistics.Viewshed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import io.github.sentinel6systems.fieldmap.geo.Coords
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.rasterFadeDuration
import org.maplibre.android.style.layers.PropertyFactory.rasterOpacity
import org.maplibre.android.style.layers.PropertyFactory.rasterResampling
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Menu › Terrain: the terrain tools of the map in the browser (fieldmap-server's Terrain), on the
 * phone. Viewshed colours what can be seen from a point; Radio Coverage where a VHF or UHF radio
 * can probably reach from it, by the path's class or by the link margin of a link budget. The same
 * settings, defaults, colours and maths as the server's tool, without its point-to-point profile.
 *
 * Worked out on the phone from the server's elevation tiles: those of the offline areas where
 * there is no connection. The result stays on the map, also in Navigate and the Range Card and after
 * the app was closed, until Clear.
 */
class TerrainUi(private val a: MainActivity) {
    private val elevation get() = a.ballistics.shot.elevation

    enum class Mode(val title: String) { VIEWSHED("Viewshed"), RADIO("Radio Coverage") }

    // The settings, as the server's tool has them (heights and the radius in metres), kept on the phone.
    private var mode = Mode.VIEWSHED
    private var observer = 6 * FOOT
    private var target = 0.0
    private var radius = 10000.0
    private var kVisual = Terrain.SIGHT_K
    private var kRadio = Radio.K
    private var mhz = 462.6
    private var txHeight = 5 * FOOT
    private var rxHeight = 5 * FOOT
    private var budgetOn = false
    private var budget = Radio.Budget(sensitivity = SENSITIVITY)
    /** How strongly the colours lie on the map, 0 (not seen) to 0.5. */
    private var opacity = OPACITY


    /** The observer or the transmitter: where the analysis is from; null: not placed yet. */
    private var point: Pair<Double, Double>? = null

    // What is on the map: one of the two pictures, and the circle it was worked out for.
    private var seen: Viewshed.Picture? = null
    private var reach: Radio.Picture? = null
    private var shownFor: Pair<Double, Double>? = null
    private var shownRadius = 0.0
    private val shown get() = seen != null || reach != null

    /** How much of the circle each colour of the legend covers, in percent: to compare one place with another. */
    private var shares = IntArray(4)
    private var status = ""
    private var statusView: TextView? = null
    private var busy = false
    private var job: Job? = null
    private var budgetOpen = false
    private var advancedOpen = false

    val open get() = a.panels.screen == Screen.TERRAIN

    /* ---------- the settings on the phone ---------- */

    private fun read() = runCatching {
        val o = JSONObject(a.prefs.terrain.ifEmpty { return@runCatching })
        mode = runCatching { Mode.valueOf(o.optString("mode")) }.getOrDefault(mode)
        observer = o.optDouble("observer", observer); target = o.optDouble("target", target); radius = o.optDouble("radius", radius).coerceIn(MIN_RADIUS, MAX_RADIUS)
        kVisual = o.optDouble("kVisual", kVisual); kRadio = o.optDouble("kRadio", kRadio)
        mhz = o.optDouble("mhz", mhz); txHeight = o.optDouble("tx", txHeight); rxHeight = o.optDouble("rx", rxHeight)
        budgetOn = o.optBoolean("budgetOn", false)
        budget = Radio.Budget(o.optDouble("power", 5.0), o.optDouble("txGain", -2.0), o.optDouble("rxGain", -2.0), o.optDouble("cable", 0.0),
            // The first default, the server's -116 dBm, gives way to the app's.
            o.optDouble("sensitivity", SENSITIVITY).let { if (it == -116.0) SENSITIVITY else it })
        opacity = o.optDouble("opacity", opacity).coerceIn(0.0, MAX_OPACITY)
    }

    private fun save() {
        a.prefs.terrain = JSONObject().put("mode", mode.name).put("observer", observer).put("target", target).put("radius", radius)
            .put("kVisual", kVisual).put("kRadio", kRadio).put("mhz", mhz).put("tx", txHeight).put("rx", rxHeight).put("budgetOn", budgetOn)
            .put("power", budget.power).put("txGain", budget.txGain).put("rxGain", budget.rxGain).put("cable", budget.cable).put("sensitivity", budget.sensitivity)
            .put("opacity", opacity).toString()
    }

    /* ---------- the result on the phone ---------- */

    // The result stays on the map until Clear, also when the app was closed in between: it is kept in a
    // file as it was worked out, so it is back at once and without a connection.
    private val kept = File(a.filesDir, "terrain-result.bin")

    init { read(); restore() }

    private fun keep() {
        val from = shownFor ?: return
        val v = seen; val r = reach; val text = status; val size = shownRadius
        val frame = (v?.frame ?: r?.frame) ?: return
        a.lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val part = File(kept.path + ".part")
                DataOutputStream(GZIPOutputStream(part.outputStream().buffered())).use { o ->
                    o.writeInt(FILE_VERSION); o.writeBoolean(r != null)
                    o.writeDouble(from.first); o.writeDouble(from.second); o.writeDouble(size); o.writeUTF(text)
                    o.writeInt(frame.width); o.writeInt(frame.height)
                    o.writeDouble(frame.west); o.writeDouble(frame.south); o.writeDouble(frame.east); o.writeDouble(frame.north)
                    o.write(v?.cells ?: r!!.cls)
                    if (r != null) o.write(ByteBuffer.allocate(r.loss.size * 4).apply { asFloatBuffer().put(r.loss) }.array())
                }
                part.renameTo(kept)
            }
        }
    }

    private fun restore() = runCatching {
        if (!kept.isFile) return@runCatching
        DataInputStream(GZIPInputStream(kept.inputStream().buffered())).use { i ->
            if (i.readInt() != FILE_VERSION) return@runCatching
            val radio = i.readBoolean()
            val from = i.readDouble() to i.readDouble()
            val size = i.readDouble()
            val text = i.readUTF()
            val w = i.readInt(); val h = i.readInt()
            if (w <= 0 || h <= 0 || w.toLong() * h > MAX_PIXELS) return@runCatching
            val frame = Viewshed.Frame(w, h, i.readDouble(), i.readDouble(), i.readDouble(), i.readDouble())
            val cells = ByteArray(w * h).also(i::readFully)
            if (radio) {
                val loss = FloatArray(w * h)
                ByteBuffer.wrap(ByteArray(w * h * 4).also(i::readFully)).asFloatBuffer().get(loss)
                reach = Radio.Picture(frame, cells, loss); mode = Mode.RADIO
            } else { seen = Viewshed.Picture(frame, cells); mode = Mode.VIEWSHED }
            point = from; shownFor = from; shownRadius = size; status = text
        }
    }

    /* ---------- what happens ---------- */

    /** A tap on the map while the panel is open: the observer (the transmitter) is there. */
    fun tapped(at: LatLng) = place(at.latitude to at.longitude)

    private fun place(p: Pair<Double, Double>) {
        point = p
        draw()
        run()
    }

    /** A setting changed: with a point placed, the analysis is worked out again. */
    private fun changed() {
        save()
        if (point != null) run() else a.panels.rebuild(Screen.TERRAIN)
    }

    /** Only the colours changed (the link budget): the same paths, drawn again. */
    private fun recolour() {
        save()
        draw()
        a.panels.rebuild(Screen.TERRAIN)
    }

    private fun clear() {
        job?.cancel()
        busy = false
        seen = null; reach = null; shownFor = null; point = null
        status = ""
        kept.delete()
        draw()
        a.panels.rebuild(Screen.TERRAIN)
    }

    /** What the analysis is doing, without drawing the panel again. */
    private fun progress(text: String) { status = text; statusView?.text = text }

    private fun done(text: String) {
        busy = false
        status = text
        draw()
        a.panels.rebuild(Screen.TERRAIN)
    }

    private fun run() {
        val from = point ?: return
        job?.cancel()
        val base = a.prefs.server ?: return done("No server set: the elevation data comes from the server, or from an offline area.")
        busy = true
        progress("Loading the elevation data…")
        val what = mode; val r = radius
        val obs = observer; val tgt = target; val kv = kVisual
        val tx = txHeight; val rx = rxHeight; val f = mhz; val kr = kRadio
        val started = System.currentTimeMillis()
        job = a.lifecycleScope.launch {
            val source = elevation.source(base) ?: return@launch done("The server has no elevation data.")
            val fine = Terrain.pixelMeters(from.first, source.maxZoom)
            // As fine as the data. Radio paths cost radius³, so their grid coarsens to radius / 800 (as on the
            // server); a viewshed's to radius / 1000 (50 m at 50 km), a phone's worth of memory.
            val res = max(fine, r / if (what == Mode.RADIO) 800 else 1000)
            val grid = Viewshed.Grid(from.first, from.second, r, res)
            var zoom = Viewshed.zoomFor(from.first, res, source.minZoom, source.maxZoom)
            var sampler = elevation.samplerOver(base, source, zoom, grid.bounds)
            // An offline area has the finest tiles only: without the coarser ones, those are used.
            if (sampler.height(from.first, from.second).isNaN() && zoom < source.maxZoom && elevation.tileCount(source.maxZoom, grid.bounds) <= MAX_TILES) {
                zoom = source.maxZoom
                sampler = elevation.samplerOver(base, source, zoom, grid.bounds)
            }
            progress(if (what == Mode.RADIO) "Tracing radio paths…" else "Calculating what is visible…")
            val ok = withContext(Dispatchers.Default) {
                val heights = Viewshed.heights(grid, sampler)
                if (heights[grid.c * grid.n + grid.c].isNaN()) return@withContext false
                if (what == Mode.RADIO) { reach = Radio.picture(grid, Radio.area(grid, heights, tx, rx, f, kr)); seen = null }
                else { seen = Viewshed.picture(grid, Viewshed.compute(grid, heights, obs, tgt, kv)); reach = null }
                true
            }
            if (!ok) {
                seen = null; reach = null; shownFor = null
                kept.delete()
                return@launch done("No elevation data at this point: it is outside the server's regions, or not downloaded for use without a connection.")
            }
            shownFor = from
            shownRadius = r
            // Drawn first: the shares of the circle are counted with the colours.
            draw()
            val covered = if (what == Mode.RADIO) "Reached on ${shares[1] + shares[2] + shares[3]} % of the circle" else "Seen on ${shares[1] + shares[2]} % of the circle"
            done(String.format(Locale.US, "%s · done in %.1f s · grid %s", covered, (System.currentTimeMillis() - started) / 1000.0, a.heightText(res)))
            keep()
        }
    }

    /* ---------- on the map ---------- */

    private var style: Style? = null
    /** The style, unless a newer one is loading (a new server, another map style): that one gets the layers when it is in. */
    private val live get() = style?.takeIf { it.isFullyLoaded }

    /**
     * The colours lie on the ground of the map and under what is drawn on it: on its woods, land use and
     * water, under its contours, shores, roads, trails, buildings and names, which stay as readable as without.
     * The map draws its water over its contours: the water's areas are moved down under the colours.
     * A map without such layers (an aerial photo) has them on top of itself, under everything of the app.
     */
    fun addLayers(st: Style, add: (Layer) -> Unit) {
        style = st
        st.addSource(ImageSource(IMAGE, quad(), bitmap()))
        val ground = st.layers.lastOrNull { it is FillLayer && it.sourceLayer.lowercase() in GROUND_LAYERS }
        val raster = RasterLayer("fm-terrain", IMAGE).withProperties(rasterFadeDuration(0f), rasterOpacity(opacity.toFloat()), rasterResampling(Property.RASTER_RESAMPLING_NEAREST))
        if (ground == null) add(raster)
        else {
            val water = st.layers.filter { it is FillLayer && it.sourceLayer.lowercase() == "water" }
            st.addLayerAbove(raster, ground.id)
            // One after the other just under the colours: in the order they were in.
            for (w in water) if (st.removeLayer(w)) st.addLayerBelow(w, raster.id)
        }
        st.addSource(GeoJsonSource(SOURCE, features()))
        val line = Expression.eq(Expression.geometryType(), Expression.literal("LineString"))
        add(LineLayer("fm-terrain-ring-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(3.5f)).withFilter(line))
        add(LineLayer("fm-terrain-ring", SOURCE).withProperties(lineColor(MARK), lineWidth(1.6f), lineDasharray(arrayOf(3f, 2f))).withFilter(line))
    }

    /** "Tx" or "Obs" beside the point: small dark letters with a white edge, readable on any map. */
    private fun tag(text: String): Bitmap {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD); textSize = a.dp(13f)
        }
        val edge = a.dp(2f)
        val left = a.dp(10f)
        return Bitmap.createBitmap((left + paint.measureText(text) + 2 * edge).toInt() + 1, (paint.descent() - paint.ascent() + 2 * edge).toInt() + 1, Bitmap.Config.ARGB_8888).also { b ->
            val c = android.graphics.Canvas(b)
            val y = edge - paint.ascent()
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = edge * 1.4f; paint.strokeJoin = android.graphics.Paint.Join.ROUND; paint.color = Color.WHITE
            c.drawText(text, left + edge, y, paint)
            paint.style = android.graphics.Paint.Style.FILL; paint.color = 0xFF111111.toInt()
            c.drawText(text, left + edge, y, paint)
        }
    }

    /** The point's mark, above the markers: added after them. */
    fun addPoint(add: (Layer) -> Unit) {
        style?.addImage("fm-terrain-tx", tag("Tx"))
        style?.addImage("fm-terrain-obs", tag("Obs"))
        add(CircleLayer("fm-terrain-point", SOURCE).withProperties(circleRadius(6f), circleColor(MARK), circleStrokeColor(Color.WHITE), circleStrokeWidth(2f))
            .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
        add(org.maplibre.android.style.layers.SymbolLayer("fm-terrain-tag", SOURCE).withProperties(
            org.maplibre.android.style.layers.PropertyFactory.iconImage(Expression.get("tag")),
            org.maplibre.android.style.layers.PropertyFactory.iconAnchor(Property.ICON_ANCHOR_LEFT),
            org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap(true),
            org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement(true),
        ).withFilter(Expression.has("tag")))
    }

    private fun draw() {
        val st = live ?: return
        st.getSourceAs<ImageSource>(IMAGE)?.apply { setImage(bitmap()); setCoordinates(quad()) }
        st.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features())
    }

    /** The point, while the panel is open or a result is shown, and the circle that was worked out. */
    private fun features(): FeatureCollection {
        val out = ArrayList<Feature>()
        val from = shownFor
        if (from != null && shown) out += Feature.fromGeometry(LineString.fromLngLats((0..120).map { i ->
            Geodesy.direct(from.first, from.second, i * 3.0, shownRadius).let { Point.fromLngLat(it.second, it.first) }
        }))
        (if (open) point ?: from else from)?.let {
            out += Feature.fromGeometry(Point.fromLngLat(it.second, it.first)).apply { addStringProperty("tag", if (mode == Mode.RADIO) "fm-terrain-tx" else "fm-terrain-obs") }
        }
        return FeatureCollection.fromFeatures(out)
    }

    /** The panel opened or closed: the point's mark comes and goes with it when nothing is shown. */
    fun screenChanged() = draw()

    private fun frame() = seen?.frame ?: reach?.frame

    private fun quad(): LatLngQuad = frame().let { p ->
        if (p == null) LatLngQuad(LatLng(0.001, 0.0), LatLng(0.001, 0.001), LatLng(0.0, 0.001), LatLng(0.0, 0.0))
        else LatLngQuad(LatLng(p.north, p.west), LatLng(p.north, p.east), LatLng(p.south, p.east), LatLng(p.south, p.west))
    }

    /** The result in the colours of the map in the browser, solid: the layer's opacity thins them. */
    private fun bitmap(): Bitmap {
        val p = frame() ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val v = seen
        val r = reach
        val b = if (budgetOn) budget else null
        // Counted as they are coloured: [0] the pixels of the circle with data, then one for each colour.
        val count = IntArray(4)
        val colors = IntArray(p.width * p.height) {
            if (v != null) {
                val cell = v.cells[it]
                if (cell != Viewshed.NONE) count[0]++
                when (cell) { Viewshed.GROUND -> { count[1]++; GROUND or OPAQUE }; Viewshed.TARGET -> { count[2]++; TARGET or OPAQUE }; else -> 0 }
            } else {
                if (r!!.cls[it] != Radio.NONE) count[0]++
                when (Radio.shade(r.cls[it], r.loss[it], b)) {
                    Radio.CLEAR -> { count[1]++; CLEAR or OPAQUE }; Radio.MARGINAL -> { count[2]++; MARGINAL or OPAQUE }; Radio.DIFFRACTION -> { count[3]++; DIFFRACTION or OPAQUE }; else -> 0
                }
            }
        }
        shares = IntArray(4) { i -> if (i == 0 || count[0] == 0) 0 else Math.round(100f * count[i] / count[0]) }
        return Bitmap.createBitmap(colors, p.width, p.height, Bitmap.Config.ARGB_8888)
    }

    /* ---------- the panel ---------- */

    private fun height(m: Double) = if (a.imperial) "${(m / FOOT).roundToInt()} ft" else String.format(Locale.US, "%.1f m", m).replace(".0 m", " m")
    private fun distance(m: Double) = if (a.imperial) String.format(Locale.US, "%.2f", m / MILE).trimEnd('0').trimEnd('.') + " mi" else String.format(Locale.US, "%.1f", m / 1000).removeSuffix(".0") + " km"

    fun panel(add: (View) -> Unit) {
        val radio = mode == Mode.RADIO
        add(a.label("Analysis"))
        add(a.buttons(*Mode.entries.map { m ->
            a.button(m.title) { if (mode != m) { mode = m; seen = null; reach = null; draw(); changed() } }.apply { isSelected = mode == m }
        }.toTypedArray(), top = 4))

        // The point: tapped on the map, and again to try another place.
        val from = point
        add(a.label(if (radio) "Transmitter" else "Observer"))
        add(a.body(if (from == null) "Tap the map to place it, or enter its coordinates." else a.coords(from.first, from.second) + " · tap the map to move it", muted = true, top = 4))
        add(a.buttons(a.button("Enter Coordinates") { enterCoordinates(if (radio) "Transmitter" else "Observer") }.apply { small() }, top = 4))

        /** A height above the ground: the server's presets, and Other for any value. */
        fun heightRow(title: String, now: Double, presets: List<Pair<String, Double>>, set: (Double) -> Unit) {
            add(a.label(title))
            val custom = presets.none { abs(it.second - now) < 0.01 }
            add(a.buttons(*(presets.map { (name, v) ->
                a.button("$name\n${height(v)}") { set(v); changed() }.apply { isSelected = abs(v - now) < 0.01; small() }
            } + a.button(if (custom) "Other\n${height(now)}" else "Other") {
                number(title, if (a.imperial) "ft" else "m", if (a.imperial) now / FOOT else now, 0.0, if (a.imperial) 1000.0 else 300.0) { set(if (a.imperial) it * FOOT else it); changed() }
            }.apply { isSelected = custom; small() }).toTypedArray(), top = 4))
        }
        if (!radio) {
            heightRow("Observer Height (AGL)", observer, OBSERVER) { observer = it }
            heightRow("Target Height (AGL)", target, TARGETS) { target = it }
        } else {
            val preset = FREQUENCIES.firstOrNull { abs(it.second - mhz) < 1e-6 }
            add(a.row("Frequency", (preset?.first ?: "Custom") + String.format(Locale.US, " · %s MHz", trim(mhz))) { chooseFrequency() })
            heightRow("Transmitter Antenna Height", txHeight, ANTENNAS) { txHeight = it }
            heightRow("Receiver Antenna Height", rxHeight, ANTENNAS) { rxHeight = it }
        }

        // The radius: 1 km to 25 mi (the server goes to 50 km; a phone is slower).
        val step = if (a.imperial) MILE / 4 else 500.0
        val first = Math.ceil(MIN_RADIUS / step).toInt()
        val last = Math.floor(MAX_RADIUS / step).toInt()
        add(a.label("Radius"))
        val radiusText = a.mono(distance(radius), 17f, muted = false).also(add)
        add(SeekBar(a).apply {
            max = last - first
            progress = (radius / step).roundToInt().coerceIn(first, last) - first
            contentDescription = "Radius"
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, byHand: Boolean) { radiusText.text = distance((value + first) * step) }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) { radius = ((bar.progress + first) * step).coerceIn(MIN_RADIUS, MAX_RADIUS); changed() }
            })
        })

        // How strongly the colours lie on the map: changed at once, nothing is worked out again.
        add(a.label("Overlay Opacity"))
        val opacityText = a.mono("${(opacity * 100).roundToInt()} %", 17f, muted = false).also(add)
        add(SeekBar(a).apply {
            max = (MAX_OPACITY * 100).roundToInt() / 5             // 0 to 50 % in steps of 5
            progress = (opacity * 100).roundToInt() / 5
            contentDescription = "Overlay Opacity"
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, byHand: Boolean) {
                    opacity = value * 5 / 100.0
                    opacityText.text = "${value * 5} %"
                    live?.getLayer("fm-terrain")?.setProperties(rasterOpacity(opacity.toFloat()))
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) { save() }
            })
        })

        if (radio) {
            add(a.row("Link Budget", if (budgetOn) "Coloring by link margin" else "5 W handheld by default", icon = if (budgetOpen) null else R.drawable.ic_next) { budgetOpen = !budgetOpen; a.panels.rebuild(Screen.TERRAIN) })
            if (budgetOpen) {
                add(a.check("Color by Link Margin", "Link margin is the received level minus the receiver sensitivity.", budgetOn) { budgetOn = it; recolour() })
                fun item(title: String, unit: String, now: Double, min: Double, max: Double, set: (Double) -> Unit) =
                    add(a.row(title, "${trim(now)} $unit") { number(title, unit, now, min, max) { set(it); recolour() } })
                item("Transmit Power", "W", budget.power, 0.01, 1000.0) { budget = budget.copy(power = it) }
                item("Transmit Antenna Gain", "dBi", budget.txGain, -20.0, 30.0) { budget = budget.copy(txGain = it) }
                item("Receive Antenna Gain", "dBi", budget.rxGain, -20.0, 30.0) { budget = budget.copy(rxGain = it) }
                item("Cable Loss", "dB", budget.cable, 0.0, 30.0) { budget = budget.copy(cable = it) }
                item("Receiver Sensitivity", "dBm", budget.sensitivity, -150.0, -50.0) { budget = budget.copy(sensitivity = it) }
                add(a.body("The defaults are a 5 W handheld radio with its stock antenna. The receiver sensitivity is −100 dBm, well short of what a good receiver hears (about −116 dBm), to leave room for noise and clutter.", muted = true, top = 6))
            }
        }
        add(a.row("Advanced", null, icon = if (advancedOpen) null else R.drawable.ic_next) { advancedOpen = !advancedOpen; a.panels.rebuild(Screen.TERRAIN) })
        if (advancedOpen) {
            val k = if (radio) kRadio else kVisual
            val title = if (radio) "Earth Radius Factor k (Radio)" else "Earth Radius Factor k (Visual)"
            add(a.row(title, String.format(Locale.US, "%.3f", k)) { number(title, "", k, 0.5, 100.0) { if (radio) kRadio = it else kVisual = it; changed() } })
            add(a.body("k adjusts the earth curvature for refraction (earth radius = k × 6,371 km). Typical values are 7/6 (1.167) for sight and 4/3 (1.333) for radio; some weather lowers k.", muted = true, top = 6))
        }

        statusView = a.body(status, muted = true, top = 10).also(add)
        // The legend, with how much of the circle each colour covers: one number to compare places by.
        if (shown) legend().forEachIndexed { i, (color, text) ->
            add(a.row(text, if (color != null) "${shares[i + 1]} % of the circle" else null, dot = color?.let { it or OPAQUE }, icon = null).apply { minimumHeight = a.dp(40) })
        }
        add(a.buttons(a.button("Clear") { clear() }.apply { enable(shown || busy || point != null) }, top = 12))
        add(a.body((if (radio) "$LIMITS $HF_NOTE" else VIEW_LIMITS) + " The result stays on the map, also in Navigate and the Range Card, until Clear. " +
            "Without a connection it works where an offline area was downloaded.", muted = true, top = 12))
    }

    /** What each colour means, as the map in the browser lists it; null: no colour. */
    private fun legend(): List<Pair<Int?, String>> = when {
        mode == Mode.VIEWSHED -> listOfNotNull(
            GROUND to "Ground visible",
            if (target > 0) TARGET to "Target visible, ground hidden" else null,
            null to "Not visible: no color",
        )
        budgetOn -> listOf(
            CLEAR to "Comfortable: 20 dB or more to spare",
            MARGINAL to "Workable: 10 to 20 dB",
            DIFFRACTION to "Unlikely: 0 to 10 dB",
            null to "None: below the receiver's sensitivity, or two or more ridges in the way",
        )
        else -> listOf(
            CLEAR to "Clear: line of sight, 60 % of the Fresnel zone clear",
            MARGINAL to "Marginal: line of sight, Fresnel zone partly blocked",
            DIFFRACTION to "Diffraction: one ridge in the way, up to 20 dB extra loss",
            null to "Blocked: more than 20 dB, or two or more ridges: no color",
        )
    }

    private fun TextView.small() { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(a.dp(2), a.dp(4), a.dp(2), a.dp(4)) }

    private fun trim(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else v.toString()

    /** Asks for a number within limits, on the phone's keyboard. */
    private fun number(title: String, unit: String, now: Double, min: Double, max: Double, set: (Double) -> Unit) {
        val field = a.field(unit, trim(Math.round(now * 1000) / 1000.0)).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or (if (min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
        }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setMessage("From ${trim(min)} to ${trim(max)}" + if (unit.isEmpty()) "." else " $unit.")
            .setView(FrameLayout(a).apply { setPadding(a.dp(20), a.dp(4), a.dp(20), 0); addView(field) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ ->
                val v = field.text.toString().replace(',', '.').toDoubleOrNull()
                if (v == null || v < min || v > max) a.toast("Enter a value from ${trim(min)} to ${trim(max)}.") else set(v)
            }
            .show()
    }

    /** The point typed in: MGRS, UTM, or latitude and longitude, as the app writes them. The map moves there when it
     *  is out of view. */
    private fun enterCoordinates(title: String) {
        val field = a.field("MGRS, UTM or lat, lon", point?.let { a.coords(it.first, it.second) } ?: "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        }
        AlertDialog.Builder(a)
            .setTitle("$title Coordinates")
            .setMessage("MGRS, UTM, or latitude and longitude in decimal degrees or degrees, minutes and seconds.")
            .setView(FrameLayout(a).apply { setPadding(a.dp(20), a.dp(4), a.dp(20), 0); addView(field) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ ->
                val p = Coords.parse(field.text.toString())
                if (p == null) { a.toast("Those coordinates could not be read."); return@setPositiveButton }
                a.map?.let { m ->
                    val at = LatLng(p.first, p.second)
                    if (!m.projection.visibleRegion.latLngBounds.contains(at)) m.animateCamera(CameraUpdateFactory.newLatLng(at), 400)
                }
                place(p)
                a.panels.rebuild(Screen.TERRAIN)
            }
            .show()
    }

    private fun chooseFrequency() {
        val names = FREQUENCIES.map { it.first } + "Custom…"
        AlertDialog.Builder(a)
            .setTitle("Frequency")
            .setSingleChoiceItems(names.toTypedArray(), FREQUENCIES.indexOfFirst { abs(it.second - mhz) < 1e-6 }.let { if (it < 0) FREQUENCIES.size else it }) { dialog, i ->
                dialog.dismiss()
                if (i < FREQUENCIES.size) { mhz = FREQUENCIES[i].second; changed() }
                else number("Frequency", "MHz", mhz, 30.0, 3000.0) { mhz = it; changed() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        private const val IMAGE = "fm-terrain-image"
        private const val SOURCE = "fm-terrain"
        private const val FOOT = 0.3048
        private const val MILE = 1609.344
        private const val MIN_RADIUS = 1000.0
        private const val MAX_RADIUS = 25 * MILE
        /** The most elevation tiles held at once when the finest ones stand in for coarser ones. */
        private const val MAX_TILES = 260
        private const val FILE_VERSION = 1
        /** More than any result has: a damaged file is not read. */
        private const val MAX_PIXELS = 16_000_000L
        /** The receiver's sensitivity, dBm: 16 dB short of the server's -116, room for noise and clutter. */
        private const val SENSITIVITY = -100.0
        private const val OPACITY = 0.35
        private const val MAX_OPACITY = 0.5
        /** The parts of a map's data that are the ground's own colour: the result lies on these, under the rest. */
        private val GROUND_LAYERS = setOf("landcover", "landuse", "park")

        // The server's presets (print/src/terrain/panel.js), with lying and kneeling added for the observer.
        private val OBSERVER = listOf("Prone" to 1 * FOOT, "Kneeling" to 3 * FOOT, "Standing" to 6 * FOOT)
        private val TARGETS = listOf("Ground" to 0.0, "Person" to 6 * FOOT, "Building" to 30 * FOOT)
        private val ANTENNAS = listOf("Handheld" to 5 * FOOT, "Vehicle Roof" to 6 * FOOT, "Mast" to 30 * FOOT)
        private val FREQUENCIES = listOf("MURS 151 MHz" to 151.82, "2 m Amateur 146 MHz" to 146.0, "GMRS / FRS 462 MHz" to 462.6,
            "70 cm Amateur 440 MHz" to 440.0, "915 MHz ISM (LoRa, Meshtastic)" to 915.0)

        // The server's colours (print/src/terrain/draw.js).
        private val GROUND = Color.argb(115, 150, 20, 190)
        private val TARGET = Color.argb(120, 255, 140, 0)
        private val CLEAR = Color.argb(125, 0, 160, 70)
        private val MARGINAL = Color.argb(130, 235, 200, 0)
        private val DIFFRACTION = Color.argb(125, 240, 110, 0)
        private const val OPAQUE = 0xFF000000.toInt()
        private const val MARK = "#9614be"

        private const val LIMITS = "Terrain only: no trees, buildings or clutter loss, no ground reflection or ducting, single-edge diffraction. " +
            "Real coverage is usually worse in forest and towns. A planning estimate, not a guarantee."
        private const val VIEW_LIMITS = "Bare terrain from 30 m elevation data: trees and buildings are only partly in it. A planning estimate, not a guarantee."
        private const val HF_NOTE = "This model is for VHF and UHF line of sight only. It does not include CB and HF ground wave or skywave."
    }
}
