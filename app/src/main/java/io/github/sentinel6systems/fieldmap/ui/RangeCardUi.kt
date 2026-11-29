package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.AngleUnit
import io.github.sentinel6systems.fieldmap.ballistics.Calculator
import io.github.sentinel6systems.fieldmap.ballistics.CardTarget
import io.github.sentinel6systems.fieldmap.ballistics.CorrectionUnits
import io.github.sentinel6systems.fieldmap.ballistics.Dial
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RangeCardStore
import io.github.sentinel6systems.fieldmap.ballistics.Solution
import io.github.sentinel6systems.fieldmap.ballistics.Warning
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * The bar's Range Card: a map of the sector with saved, numbered targets. While it is open the map
 * is in range card mode: each target shows its range and elevation correction beside it, a tap on
 * one opens its panel, and a tap anywhere else measures that spot (Keep as Target saves it). The
 * numbers are from the observation position (the phone's GPS position, or a locked one) with the
 * calculator's rifle, load and weather, and the card's own wind for every target.
 */
class RangeCardUi(private val a: MainActivity) {
    val store = RangeCardStore(File(a.filesDir, "rangecards.json"))
    private val bal get() = a.ballistics
    private val f get() = bal.f

    /** What the map and the elevation data say about each target, by its id; SPOT for the tapped spot. */
    private val results = HashMap<String, ShotMap.Result>()
    /** The position the results were measured from. */
    private var measuredFrom: Pair<Double, Double>? = null
    private var job: Job? = null

    /** The spot tapped on the map and not kept yet. */
    private var spot: Pair<Double, Double>? = null
    /** The target whose panel is open: its id, or SPOT. */
    private var selected: String? = null
    private var windOpen = false
    private var detailsOpen = false
    private var wasActive = false

    /** Range card mode: the card or one of its targets is open. */
    val active get() = a.panels.screen.section == Section.RANGE_CARD

    /** The observation position: the locked one, else where the phone is. */
    private fun position(): Pair<Double, Double>? = store.card.let { c -> if (c.locked) c.lockLat!! to c.lockLon!! else a.fix()?.let { it.lat to it.lon } }

    /* ---------- what happens ---------- */

    /** The panel changed: into range card mode, out of it, or between the card and a target. */
    fun screenChanged() {
        if (!active) {
            if (wasActive) { spot = null; selected = null; job?.cancel(); wasActive = false; draw() }
            return
        }
        // Back at the card: the spot that was not kept goes.
        if (a.panels.screen == Screen.RANGE_CARD) { selected = null; spot = null; results.remove(SPOT) }
        if (!wasActive) { wasActive = true; measure() }
        draw()
    }

    /** Once a second in range card mode: a phone that moved measures again (not a locked card). */
    fun tick() {
        if (!active || store.card.locked) return
        val now = a.fix()?.let { it.lat to it.lon } ?: return
        val was = measuredFrom
        if (was == null || Geodesy.inverse(was.first, was.second, now.first, now.second).distance > MOVED) measure()
    }

    /** A tap on the map in range card mode: a target's panel, or the spot's range and correction. */
    fun tapped(at: LatLng, around: RectF) {
        val id = a.map?.queryRenderedFeatures(around, DOTS)?.firstNotNullOfOrNull { it.getStringProperty("id") }
        if (id != null && id != SPOT) return open(id)
        spot = at.latitude to at.longitude
        results.remove(SPOT)
        open(SPOT)
        measure(SPOT)
    }

    /** Add menu > Target: a target there, kept at once. */
    fun addAt(p: Pair<Double, Double>) {
        val t = store.addTarget(p.first, p.second)
        val was = active
        open(t.id)
        if (was) measure(t.id)
    }

    /** Add menu > Observation Position: the card is measured from there, not from the GPS position, until Use GPS. */
    fun lockAt(p: Pair<Double, Double>) {
        store.put(store.card.copy(lockLat = p.first, lockLon = p.second))
        if (active) { measure(); fill() } else a.panels.show(Screen.RANGE_CARD)
    }

    /** The rifle, the load or the weather changed: the same places, new corrections. */
    fun changed() { draw(); fill() }

    fun weatherUpdated() { store.put(store.card.copy(weatherAt = System.currentTimeMillis())); changed() }

    private fun open(id: String) {
        selected = id
        if (id != SPOT) { spot = null; results.remove(SPOT) }
        detailsOpen = false
        a.panels.show(Screen.RC_TARGET)
        draw()
    }

    /** Measures every target again from the position now, or only `only`; in the background, one after the other. */
    private fun measure(only: String? = null) {
        val from = position()
        job?.cancel()
        measuredFrom = from
        if (from == null) { results.clear(); draw(); return }
        val all = store.card.targets.map { it.id to (it.lat to it.lon) } + listOfNotNull(spot?.let { SPOT to it })
        results.keys.retainAll(all.map { it.first }.toSet())
        job = a.lifecycleScope.launch {
            for ((id, to) in all.filter { only == null || it.first == only || it.first !in results }) {
                results[id] = bal.shot.compute(from, to)
                draw()
                fill()
            }
        }
    }

    /** Draws the open range card panel again with what is known now; not while a name is being typed. */
    private fun fill() {
        if (a.keyboardUp) return
        a.panels.rebuild(Screen.RANGE_CARD)
        a.panels.rebuild(Screen.RC_TARGET)
    }

    /** The calculator's answer for a measured target, with the card's wind as this shot meets it; null without a rifle and load, or out of range. */
    private fun solution(r: ShotMap.Result): Solution? {
        val rifle = bal.store.rifle ?: return null
        val load = bal.store.load ?: return null
        val g = r.geometry
        val card = store.card
        return Calculator.solve(rifle, load, bal.store.conditions.copy(
            range = g.lineOfSight,
            lookAngle = if (r.shooterGround != null) g.angle else 0.0,
            windSpeed = card.windSpeed,
            windClock = card.windClock(g.bearing),
            azimuth = Math.toRadians(g.bearing),
            latitude = Math.toRadians(r.shooterLat),
            targetSpeed = 0.0,
        ), bal.store.settings)
    }

    /** "U 5.1": the correction short, in the turret's units, for the map and the list. */
    private fun short(d: Dial, unit: AngleUnit, plus: String, minus: String) =
        (if (d.radians >= 0) plus else minus) + " " + String.format(Locale.US, "%.1f", abs(d.inUnit(unit)))

    /** The unit of the short corrections: the one chosen in Setup; with both chosen, the turret's. Null without a rifle. */
    private fun unit(): AngleUnit? = when (bal.store.settings.correction) {
        CorrectionUnits.MOA -> AngleUnit.MOA
        CorrectionUnits.MIL -> AngleUnit.MIL
        CorrectionUnits.BOTH -> bal.store.rifle?.turret
    }.takeIf { bal.store.rifle != null }

    private fun windText(card: RangeCard) = if (card.windSpeed <= 0) "None" else "${f.speed(card.windSpeed)} from ${RangeCard.compass(card.windFrom)}"

    private fun magnetic(r: ShotMap.Result) = ((r.geometry.bearing - r.declination) % 360 + 360) % 360

    /* ---------- on the map ---------- */

    // The style the layers are in, and the images made for it: a target's number, and the label beside it.
    private var style: Style? = null
    private val images = HashSet<String>()

    fun addLayers(st: Style, add: (Layer) -> Unit) {
        style = st
        images.clear()
        st.addSource(GeoJsonSource(SOURCE, features()))
        fun part(p: String) = Expression.eq(Expression.get("part"), Expression.literal(p))
        add(LineLayer("fm-card-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(5f)).withFilter(part("line")))
        add(LineLayer("fm-card-line", SOURCE).withProperties(lineColor(Expression.get("color")), lineWidth(2.5f)).withFilter(part("line")))
        add(CircleLayer("fm-card-position", SOURCE).withProperties(circleRadius(8f), circleColor("#1f5fbf"), circleStrokeColor(Color.WHITE), circleStrokeWidth(3f))
            .withFilter(part("position")))
        add(CircleLayer(DOTS, SOURCE).withProperties(circleRadius(DOT), circleColor(Expression.get("color")), circleStrokeColor(Color.WHITE), circleStrokeWidth(2.5f))
            .withFilter(Expression.any(part("target"), part("spot"))))
        // The number in the dot, and beside it the range with the elevation correction under it. As images
        // drawn here, not as the map's text: that needs the style's fonts, which a phone offline may not have.
        add(SymbolLayer("fm-card-number", SOURCE).withProperties(iconImage(Expression.get("number")), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.has("number")))
        add(SymbolLayer("fm-card-label", SOURCE).withProperties(iconImage(Expression.get("tag")), iconAnchor(Property.ICON_ANCHOR_LEFT), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.has("tag")))
    }

    /** The image of that name in the style, made the first time it is asked for. */
    private fun image(name: String, make: () -> Bitmap): String {
        if (images.add(name)) style?.addImage(name, make())
        return name
    }

    /** A target's number, white, to sit in its dot. */
    private fun numberImage(n: String): Bitmap {
        val size = a.dp(2 * DOT.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; textSize = a.dp(if (n.length > 2) 11 else 15).toFloat() }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { Canvas(it).drawText(n, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint) }
    }

    /** The label beside a dot: dark lines on a white plate, readable on any map; the first `DOT` and a gap of it are empty, for the dot. */
    private fun labelImage(lines: List<String>, color: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = a.dp(14).toFloat() }
        val left = a.dp(DOT.toInt() + 5).toFloat()
        val pad = a.dp(5).toFloat()
        val line = paint.descent() - paint.ascent()
        val w = (left + 2 * pad + lines.maxOf { paint.measureText(it) }).toInt() + 1
        val h = (2 * pad + line * lines.size).toInt() + 1
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            c.drawRoundRect(RectF(left, 0f, w.toFloat(), h.toFloat()), pad, pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xE6FFFFFF.toInt() })
            lines.forEachIndexed { i, text ->
                paint.color = if (i == 0) 0xFF111111.toInt() else color
                c.drawText(text, left + pad, pad - paint.ascent() + i * line, paint)
            }
        }
    }

    fun draw() { style?.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features()) }

    /** The card on the map, in range card mode only: the navigation map stays clear of it. */
    private fun features(): FeatureCollection {
        val out = ArrayList<Feature>()
        val used = HashSet<String>()
        if (!active) return FeatureCollection.fromFeatures(out).also { dropImages(used) }
        val card = store.card
        val from = position()
        val turret = unit()
        fun point(id: String, n: String, lat: Double, lon: Double, part: String) = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
            val r = results[id]
            val blocked = r?.sight?.clear == false
            val hold = r?.let(::solution)?.let { s -> turret?.let { short(s.elevation, it, "U", "D") } }
            addStringProperty("part", part)
            addStringProperty("id", id)
            addStringProperty("color", if (blocked) BLOCKED else if (part == "spot") SPOT_COLOR else TARGET)
            if (n.isNotEmpty()) addStringProperty("number", image("fm-card-n-$n") { numberImage(n) }.also(used::add))
            if (r != null) {
                val lines = listOfNotNull(f.distance(r.geometry.lineOfSight), if (blocked) "No LOS" else hold)
                val tint = if (blocked) 0xFF8A5200.toInt() else 0xFF2A5F12.toInt()
                addStringProperty("tag", image("fm-card-l-" + lines.joinToString("|") + blocked) { labelImage(lines, tint) }.also(used::add))
            }
        }
        for (t in card.targets) out += point(t.id, t.number.toString(), t.lat, t.lon, "target")
        spot?.let { out += point(SPOT, "", it.first, it.second, "spot") }
        if (from != null) {
            // The line to the target whose panel is open.
            val to = selected?.let { id -> if (id == SPOT) spot else card.targets.firstOrNull { it.id == id }?.let { it.lat to it.lon } }
            if (to != null) out += Feature.fromGeometry(LineString.fromLngLats(listOf(Point.fromLngLat(from.second, from.first), Point.fromLngLat(to.second, to.first)))).apply {
                addStringProperty("part", "line")
                addStringProperty("color", if (results[selected]?.sight?.clear == false) BLOCKED else TARGET)
            }
            // A locked position is not where the phone's own mark is.
            if (card.locked) out += Feature.fromGeometry(Point.fromLngLat(from.second, from.first)).apply { addStringProperty("part", "position") }
        }
        dropImages(used)
        return FeatureCollection.fromFeatures(out)
    }

    /** Takes the images no longer shown out of the style: a label is a new image whenever its numbers change. */
    private fun dropImages(used: Set<String>) {
        for (name in images - used) style?.removeImage(name)
        images.retainAll(used)
    }

    /* ---------- the card ---------- */

    /** The card's panel: the rifle and load with the observation position, the wind, the weather, and the targets in number order. */
    fun card(add: (View) -> Unit) {
        val card = store.card
        val rifle = bal.store.rifle
        val load = bal.store.load
        val from = position()
        val fix = a.fix()
        val where = when {
            card.locked -> "Position locked" + (fix?.let { Geodesy.inverse(it.lat, it.lon, card.lockLat!!, card.lockLon!!).distance }?.takeIf { it > 15 }?.let { " · ${a.distanceText(it)} from you" } ?: "")
            fix != null -> "From your GPS position" + (fix.acc?.let { " ±" + a.heightText(it.coerceAtLeast(1.0)) } ?: "")
            else -> "No GPS fix"
        }
        if (rifle != null && load != null) add(a.row("${rifle.name} · ${load.name}", where) { bal.chooseRifleLoad() }.apply { layoutParams = lp(top = a.dp(2)) })
        else add(a.row("Set Up Rifle and Load", "$where · without one: range and direction only") { a.panels.openSection(Section.BALLISTICS) }.apply { layoutParams = lp(top = a.dp(2)) })

        // One wind for every target: each takes its own crosswind from it.
        add(a.row("Wind", windText(card), icon = if (windOpen) null else R.drawable.ic_next) { windOpen = !windOpen; a.panels.rebuild(Screen.RANGE_CARD) })
        if (windOpen) {
            fun wind(speed: Double = card.windSpeed, dir: Double = card.windFrom) { store.put(card.copy(windSpeed = speed.coerceAtLeast(0.0), windFrom = dir)); changed() }
            val step = f.speedIn(1.0)
            add(a.buttons(
                a.button("−") { wind(speed = card.windSpeed - step) }.apply { contentDescription = "Less Wind"; bigSign() },
                a.button("+") { wind(speed = card.windSpeed + step) }.apply { contentDescription = "More Wind"; bigSign() },
                a.button("No Wind") { wind(speed = 0.0) },
                top = 8,
            ).apply { isBaselineAligned = false })
            add(a.body("The wind comes from:", muted = true, top = 10))
            for (four in RangeCard.COMPASS.chunked(4)) add(a.buttons(*four.map { (name, degrees) ->
                a.button(name) { wind(dir = degrees) }.apply { isSelected = RangeCard.compass(card.windFrom) == name }
            }.toTypedArray(), top = 8))
        }
        val c = bal.store.conditions
        add(a.row("Weather", "${f.temperature(c.temperature)} · ${f.pressure(c.stationPressure)} · " +
            if (card.weatherAt == 0L) "not updated for this card" else "updated " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(card.weatherAt))) { weatherDialog() })

        add(a.label("Targets"))
        if (from == null) add(a.body("No GPS fix yet. Press Follow on the map, or touch and hold the map where you are and choose Observation Position.", top = 4))
        if (card.targets.isEmpty()) add(a.body("None yet. Tap the map: the spot's range and correction show at once, and Keep as Target saves it with the next number.", muted = true, top = 4))
        for (t in card.targets.sortedBy { it.number }) add(a.row(t.title, line(t)) { open(t.id) })
        if (card.targets.isNotEmpty()) add(a.body("Tap the map for any other spot's range and correction.", muted = true, top = 10))
        add(a.buttons(
            if (card.locked) a.button("Use GPS Position") { store.put(card.copy(lockLat = null, lockLon = null)); measure(); fill() }
            else a.button("Lock Position") { fix?.let { lockAt(it.lat to it.lon) } }.apply { enable(fix != null) },
            top = 14,
        ))
        add(a.body(if (card.locked) "The card is measured from the locked position (the blue dot), wherever the phone is."
            else "Lock Position once you are in place: the numbers then stay put while the GPS position wanders.", muted = true, top = 6))
    }

    /** A target's line in the list: direction, range, and the corrections. */
    private fun line(t: CardTarget): String {
        val r = results[t.id] ?: return if (position() == null) "No position" else "Measuring…"
        val turret = unit()
        val s = solution(r)
        return listOfNotNull(
            String.format(Locale.US, "%03.0f° M", magnetic(r)),
            f.distance(r.geometry.lineOfSight),
            if (s != null && turret != null) short(s.elevation, turret, "U", "D") else null,
            if (s != null && turret != null && store.card.windSpeed > 0) short(s.windage, turret, "R", "L") else null,
            if (r.sight?.clear == false) "No LOS" else null,
        ).joinToString(" · ")
    }

    private fun android.widget.TextView.bigSign() { setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f) }

    /** Update Weather: the temperature (the phone has no air thermometer), and the pressure from the phone's barometer. */
    private fun weatherDialog() {
        val c = bal.store.conditions
        val barometer = bal.barometer()
        val field = a.field("Temperature", f.field(f.temperatureOut(c.temperature), 0)).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        AlertDialog.Builder(a)
            .setTitle("Update Weather")
            .setMessage("Air temperature in ${f.temperatureUnit}. " + if (barometer != null) "The pressure is read from the phone's barometer."
                else "This phone has no barometer: set the pressure under Ballistics › Shoot › Weather.")
            .setView(FrameLayout(a).apply { setPadding(a.dp(20), a.dp(4), a.dp(20), 0); addView(field) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Update") { _, _ ->
                Format.parse(field.text.toString())?.let { bal.store.setConditions(bal.store.conditions.copy(temperature = f.temperatureIn(it))) }
                weatherUpdated()
                barometer?.invoke()
            }
            .show()
    }

    /* ---------- a target ---------- */

    /** A target's panel (or the tapped spot's): the correction in the largest type, then where it is from the observation position. */
    fun target(add: (View) -> Unit) {
        val card = store.card
        val id = selected ?: return
        val t = card.targets.firstOrNull { it.id == id }
        if (t == null && id != SPOT) return
        val rifle = bal.store.rifle
        val load = bal.store.load
        add(a.body(t?.title ?: "Spot on the Map", top = 8).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); typeface = Typeface.DEFAULT_BOLD })
        // A spot is kept or dropped first of all: the buttons are in reach with the panel Low.
        if (t == null) add(a.buttons(a.button("Keep as Target", Kind.PRIMARY) { keep() }, a.button("Clear") { a.panels.show(Screen.RANGE_CARD) }, top = 8))
        val r = results[id]
        when {
            position() == null -> add(a.body("No GPS fix yet. Press Follow on the map, or touch and hold the map where you are and choose Observation Position.", top = 8))
            r == null -> add(a.body("Measuring…", muted = true, top = 8))
            else -> {
                val g = r.geometry
                val s = solution(r)
                if (rifle == null || load == null) {
                    add(a.body("Set up a rifle and load to see the correction.", muted = true, top = 8))
                    add(a.button("Set Up Rifle and Load") { a.panels.openSection(Section.BALLISTICS) }.apply { layoutParams = lp(top = a.dp(8)) })
                } else if (s == null) add(bal.big("Out of Range", R.color.warn, 26f))
                else {
                    // To one decimal, as on the map and in the drop table: what a turret can be set to.
                    val u = unit() ?: rifle.turret
                    fun amount(d: Dial) = String.format(Locale.US, "%.1f %s", abs(d.inUnit(u)), u.title)
                    add(bal.correction(Format.up(s.elevation.radians), amount(s.elevation), bal.clicks(s.elevation, rifle.turret, rifle.clickElevation)))
                    add(bal.correction(Format.right(s.windage.radians), amount(s.windage), bal.clicks(s.windage, rifle.turret, rifle.clickWindage)))
                    add(a.mono("Wind " + (if (card.windSpeed <= 0) "none" else windText(card) + String.format(Locale.US, " (%s o'clock)", clock(card.windClock(g.bearing)))) +
                        " · ${rifle.name} · ${load.name}", 13f))
                }
                val heights = r.shooterGround != null
                val lines = buildList {
                    add("Range          ${f.distance(g.lineOfSight)} (map)")
                    add(String.format(Locale.US, "Direction      %03.0f° M", magnetic(r)))
                    add(if (heights) String.format(Locale.US, "Shot Angle     %+.1f° · %s %s you", Math.toDegrees(g.angle), f.height(abs(g.heightDifference)), if (g.heightDifference >= 0) "above" else "below")
                        else "Shot Angle     Level ground assumed")
                    add("Line of Sight  " + (r.sight?.let { if (it.clear) "Clear" else "Blocked ${f.distance(it.worstIndex * r.step)} from you" } ?: "Not checked"))
                }
                add(a.mono(lines.joinToString("\n"), 15f, muted = false).apply { setPadding(0, a.dp(10), 0, 0) })
                r.note?.let { add(a.body(it, muted = true, top = 6).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }) }
                add(a.row(if (detailsOpen) "Hide Details" else "Details", null, icon = if (detailsOpen) null else R.drawable.ic_next) { detailsOpen = !detailsOpen; a.panels.rebuild(Screen.RC_TARGET) })
                if (detailsOpen) details(add, r, s)
            }
        }
        if (t != null) {
            if (card.targets.size > 1) add(a.buttons(a.button("‹ Previous") { step(t, -1) }, a.button("Next ›") { step(t, 1) }, top = 14))
            add(a.label("Name"))
            add(a.field("For example Gate", t.name, max = 30) { a.panels.hideKeyboard() }.apply {
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        store.card.targets.firstOrNull { it.id == t.id }?.let { store.putTarget(it.copy(name = s.toString().trim())) }
                    }
                })
            })
            add(a.button("Delete Target", Kind.DANGER) { confirmDelete(t) }.apply { layoutParams = lp(top = a.dp(14)) })
        }
        add(bal.warning("The map does not show what is behind or near the target. Know your target and what is beyond it.").apply { setPadding(0, a.dp(12), 0, 0) })
    }

    private fun details(add: (View) -> Unit, r: ShotMap.Result, s: Solution?) {
        val g = r.geometry
        val lines = buildList {
            add(String.format(Locale.US, "True bearing %03.0f° · declination %.1f° %s", g.bearing, abs(r.declination), if (r.declination >= 0) "E" else "W"))
            add("Horizontal ${f.distance(g.horizontal)}")
            if (r.shooterGround != null) add("Ground ${f.height(r.shooterGround)} → ${f.height(r.targetGround!!)}")
            s?.point?.let { p ->
                add("Drop ${f.small(abs(p.drop))} · Drift ${f.small(abs(p.windage))}")
                add("${f.velocity(p.velocity)} · ${f.energy(p.energy)} · ${f.time(p.time)}")
            }
        }
        add(a.mono(lines.joinToString("\n"), 13f).apply { setPadding(0, a.dp(6), 0, 0) })
        s?.warnings?.forEach { w -> add(if (w == Warning.NoSpinDrift) a.body(bal.text(w), muted = true, top = 6) else bal.warning(bal.text(w))) }
        r.sight?.let { add(ShotMap.ProfileView(a, r, bal.shot.shooterAbove to bal.shot.targetAbove).apply { layoutParams = lp(height = a.dp(110), top = a.dp(8)) }) }
    }

    /** "9" or "10:30": the clock direction to the nearest half hour. */
    private fun clock(c: Double): String {
        val halves = (Math.round(c * 2) % 24).toInt()
        val hour = (halves / 2).let { if (it == 0) 12 else it }
        return if (halves % 2 == 0) "$hour" else "$hour:30"
    }

    /** Keep as Target: the tapped spot gets the next number and stays on the card. */
    private fun keep() {
        val p = spot ?: return
        val t = store.addTarget(p.first, p.second)
        results.remove(SPOT)?.let { results[t.id] = it }
        spot = null
        selected = t.id
        draw()
        a.panels.rebuild(Screen.RC_TARGET)
    }

    /** The next or the previous target by number, around the end. */
    private fun step(t: CardTarget, by: Int) {
        val list = store.card.targets.sortedBy { it.number }
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) open(list[(i + by + list.size) % list.size].id)
    }

    private fun confirmDelete(t: CardTarget) {
        AlertDialog.Builder(a)
            .setTitle("Delete Target?")
            .setMessage("${t.title} goes from the range card. Its number is not used again.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                store.removeTarget(t.id)
                results.remove(t.id)
                a.panels.show(Screen.RANGE_CARD)
            }
            .show()
    }

    companion object {
        const val SOURCE = "fm-card"
        private const val DOTS = "fm-card-dots"
        /** The id of the tapped spot that is not a target yet. */
        private const val SPOT = "spot"
        /** A phone that moved this far measures the card again, metres: more than a GPS position wanders at rest. */
        private const val MOVED = 10.0
        /** A target's dot on the map: its radius, dp. */
        private const val DOT = 13f
        private const val TARGET = "#c62f2f"
        private const val SPOT_COLOR = "#5b5f66"
        private const val BLOCKED = "#b36b00"
    }
}
