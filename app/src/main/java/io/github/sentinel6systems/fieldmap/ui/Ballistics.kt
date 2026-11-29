package io.github.sentinel6systems.fieldmap.ui

import android.content.Context
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.ballistics.AngleUnit
import io.github.sentinel6systems.fieldmap.ballistics.BallisticsStore
import io.github.sentinel6systems.fieldmap.ballistics.BcStandard
import io.github.sentinel6systems.fieldmap.ballistics.Calculator
import io.github.sentinel6systems.fieldmap.ballistics.Conditions
import io.github.sentinel6systems.fieldmap.ballistics.CorrectionUnits
import io.github.sentinel6systems.fieldmap.ballistics.Dial
import io.github.sentinel6systems.fieldmap.ballistics.DragModel
import io.github.sentinel6systems.fieldmap.ballistics.FocalPlane
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.ReticleDrawing
import io.github.sentinel6systems.fieldmap.ballistics.ReticlePacks
import io.github.sentinel6systems.fieldmap.ballistics.ReticleStore
import io.github.sentinel6systems.fieldmap.ballistics.ReticleUnits
import io.github.sentinel6systems.fieldmap.ballistics.LoadProfile
import io.github.sentinel6systems.fieldmap.ballistics.Presets
import io.github.sentinel6systems.fieldmap.ballistics.DropTable
import io.github.sentinel6systems.fieldmap.ballistics.RifleProfile
import io.github.sentinel6systems.fieldmap.ballistics.Tilt
import io.github.sentinel6systems.fieldmap.ballistics.Solution
import io.github.sentinel6systems.fieldmap.ballistics.Units
import io.github.sentinel6systems.fieldmap.ballistics.Warning
import androidx.lifecycle.lifecycleScope
import io.github.sentinel6systems.fieldmap.offline.Box
import io.github.sentinel6systems.fieldmap.offline.SavedArea
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The bar's Ballistics: the calculator (a range in, the correction out), its Drop Table, and Rifle and Load.
 * Shown only when Settings > Ballistics is on. The numbers come from the ballistics package.
 */
class BallisticsUi(private val a: MainActivity) {
    val store = BallisticsStore(File(a.filesDir, "ballistics.json"))
    internal val f get() = Format(store.settings.metric)

    // The rifle or load being edited (a copy until Save), and whether the first-use setup is running.
    private var rifleDraft: RifleProfile? = null
    private var loadDraft: LoadProfile? = null
    private var setup = false
    private var readout: LinearLayout? = null
    private var details: LinearLayout? = null
    // The calculator's screen: which rows are open.
    private var windOpen = false
    private var angleOpen = false
    private var detailsOpen = false
    private var advancedOpen = false

    /** The terrain between two places, for the range card: heights, the shot angle, the line of sight. */
    val shot = ShotMap(a)

    /**
     * The elevation tiles of every downloaded Offline Area, so that the shot's terrain works without a
     * connection there. Only what is missing is fetched; nothing happens without the server.
     */
    fun syncAreas() {
        val base = a.prefs.server ?: return
        if (!a.reachable) return
        val areas = a.areas.list.filter { it.complete && it.bounds != null }
        a.lifecycleScope.launch {
            for (area in areas) {
                val b = area.bounds!!
                shot.elevation.saveArea(base, area.created.toString(), Box(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth))
            }
        }
    }

    fun areaDeleted(area: SavedArea) = shot.elevation.dropArea(area.created.toString())

    /** The detail line of the Menu's Ballistics row. */
    fun summary(): String {
        val r = store.rifle ?: return "No rifle set up"
        return r.name + (store.load?.let { " · ${it.name}" } ?: " · No load")
    }

    fun build(screen: Screen, add: (View) -> Unit) {
        readout = null
        details = null
        a.b.panelPinned.removeAllViews()
        a.b.panelPinned.visibility = View.GONE
        // Set Up ends when its steps are left (another page, the bar, Back): later edits are plain edits.
        if (screen !in SETUP_STEPS) setup = false
        when (screen) {
            Screen.BALLISTICS -> menu(add)
            Screen.BAL_SHOOT -> shoot(add)
            Screen.BAL_RIFLES -> rifles(add)
            Screen.BAL_RIFLE -> rifle(add)
            Screen.BAL_LOADS -> loads(add)
            Screen.BAL_LOAD -> load(add)
            Screen.BAL_PRESETS -> presets(add)
            Screen.BAL_ZERO -> zero(add)
            Screen.BAL_CARD -> card(add)
            Screen.BAL_RETICLE -> reticlePanel(add)
            Screen.BAL_MY_RETICLE -> myReticle(add)
            Screen.BAL_PACKS -> packsPanel(add)
            else -> {}
        }
    }

    private fun show(s: Screen) = a.panels.show(s)

    /* ---------- setup ---------- */

    /**
     * Rifle and Load: the first-use Set Up; afterwards Rifles, Loads, Zero and Reticle, the units, and
     * under Advanced what is seldom changed.
     */
    private fun menu(add: (View) -> Unit) {
        val r = store.rifle
        if (r == null) {
            add(a.body("Set up your rifle, its load and its zero. It takes about a minute, and you can change everything later.", top = 12))
            add(a.button("Set Up", Kind.PRIMARY) { setup = true; rifleDraft = RifleProfile(); show(Screen.BAL_RIFLE) }.apply { layoutParams = lp(top = a.dp(14)) })
            return
        }
        val l = store.load
        if (l == null) add(a.body("Add a load for this rifle: the calculator and the range card need one.", muted = true, top = 10))
        add(a.row("Rifles", r.name) { show(Screen.BAL_RIFLES) }.apply { layoutParams = lp(top = a.dp(4)) })
        add(a.row("Loads", l?.name ?: "None") { show(Screen.BAL_LOADS) })
        add(a.row("Zero", "${f.distance(r.zeroRange)} · " + if (r.zeroChecked > 0) "Confirmed ${DateFormat.getDateInstance().format(Date(r.zeroChecked))}" else "Not confirmed") { show(Screen.BAL_ZERO) })
        add(a.row("Reticle", reticles.find(r.reticle)?.second?.name ?: "None") { show(Screen.BAL_RETICLE) })
        settings(add) { a.panels.rebuild(Screen.BALLISTICS); a.rangeCard.changed() }
    }

    /** The line over each step of Set Up: where you are of Rifle, Load and Zero. */
    private fun stepLine(step: Int): View {
        val parts = listOf("1 Rifle", "2 Load", "3 Zero")
        val text = android.text.SpannableStringBuilder()
        parts.forEachIndexed { i, part ->
            if (i > 0) text.append("  ›  ")
            val start = text.length
            text.append(part)
            if (i + 1 == step) text.setSpan(android.text.style.ForegroundColorSpan(a.color(R.color.sig)), start, text.length, 0)
        }
        return a.mono(text, 14f).apply { layoutParams = lp(top = a.dp(10)) }
    }

    /* ---------- rifles ---------- */

    private fun rifles(add: (View) -> Unit) {
        add(a.button("Add Rifle", Kind.PRIMARY) { rifleDraft = RifleProfile(name = "Rifle ${store.rifles.size + 1}"); show(Screen.BAL_RIFLE) }.apply { layoutParams = lp(top = a.dp(12)) })
        for (r in store.rifles) {
            val active = r.id == store.rifle?.id
            add(a.row(r.name, "${f.small(r.sightHeight)} sight · ${f.distance(r.zeroRange)} zero · ${store.loadsOf(r.id).size} loads",
                icon = if (active) R.drawable.ic_check else R.drawable.ic_next) { rifleDraft = r; show(Screen.BAL_RIFLE) })
        }
    }

    private fun rifle(add: (View) -> Unit) {
        val d = rifleDraft ?: store.rifle ?: RifleProfile()
        rifleDraft = d
        val f = f
        fun set(change: (RifleProfile) -> RifleProfile) { rifleDraft = change(rifleDraft!!) }
        if (setup) { add(stepLine(1)); add(a.body("Step 1 of 3: the rifle and scope.", muted = true, top = 6)) }
        add(textInput("Name", d.name) { v -> set { it.copy(name = v.ifBlank { "Rifle" }) } })
        add(numberInput("Sight Height", f.smallUnit, f.smallOut(d.sightHeight), 2, "Center of the bore to center of the scope.") { v -> set { it.copy(sightHeight = f.smallIn(v)) } })
        add(numberInput("Zero Distance", f.distanceUnit, f.distanceOut(d.zeroRange), 0) { v -> if (v > 0) set { it.copy(zeroRange = f.distanceIn(v)) } })
        add(numberInput("Twist Rate (1 Turn In)", f.smallUnit, if (d.twist > 0) f.smallOut(d.twist) else 0.0, 1, "For example 10 for a 1:10 twist. 0 if you don't know it.") { v -> set { it.copy(twist = f.smallIn(v)) } })
        add(choice("Twist Direction", listOf("Right", "Left"), if (d.twistRight) 0 else 1) { i -> set { it.copy(twistRight = i == 0) } })
        add(choice("Turret Units", AngleUnit.entries.map { it.title }, d.turret.ordinal) { i ->
            val u = AngleUnit.entries[i]
            val click = if (u == AngleUnit.MOA) 0.25 else 0.1
            set { it.copy(turret = u, clickElevation = click, clickWindage = click) }
            a.panels.rebuild(Screen.BAL_RIFLE)
        })
        val presets = if (d.turret == AngleUnit.MOA) listOf(0.25, 0.125, 0.5) else listOf(0.1, 0.05, 0.2)
        add(choice("Click Value", presets.map { "${f.field(it, 3)} ${d.turret.title}" }, presets.indexOf(d.clickElevation).takeIf { it >= 0 } ?: -1) { i ->
            set { it.copy(clickElevation = presets[i], clickWindage = presets[i]) }
            a.panels.rebuild(Screen.BAL_RIFLE)
        })
        add(numberInput("Click Value (Elevation)", d.turret.title, d.clickElevation, 3) { v -> if (v > 0) set { it.copy(clickElevation = v) } })
        add(numberInput("Click Value (Windage)", d.turret.title, d.clickWindage, 3) { v -> if (v > 0) set { it.copy(clickWindage = v) } })
        val existing = store.rifles.any { it.id == d.id }
        add(a.buttons(
            *listOfNotNull(a.button(if (setup) "Next" else "Save", Kind.PRIMARY) {
                val r = rifleDraft!!
                store.putRifle(r)
                if (setup || !existing) store.select(r.id)
                if (setup) { loadDraft = LoadProfile(rifleId = r.id); show(Screen.BAL_LOAD) } else { a.toast("Rifle saved."); show(Screen.BAL_RIFLES) }
            },
            if (existing && !setup) a.button("Delete", Kind.DANGER) { store.deleteRifle(d.id); show(Screen.BAL_RIFLES) } else null).toTypedArray(),
            top = 18,
        ))
        if (existing && store.rifle?.id != d.id) add(a.button("Use This Rifle") { store.select(d.id); show(Screen.BALLISTICS) }.apply { layoutParams = lp(top = a.dp(10)) })
    }

    /* ---------- loads ---------- */

    private fun loads(add: (View) -> Unit) {
        val r = store.rifle ?: return
        add(a.buttons(
            a.button("Load Library", Kind.PRIMARY) { show(Screen.BAL_PRESETS) },
            a.button("Custom Load") { loadDraft = LoadProfile(rifleId = r.id, name = "Load ${store.loadsOf(r.id).size + 1}"); show(Screen.BAL_LOAD) },
        ))
        val list = store.loadsOf(r.id)
        if (list.isEmpty()) add(a.body("No loads for ${r.name} yet.", muted = true, top = 12))
        for (l in list) {
            add(a.row(l.name, loadDetail(l),
                icon = if (l.id == store.load?.id) R.drawable.ic_check else R.drawable.ic_next) { loadDraft = l; show(Screen.BAL_LOAD) })
        }
    }

    /** The Load Library: My Loads (yours, kept with Add to My Loads), then the factory loads by cartridge. */
    private fun presets(add: (View) -> Unit) {
        val r = store.rifle ?: return
        add(a.label("My Loads"))
        if (store.library.isEmpty()) add(a.body("None yet. Open a load and press Add to My Loads to keep it here and use it for any rifle.", muted = true, top = 4))
        for (l in store.library.sortedBy { it.name.lowercase() }) add(a.row(l.name, loadDetail(l)) { myLoadOptions(l, r) })
        add(a.label("Factory Loads"))
        add(a.body("Published data. The velocity is from the test barrel named under each load: chronograph your rifle and change it if it differs.", muted = true, top = 4))
        for ((cartridge, list) in Presets.all.groupBy { it.cartridge }) {
            add(a.label(cartridge))
            for (p in list) add(a.row(p.title, "${f.field(p.weightGr, 0)} gr · ${p.drag.name} ${String.format("%.3f", p.bc)} · ${f.velocity(p.muzzleVelocity)}") {
                loadDraft = p.toLoad(r.id)
                show(Screen.BAL_LOAD)
            })
        }
    }

    private fun loadDetail(l: LoadProfile) = "${f.field(l.weight / Units.GRAIN, 1)} gr · ${l.drag.name} ${String.format("%.3f", l.bc)} · ${f.velocity(l.muzzleVelocity)}"

    /** A load of My Loads: use a copy of it for this rifle, or remove it from My Loads (the rifles' copies stay). */
    private fun myLoadOptions(l: LoadProfile, r: RifleProfile) {
        androidx.appcompat.app.AlertDialog.Builder(a)
            .setTitle(l.name)
            .setItems(arrayOf("Use for ${r.name}", "Remove from My Loads")) { _, i ->
                if (i == 0) { loadDraft = l.copy(id = LoadProfile().id, rifleId = r.id); show(Screen.BAL_LOAD) }
                else androidx.appcompat.app.AlertDialog.Builder(a)
                    .setTitle("Remove from My Loads?")
                    .setMessage("${l.name} goes from My Loads. Rifles that use it keep their own copy.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ -> store.forgetLoad(l.id); a.panels.rebuild(Screen.BAL_PRESETS) }
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun load(add: (View) -> Unit) {
        val d = loadDraft ?: store.load ?: return
        loadDraft = d
        val f = f
        fun set(change: (LoadProfile) -> LoadProfile) { loadDraft = change(loadDraft!!) }
        if (setup) {
            add(stepLine(2))
            add(a.body("Step 2 of 3: the load. Pick one from the Load Library (factory loads and My Loads), or type yours below.", muted = true, top = 8))
            add(a.button("Load Library", Kind.PRIMARY) { show(Screen.BAL_PRESETS) }.apply { layoutParams = lp(top = a.dp(10)) })
        }
        add(textInput("Name", d.name) { v -> set { it.copy(name = v.ifBlank { "Load" }) } })
        add(numberInput("Bullet Weight", "gr", d.weight / Units.GRAIN, 1) { v -> if (v > 0) set { it.copy(weight = v * Units.GRAIN) } })
        add(numberInput("Ballistic Coefficient (BC)", "", d.bc, 3) { v -> if (v > 0) set { it.copy(bc = v) } })
        add(choice("Drag Model", DragModel.entries.map { it.name }, d.drag.ordinal) { i -> set { it.copy(drag = DragModel.entries[i]) } })
        add(numberInput("Muzzle Velocity", f.velocityUnit, f.velocityOut(d.muzzleVelocity), 0, "From the box, or better from a chronograph.") { v -> if (v > 0) set { it.copy(muzzleVelocity = f.velocityIn(v)) } })
        add(numberInput("Bullet Diameter", f.smallUnit, f.smallOut(d.diameter), 3) { v -> set { it.copy(diameter = f.smallIn(v)) } })
        add(numberInput("Bullet Length", f.smallUnit, f.smallOut(d.length), 3, "Optional: needed for spin drift. 0 if you don't know it.") { v -> set { it.copy(length = f.smallIn(v)) } })
        add(numberInput("Minimum Energy", f.energyUnit, f.energyOut(d.minEnergy), 0, "Optional warning, for example 1,000 ft-lb for elk. 0 = none.") { v -> set { it.copy(minEnergy = f.energyIn(v)) } })
        add(numberInput("Minimum Velocity", f.velocityUnit, f.velocityOut(d.minVelocity), 0, "Optional warning, for example the bullet's minimum expansion velocity. 0 = none.") { v -> set { it.copy(minVelocity = f.velocityIn(v)) } })
        add(numberInput("Kill Zone", f.smallUnit, f.smallOut(d.killZone), 1, "Size of the vital zone, for the maximum point-blank range.") { v -> if (v > 0) set { it.copy(killZone = f.smallIn(v)) } })
        add(a.label("Advanced"))
        add(choice("BC Atmosphere", listOf("ICAO", "Army Std. Metro"), d.bcStandard.ordinal) { i -> set { it.copy(bcStandard = BcStandard.entries[i]) } })
        add(numberInput("Velocity Temperature", f.temperatureUnit, f.temperatureOut(d.velocityTemperature), 0, "The temperature the muzzle velocity was measured at.") { v -> set { it.copy(velocityTemperature = f.temperatureIn(v)) } })
        val perDegree = if (store.settings.metric) 1.0 else Units.FPS * 9 / 5
        add(numberInput("Temperature Sensitivity", if (store.settings.metric) "m/s per °C" else "fps per °F", d.temperatureSensitivity / perDegree, 2, "How much the velocity changes with temperature. 0 = off.") { v -> set { it.copy(temperatureSensitivity = v * perDegree) } })
        if (d.source.isNotEmpty()) add(a.body("Source: ${d.source}", muted = true, top = 12))
        val existing = store.loads.any { it.id == d.id }
        add(a.buttons(
            *listOfNotNull(a.button(if (setup) "Next" else "Save", Kind.PRIMARY) {
                val l = loadDraft!!
                store.putLoad(l)
                store.select(l.rifleId, l.id)
                if (setup) show(Screen.BAL_ZERO) else { a.toast("Load saved."); show(Screen.BAL_LOADS) }
            },
            if (existing && !setup) a.button("Delete", Kind.DANGER) { store.deleteLoad(d.id); show(Screen.BAL_LOADS) } else null).toTypedArray(),
            top = 18,
        ))
        // My Loads: a copy of the load as typed here, for any rifle; one of the same name is replaced.
        val kept = store.library.any { it.name == d.name }
        add(a.button(if (kept) "Update in My Loads" else "Add to My Loads") {
            val l = loadDraft!!
            store.keepLoad(l)
            a.toast("${l.name} is in My Loads.")
            a.panels.rebuild(Screen.BAL_LOAD)
        }.apply { layoutParams = lp(top = a.dp(10)) })
    }

    /* ---------- zero ---------- */

    private fun zero(add: (View) -> Unit) {
        val r = store.rifle ?: return
        val l = store.load ?: return
        val f = f
        if (setup) add(stepLine(3))
        if (setup) add(a.body("Step 3 of 3: check the zero. Shoot a group at the zero distance; if it hits where you aim, press Confirm Zero.", muted = true, top = 8))
        add(a.body("${r.name} · ${l.name}", top = 8))
        add(numberInput("Zero Distance", f.distanceUnit, f.distanceOut(r.zeroRange), 0) { v ->
            if (v > 0) { store.putRifle(store.rifle!!.copy(zeroRange = f.distanceIn(v))); fillZero() }
        })
        add(a.label("Zero Conditions"))
        val standard = r.zeroAir == io.github.sentinel6systems.fieldmap.ballistics.Atmosphere.ICAO
        add(a.body(if (standard) "Standard air (59 °F, 29.92 inHg)." else "${f.temperature(r.zeroAir.temperature)}, ${f.pressure(r.zeroAir.pressure)} station pressure.", muted = true))
        add(a.buttons(
            a.button("Standard") { store.putRifle(store.rifle!!.copy(zeroAir = io.github.sentinel6systems.fieldmap.ballistics.Atmosphere.ICAO)); a.panels.rebuild(Screen.BAL_ZERO) },
            a.button("Use Current Conditions") { store.putRifle(store.rifle!!.copy(zeroAir = store.conditions.atmosphere)); a.panels.rebuild(Screen.BAL_ZERO) },
        ))
        add(a.label("Zero Offset"))
        add(numberInput("Hits High at Zero", f.smallUnit, f.smallOut(r.zeroUp), 1, "Only for a rifle zeroed on purpose off center. Negative = low.") { v -> store.putRifle(store.rifle!!.copy(zeroUp = f.smallIn(v))); fillZero() })
        add(numberInput("Hits Right at Zero", f.smallUnit, f.smallOut(r.zeroRight), 1, "Negative = left.") { v -> store.putRifle(store.rifle!!.copy(zeroRight = f.smallIn(v))); fillZero() })
        add(a.label("Zero Check"))
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        readout = box
        add(box)
        fillZero()
        add(a.button(if (setup) "Confirm Zero and Start" else "Confirm Zero", Kind.PRIMARY) {
            store.putRifle(store.rifle!!.copy(zeroChecked = System.currentTimeMillis()))
            if (setup) { setup = false; show(Screen.BAL_SHOOT) } else { a.toast("Zero confirmed."); show(Screen.BALLISTICS) }
        }.apply { layoutParams = lp(top = a.dp(16)) })
    }

    private fun fillZero() {
        val box = readout ?: return
        box.removeAllViews()
        val r = store.rifle ?: return
        val l = store.load ?: return
        val f = f
        val steps = if (f.metric) listOf(25.0, 50.0, 100.0, 150.0, 200.0, 250.0, 300.0) else listOf(25.0, 50.0, 100.0, 150.0, 200.0, 250.0, 300.0).map { it * Units.YARD }
        val z = Calculator.zero(r, l, steps)
        if (z == null) { box.addView(a.body("This rifle and load cannot reach the zero distance. Check the numbers.", top = 4).apply { setTextColor(a.color(R.color.warn)) }); return }
        val text = StringBuilder()
        // Rounded first, so that a hair below zero shows as 0.0 and not as -0.0.
        for (p in z.path) text.append(String.format("%6s  %+7.1f %s\n", f.field(f.distanceOut(p.range), 0), Math.round(f.smallOut(p.drop) * 10) / 10.0 + 0.0, f.smallUnit))
        box.addView(a.mono(text.toString().trimEnd(), 15f, muted = false))
        box.addView(a.body("Above (+) or below (−) the line of sight, in the zero conditions.", muted = true, top = 4))
        val pb = z.pointBlank
        val best = z.bestPointBlank
        box.addView(a.label("Maximum Point-Blank Range"))
        box.addView(a.body("${f.distance(pb.range)} for a ${f.small(l.killZone)} kill zone with this zero.", top = 0))
        box.addView(a.body("Best: ${f.distance(best.range)} with a ${best.farZero?.let { f.distance(it) } ?: "—"} zero (${f.small(best.peak)} high at the top).", muted = true, top = 4))
    }

    /* ---------- shoot ---------- */

    /**
     * The calculator, one screen: the correction on top (it stays in view), the rifle and load, the
     * range on a number pad of its own (no keyboard; the answer follows every key), the wind, the shot
     * angle and the weather as one row each, the details closed until asked for, then Drop Table and
     * Rifle and Load. Before a rifle and load exist: Set Up.
     */
    private fun shoot(add: (View) -> Unit) {
        val r = store.rifle
        val l = store.load
        if (r == null || l == null) return menu(add)
        val f = f
        a.b.panelPinned.visibility = View.VISIBLE
        readout = a.b.panelPinned
        val c = store.conditions
        fun set(change: (Conditions) -> Conditions) { store.setConditions(change(store.conditions)); fillShoot() }
        /** A row's own change: the row shows it, so the panel is drawn again. */
        fun change(change: (Conditions) -> Conditions) { store.setConditions(change(store.conditions)); a.panels.rebuild(Screen.BAL_SHOOT) }

        add(a.row("${r.name} · ${l.name}", null) { chooseRifleLoad() })
        // The range: a number field with the phone's own keyboard; the correction follows each digit.
        add(a.label("Range (${f.distanceUnit})"))
        add(a.field("For example 450", if (c.range > 0) f.field(f.distanceOut(c.range), 0) else "", max = 5) { a.panels.hideKeyboard() }.apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = set { it.copy(range = f.distanceIn((s.toString().toDoubleOrNull() ?: 0.0).coerceIn(0.0, 9999.0))) }
            })
        })

        // The wind: its speed, and where it comes from on the clock (12 from the target, 3 from the right).
        val clock = (Math.round(c.windClock).toInt() + 11) % 12 + 1
        add(a.row("Wind", if (c.windSpeed <= 0) "None" else "${f.speed(c.windSpeed)} from $clock o'clock", icon = if (windOpen) null else R.drawable.ic_next) {
            windOpen = !windOpen; a.panels.rebuild(Screen.BAL_SHOOT)
        }.apply { layoutParams = lp(top = a.dp(8)) })
        if (windOpen) {
            val step = f.speedIn(1.0)
            add(a.buttons(
                a.button("−") { change { it.copy(windSpeed = (it.windSpeed - step).coerceAtLeast(0.0)) } }.apply { contentDescription = "Less Wind"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f) },
                a.button("+") { change { it.copy(windSpeed = it.windSpeed + step) } }.apply { contentDescription = "More Wind"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f) },
                a.button("No Wind") { change { it.copy(windSpeed = 0.0) } },
                top = 6,
            ))
            add(a.body("From, on the clock: 12 is from the target, 3 from the right, 9 from the left.", muted = true, top = 8).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) })
            for (six in (1..12).chunked(6)) add(a.buttons(*six.map { h ->
                a.button("$h") { change { it.copy(windClock = h % 12.0) } }.apply { isSelected = h == clock; setPadding(0, 0, 0, 0) }
            }.toTypedArray(), top = 6))
        }
        // The shot angle: level until set, up or down a degree at a time.
        val degrees = Math.round(c.lookAngle / Units.DEGREE).toInt()
        add(a.row("Shot Angle", if (degrees == 0) "Level" else "${abs(degrees)}° ${if (degrees > 0) "up" else "down"}", icon = if (angleOpen) null else R.drawable.ic_next) {
            angleOpen = !angleOpen; a.panels.rebuild(Screen.BAL_SHOOT)
        })
        if (angleOpen) {
            add(a.buttons(
                a.button("Down") { change { it.copy(lookAngle = ((degrees - 1).coerceAtLeast(-60)) * Units.DEGREE) } },
                a.button("Up") { change { it.copy(lookAngle = ((degrees + 1).coerceAtMost(60)) * Units.DEGREE) } },
                a.button("Level") { change { it.copy(lookAngle = 0.0) } },
                top = 6,
            ))
            add(a.button("Use Phone Tilt") { tiltDialog() }.apply { layoutParams = lp(top = a.dp(6)) })
        }
        add(a.row("Weather", weatherText(c)) { weatherDialog() })
        // What the solution says besides the correction: drop, drift, velocity, the wind bracket, warnings, the hold.
        add(a.row(if (detailsOpen) "Hide Details" else "Details", null, icon = if (detailsOpen) null else R.drawable.ic_next) { detailsOpen = !detailsOpen; a.panels.rebuild(Screen.BAL_SHOOT) })
        details = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }.also(add)
        add(a.buttons(a.button("Drop Table") { show(Screen.BAL_CARD) }, a.button("Rifle and Load") { show(Screen.BALLISTICS) }, top = 14))
        fillShoot()
    }

    /**
     * Update Weather, for the calculator and the range card: the air temperature (the phone has no
     * thermometer for it), and the pressure from the phone's barometer.
     */
    internal fun weatherDialog() {
        val c = store.conditions
        val barometer = barometer()
        val field = a.field("Temperature", f.field(f.temperatureOut(c.temperature), 0)).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        androidx.appcompat.app.AlertDialog.Builder(a)
            .setTitle("Update Weather")
            .setMessage("Air temperature in ${f.temperatureUnit}. " + if (barometer != null) "The pressure is read from the phone's barometer."
                else "This phone has no barometer: set the pressure under Ballistics › Rifle and Load › Advanced.")
            .setView(android.widget.FrameLayout(a).apply { setPadding(a.dp(20), a.dp(4), a.dp(20), 0); addView(field) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Update") { _, _ ->
                Format.parse(field.text.toString())?.let { store.setConditions(store.conditions.copy(temperature = f.temperatureIn(it))) }
                a.panels.rebuild(Screen.BAL_SHOOT)
                a.rangeCard.weatherUpdated()
                barometer?.invoke()
            }
            .show()
    }

    /**
     * Use Phone Tilt: the shot angle from the phone laid along the barrel, top toward the target. The angle
     * shows as it is read; Use takes it, to the whole degree. The sensor runs only while the dialog is open.
     */
    private fun tiltDialog() {
        val sensors = a.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) { a.toast("This phone has no tilt sensor."); return }
        val average = Tilt.Average()
        var degrees: Int? = null
        val readout = big("—", size = 34f).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(8), 0, a.dp(4)) }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                average.add(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
                val d = average.angle?.let { Math.round(it / Units.DEGREE).toInt().coerceIn(-60, 60) } ?: return
                degrees = d
                readout.text = if (d == 0) "Level" else "${abs(d)}° ${if (d > 0) "up" else "down"}"
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        androidx.appcompat.app.AlertDialog.Builder(a)
            .setTitle("Use Phone Tilt")
            .setMessage("Lay the phone on the rifle along the barrel, its top toward the target, and hold it still.")
            .setView(readout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Use") { _, _ ->
                degrees?.let { d -> store.setConditions(store.conditions.copy(lookAngle = d * Units.DEGREE)); a.panels.rebuild(Screen.BAL_SHOOT) }
            }
            .setOnDismissListener { sensors.unregisterListener(listener) }
            .show()
    }

    /** The weather in one line: "59 °F · 29.92 inHg Station · 50 %". */
    private fun weatherText(c: Conditions) =
        "${f.temperature(c.temperature)} · ${f.pressure(c.pressure)} ${if (c.seaLevel) "Sea Level" else "Station"} · ${(c.humidity * 100).roundToInt()} %"

    /** Another rifle and load, from all the loads of all the rifles; or Setup to add one. */
    internal fun chooseRifleLoad() {
        val pairs = store.rifles.flatMap { r -> store.loadsOf(r.id).map { r to it } }
        androidx.appcompat.app.AlertDialog.Builder(a)
            .setTitle("Rifle and Load")
            .setSingleChoiceItems(pairs.map { "${it.first.name} · ${it.second.name}" }.toTypedArray(),
                pairs.indexOfFirst { it.first.id == store.rifle?.id && it.second.id == store.load?.id }) { dialog, i ->
                dialog.dismiss()
                store.select(pairs[i].first.id, pairs[i].second.id)
                a.panels.rebuild(Screen.BAL_SHOOT)
                a.rangeCard.changed()
            }
            .setNeutralButton("Setup") { _, _ -> show(Screen.BALLISTICS) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** The phone's barometer, read once: the station pressure for the calculator and the range card. Null: the phone has none. */
    internal fun barometer(): (() -> Unit)? {
        val sensors = a.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return null
        return { readBarometer(sensors, sensor) }
    }

    private fun readBarometer(sensors: SensorManager, sensor: Sensor) {
        sensors.registerListener(object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                sensors.unregisterListener(this)
                store.setConditions(store.conditions.copy(pressure = e.values[0] * Units.HPA, seaLevel = false))
                a.toast("Station pressure from the phone: ${f.pressure(e.values[0] * Units.HPA)}")
                a.panels.rebuild(Screen.BAL_SHOOT)
                a.panels.rebuild(Screen.BALLISTICS)
                a.rangeCard.weatherUpdated()
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun fillShoot() {
        val c = store.conditions
        val f = f
        val box = readout ?: return
        val more = details ?: return
        box.removeAllViews()
        more.removeAllViews()
        val r = store.rifle ?: return
        val l = store.load ?: return
        if (c.range <= 0) { box.addView(big("Enter the range", R.color.muted, 22f)); return }
        val s = Calculator.solve(r, l, c, store.settings)
        if (s == null) {
            box.addView(big("Out of Range", R.color.warn, 26f))
            if (detailsOpen) more.addView(a.body("The bullet does not reach ${f.distance(c.range)}, or an input is not possible. Check the rifle and the load.", muted = true, top = 8))
            return
        }
        box.addView(correction(Format.up(s.elevation.radians), angle(s.elevation, r.turret), clicks(s.elevation, r.turret, r.clickElevation)))
        box.addView(correction(Format.right(s.windage.radians), angle(s.windage, r.turret), clicks(s.windage, r.turret, r.clickWindage)))
        other(r.turret)?.let { o ->
            box.addView(a.mono("${f.angle(s.elevation.radians, o)} ${Format.up(s.elevation.radians)} · ${f.angle(s.windage.radians, o)} ${Format.right(s.windage.radians)}", 14f, muted = false))
        }
        if (!detailsOpen) return
        val p = s.point
        more.addView(a.mono("Drop ${f.small(abs(p.drop))} · Drift ${f.small(abs(p.windage))}\n${f.velocity(p.velocity)} · ${f.energy(p.energy)} · ${f.time(p.time)}" +
            if (abs(p.spinDrift) > 0) " · Spin ${f.small(abs(p.spinDrift))}" else "", 13f).apply { setPadding(0, a.dp(8), 0, 0) })
        more.addView(a.mono("Wind Bracket (full value)\n" + s.bracket.joinToString(" · ") { (w, d) -> "${f.speed(w)} ${f.angle(d.radians, r.turret)}" }, 13f, muted = false)
            .apply { setPadding(0, a.dp(6), 0, 0) })
        s.lead?.let { more.addView(a.mono("Lead ${f.small(it.radians * c.range)} · ${f.angle(it.radians, r.turret)}", 13f)) }
        for (w in s.warnings) more.addView(if (w == Warning.NoSpinDrift) a.body(text(w), muted = true, top = 6) else warning(text(w)))
        if (reticles.find(r.reticle) != null) more.addView(reticleBlock(r, s, 230))
    }

    /** "UP 4.3 MOA  17 Clicks" on one line: the angle large, the clicks smaller. */
    internal fun correction(direction: String, angle: String, clicks: String) = TextView(a).apply {
        val head = "$direction $angle"
        text = android.text.SpannableString("$head   $clicks").apply {
            setSpan(android.text.style.RelativeSizeSpan(0.62f), head.length, length, 0)
        }
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        setTextColor(a.color(R.color.ink))
        maxLines = 1
        layoutParams = lp(top = a.dp(2))
        // On a narrow panel the clicks stay on the line: the type gets smaller.
        fitWidth(18f)
    }

    internal fun other(u: AngleUnit): AngleUnit? = when (store.settings.correction) {
        CorrectionUnits.BOTH -> if (u == AngleUnit.MOA) AngleUnit.MIL else AngleUnit.MOA
        else -> null
    }

    /** The correction in the chosen units; with both, the turret's first. */
    internal fun angle(d: Dial, u: AngleUnit): String =
        f.angle(d.radians, when (store.settings.correction) { CorrectionUnits.MOA -> AngleUnit.MOA; CorrectionUnits.MIL -> AngleUnit.MIL; else -> u })

    internal fun clicks(d: Dial, u: AngleUnit, click: Double): String {
        val n = abs(d.clicks(click, u))
        return "$n Click${if (n == 1) "" else "s"}"
    }

    internal fun text(w: Warning): String = when (w) {
        is Warning.BelowEnergy -> "Below the minimum energy (${f.energy(w.min)})."
        is Warning.BelowVelocity -> "Below the minimum velocity (${f.velocity(w.min)})."
        Warning.Transonic -> "The bullet is near the speed of sound here: the solution is less reliable."
        is Warning.Unstable -> "The bullet is not stable with this twist (SG ${f.field(w.sg, 2)})."
        is Warning.Marginal -> "The bullet is only marginally stable (SG ${f.field(w.sg, 2)})."
        Warning.NoSpinDrift -> "Spin drift not included: enter the bullet's length and the twist rate."
    }

    /* ---------- drop table ---------- */

    private fun card(add: (View) -> Unit) {
        val r = store.rifle ?: return
        val l = store.load ?: return
        val f = f
        val s = store.settings
        fun set(change: (io.github.sentinel6systems.fieldmap.ballistics.BallisticsSettings) -> io.github.sentinel6systems.fieldmap.ballistics.BallisticsSettings) { store.setSettings(change(store.settings)); fillCard() }
        add(a.body("${r.name} · ${l.name} · in the calculator's weather and shot angle.", muted = true, top = 8))
        add(numberInput("Start", f.distanceUnit, f.distanceOut(s.cardStart), 0) { v -> if (v > 0) set { it.copy(cardStart = f.distanceIn(v)) } })
        add(numberInput("End", f.distanceUnit, f.distanceOut(s.cardEnd), 0) { v -> if (v > 0) set { it.copy(cardEnd = f.distanceIn(v)) } })
        add(choice("Step", listOf(25.0, 50.0, 100.0).map { "${f.field(it, 0)} ${f.distanceUnit}" }, listOf(25.0, 50.0, 100.0).indexOfFirst { abs(f.distanceIn(it) - s.cardStep) < 0.01 }) { i ->
            set { it.copy(cardStep = f.distanceIn(listOf(25.0, 50.0, 100.0)[i])) }
            a.panels.rebuild(Screen.BAL_CARD)
        })
        add(numberInput("Wind", f.speedUnit, f.speedOut(s.cardWind), 0, "Full value (from 3 or 9 o'clock).") { v -> if (v >= 0) set { it.copy(cardWind = f.speedIn(v)) } })
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        readout = box
        add(HorizontalScrollView(a).apply { addView(box); layoutParams = lp(top = a.dp(12)) })
        fillCard()
        add(a.buttons(
            a.button(if (f.metric) "Export PDF (A4)" else "Export PDF (Letter)", Kind.PRIMARY) { exportCard(card = false) },
            a.button("Export 3×5 Card") { exportCard(card = true) },
            top = 16,
        ))
    }

    private fun fillCard() {
        val box = readout ?: return
        box.removeAllViews()
        val r = store.rifle ?: return
        val l = store.load ?: return
        val rows = Calculator.card(r, l, store.conditions, store.settings)
        val lines = DropTable.table(rows, r, l, store.settings)
        // Four columns in large type; with MOA and MIL side by side, six in smaller type.
        box.addView(a.mono(lines.joinToString("\n"), if (lines[0].length <= 30) 17f else 14f, muted = false))
        if (rows.isEmpty()) box.addView(a.body("No rows: check the start, end and the load.", muted = true))
    }

    private fun exportCard(card: Boolean) {
        val r = store.rifle ?: return
        val l = store.load ?: return
        val rows = Calculator.card(r, l, store.conditions, store.settings)
        a.pdfWriter = { out -> DropTablePdf.write(out, rows, r, l, store.conditions, store.settings, card) }
        a.savePdf.launch("Drop Table ${r.name} ${l.name}.pdf".replace(Regex("[\\\\/:*?\"<>|]"), " "))
    }

    /* ---------- reticles ---------- */

    val reticles by lazy { ReticleStore(File(a.filesDir, "reticles")) }
    private var packMessage: String? = null

    /**
     * The rifle's reticle with the hold for a solution marked, what the hold reads on the reticle's marks, and
     * for a second-focal-plane scope the magnification it is set to.
     */
    private fun reticleBlock(rifle: RifleProfile, s: Solution?, sizeDp: Int): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val (pack, r) = reticles.find(rifle.reticle) ?: return@apply
        val view = ReticleView(a)
        val ok = view.set(r, reticles.svg(pack, r))
        addView(view, lp(a.dp(sizeDp), a.dp(sizeDp), top = a.dp(10)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val info = a.mono("", 14f, muted = false).apply { setPadding(0, a.dp(6), 0, 0) }
        addView(info)
        if (!ok) { info.text = "This reticle's drawing cannot be shown."; return@apply }
        fun fill(mag: Double?) {
            val lines = ArrayList<String>()
            val h = s?.let { ReticlePacks.hold(r, it.windage.radians, it.elevation.radians, mag) }
            view.hold = h
            val u = r.units.name
            if (s != null && h != null) {
                lines += String.format("Hold %.2f %s %s · %.2f %s %s", abs(h.marksDown), u, if (h.marksDown >= 0) "low" else "high",
                    abs(h.marksRight), u, if (h.marksRight <= 0) "left" else "right")
                lines += "(the marked point on the target)"
            }
            if (r.sfp && mag != null) lines += String.format("At %.1fx one %s mark = %.2f %s", mag, u, ReticlePacks.subtension(r, mag), u)
            info.text = lines.joinToString("\n")
            post { if (view.beyond) info.text = info.text.toString() + "\nHold beyond reticle: dial." }
        }
        if (r.units == ReticleUnits.UNKNOWN) addView(warning("Reticle Units Unknown: no hold shown. The reticle's scale unit (MIL or MOA) is not known, so a hold could be off by a factor of about 3.4. Dial the correction instead."))
        if (r.focalPlane == FocalPlane.UNKNOWN) addView(a.body("Focal Plane Unknown: holds assume FFP. On an SFP scope they are valid only at the calibrated magnification.", muted = true, top = 4))
        if (r.sfp) {
            val (lo, hi) = r.magRange ?: (1.0 to 25.0)
            val mag = (rifle.magnification.takeIf { it > 0 } ?: r.calibratedMag!!).coerceIn(lo, hi)
            val steps = ((hi - lo) * 2).toInt()
            val label = a.mono(String.format("Magnification %.1fx (calibrated %.0fx)", mag, r.calibratedMag), 14f, muted = false).apply { setPadding(0, a.dp(8), 0, 0) }
            addView(label)
            addView(android.widget.SeekBar(a).apply {
                max = steps
                progress = ((mag - lo) * 2).toInt()
                minimumHeight = a.dp(48)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                        val m = lo + p / 2.0
                        label.text = String.format("Magnification %.1fx (calibrated %.0fx)", m, r.calibratedMag)
                        fill(m)
                    }
                    override fun onStartTrackingTouch(bar: android.widget.SeekBar) {}
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar) { store.rifle?.let { store.putRifle(it.copy(magnification = lo + bar.progress / 2.0)) } }
                })
            }, lp())
            fill(mag)
        } else fill(null)
        if (r.note.isNotEmpty()) addView(a.body(r.note, muted = true, top = 6).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) })
    }

    private fun reticlePanel(add: (View) -> Unit) {
        val rifle = store.rifle ?: return
        val l = store.load
        val chosen = reticles.find(rifle.reticle)
        if (chosen != null) {
            val (pack, r) = chosen
            add(a.body(r.name + if (r.maker.isNotEmpty()) " · ${r.maker}" else "", top = 10))
            add(a.mono("${pack.name} · ${if (r.units == ReticleUnits.UNKNOWN) "Units Unknown" else r.units.name} · ${when (r.focalPlane) { FocalPlane.FFP -> "FFP"; FocalPlane.SFP -> "SFP"; FocalPlane.UNKNOWN -> "Focal Plane Unknown" }}" +
                (r.calibratedMag?.let { String.format(" · calibrated %.0fx", it) } ?: ""), 13f))
            val s = l?.let { Calculator.solve(rifle, it, store.conditions, store.settings) }
            add(reticleBlock(rifle, s, 280))
            if (s != null) add(a.body("Hold for the calculator's range: ${f.distance(store.conditions.range)}.", muted = true, top = 4))
            add(a.button("No Reticle") { store.putRifle(rifle.copy(reticle = "")); a.panels.rebuild(Screen.BAL_RETICLE) }.apply { layoutParams = lp(top = a.dp(10)) })
        } else add(a.body("Select your scope's reticle. The calculator's Details then show where to hold for each shot.", muted = true, top = 10))
        add(a.buttons(a.button("My Reticle") { show(Screen.BAL_MY_RETICLE) }, a.button("Reticle Packs") { show(Screen.BAL_PACKS) }))
        for (pack in reticles.packs()) {
            if (pack.contents.reticles.isEmpty()) continue
            add(a.label(pack.name))
            for (r in pack.contents.reticles) {
                val ref = "${pack.dir}/${r.id}"
                val detail = listOf(r.maker, r.units.name.replace("UNKNOWN", "units unknown"),
                    when (r.focalPlane) { FocalPlane.FFP -> "FFP"; FocalPlane.SFP -> "SFP"; FocalPlane.UNKNOWN -> "focal plane unknown" }).filter { it.isNotEmpty() }.joinToString(" · ")
                add(a.row(r.name, detail, icon = if (ref == rifle.reticle) R.drawable.ic_check else null) {
                    store.putRifle(store.rifle!!.copy(reticle = ref, magnification = 0.0))
                    show(Screen.BAL_RETICLE)            // from the top: the chosen reticle is shown there
                })
            }
        }
    }

    // My Reticle: the person's own reticle from the spacing in their scope's manual.
    private var mine = ReticleDrawing.Spec(ReticleUnits.MIL, 10.0, 10.0, 10.0, main = 1.0, minor = 0.5, numberEvery = 2)
    private var mineName = "My Reticle"
    private var mineFocal = FocalPlane.FFP
    private var mineMag = 10.0

    private fun myReticle(add: (View) -> Unit) {
        add(a.body("Enter the spacing from your scope's manual. The app draws the reticle and shows holds on it.", muted = true, top = 8))
        val preview = ReticleView(a)
        fun redraw() {
            val (r, text) = ReticleDrawing.entry("preview", mineName, mine, mineFocal, if (mineFocal == FocalPlane.SFP) mineMag else null)
            preview.set(r, text)
        }
        add(preview.apply { layoutParams = lp(a.dp(240), a.dp(240), top = a.dp(10)).apply { gravity = Gravity.CENTER_HORIZONTAL } })
        redraw()
        fun set(change: () -> Unit) { change(); redraw() }
        add(textInput("Name", mineName) { mineName = it.ifBlank { "My Reticle" } })
        add(choice("Units", listOf("MIL", "MOA"), if (mine.units == ReticleUnits.MIL) 0 else 1) { i ->
            mine = if (i == 0) ReticleDrawing.Spec(ReticleUnits.MIL, 10.0, 10.0, 10.0, main = 1.0, minor = 0.5, numberEvery = 2)
            else ReticleDrawing.Spec(ReticleUnits.MOA, 30.0, 30.0, 30.0, main = 2.0, minor = 1.0, numberEvery = 5, unitPx = 4.0)
        })
        add(choice("Focal Plane", listOf("FFP", "SFP"), if (mineFocal == FocalPlane.FFP) 0 else 1) { i -> mineFocal = if (i == 0) FocalPlane.FFP else FocalPlane.SFP })
        if (mineFocal == FocalPlane.SFP) add(numberInput("Calibrated Magnification", "x", mineMag, 1, "The magnification at which the marks are true (in the manual).") { v -> if (v > 0) mineMag = v })
        val u = mine.units.name
        add(numberInput("Main Marks Every", u, mine.main, 2) { v -> if (v > 0) set { mine = mine.copy(main = v) } })
        add(numberInput("Small Marks Every", u, mine.minor, 2, "0 for none.") { v -> if (v >= 0) set { mine = mine.copy(minor = v) } })
        add(numberInput("Numbers Every", "main marks", mine.numberEvery.toDouble(), 0, "0 for none.") { v -> if (v >= 0) set { mine = mine.copy(numberEvery = v.toInt()) } })
        add(choice("Marks", listOf("Hash Lines", "Dots"), if (mine.dots) 1 else 0) { i -> mine = mine.copy(dots = i == 1) })
        add(numberInput("Extent Up", u, mine.up, 1) { v -> if (v > 0) set { mine = mine.copy(up = v) } })
        add(numberInput("Extent Down", u, mine.down, 1) { v -> if (v > 0) set { mine = mine.copy(down = v) } })
        add(numberInput("Extent Left and Right", u, mine.side, 1) { v -> if (v > 0) set { mine = mine.copy(side = v) } })
        add(numberInput("Posts From", u, mine.posts, 1, "Thick posts from this far out. 0 for none.") { v -> if (v >= 0) set { mine = mine.copy(posts = v) } })
        add(a.check("Center Dot", null, mine.centerDot) { mine = mine.copy(centerDot = it); a.panels.rebuild(Screen.BAL_MY_RETICLE) })
        add(a.button("Save and Use", Kind.PRIMARY) {
            val id = "mine-" + System.currentTimeMillis()
            val (r, text) = ReticleDrawing.entry(id, mineName, mine, mineFocal, if (mineFocal == FocalPlane.SFP) mineMag else null)
            reticles.saveMine(r, text)
            store.rifle?.let { store.putRifle(it.copy(reticle = "${ReticleStore.MINE}/$id", magnification = 0.0)) }
            a.toast("Reticle saved.")
            show(Screen.BAL_RETICLE)
        }.apply { layoutParams = lp(top = a.dp(16)) })
    }

    private fun packsPanel(add: (View) -> Unit) {
        add(a.body("Load a reticle pack from a .zip file or a folder on this device. The pack is checked and copied into the app.", muted = true, top = 8))
        add(a.buttons(
            a.button("Load .zip File", Kind.PRIMARY) { a.openPackZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            a.button("Load Folder") { a.openPackFolder.launch(null) },
        ))
        packMessage?.let { add(a.body(it, top = 12)) }
        for (pack in reticles.packs()) {
            val c = pack.contents
            val detail = "${c.reticles.size} reticle${if (c.reticles.size == 1) "" else "s"}" +
                (if (c.skipped.isNotEmpty()) " · ${c.skipped.size} skipped" else "") +
                when { pack.builtIn -> " · Built in"; pack.dir == ReticleStore.MINE -> " · Yours"; else -> " · Added " + DateFormat.getDateInstance().format(Date(pack.added)) }
            add(a.row(c.name, detail, icon = null) { if (c.skipped.isNotEmpty()) showSkipped(c.name, c.skipped) })
            if (!pack.builtIn && pack.dir != ReticleStore.MINE) add(a.button("Remove ${c.name}", Kind.DANGER) {
                androidx.appcompat.app.AlertDialog.Builder(a).setTitle("Remove Pack?").setMessage("${c.name} and its ${c.reticles.size} reticles are removed from this device.")
                    .setPositiveButton("Remove") { _, _ ->
                        reticles.remove(pack.dir)
                        store.rifle?.takeIf { it.reticle.startsWith(pack.dir + "/") }?.let { store.putRifle(it.copy(reticle = "")) }
                        packMessage = null
                        a.panels.rebuild(Screen.BAL_PACKS)
                    }.setNegativeButton("Cancel", null).show()
            }.apply { layoutParams = lp(top = a.dp(4)) })
        }
    }

    private fun showSkipped(name: String, why: List<String>) {
        androidx.appcompat.app.AlertDialog.Builder(a).setTitle("Skipped in $name").setMessage(why.take(50).joinToString("\n")).setPositiveButton("Close", null).show()
    }

    private fun packDone(result: ReticleStore.Result, again: () -> Unit) {
        when (result) {
            is ReticleStore.Result.Loaded -> {
                val c = result.pack.contents
                packMessage = "Loaded ${c.reticles.size} reticle${if (c.reticles.size == 1) "" else "s"}" + (if (result.replaced) " (pack replaced)" else "") + "." +
                    if (c.skipped.isNotEmpty()) " Skipped ${c.skipped.size}:\n" + c.skipped.take(5).joinToString("\n") + if (c.skipped.size > 5) "\n…" else "" else ""
            }
            is ReticleStore.Result.SameName -> {
                androidx.appcompat.app.AlertDialog.Builder(a).setTitle("Replace Pack?").setMessage("A pack named ${result.name} is already loaded.")
                    .setPositiveButton("Replace") { _, _ -> again() }.setNegativeButton("Cancel", null).show()
                return
            }
            is ReticleStore.Result.Refused -> packMessage = "Not loaded: ${result.why}"
        }
        if (a.panels.screen == Screen.BAL_PACKS) a.panels.rebuild(Screen.BAL_PACKS)
    }

    fun loadZip(uri: android.net.Uri, replace: Boolean) {
        a.lifecycleScope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { a.contentResolver.openInputStream(uri)?.use { reticles.loadZip(it, replace) } }.getOrNull()
                    ?: ReticleStore.Result.Refused("The file could not be opened.")
            }
            packDone(r) { loadZip(uri, true) }
        }
    }

    fun loadFolder(tree: android.net.Uri, replace: Boolean) {
        a.lifecycleScope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val files = LinkedHashMap<String, () -> java.io.InputStream>()
                    fun walk(docId: String, prefix: String, depth: Int) {
                        if (depth > 3) return
                        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                        a.contentResolver.query(children, arrayOf(
                            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                        ), null, null, null)?.use { c ->
                            while (c.moveToNext()) {
                                val id = c.getString(0); val name = c.getString(1); val mime = c.getString(2)
                                if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$prefix$name/", depth + 1)
                                else {
                                    val doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)
                                    files["$prefix$name"] = { a.contentResolver.openInputStream(doc)!! }
                                }
                            }
                        }
                    }
                    walk(android.provider.DocumentsContract.getTreeDocumentId(tree), "", 0)
                    reticles.loadFiles(files, replace)
                }.getOrNull() ?: ReticleStore.Result.Refused("The folder could not be read.")
            }
            packDone(r) { loadFolder(tree, true) }
        }
    }

    /* ---------- settings (Menu › Settings, under the switch) ---------- */

    /** The units, and under Advanced (closed until asked for) what is seldom changed. */
    private fun settings(add: (View) -> Unit, changed: () -> Unit) {
        val s = store.settings
        val f = f
        fun set(v: io.github.sentinel6systems.fieldmap.ballistics.BallisticsSettings) { store.setSettings(v); changed() }
        add(choice("Units", listOf("Imperial", "Metric"), if (s.metric) 1 else 0) { i -> set(s.copy(metric = i == 1)) })
        add(choice("Correction Units", CorrectionUnits.entries.map { it.title }, s.correction.ordinal) { i -> set(s.copy(correction = CorrectionUnits.entries[i])) })
        add(a.row(if (advancedOpen) "Hide Advanced" else "Advanced", "Spin drift, wind bracket, moving target, humidity, pressure", icon = if (advancedOpen) null else R.drawable.ic_next) {
            advancedOpen = !advancedOpen; a.panels.rebuild(Screen.BALLISTICS)
        }.apply { layoutParams = lp(top = a.dp(8)) })
        if (!advancedOpen) return
        val c = store.conditions
        fun cond(change: (Conditions) -> Conditions) { store.setConditions(change(store.conditions)); a.rangeCard.changed() }
        add(a.check("Spin Drift", "Include the bullet's drift with the rifling (needs the bullet's length).", s.spinDrift) { set(s.copy(spinDrift = it)) })
        add(textInput("Wind Bracket (${f.speedUnit})", s.bracket.joinToString(", ") { f.field(f.speedOut(it), 1) }) { v ->
            val speeds = v.split(Regex("[,; ]+")).mapNotNull { Format.parse(it) }.filter { it > 0 }
            if (speeds.size == 3) store.setSettings(store.settings.copy(bracket = speeds.map(f::speedIn)))
        })
        add(numberInput("Target Speed", f.speedUnit, f.speedOut(c.targetSpeed), 1, "A target moving across, for the lead. 0 = none.") { v -> if (v >= 0) cond { it.copy(targetSpeed = f.speedIn(v)) } })
        add(numberInput("Humidity", "%", c.humidity * 100, 0) { v -> if (v in 0.0..100.0) cond { it.copy(humidity = v / 100) } })
        add(choice("Pressure Type", listOf("Station", "Sea Level"), if (c.seaLevel) 1 else 0) { i -> cond { it.copy(seaLevel = i == 1) } })
        add(numberInput("Pressure", f.pressureUnit, f.pressureOut(c.pressure), if (f.metric) 0 else 2,
            if (c.seaLevel) "A weather report's pressure; the app converts it with the altitude." else "The pressure where you are (the phone's barometer gives it).") { v ->
            if (v > 0) cond { it.copy(pressure = f.pressureIn(v)) }
        })
        if (c.seaLevel) {
            add(numberInput("Altitude", f.heightUnit, f.heightOut(c.altitude), 0, "To convert sea-level pressure.") { v -> cond { it.copy(altitude = f.heightIn(v)) } })
            a.fix()?.alt?.let { alt -> add(a.button("Use GPS Altitude (${f.height(alt)})") { cond { it.copy(altitude = alt) }; a.panels.rebuild(Screen.BALLISTICS) }.apply { layoutParams = lp(top = a.dp(6)) }) }
        }
    }

    /* ---------- pieces ---------- */

    internal fun big(text: String, color: Int = R.color.ink, size: Float = 30f) = TextView(a).apply {
        this.text = text
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(a.color(color))
        layoutParams = lp(top = a.dp(4))
    }

    internal fun warning(text: String) = TextView(a).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(a.color(R.color.amber))
        setPadding(0, a.dp(6), 0, 0)
    }

    /** A small label over an input. */
    private fun caption(text: String) = TextView(a).apply {
        setTextAppearance(R.style.Label)
        this.text = text
        layoutParams = lp(top = a.dp(8)).apply { bottomMargin = a.dp(2) }
    }

    private fun textInput(label: String, value: String, onValue: (String) -> Unit): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        addView(caption(label))
        addView(a.field(label, value).apply { doAfterTextChanged { onValue(it.toString()) } })
    }

    /** A number with its unit beside it. `onValue` gets only numbers; anything else turns the field red. */
    private fun numberInput(label: String, unit: String, value: Double, digits: Int, help: String? = null, onValue: (Double) -> Unit): View =
        LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(caption(label))
            val field: EditText = a.field(label, f.field(value, digits)).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                doAfterTextChanged { e ->
                    val v = Format.parse(e.toString())
                    setTextColor(a.color(if (v == null) R.color.warn else R.color.ink))
                    if (v != null) onValue(v)
                }
            }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(field, lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (unit.isNotEmpty()) addView(a.mono(unit, 15f, muted = false), lp(LinearLayout.LayoutParams.WRAP_CONTENT, start = a.dp(10)))
            })
            if (help != null) addView(a.body(help, muted = true, top = 2).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) })
        }

    /** Buttons side by side, the chosen one in the signal color. */
    private fun choice(label: String, options: List<String>, chosen: Int, onPick: (Int) -> Unit): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        addView(caption(label))
        // The panel is drawn again after a choice, so that the chosen button shows it.
        val buttons = options.mapIndexed { i, o ->
            a.button(o, if (i == chosen) Kind.PRIMARY else Kind.NORMAL) { onPick(i); a.panels.rebuild(a.panels.screen) }.apply {
                // Four choices in a row: the words shrink to fit rather than wrap.
                maxLines = 1
                setPadding(a.dp(4), 0, a.dp(4), 0)
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 11, 16, 1, TypedValue.COMPLEX_UNIT_SP)
            }
        }
        addView(a.buttons(*buttons.toTypedArray(), top = 0))
    }

    private companion object {
        /** The pages of Set Up: Rifle, Load (with the Load Library), Zero. */
        val SETUP_STEPS = setOf(Screen.BAL_RIFLE, Screen.BAL_LOAD, Screen.BAL_PRESETS, Screen.BAL_ZERO)
    }
}
