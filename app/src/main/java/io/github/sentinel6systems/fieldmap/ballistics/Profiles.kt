package io.github.sentinel6systems.fieldmap.ballistics

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Angles on a turret and in the readout. */
enum class AngleUnit(val radians: Double, val title: String) {
    MOA(Units.MOA, "MOA"),
    MIL(Units.MIL, "MIL"),
}

/** Which correction units the readout shows. */
enum class CorrectionUnits(val title: String) { BOTH("MOA and MIL"), MOA("MOA"), MIL("MIL") }

/**
 * A rifle as the person set it up. SI units inside; clicks in the turret's unit.
 *
 * @property clickElevation value of one elevation click in `turret` units (0.25 for 1/4 MOA).
 * @property zeroAir the air at zeroing; the ICAO standard unless the person entered the day's.
 * @property zeroChecked when the person confirmed the zero, ms since 1970; 0 = not yet.
 */
data class RifleProfile(
    val id: String = newId(),
    val name: String = "Rifle 1",
    val sightHeight: Double = 1.5 * Units.INCH,
    val zeroRange: Double = 100 * Units.YARD,
    val twist: Double = 10 * Units.INCH,
    val twistRight: Boolean = true,
    val turret: AngleUnit = AngleUnit.MOA,
    val clickElevation: Double = 0.25,
    val clickWindage: Double = 0.25,
    val zeroUp: Double = 0.0,
    val zeroRight: Double = 0.0,
    val zeroAir: Atmosphere = Atmosphere.ICAO,
    val zeroChecked: Long = 0,
    /** The scope's reticle, "<pack folder>/<id>"; empty for none. */
    val reticle: String = "",
    /** The magnification the scope is set to, for second-focal-plane holds; 0 = its calibrated one. */
    val magnification: Double = 0.0,
) {
    fun rifle() = Rifle(sightHeight, zeroRange, twist, twistRight, zeroUp, zeroRight)
}

/**
 * A load (cartridge) for one rifle. SI units inside.
 *
 * @property minEnergy warn below this energy, J; 0 = no warning.
 * @property minVelocity warn below this velocity, m/s; 0 = no warning.
 * @property killZone the vital zone's diameter for maximum point-blank range, m.
 * @property source where a factory preset's numbers come from; empty for the person's own.
 */
data class LoadProfile(
    val id: String = newId(),
    val rifleId: String = "",
    val name: String = "Load 1",
    val weight: Double = 150 * Units.GRAIN,
    val diameter: Double = 0.308 * Units.INCH,
    val length: Double = 0.0,
    val bc: Double = 0.4,
    val drag: DragModel = DragModel.G1,
    val bcStandard: BcStandard = BcStandard.ICAO,
    val muzzleVelocity: Double = 2800 * Units.FPS,
    val velocityTemperature: Double = Units.fahrenheitToKelvin(59.0),
    val temperatureSensitivity: Double = 0.0,
    val minEnergy: Double = 0.0,
    val minVelocity: Double = 0.0,
    val killZone: Double = 8 * Units.INCH,
    val source: String = "",
) {
    fun load() = Load(bc, drag, muzzleVelocity, weight, diameter, length, velocityTemperature, temperatureSensitivity, bcStandard)
}

/**
 * The inputs of the Shoot panel, kept between uses. SI units; angles in radians.
 *
 * @property windClock where the wind comes from, on the clock face: 12 = from the target, 3 = from the right.
 * @property pressure station pressure, or sea-level pressure when `seaLevel` is set (then `altitude` converts it).
 * @property azimuth the shot's direction from true north (for Coriolis); null = not known.
 */
data class Conditions(
    val range: Double = 300 * Units.YARD,
    val lookAngle: Double = 0.0,
    val windSpeed: Double = 0.0,
    val windClock: Double = 3.0,
    val temperature: Double = Units.fahrenheitToKelvin(59.0),
    val pressure: Double = 101325.0,
    val seaLevel: Boolean = false,
    val humidity: Double = 0.5,
    val altitude: Double = 0.0,
    val azimuth: Double? = null,
    val latitude: Double? = null,
    val targetSpeed: Double = 0.0,
) {
    val stationPressure: Double get() = if (seaLevel) Atmosphere.stationPressure(pressure, altitude) else pressure
    val atmosphere: Atmosphere get() = Atmosphere(temperature, stationPressure, humidity)
    val windFrom: Double get() = windClock / 12 * 2 * Math.PI
}

/** The calculator's own settings (Settings > Ballistics). */
data class BallisticsSettings(
    val metric: Boolean = false,
    val correction: CorrectionUnits = CorrectionUnits.BOTH,
    val bracket: List<Double> = listOf(5.0, 10.0, 15.0).map { it * Units.MPH },
    val spinDrift: Boolean = true,
    val coriolis: Boolean = false,
    val cardStep: Double = 50 * Units.YARD,
    val cardStart: Double = 100 * Units.YARD,
    val cardEnd: Double = 1000 * Units.YARD,
    val cardWind: Double = 10 * Units.MPH,
)

private fun newId() = UUID.randomUUID().toString()

/**
 * Everything the calculator remembers, in one JSON file on the phone (filesDir/ballistics.json).
 * Nothing of it leaves the phone.
 */
class BallisticsStore(private val file: File?) {
    var rifles: List<RifleProfile> = emptyList(); private set
    var loads: List<LoadProfile> = emptyList(); private set
    /** My Loads: loads kept apart from any rifle (`rifleId` empty), to use again for any rifle. */
    var library: List<LoadProfile> = emptyList(); private set
    var activeRifle: String? = null; private set
    var activeLoad: String? = null; private set
    var conditions = Conditions(); private set
    var settings = BallisticsSettings(); private set

    init { file?.takeIf { it.isFile }?.let { runCatching { read(JSONObject(it.readText())) } } }

    val rifle: RifleProfile? get() = rifles.firstOrNull { it.id == activeRifle } ?: rifles.firstOrNull()
    val load: LoadProfile? get() = rifle?.let { r -> loadsOf(r.id).let { l -> l.firstOrNull { it.id == activeLoad } ?: l.firstOrNull() } }
    fun loadsOf(rifleId: String) = loads.filter { it.rifleId == rifleId }

    fun putRifle(r: RifleProfile) { rifles = rifles.filter { it.id != r.id } + r; if (activeRifle == null) activeRifle = r.id; save() }
    fun putLoad(l: LoadProfile) { loads = loads.filter { it.id != l.id } + l; if (load == null || activeLoad == null) activeLoad = l.id; save() }
    fun deleteRifle(id: String) { rifles = rifles.filter { it.id != id }; loads = loads.filter { it.rifleId != id }; if (activeRifle == id) activeRifle = rifles.firstOrNull()?.id; save() }
    fun deleteLoad(id: String) { loads = loads.filter { it.id != id }; if (activeLoad == id) activeLoad = null; save() }
    /** Keeps a copy of `l` in My Loads, in place of one with the same name. */
    fun keepLoad(l: LoadProfile) {
        val kept = l.copy(id = library.firstOrNull { it.name == l.name }?.id ?: newId(), rifleId = "")
        library = library.filter { it.id != kept.id } + kept
        save()
    }
    fun forgetLoad(id: String) { library = library.filter { it.id != id }; save() }
    fun select(rifleId: String, loadId: String? = null) { activeRifle = rifleId; activeLoad = loadId ?: loadsOf(rifleId).firstOrNull()?.id; save() }
    fun setConditions(c: Conditions) { conditions = c; save() }
    fun setSettings(s: BallisticsSettings) { settings = s; save() }

    private fun save() { file?.let { f -> runCatching { f.writeText(toJson().toString(1)) } } }

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("rifles", JSONArray().apply { rifles.forEach { put(rifleJson(it)) } })
        .put("loads", JSONArray().apply { loads.forEach { put(loadJson(it)) } })
        .put("library", JSONArray().apply { library.forEach { put(loadJson(it)) } })
        .put("activeRifle", activeRifle ?: JSONObject.NULL)
        .put("activeLoad", activeLoad ?: JSONObject.NULL)
        .put("conditions", conditionsJson(conditions))
        .put("settings", settingsJson(settings))

    fun read(o: JSONObject) {
        rifles = o.optJSONArray("rifles")?.let { a -> (0 until a.length()).mapNotNull { runCatching { rifleFrom(a.getJSONObject(it)) }.getOrNull() } }.orEmpty()
        loads = o.optJSONArray("loads")?.let { a -> (0 until a.length()).mapNotNull { runCatching { loadFrom(a.getJSONObject(it)) }.getOrNull() } }.orEmpty()
        library = o.optJSONArray("library")?.let { a -> (0 until a.length()).mapNotNull { runCatching { loadFrom(a.getJSONObject(it)) }.getOrNull() } }.orEmpty()
        activeRifle = o.optString("activeRifle").takeIf { it.isNotEmpty() && it != "null" }
        activeLoad = o.optString("activeLoad").takeIf { it.isNotEmpty() && it != "null" }
        o.optJSONObject("conditions")?.let { conditions = runCatching { conditionsFrom(it) }.getOrDefault(Conditions()) }
        o.optJSONObject("settings")?.let { settings = runCatching { settingsFrom(it) }.getOrDefault(BallisticsSettings()) }
    }

    private fun airJson(a: Atmosphere) = JSONObject().put("t", a.temperature).put("p", a.pressure).put("h", a.humidity)
    private fun airFrom(o: JSONObject) = Atmosphere(o.getDouble("t"), o.getDouble("p"), o.optDouble("h", 0.0))

    private fun rifleJson(r: RifleProfile) = JSONObject().put("id", r.id).put("name", r.name).put("sightHeight", r.sightHeight)
        .put("zeroRange", r.zeroRange).put("twist", r.twist).put("twistRight", r.twistRight).put("turret", r.turret.name)
        .put("clickElevation", r.clickElevation).put("clickWindage", r.clickWindage).put("zeroUp", r.zeroUp)
        .put("zeroRight", r.zeroRight).put("zeroAir", airJson(r.zeroAir)).put("zeroChecked", r.zeroChecked)
        .put("reticle", r.reticle).put("magnification", r.magnification)

    private fun rifleFrom(o: JSONObject) = RifleProfile(
        o.getString("id"), o.optString("name", "Rifle"), o.getDouble("sightHeight"), o.getDouble("zeroRange"),
        o.optDouble("twist", 0.0), o.optBoolean("twistRight", true), AngleUnit.valueOf(o.optString("turret", "MOA")),
        o.optDouble("clickElevation", 0.25), o.optDouble("clickWindage", 0.25), o.optDouble("zeroUp", 0.0), o.optDouble("zeroRight", 0.0),
        o.optJSONObject("zeroAir")?.let(::airFrom) ?: Atmosphere.ICAO, o.optLong("zeroChecked", 0),
        o.optString("reticle"), o.optDouble("magnification", 0.0),
    )

    private fun loadJson(l: LoadProfile) = JSONObject().put("id", l.id).put("rifleId", l.rifleId).put("name", l.name)
        .put("weight", l.weight).put("diameter", l.diameter).put("length", l.length).put("bc", l.bc).put("drag", l.drag.name)
        .put("bcStandard", l.bcStandard.name).put("muzzleVelocity", l.muzzleVelocity).put("velocityTemperature", l.velocityTemperature)
        .put("temperatureSensitivity", l.temperatureSensitivity).put("minEnergy", l.minEnergy).put("minVelocity", l.minVelocity)
        .put("killZone", l.killZone).put("source", l.source)

    private fun loadFrom(o: JSONObject) = LoadProfile(
        o.getString("id"), o.getString("rifleId"), o.optString("name", "Load"), o.getDouble("weight"), o.optDouble("diameter", 0.0),
        o.optDouble("length", 0.0), o.getDouble("bc"), DragModel.valueOf(o.optString("drag", "G1")),
        BcStandard.valueOf(o.optString("bcStandard", "ICAO")), o.getDouble("muzzleVelocity"),
        o.optDouble("velocityTemperature", 288.15), o.optDouble("temperatureSensitivity", 0.0), o.optDouble("minEnergy", 0.0),
        o.optDouble("minVelocity", 0.0), o.optDouble("killZone", 8 * Units.INCH), o.optString("source"),
    )

    private fun conditionsJson(c: Conditions) = JSONObject().put("range", c.range).put("lookAngle", c.lookAngle)
        .put("windSpeed", c.windSpeed).put("windClock", c.windClock).put("temperature", c.temperature).put("pressure", c.pressure)
        .put("seaLevel", c.seaLevel).put("humidity", c.humidity).put("altitude", c.altitude)
        .put("azimuth", c.azimuth ?: JSONObject.NULL).put("latitude", c.latitude ?: JSONObject.NULL).put("targetSpeed", c.targetSpeed)

    private fun conditionsFrom(o: JSONObject) = Conditions(
        o.optDouble("range", 300 * Units.YARD), o.optDouble("lookAngle", 0.0), o.optDouble("windSpeed", 0.0), o.optDouble("windClock", 3.0),
        o.optDouble("temperature", 288.15), o.optDouble("pressure", 101325.0), o.optBoolean("seaLevel", false), o.optDouble("humidity", 0.5),
        o.optDouble("altitude", 0.0), o.optDouble("azimuth").takeIf { !it.isNaN() }, o.optDouble("latitude").takeIf { !it.isNaN() },
        o.optDouble("targetSpeed", 0.0),
    )

    private fun settingsJson(s: BallisticsSettings) = JSONObject().put("metric", s.metric).put("correction", s.correction.name)
        .put("bracket", JSONArray(s.bracket)).put("spinDrift", s.spinDrift).put("coriolis", s.coriolis)
        .put("cardStep", s.cardStep).put("cardStart", s.cardStart).put("cardEnd", s.cardEnd).put("cardWind", s.cardWind)

    private fun settingsFrom(o: JSONObject): BallisticsSettings {
        val d = BallisticsSettings()
        return BallisticsSettings(
            o.optBoolean("metric", false), CorrectionUnits.valueOf(o.optString("correction", "BOTH")),
            o.optJSONArray("bracket")?.let { a -> (0 until a.length()).map { a.getDouble(it) } }?.takeIf { it.size == 3 } ?: d.bracket,
            o.optBoolean("spinDrift", true), o.optBoolean("coriolis", false), o.optDouble("cardStep", d.cardStep),
            o.optDouble("cardStart", d.cardStart), o.optDouble("cardEnd", d.cardEnd), o.optDouble("cardWind", d.cardWind),
        )
    }
}
