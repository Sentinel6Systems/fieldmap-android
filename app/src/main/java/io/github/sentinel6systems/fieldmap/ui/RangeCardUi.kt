package io.github.sentinel6systems.fieldmap.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.AngleUnit
import io.github.sentinel6systems.fieldmap.ballistics.Calculator
import io.github.sentinel6systems.fieldmap.ballistics.CardShare
import io.github.sentinel6systems.fieldmap.ballistics.CardTarget
import io.github.sentinel6systems.fieldmap.ballistics.CorrectionUnits
import io.github.sentinel6systems.fieldmap.ballistics.Dial
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RangeCardStore
import io.github.sentinel6systems.fieldmap.ballistics.Solution
import io.github.sentinel6systems.fieldmap.ballistics.Warning
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.geo.Utm
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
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
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.io.File
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min

/**
 * The bar's Range Card: a map of the sector with saved, numbered targets. While it is open the map
 * is in range card mode: each target shows its range and elevation correction beside it, a tap on
 * one opens its panel, and a tap anywhere else measures that spot (Keep as Target saves it). The
 * numbers are from the observation position (the phone's GPS position, or a locked one) with the
 * calculator's rifle, load and weather, and the card's own wind for every target.
 *
 * As on a paper card, the map is drawn from the observation position: rings every 200 yards (or
 * metres) around it, and once the sector is set (its left and right limits, or one direction) the
 * map turns so that the sector's middle is up, with the position at the bottom.
 *
 * The targets also show on Navigate's map (Navigate › Map › Layers), and Navigate's markers on this one.
 */
class RangeCardUi(private val a: MainActivity) {
    val store = RangeCardStore(File(a.filesDir, "rangecards.json")).also { it.onChange = ::changedHere }
    private val bal get() = a.ballistics
    private val f get() = bal.f

    /** What the map and the elevation data say about each target, by its id; SPOT for the tapped spot. */
    private val results = HashMap<String, ShotMap.Result>()
    /** The position the results were measured from. */
    private var measuredFrom: Pair<Double, Double>? = null
    /** The magnetic declination at the position (degrees, east positive), and the position it is for. */
    private var declination: Double? = null
    private var declinationAt: Pair<Double, Double>? = null
    private var job: Job? = null

    /** The spot tapped on the map and not kept yet. */
    private var spot: Pair<Double, Double>? = null
    /** The target whose panel is open: its id, or SPOT. */
    private var selected: String? = null
    /** The name the spot would be kept with: that of the marker it was tapped on. */
    private var spotName = ""
    private var windOpen = false
    private var detailsOpen = false
    private var cardsOpen = false
    private var wasActive = false

    /** What the next tap on the map is for, when it is not a target or a spot. */
    private enum class Ask { LEFT, RIGHT, FACING, MOVE }
    private var ask: Ask? = null
    /** The first limit tapped, a true bearing, while the second is asked for. */
    private var firstLimit: Double? = null

    /** The map is turned to the card's sector: north is not up, and the map does not turn back by itself. */
    var turned = false; private set

    /**
     * The map is locked to the card's view (the Lock button on the map, in range card mode): the
     * position stays at the bottom centre, whatever the panel and the phone's turning do. A finger
     * moves the map to look around, and it goes back when the finger lifts; two fingers zoom about the
     * position. Lock pressed again lets go: then the map stays where it is put, also after another
     * part of the app was open in between.
     */
    private var viewLocked = true
    /** Where the map was when the Range Card was left unlocked: it opens there again. */
    private var kept: CameraPosition? = null

    /** The map's position button is the card's Lock: in range card mode, once there is a position or a sector to lock to. */
    val holdsButton get() = active && store.card.let { it.locked || it.facing != null }

    fun lockPressed() {
        viewLocked = !viewLocked
        button()
        // Locked at the zoom the map has: only the position and the turn go back to their place.
        if (viewLocked) { viewZoom = a.map?.cameraPosition?.zoom ?: viewZoom; viewNow() } else focus(null)
    }

    /** The finger that moved the map lifted: the locked view goes back to its place, at the zoom two fingers may have set. */
    fun mapReleased() {
        if (!holdsButton || !viewLocked) return
        val zoom = a.map?.cameraPosition?.zoom
        val was = movedTo
        if (zoom != null && was != null && abs(zoom - was) > 0.02) viewZoom = zoom
        viewNow()
    }

    /** Where two fingers (and a double tap) zoom about: the position's place on the screen while locked, else where the fingers are. */
    private fun focus(at: android.graphics.PointF?) { a.map?.uiSettings?.focalPoint = at }

    /** The position button as the card's Lock, shown beside an open panel; without a position or sector it is Navigate's again. */
    fun button() {
        if (!holdsButton) return
        a.b.position.visibility = View.VISIBLE
        a.b.position.set(if (viewLocked) R.drawable.ic_follow else R.drawable.ic_locate, "Lock", viewLocked)
    }

    /** Range card mode: the card or one of its targets is open. */
    val active get() = a.panels.screen.section == Section.RANGE_CARD

    /** The observation position: the locked one, else where the phone is. */
    private fun position(): Pair<Double, Double>? = store.card.let { c -> if (c.locked) c.lockLat!! to c.lockLon!! else a.fix()?.let { it.lat to it.lon } }

    /* ---------- what happens ---------- */

    /** The panel changed: into range card mode, out of it, or between the card and a target. */
    fun screenChanged() {
        if (!active) {
            if (wasActive) {
                spot = null; selected = null; ask = null; job?.cancel(); wasActive = false
                a.showNavigation(true)
                // An unlocked map is found again as it was left.
                kept = if (viewLocked) null else a.map?.cameraPosition
                northUp()
                draw()
            }
            return
        }
        // Back at the card: the spot that was not kept goes, and a move that was not made.
        if (a.panels.screen == Screen.RANGE_CARD) { selected = null; spot = null; results.remove(SPOT); if (ask == Ask.MOVE) ask = null }
        if (!wasActive) {
            wasActive = true
            a.showNavigation(a.prefs.markersOnCard)
            measure()
            if (viewLocked) view() else back()
        }
        draw()
    }

    /** A new map style is in: what the card hides and turns is set again. */
    fun styleReady() { if (active) { a.showNavigation(a.prefs.markersOnCard); compass() } }

    /** Once a second in range card mode: a phone that moved measures again (not a locked card). */
    fun tick() {
        if (!active || store.card.locked) return
        val now = a.fix()?.let { it.lat to it.lon } ?: return
        val was = measuredFrom
        if (was == null || Geodesy.inverse(was.first, was.second, now.first, now.second).distance > MOVED) measure()
    }

    /** A tap on the map in range card mode: a target's panel, or the spot's range and correction. */
    fun tapped(at: LatLng, around: RectF) {
        when (ask) {
            Ask.MOVE -> {
                val t = store.card.targets.firstOrNull { it.id == selected }
                ask = null
                // A range from a rangefinder was for the old place.
                if (t != null) { store.putTarget(t.copy(lat = at.latitude, lon = at.longitude, measured = null)); results.remove(t.id); measure(t.id) }
                a.panels.rebuild(Screen.RC_TARGET)
                return draw()
            }
            Ask.LEFT, Ask.RIGHT, Ask.FACING -> {
                val from = position() ?: return
                val bearing = Geodesy.inverse(from.first, from.second, at.latitude, at.longitude).bearing
                when (ask) {
                    Ask.LEFT -> { firstLimit = bearing; ask = Ask.RIGHT; draw(); a.panels.rebuild(Screen.RANGE_CARD) }
                    Ask.RIGHT -> sectorSet(store.card.withLimits(firstLimit ?: bearing, bearing))
                    else -> sectorSet(store.card.withFacing(bearing))
                }
                return
            }
            null -> {}
        }
        hit(around)?.let { return open(it) }
        // On one of Navigate's markers: that marker's own place, and its name if it is kept.
        val marker = if (a.prefs.markersOnCard) a.markerAt(around) else null
        spot = marker?.let { it.lat to it.lon } ?: (at.latitude to at.longitude)
        spotName = marker?.label.orEmpty()
        results.remove(SPOT)
        open(SPOT)
        measure(SPOT)
    }

    /** The target under a tap; null on anything else. */
    private fun hit(around: RectF): String? =
        a.map?.queryRenderedFeatures(around, DOTS)?.firstNotNullOfOrNull { it.getStringProperty("id") }?.takeIf { it != SPOT }

    /**
     * A tap on Navigate's map, which shows every card: on a target, its panel opens in the Range Card; on the
     * observation position of a card not in use, that card opens. Either way its card is then the one in use.
     */
    fun openAt(around: RectF): Boolean {
        if (!a.prefs.cardOnMap) return false
        a.map?.queryRenderedFeatures(around, OTHER_OP)?.firstNotNullOfOrNull { it.getStringProperty("id") }?.let { id ->
            switchTo(id)
            a.panels.show(Screen.RANGE_CARD)
            return true
        }
        val id = hit(around) ?: return false
        val owner = store.cards.firstOrNull { c -> c.targets.any { it.id == id } } ?: return false
        if (owner.id != store.card.id) switchTo(owner.id)
        open(id)
        return true
    }

    /** Outside the Range Card: another card is the one in use; it is measured and turned to when the Range Card opens. */
    private fun switchTo(id: String) {
        if (id == store.card.id) return
        store.select(id)
        ask = null; firstLimit = null; spot = null; selected = null
        results.clear()
        viewLocked = true
        viewZoom = null
        kept = null
        draw()
    }

    /** Add menu > Target, and a marker's Add to Range Card: a target there, kept at once. */
    fun addAt(p: Pair<Double, Double>, name: String = "") {
        var t = store.addTarget(p.first, p.second)
        if (name.isNotBlank()) t = t.copy(name = name.trim().take(30)).also(store::putTarget)
        val was = active
        open(t.id)
        if (was) measure(t.id)
    }

    /**
     * Add menu > Observation Position, and Lock Position: the card is measured from there, not from
     * the GPS position, until Use GPS Position. A card without a sector asks for it next; one with a
     * sector keeps it (Set Sector redoes it). The map turns to it.
     */
    fun lockAt(p: Pair<Double, Double>) {
        store.put(store.card.copy(lockLat = p.first, lockLon = p.second))
        // What was measured from the old position is not shown from the new one.
        results.clear()
        ask = if (store.card.facing == null) Ask.LEFT else null
        firstLimit = null
        viewLocked = true
        viewZoom = null
        val was = active
        a.panels.show(Screen.RANGE_CARD)
        // A folded panel shows what it asks.
        a.panelDrag.unfold()
        if (was) { measure(); a.panels.rebuild(Screen.RANGE_CARD); view() }
    }

    /** Back in the Range Card with the view unlocked: the map as it was left, turned as it was. */
    private fun back() {
        val was = kept ?: return
        kept = null
        turned = was.bearing != 0.0
        compass()
        a.b.root.post { a.map?.moveCamera(CameraUpdateFactory.newCameraPosition(was)) }
    }

    /** Set Sector: the limits are tapped again. */
    private fun askSector() {
        ask = Ask.LEFT
        firstLimit = null
        draw()
        a.panels.rebuild(Screen.RANGE_CARD)
    }

    /** The sector is set (or cleared): the map turns to it. */
    private fun sectorSet(card: RangeCard) {
        store.put(card)
        ask = null
        firstLimit = null
        viewLocked = true
        draw()
        a.panels.rebuild(Screen.RANGE_CARD)
        a.followChanged()
        if (card.facing != null || card.locked) view() else northUp()
    }

    /** Use Compass: the card looks where the phone points. */
    private fun useCompass() {
        val from = position()
        val heading = a.compassHeading()
        if (from == null || heading == null) return a.toast("No compass reading yet. Press Lock on the map, then try again.")
        a.lifecycleScope.launch {
            val declination = bal.shot.elevation.magnetic(a.prefs.server).declination(from.first, from.second, 0.0, Magnetic.year(LocalDate.now()))
            sectorSet(store.card.withFacing(heading + declination))
        }
    }

    /* ---------- the map's view ---------- */

    /** The farthest ring, metres: 1,400 yards, or 1,400 m in metric. */
    private fun far() = f.distanceIn((RangeCard.RINGS * RangeCard.RING_STEP).toDouble())

    /**
     * The card's view of the map: the sector's middle up, the observation position at the bottom
     * centre of the part of the map in view, and the farthest ring and both limits in view. Without a
     * sector: north up, the position in the middle. A card from the GPS position with no sector
     * leaves the map as it is.
     */
    fun view() {
        val card = store.card
        if (!card.locked && card.facing == null) return
        viewSoon()
    }

    // One move of the map, after the panel has settled (the part of the map in view is known then):
    // a second request while the first waits replaces it.
    private var viewPending = false
    private val viewTask = Runnable { viewPending = false; if (active) viewNow() }
    private fun viewSoon() {
        a.b.root.removeCallbacks(viewTask)
        viewPending = true
        a.b.root.postDelayed(viewTask, 350)
    }

    /** The panel was dragged, folded or unfolded: a turned map keeps the position at the bottom of what is in view. */
    fun roomChanged() {
        if (wasActive && viewLocked && holdsButton) viewSoon()
    }

    /**
     * The zoom of the locked view: the one the person set with the zoom buttons or two fingers while it
     * was locked, kept as Navigate's Lock keeps it. Null: not set yet, the farthest ring fits.
     */
    private var viewZoom: Double? = null
    /** The zoom the view was last moved to: another one at rest was set by hand. */
    private var movedTo: Double? = null
    /** The last move of the view ran to its end; false while it runs, and when something cut it short. */
    private var arrived = false

    private fun viewNow() {
        val m = a.map ?: return
        val card = store.card
        val from = position() ?: return
        val pad = a.mapPadding
        val w = a.b.root.width - pad[0] - pad[2]
        val h = a.b.root.height - pad[1] - pad[3]
        if (w < a.dp(120) || h < a.dp(120)) return
        val far = far()
        // The position sits this far above the panel (and the farthest ring below the strip): clear of both.
        val edge = a.dp(44).toDouble()
        val facing = card.facing
        // Metres to a pixel at zoom 0, from the map's own rule (512-pixel tiles, in density-independent
        // pixels), not from the camera as it is now: while the map still moves, what it reports lags behind.
        val atZero = EQUATOR / 512 * cos(Math.toRadians(from.first)) / a.resources.displayMetrics.density
        // The farthest ring fits from the position up (all around it without a sector), until a zoom is set by hand.
        val fit = if (facing != null) far / (h - 2 * edge) else 2 * far / (min(w, h) - 2 * edge)
        val zoom = (viewZoom ?: (ln(atZero / fit) / ln(2.0))).coerceIn(m.minZoomLevel, m.maxZoomLevel)
        val scale = atZero / Math.pow(2.0, zoom)
        // With a sector the position is at the bottom centre of the part of the map in view; without, in its middle.
        val middle = if (facing != null) Geodesy.direct(from.first, from.second, facing, (h / 2 - edge) * scale) else from
        if (a.follow != Follow.FREE) a.setFollow(Follow.FREE)
        turned = facing != null
        compass()
        // Locked, two fingers zoom about the position: it stays where it is on the screen.
        focus(if (!viewLocked) null else android.graphics.PointF((pad[0] + w / 2).toFloat(), (pad[1] + if (facing != null) h - edge else h / 2.0).toFloat()))
        movedTo = zoom
        arrived = false
        m.animateCamera(CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder().target(LatLng(middle.first, middle.second)).zoom(zoom).bearing(facing ?: 0.0).build()), 400,
            object : org.maplibre.android.maps.MapLibreMap.CancelableCallback {
                override fun onFinish() { arrived = true }
                override fun onCancel() {}
            })
    }

    /**
     * The map came to rest. Locked, a zoom other than the one the view was moved to was set by hand: it is
     * kept, and the position goes back to its place at that zoom.
     */
    fun cameraIdle() {
        if (!holdsButton || !viewLocked || viewPending) return
        // A move that was cut short (the panel moved the map under it) is made again, to where it was going.
        if (!arrived) return viewSoon()
        val zoom = a.map?.cameraPosition?.zoom ?: return
        val was = movedTo ?: return
        if (abs(zoom - was) > 0.02) { viewZoom = zoom; viewNow() }
    }

    /** Out of the card's view: north is up again. */
    private fun northUp() {
        turned = false
        focus(null)
        compass()
        a.map?.let { if (it.cameraPosition.bearing != 0.0 && a.follow == Follow.FREE) it.animateCamera(CameraUpdateFactory.bearingTo(0.0), 300) }
    }

    /** A small north arrow at the top left of the map while it is turned. */
    private fun compass() {
        a.map?.uiSettings?.apply {
            isCompassEnabled = turned
            if (turned) {
                compassGravity = Gravity.TOP or Gravity.START
                setCompassMargins(a.mapPadding[0].toInt() + a.dp(10), a.b.top.bottom + a.dp(10), 0, 0)
                setCompassFadeFacingNorth(false)
            }
        }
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

    /**
     * Measures every target again from the position now, or only `only`; in the background, one after the
     * other. Those not measured yet are measured in any case; `again` false: only they.
     */
    private fun measure(only: String? = null, again: Boolean = true) {
        val from = position()
        job?.cancel()
        measuredFrom = from
        if (from == null) { results.clear(); draw(); return }
        val all = store.card.targets.map { it.id to (it.lat to it.lon) } + listOfNotNull(spot?.let { SPOT to it })
        results.keys.retainAll(all.map { it.first }.toSet())
        // The position's own mark and the rings move at once, also on a card without targets.
        draw()
        job = a.lifecycleScope.launch {
            // The declination at the position, for the sector's directions: also on a card without targets.
            if (declinationAt != from) runCatching {
                declination = bal.shot.elevation.magnetic(a.prefs.server).declination(from.first, from.second, 0.0, Magnetic.year(LocalDate.now()))
                declinationAt = from
                fill()
            }
            // Each draw solves every target again: drawn once a second while the ranges come in, and once at the end.
            var shown = SystemClock.elapsedRealtime()
            val todo = all.filter { (again && only == null) || it.first == only || it.first !in results }
            for ((id, to) in todo) {
                results[id] = bal.shot.compute(from, to)
                if (SystemClock.elapsedRealtime() - shown >= 1000) { draw(); fill(); shown = SystemClock.elapsedRealtime() }
            }
            if (todo.isNotEmpty()) { draw(); fill() }
        }
    }

    /** Draws the open range card panel again with what is known now; not while a name is being typed. */
    private fun fill() {
        if (a.keyboardUp) return
        a.panels.rebuild(Screen.RANGE_CARD)
        a.panels.rebuild(Screen.RC_TARGET)
    }

    /** The calculator's answer for a measured target, with the card's wind as this shot meets it; null without a rifle and load, or out of range. */
    private fun solution(r: ShotMap.Result, measured: Double? = null): Solution? {
        val rifle = bal.store.rifle ?: return null
        val load = bal.store.load ?: return null
        val g = r.geometry
        val card = store.card
        return Calculator.solve(rifle, load, bal.store.conditions.copy(
            range = measured ?: g.lineOfSight,
            lookAngle = if (r.shooterGround != null) g.angle else 0.0,
            windSpeed = card.windSpeed,
            windClock = card.windClock(g.bearing),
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

    /** The grid bearing of a true one from a place: what a protractor reads on the map's MGRS grid. */
    private fun grid(bearing: Double, lat: Double, lon: Double) = RangeCard.norm(bearing - Utm.convergence(lat, lon))
    private fun grid(r: ShotMap.Result) = grid(r.geometry.bearing, r.shooterLat, r.shooterLon)

    /** "156° M · 151° G": a measured direction, magnetic and grid. */
    private fun directions(r: ShotMap.Result) = String.format(Locale.US, "%03.0f° M · %03.0f° G", magnetic(r) % 360, grid(r) % 360)

    /* ---------- on the map ---------- */

    // The style the layers are in, and the images made for it: a target's number, and the label beside it.
    private var style: Style? = null
    private val images = HashSet<String>()
    /** The style while it is the map's and loaded: a newer one loading (a new map style, Connect) must not be touched through the old. */
    private val live get() = style?.takeIf { it.isFullyLoaded }

    fun addLayers(st: Style, add: (Layer) -> Unit) {
        style = st
        images.clear()
        st.addSource(GeoJsonSource(SOURCE, features()))
        fun part(p: String) = Expression.eq(Expression.get("part"), Expression.literal(p))
        // The rings and the sector's limits, faint, under everything else of the card.
        // The cards not in use (Navigate's map): the same, gray and thinner, under the card in use; their distances from zoom 13 in, never over other labels.
        add(LineLayer("fm-card-other-ring", SOURCE).withProperties(lineColor(OTHER_COLOR), lineWidth(0.8f), lineOpacity(0.55f), lineDasharray(arrayOf(4f, 4f))).withFilter(part("other-ring")))
        add(LineLayer("fm-card-other-limit", SOURCE).withProperties(lineColor(OTHER_COLOR), lineWidth(1.2f), lineOpacity(0.7f)).withFilter(part("other-limit")))
        add(SymbolLayer("fm-card-other-ring-label", SOURCE).withProperties(iconImage(Expression.get("other-ring-label")), iconAllowOverlap(false), iconIgnorePlacement(false))
            .withFilter(Expression.has("other-ring-label")).apply { minZoom = 13f })
        add(LineLayer("fm-card-ring-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(3f), lineOpacity(0.35f)).withFilter(part("ring")))
        add(LineLayer("fm-card-ring", SOURCE).withProperties(lineColor("#111111"), lineWidth(1.1f), lineOpacity(0.6f), lineDasharray(arrayOf(4f, 4f))).withFilter(part("ring")))
        add(LineLayer("fm-card-limit-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(4f), lineOpacity(0.5f)).withFilter(part("limit")))
        add(LineLayer("fm-card-limit", SOURCE).withProperties(lineColor("#111111"), lineWidth(1.8f), lineOpacity(0.8f)).withFilter(part("limit")))
        add(SymbolLayer("fm-card-ring-label", SOURCE).withProperties(iconImage(Expression.get("ring-label")), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.has("ring-label")))
        add(LineLayer("fm-card-halo", SOURCE).withProperties(lineColor(Color.WHITE), lineWidth(5f)).withFilter(part("line")))
        add(LineLayer("fm-card-line", SOURCE).withProperties(lineColor(Expression.get("color")), lineWidth(2.5f)).withFilter(part("line")))
        add(CircleLayer("fm-card-position", SOURCE).withProperties(circleRadius(6f), circleColor("#1f5fbf"), circleStrokeColor(Color.WHITE), circleStrokeWidth(2f))
            .withFilter(part("position")))
        // The observation positions of the cards not in use (Navigate's map only): a gray square, the card's name beside it.
        add(SymbolLayer(OTHER_OP, SOURCE).withProperties(iconImage(Expression.get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(part("other-op")))
        add(CircleLayer(DOTS, SOURCE).withProperties(circleRadius(DOT), circleColor(Expression.get("color")), circleStrokeColor(Color.WHITE), circleStrokeWidth(1.5f))
            .withFilter(Expression.any(part("target"), part("spot"))))
        // The number in the dot, and beside it the range with the elevation correction under it. As images
        // drawn here, not as the map's text: that needs the style's fonts, which a phone offline may not have.
        add(SymbolLayer("fm-card-number", SOURCE).withProperties(iconImage(Expression.get("number")), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.has("number")))
        add(SymbolLayer("fm-card-label", SOURCE).withProperties(iconImage(Expression.get("tag")), iconAnchor(Property.ICON_ANCHOR_LEFT), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.has("tag")))
        // The names of the other cards' targets (Navigate's map): only from zoom 13 in, and never over other labels.
        add(SymbolLayer("fm-card-other-label", SOURCE).withProperties(iconImage(Expression.get("name")), iconAnchor(Property.ICON_ANCHOR_LEFT), iconAllowOverlap(false), iconIgnorePlacement(false))
            .withFilter(Expression.has("name")).apply { minZoom = 13f })
    }

    /** The image of that name in the style, made the first time it is asked for. */
    private fun image(name: String, make: () -> Bitmap): String {
        // Only an image that went in is remembered: the next style asks for it again.
        live?.let { if (images.add(name)) it.addImage(name, make()) }
        return name
    }

    /** The image of a target's number for a dot of that colour. */
    private fun number(n: String, color: String): String = light(color).let { dark -> image("fm-card-n-$n-$dark") { numberImage(n, dark) } }

    /** A light colour (white, yellow): what is written on it is dark. */
    private fun light(color: String) = runCatching { Color.luminance(Color.parseColor(color)) > 0.45f }.getOrDefault(false)

    /**
     * A target's colour for its title on the panel: its own, unless that would not show there (black on
     * the dark panel, white on the light one), then the panel's ink.
     */
    private fun onPanel(color: String): Int {
        val c = runCatching { Color.parseColor(color) }.getOrDefault(Color.parseColor(CardTarget.DEFAULT_COLOR))
        val night = a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val l = Color.luminance(c)
        return if ((night && l < 0.06f) || (!night && l > 0.8f)) a.color(R.color.ink) else c
    }

    /** A target's number to sit in its dot: white, or dark on a light dot. */
    private fun numberImage(n: String, dark: Boolean): Bitmap {
        val size = a.dp(2 * DOT.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) 0xFF111111.toInt() else Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; textSize = a.dp(if (n.length > 2) 8 else 11).toFloat() }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { Canvas(it).drawText(n, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint) }
    }

    /**
     * The label beside a dot: small outlined lettering with no plate behind it, as the map's credits, so
     * that it covers little of the map and reads on any of them. The first `DOT` and a gap are empty, for the dot.
     */
    private fun labelImage(lines: List<String>, color: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = a.dp(10.5f).toFloat() }
        val left = a.dp(DOT.toInt() + 3).toFloat()
        val edge = a.dp(2).toFloat()
        // Lines close together: the figures have nothing below the line.
        val line = (paint.descent() - paint.ascent()) * 0.86f
        val w = (left + 2 * edge + lines.maxOf { paint.measureText(it) }).toInt() + 1
        val h = (2 * edge + line * lines.size).toInt() + 1
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            lines.forEachIndexed { i, text ->
                val y = edge - paint.ascent() * 0.9f + i * line
                paint.style = Paint.Style.STROKE; paint.strokeWidth = edge * 1.4f; paint.strokeJoin = Paint.Join.ROUND; paint.color = Color.WHITE
                c.drawText(text, left + edge, y, paint)
                paint.style = Paint.Style.FILL; paint.color = if (i == 0) 0xFF111111.toInt() else color
                c.drawText(text, left + edge, y, paint)
            }
        }
    }

    /** The observation position of a card not in use: a gray square with a white edge, the size of a target's dot. */
    private fun squareImage(): Bitmap {
        val size = a.dp(2 * DOT.toInt())
        val edge = a.dp(2).toFloat()
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            val r = RectF(edge / 2, edge / 2, size - edge / 2, size - edge / 2)
            c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(OTHER_COLOR) })
            c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = edge; color = Color.WHITE })
        }
    }

    /** A ring's distance, small dark figures with a white edge, readable on any map. */
    private fun ringImage(text: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = a.dp(11).toFloat(); textAlign = Paint.Align.CENTER }
        val edge = a.dp(2).toFloat()
        val w = (paint.measureText(text) + 2 * edge).toInt() + 1
        val h = (paint.descent() - paint.ascent() + 2 * edge).toInt() + 1
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            val y = edge - paint.ascent()
            paint.style = Paint.Style.STROKE; paint.strokeWidth = edge; paint.color = Color.WHITE
            c.drawText(text, w / 2f, y, paint)
            paint.style = Paint.Style.FILL; paint.color = 0xFF111111.toInt()
            c.drawText(text, w / 2f, y, paint)
        }
    }

    // The rings' lines of each card, by the position and sector they were worked out for: they change only when those do.
    private val ringLines = HashMap<List<Any?>, List<LineString>>()

    private fun rings(from: Pair<Double, Double>, c: RangeCard): List<LineString> {
        // With a sector, only the part of each ring across it (and a little past each limit); the first
        // limit tapped is not a sector yet, so the rings stay whole until the second.
        val arc = c.arc
        val key = listOf(from.first, from.second, f.metric, arc)
        return ringLines.getOrPut(key) {
            // Only the cards there are now: the lines of a position left behind go.
            if (ringLines.size > 4 * store.cards.size + 4) ringLines.clear()
            val (start, sweep) = arc ?: (0.0 to 360.0)
            val steps = Math.ceil(sweep / 3).toInt().coerceAtLeast(1)
            (1..RangeCard.RINGS).map { k ->
                val d = f.distanceIn((k * RangeCard.RING_STEP).toDouble())
                LineString.fromLngLats((0..steps).map { i -> Geodesy.direct(from.first, from.second, start + sweep * i / steps, d).let { Point.fromLngLat(it.second, it.first) } })
            }
        }
    }

    fun draw() { live?.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features()) }

    /**
     * The card on the map. In range card mode: the rings, the limits, each target with its range and
     * correction, the tapped spot and the line to the open target. On Navigate's map (when its Layers
     * say so): the targets with their numbers and names only.
     */
    private fun features(): FeatureCollection {
        val out = ArrayList<Feature>()
        val used = HashSet<String>()
        val card = store.card
        fun at(p: Pair<Double, Double>) = Point.fromLngLat(p.second, p.first)
        /**
         * A card's frame around its position: the rings with their distances, and the limits out to the farthest
         * ring. `other`: a card not in use, on Navigate's map: drawn gray and thinner, its distances from zoom 13 in.
         */
        fun frame(from: Pair<Double, Double>, c: RangeCard = card, other: Boolean = false) {
            val prefix = if (other) "other-" else ""
            for (line in rings(from, c)) out += Feature.fromGeometry(line).apply { addStringProperty("part", prefix + "ring") }
            // The first limit tapped shows while the second is asked for (the card in use only).
            val first = if (other) null else firstLimit
            // The rings' distances: along the left limit, else up the middle of the card (north without a sector).
            // A sector wider than WIDE has its left limit low across the screen, under the map's buttons: up the middle then too.
            val along = c.left?.takeIf { 2 * c.halfWidth <= WIDE } ?: first ?: c.facing ?: 0.0
            for (k in 1..RangeCard.RINGS) {
                val text = (k * RangeCard.RING_STEP).toString()
                out += Feature.fromGeometry(at(Geodesy.direct(from.first, from.second, along, f.distanceIn((k * RangeCard.RING_STEP).toDouble())))).apply {
                    addStringProperty(prefix + "ring-label", image("fm-card-r-$text") { ringImage(text) }.also(used::add))
                }
            }
            // The limits run a step past the last ring.
            val reach = f.distanceIn(RangeCard.LIMIT_REACH.toDouble())
            for (limit in listOfNotNull(c.left ?: first, c.right))
                out += Feature.fromGeometry(LineString.fromLngLats(listOf(at(from), at(Geodesy.direct(from.first, from.second, limit, reach))))).apply { addStringProperty("part", prefix + "limit") }
        }
        if (!active) {
            if (a.prefs.cardOnMap) {
                // Every card. The one in use: its observation position as the blue dot, with its rings and limits.
                if (card.locked) (card.lockLat!! to card.lockLon!!).let { op ->
                    frame(op)
                    out += Feature.fromGeometry(at(op)).apply { addStringProperty("part", "position") }
                }
                // The others, for a leader who looks after several positions: their rings and limits in gray, their
                // observation position as a gray square with the card's name, and their targets.
                for (c in store.cards) {
                    if (c.id != card.id && c.locked) frame(c.lockLat!! to c.lockLon!!, c, other = true)
                    if (c.id != card.id && c.locked) out += Feature.fromGeometry(Point.fromLngLat(c.lockLon!!, c.lockLat!!)).apply {
                        addStringProperty("part", "other-op")
                        addStringProperty("id", c.id)
                        addStringProperty("icon", image("fm-card-op-other") { squareImage() }.also(used::add))
                        addStringProperty("tag", image("fm-card-l-name-" + c.name) { labelImage(listOf(c.name), 0xFF111111.toInt()) }.also(used::add))
                    }
                    for (t in c.targets) out += Feature.fromGeometry(Point.fromLngLat(t.lon, t.lat)).apply {
                        addStringProperty("part", "target")
                        addStringProperty("id", t.id)
                        addStringProperty("color", t.color)
                        addStringProperty("number", number(t.number.toString(), t.color).also(used::add))
                        if (t.name.isNotEmpty()) addStringProperty(if (c.id == card.id) "tag" else "name", image("fm-card-l-name-" + t.name) { labelImage(listOf(t.name), 0xFF111111.toInt()) }.also(used::add))
                    }
                }
            }
            dropImages(used)
            return FeatureCollection.fromFeatures(out)
        }
        val from = position()
        val turret = unit()
        fun point(id: String, n: String, lat: Double, lon: Double, part: String, measured: Double? = null, color: String = SPOT_COLOR) = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
            val r = results[id]
            val blocked = r?.sight?.clear == false
            val hold = r?.let { solution(it, measured) }?.let { s -> turret?.let { short(s.elevation, it, "U", "D") } }
            addStringProperty("part", part)
            addStringProperty("id", id)
            // The dot keeps the target's own colour; a blocked line of sight is said in its label.
            addStringProperty("color", color)
            if (n.isNotEmpty()) addStringProperty("number", number(n, color).also(used::add))
            if (r != null) {
                val outside = !card.inSector(r.geometry.bearing)
                val lines = listOfNotNull(f.distance(measured ?: r.geometry.lineOfSight), if (blocked) "No LOS" else hold, if (outside) "Outside" else null)
                val tint = if (blocked) 0xFF8A5200.toInt() else 0xFF2A5F12.toInt()
                addStringProperty("tag", image("fm-card-l-" + lines.joinToString("|") + blocked) { labelImage(lines, tint) }.also(used::add))
            }
        }
        if (from != null) frame(from)
        for (t in card.targets) out += point(t.id, t.number.toString(), t.lat, t.lon, "target", t.measured, t.color)
        spot?.let { out += point(SPOT, "", it.first, it.second, "spot") }
        if (from != null) {
            // The line to the target whose panel is open.
            val to = selected?.let { id -> if (id == SPOT) spot else card.targets.firstOrNull { it.id == id }?.let { it.lat to it.lon } }
            if (to != null) out += Feature.fromGeometry(LineString.fromLngLats(listOf(at(from), at(to)))).apply {
                addStringProperty("part", "line")
                addStringProperty("color", if (results[selected]?.sight?.clear == false) BLOCKED else card.targets.firstOrNull { it.id == selected }?.color ?: SPOT_COLOR)
            }
            // A locked position is not where the phone's own mark is.
            if (card.locked) out += Feature.fromGeometry(at(from)).apply { addStringProperty("part", "position") }
        }
        dropImages(used)
        return FeatureCollection.fromFeatures(out)
    }

    /** Takes the images no longer shown out of the style: a label is a new image whenever its numbers change. */
    private fun dropImages(used: Set<String>) {
        for (name in images - used) live?.removeImage(name)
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
        // The sector is being set: what the next tap on the map is for, before all else.
        when (ask) {
            Ask.LEFT, Ask.RIGHT, Ask.FACING -> {
                add(a.body(when (ask) {
                    Ask.LEFT -> "Tap the left limit of your sector on the map."
                    Ask.RIGHT -> "Now tap the right limit."
                    else -> "Tap what you are watching: that way is up on the card."
                }, top = 6).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); typeface = Typeface.DEFAULT_BOLD })
                if (from == null) add(a.body("No GPS fix yet: the limits are measured from your position.", muted = true, top = 4))
                add(a.buttons(*listOfNotNull(
                    if (ask == Ask.FACING) null else a.button("Skip Limits") { ask = Ask.FACING; firstLimit = null; draw(); a.panels.rebuild(Screen.RANGE_CARD) },
                    a.button("Use Compass") { useCompass() },
                    a.button("Cancel") { ask = null; firstLimit = null; draw(); a.panels.rebuild(Screen.RANGE_CARD) },
                ).toTypedArray(), top = 8))
                add(a.body(if (ask == Ask.FACING) "Use Compass: point the phone where you are watching."
                    else "The limits are the two lines of the V from your position. Skip Limits: one tap on what you are watching is enough.", muted = true, top = 6))
            }
            else -> {}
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
            if (card.weatherAt == 0L) "not updated for this card" else "updated " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(card.weatherAt))) { bal.weatherDialog() })
        // Old weather is said in amber: the air may have changed since.
        if (card.weatherAt > 0 && System.currentTimeMillis() - card.weatherAt > WEATHER_OLD) add(bal.warning("Weather is over 3 hours old. Tap Weather to update it."))

        add(a.label("Targets"))
        if (from == null) add(a.body("No GPS fix yet. Press Lock on the map, or touch and hold the map where you are and choose Observation Position.", top = 4))
        if (card.targets.isEmpty()) add(a.body("None yet. Tap the map: the spot's range and correction show at once, and Keep as Target saves it with the next number.", muted = true, top = 4))
        for (t in card.targets.sortedBy { it.number }) add(a.row(t.title, line(t), dot = runCatching { Color.parseColor(t.color) }.getOrNull()) { open(t.id) })
        if (card.targets.isNotEmpty()) add(a.body("Tap the map for any other spot's range and correction.", muted = true, top = 10))
        add(a.buttons(
            if (card.locked) a.button("Use GPS Position") { store.put(card.copy(lockLat = null, lockLon = null)); results.clear(); measure(); fill(); a.followChanged(); if (card.facing != null) view() else northUp() }
            else a.button("Lock Position") { fix?.let { lockAt(it.lat to it.lon) } }.apply { enable(fix != null) },
            a.button("Set Sector") { askSector() }.apply { enable(from != null) },
            top = 14,
        ))
        if (card.facing != null) add(a.buttons(a.button("Clear Sector") { sectorSet(card.withFacing(null)) }, top = 8))
        add(a.body(listOfNotNull(
            if (card.locked) "Measured from the locked position (the blue dot), wherever the phone is." else "Lock Position once you are in place: the numbers then stay put while the GPS position wanders.",
            sectorText(card),
        ).joinToString(" "), muted = true, top = 6))

        add(a.check("Share with All Devices", shareDetail(card), card.shared) { on -> share(on) }.also { shareCheck = it })
        add(a.check("Navigation Markers", "Navigate's markers, routes and shapes on this map. A tap on a marker measures its place.", a.prefs.markersOnCard) {
            a.prefs.markersOnCard = it; a.showNavigation(it); a.panels.rebuild(Screen.RANGE_CARD)
        })

        // The cards: this one's name, the others, and this one as a PDF or a file.
        add(a.row(card.name, "${card.targets.size} target${if (card.targets.size == 1) "" else "s"}" + (if (store.cards.size > 1) " · ${store.cards.size} cards" else "") + " · PDF, file, other cards",
            icon = if (cardsOpen) null else R.drawable.ic_next) { cardsOpen = !cardsOpen; a.panels.rebuild(Screen.RANGE_CARD) })
        if (cardsOpen) {
            if (store.cards.size > 1) for (c in store.cards) add(a.row(c.name, "${c.targets.size} target${if (c.targets.size == 1) "" else "s"}" + if (c.shared) " · shared" else "", icon = if (c.id == card.id) R.drawable.ic_check else R.drawable.ic_next) { use(c.id) })
            add(a.buttons(a.button("New Card") { name("New Range Card", "") { use(store.add(it).id) } }, a.button("Rename") { name("Rename Card", card.name) { n -> store.put(card.copy(name = n)); a.panels.rebuild(Screen.RANGE_CARD) } }, top = 8))
            add(a.buttons(a.button("Export PDF") { exportPdf() }, a.button("Export File") { exportFile() }, top = 8))
            add(a.buttons(a.button("Import File") { a.loadCard.launch(arrayOf("*/*")) }, a.button("Delete Card", Kind.DANGER) { confirmDeleteCard(card) }, top = 8))
        }
    }

    /** "Sector 340° to 040° M (335° to 035° G), looking 010° M (005° G)."; null without one. */
    private fun sectorText(card: RangeCard): String? {
        val facing = card.facing ?: return null
        // Magnetic, as every direction of the card; true only while the declination is not known yet.
        val declination = this.declination ?: results.values.firstOrNull()?.declination
        fun deg(b: Double) = String.format(Locale.US, "%03.0f°", RangeCard.norm(b - (declination ?: 0.0)) % 360)
        val north = if (declination != null) "M" else "T"
        // And on the map's grid, from the position.
        val from = position()
        fun gridDeg(b: Double) = from?.let { String.format(Locale.US, "%03.0f°", grid(b, it.first, it.second) % 360) }
        return if (card.left != null && card.right != null)
            "Sector ${deg(card.left)} to ${deg(card.right)} $north" + (gridDeg(card.left)?.let { " ($it to ${gridDeg(card.right)} G)" } ?: "") +
                ", looking ${deg(facing)} $north" + (gridDeg(facing)?.let { " ($it G)" } ?: "") + "."
        else "Looking ${deg(facing)} $north" + (gridDeg(facing)?.let { " ($it G)" } ?: "") + ", no limits."
    }

    /** Another card is the one in use: its targets are measured, and the map turns to its sector. */
    private fun use(id: String) {
        store.select(id)
        ask = null; firstLimit = null; spot = null; selected = null
        results.clear()
        viewLocked = true
        viewZoom = null
        measure()
        draw()
        a.panels.rebuild(Screen.RANGE_CARD)
        a.followChanged()
        if (store.card.locked || store.card.facing != null) view() else northUp()
    }

    /** Asks for a card's name. */
    private fun name(title: String, value: String, done: (String) -> Unit) {
        val field = a.field("For example North Ridge", value, max = 30)
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(FrameLayout(a).apply { setPadding(a.dp(20), a.dp(4), a.dp(20), 0); addView(field) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ -> done(field.text.toString().trim().ifEmpty { "Range Card" }) }
            .show()
    }

    private fun confirmDeleteCard(card: RangeCard) {
        AlertDialog.Builder(a)
            .setTitle(if (card.shared) "Delete Shared Card?" else "Delete Card?")
            .setMessage("${card.name} and its ${card.targets.size} target${if (card.targets.size == 1) "" else "s"} go from " +
                (if (card.shared) "all devices on this server." else "this phone.") + " Export File first to keep a copy.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> store.remove(card.id); use(store.card.id) }
            .show()
    }

    /* ---------- sharing ---------- */

    /** The shared cards as shared markers, for the sharing's merge and sending (MarkerStore.cardItems). */
    fun items(): List<Marker> = store.cards.filter { it.shared }.flatMap { CardShare.items(it) }

    /**
     * A shared card was changed here: what changed of it goes to the other devices (the server and the
     * mesh), item by item, as a shared marker's change does; a target or the card deleted goes from them.
     */
    private fun changedHere(before: RangeCard, after: RangeCard?) {
        if (!before.shared) return
        val was = CardShare.items(before, head = true).associateBy { it.id }
        var c = after?.takeIf { it.shared }
        if (c != null) for (m in CardShare.items(c, head = true)) {
            val old = was[m.id]
            if (old == null || !CardShare.same(old, m)) c = CardShare.stamp(c!!, a.sharing.edited(m))
        }
        val now = c?.let { CardShare.items(it, head = true).map { m -> m.id }.toSet() }.orEmpty()
        for (id in was.keys - now) a.sharing.removed(id)
        if (c != null && c != after) store.stamp(c)
    }

    /** Share with All Devices on the card in use, or take it back: it then goes from the others and stays here. */
    private fun share(on: Boolean) {
        val card = store.card
        if (on) {
            var c = card.copy(shared = true)
            for (m in CardShare.items(c, head = true)) c = CardShare.stamp(c, a.sharing.edited(m))
            store.stamp(c)
        } else {
            for (m in CardShare.items(card, head = true)) a.sharing.removed(m.id)
            store.stamp(CardShare.unshared(card))
        }
        a.panels.rebuild(Screen.RANGE_CARD)
    }

    /** The card panel's Share with All Devices, whose words follow the sharing (`shareRefresh`). */
    private var shareCheck: View? = null

    /** A round with the server ended (Panels.refresh): only the words under Share with All Devices, as a marker's panel does. */
    fun shareRefresh() { (shareCheck?.tag as? android.widget.TextView)?.text = shareDetail(store.card) }

    private fun shareDetail(card: RangeCard): String = when {
        !card.shared -> "Off. This card is only on this device."
        CardShare.items(card, head = true).any { a.sharing.waiting(it.id) } -> "Waiting to sync with the server."
        else -> "All devices on this server see this card and its targets and can edit or delete them. Uncheck to keep it on this device only."
    }

    /**
     * The shared cards' items as the server and the mesh have them now (MainActivity.sharedMarkers): the
     * shared cards here follow. What moved is measured again, and the map and the panels show it.
     */
    fun shared(list: List<Marker>) {
        val before = store.card
        val had = store.cards.map { it.id }.toSet()
        store.takeShared(CardShare.cards(list, store.cards))
        val now = store.card
        if (before.shared && store.cards.none { it.id == before.id }) a.toast("Another device deleted the range card ${before.name}.")
        // A card shared from another device joins the list of cards; the card in use stays, so it says so.
        store.cards.filter { it.id !in had }.let { fresh ->
            if (fresh.size == 1) a.toast("New shared range card: ${fresh[0].name}. Open it from the list of cards in Range Card.")
            else if (fresh.size > 1) a.toast("${fresh.size} new shared range cards. Open them from the list of cards in Range Card.")
        }
        if (now == before) return draw()
        // A target deleted elsewhere: its panel closes.
        if (selected != null && selected != SPOT && now.targets.none { it.id == selected }) {
            selected = null
            if (a.panels.screen == Screen.RC_TARGET) a.panels.show(Screen.RANGE_CARD)
        }
        val moved = now.id != before.id || now.lockLat != before.lockLat || now.lockLon != before.lockLon
        if (moved) results.clear()
        else for (t in now.targets) before.targets.firstOrNull { it.id == t.id }.let { b -> if (b == null || b.lat != t.lat || b.lon != t.lon) results.remove(t.id) }
        if (active) {
            measure(again = moved)
            if (moved || now.facing != before.facing) { a.followChanged(); if (now.locked || now.facing != null) view() else northUp() }
        }
        draw()
        fill()
    }

    /** Another server: the shared cards stay here, as this phone's own. */
    fun serverChanged() { store.unshareAll(); if (active) fill() }

    /* ---------- the card as a document ---------- */

    private fun fileName(card: RangeCard, ending: String) = "Range Card ${card.name}".replace(Regex("[\\\\/:*?\"<>|]"), " ").trim() + ending

    /** Export File: this card for another phone (Import File there), or as a copy to keep. */
    private fun exportFile() {
        val card = store.card
        a.cardText = store.export(card)
        a.saveCard.launch(fileName(card, ".json"))
    }

    /** Import File chose a file: it comes in as a new card, in use at once. */
    fun imported(text: String?) {
        val card = text?.let(store::fromFile) ?: return a.toast("Not a range card file.")
        a.toast("${card.name} imported: ${card.targets.size} target${if (card.targets.size == 1) "" else "s"}.")
        if (active) use(card.id) else a.panels.show(Screen.RANGE_CARD)
    }

    /**
     * Export PDF: the card as on paper, the sector drawn from the position, and the targets' data in a
     * table. Targets not measured yet (just after an import, a card switch or a new position) are measured
     * first, so that no row comes out empty.
     */
    private fun exportPdf() {
        if (position() != null && store.card.targets.any { it.id !in results }) {
            a.toast("Measuring the targets first…")
            measure()
            a.lifecycleScope.launch {
                // A newer measuring (the phone moved) may take over from this one: wait for that too.
                while (true) { val running = job?.takeIf { it.isActive } ?: break; running.join() }
                writePdf()
            }
            return
        }
        writePdf()
    }

    private fun writePdf() {
        val card = store.card
        val rifle = bal.store.rifle
        val load = bal.store.load
        val from = position()
        val turret = unit()
        val c = bal.store.conditions
        val rows = card.targets.sortedBy { it.number }.map { t ->
            val r = results[t.id]
            val s = r?.let { solution(it, t.measured) }
            RangeCardPdf.Row(
                t.number, t.name,
                r?.let { String.format(Locale.US, "%03.0f M  %03.0f G", magnetic(it) % 360, grid(it) % 360) }.orEmpty(),
                r?.let { f.distance(t.measured ?: it.geometry.lineOfSight) + if (t.measured != null) "*" else "" }.orEmpty(),
                if (s != null && turret != null) short(s.elevation, turret, "U", "D") else "",
                if (s != null && turret != null && card.windSpeed > 0) short(s.windage, turret, "R", "L") else "",
                listOfNotNull(
                    r?.takeIf { it.shooterGround != null }?.let { String.format(Locale.US, "%+.0f°", Math.toDegrees(it.geometry.angle)) }?.takeIf { it != "+0°" && it != "-0°" },
                    if (r?.sight?.clear == false) "No LOS" else null,
                    if (r != null && !card.inSector(r.geometry.bearing)) "Outside" else null,
                ).joinToString(" "),
                r?.geometry?.bearing, r?.geometry?.horizontal,
            )
        }
        val header = listOfNotNull(
            "Position: " + (from?.let { a.coords(it.first, it.second) } ?: "not known") + if (card.locked) " (locked)" else " (GPS)",
            sectorText(card),
            if (rifle != null && load != null) "${rifle.name} · ${load.name}" + (turret?.let { " · corrections in ${it.title}" } ?: "") else "No rifle and load: ranges and directions only.",
            "Wind ${windText(card)} · ${f.temperature(c.temperature)} · ${f.pressure(c.stationPressure)}",
        )
        val sheet = RangeCardPdf.Sheet(
            card.name, header, rows, card.facing, card.left, card.right, card.arc, far(), RangeCard.RINGS,
            (1..RangeCard.RINGS).map { (it * RangeCard.RING_STEP).toString() }, f.distanceUnit, f.metric,
            "Directions: M magnetic, G grid. * Range from a rangefinder.",
        )
        a.pdfWriter = { out -> RangeCardPdf.write(out, sheet) }
        a.savePdf.launch(fileName(card, ".pdf"))
    }

    /** A target's line in the list: direction, range, and the corrections. */
    private fun line(t: CardTarget): String {
        val r = results[t.id] ?: return if (position() == null) "No position" else "Measuring…"
        val turret = unit()
        val s = solution(r, t.measured)
        return listOfNotNull(
            directions(r),
            f.distance(t.measured ?: r.geometry.lineOfSight),
            if (s != null && turret != null) short(s.elevation, turret, "U", "D") else null,
            if (s != null && turret != null && store.card.windSpeed > 0) short(s.windage, turret, "R", "L") else null,
            if (r.sight?.clear == false) "No LOS" else null,
            if (!store.card.inSector(r.geometry.bearing)) "Outside sector" else null,
        ).joinToString(" · ")
    }

    private fun android.widget.TextView.bigSign() { setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f) }

    /* ---------- a target ---------- */

    /** A target's panel (or the tapped spot's): the correction in the largest type, then where it is from the observation position. */
    fun target(add: (View) -> Unit) {
        val card = store.card
        val id = selected ?: return
        val t = card.targets.firstOrNull { it.id == id }
        if (t == null && id != SPOT) return
        val rifle = bal.store.rifle
        val load = bal.store.load
        // The title in the colour of the target's dot on the map.
        val title = a.body(t?.title ?: spotName.ifEmpty { "Spot on the Map" }, top = 0).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); typeface = Typeface.DEFAULT_BOLD
            if (t != null) setTextColor(onPanel(t.color))
        }
        // A spot's panel is laid out as a target's, so the correction is in the same place with the panel Low:
        // Keep as Target sits beside the title, and the panel's own back and close drop the spot.
        add(android.widget.LinearLayout(a).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = a.dp(40)
            layoutParams = lp(top = a.dp(8))
            addView(title, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (t == null) addView(a.button("Keep as Target", Kind.PRIMARY) { keep() }.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); minHeight = a.dp(40); setPadding(a.dp(14), 0, a.dp(14), 0)
            }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, a.dp(40)))
        })
        // Move: the next tap on the map is the target's new place.
        if (t != null && ask == Ask.MOVE) {
            add(a.body("Tap the map where this target is. You can move and zoom the map first.", top = 6).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); typeface = Typeface.DEFAULT_BOLD })
            add(a.button("Cancel") { ask = null; a.panels.rebuild(Screen.RC_TARGET) }.apply { layoutParams = lp(top = a.dp(8)) })
        }
        val r = results[id]
        when {
            position() == null -> add(a.body("No GPS fix yet. Press Lock on the map, or touch and hold the map where you are and choose Observation Position.", top = 8))
            r == null -> add(a.body("Measuring…", muted = true, top = 8))
            else -> {
                val g = r.geometry
                val s = solution(r, t?.measured)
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
                        " · ${rifle.name} · ${load.name}", 13f).fitWidth())
                }
                val heights = r.shooterGround != null
                val lines = buildList {
                    add(if (t?.measured != null) "Range          ${f.distance(t.measured)} (measured; map ${f.distance(g.lineOfSight)})" else "Range          ${f.distance(g.lineOfSight)} (map)")
                    add("Direction      " + directions(r))
                    add(if (heights) String.format(Locale.US, "Shot Angle     %+.1f° · %s %s you", Math.toDegrees(g.angle), f.height(abs(g.heightDifference)), if (g.heightDifference >= 0) "above" else "below")
                        else "Shot Angle     Level ground assumed")
                    add("Line of Sight  " + (r.sight?.let { if (it.clear) "Clear" else "Blocked ${f.distance(it.worstIndex * r.step)} from you" } ?: "Not checked"))
                    if (!card.inSector(g.bearing)) add("Sector         Outside the limits")
                }
                add(a.mono(lines.joinToString("\n"), 15f, muted = false).apply { setPadding(0, a.dp(10), 0, 0) }.fitWidth())
                r.note?.let { add(a.body(it, muted = true, top = 6).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }) }
                add(a.row(if (detailsOpen) "Hide Details" else "Details", null, icon = if (detailsOpen) null else R.drawable.ic_next) { detailsOpen = !detailsOpen; a.panels.rebuild(Screen.RC_TARGET) })
                if (detailsOpen) {
                    details(add, r, s)
                    // The target's colour: its dot on both maps, and its title here.
                    if (t != null) {
                        add(a.label("Color"))
                        a.panels.swatches(t.color, add) { hex ->
                            store.card.targets.firstOrNull { it.id == t.id }?.let { store.putTarget(it.copy(color = hex)) }
                            draw()
                            a.b.root.post { a.panels.rebuild(Screen.RC_TARGET) }
                        }
                    }
                }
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
                        // The panel's title and the name on Navigate's map follow as it is typed.
                        store.card.targets.firstOrNull { it.id == t.id }?.copy(name = s.toString().trim())?.let { store.putTarget(it); title.text = it.title }
                        draw()
                    }
                })
            })
            // A rangefinder's reading, when there is one: the correction then uses it, not the map's range.
            add(a.label("Measured Range (${f.distanceUnit})"))
            add(a.field("From a rangefinder; empty: the map's", t.measured?.let { f.field(f.distanceOut(it), 0) }.orEmpty(), max = 5) { a.panels.hideKeyboard(); a.b.root.post { a.panels.rebuild(Screen.RC_TARGET) } }.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val v = s.toString().toDoubleOrNull()?.takeIf { it > 0 }
                        store.card.targets.firstOrNull { it.id == t.id }?.let { store.putTarget(it.copy(measured = v?.let(f::distanceIn))) }
                        draw()
                    }
                })
            })
            add(a.buttons(a.button("Delete Target", Kind.DANGER) { confirmDelete(t) }, a.button("Move") { ask = Ask.MOVE; a.panels.rebuild(Screen.RC_TARGET) }, top = 14))
        }
    }

    private fun details(add: (View) -> Unit, r: ShotMap.Result, s: Solution?) {
        val g = r.geometry
        val lines = buildList {
            add(String.format(Locale.US, "True bearing %03.0f° · declination %.1f° %s", g.bearing, abs(r.declination), if (r.declination >= 0) "E" else "W"))
            Utm.convergence(r.shooterLat, r.shooterLon).let { add(String.format(Locale.US, "Grid convergence %.1f° %s", abs(it), if (it >= 0) "E" else "W")) }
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
        var t = store.addTarget(p.first, p.second)
        if (spotName.isNotBlank()) t = t.copy(name = spotName.trim().take(30)).also(store::putTarget)
        spotName = ""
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
        /** The length of the equator, metres: the width of the map at zoom 0. */
        private const val EQUATOR = 40_075_016.686
        const val SOURCE = "fm-card"
        private const val DOTS = "fm-card-dots"
        private const val OTHER_OP = "fm-card-other-op"
        /** The observation position of a card not in use. */
        private const val OTHER_COLOR = "#6b7280"
        /** The id of the tapped spot that is not a target yet. */
        private const val SPOT = "spot"
        /** A phone that moved this far measures the card again, metres: more than a GPS position wanders at rest. */
        private const val MOVED = 10.0
        /** A sector wider than this, degrees, has the rings' distances up its middle, not along its left limit. */
        private const val WIDE = 140.0
        /** Weather older than this is marked on the card, ms: 3 hours. */
        private const val WEATHER_OLD = 3 * 3600_000L
        /** A target's dot on the map: its radius, dp. Small, to cover little of the map; the number still reads. */
        private const val DOT = 8f
        private const val SPOT_COLOR = "#5b5f66"
        private const val BLOCKED = "#b36b00"
    }
}
