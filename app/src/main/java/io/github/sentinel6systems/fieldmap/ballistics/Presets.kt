package io.github.sentinel6systems.fieldmap.ballistics

/**
 * A factory load as its maker publishes it. Imperial units, as printed on the box and the maker's page.
 *
 * @property source the maker's page the numbers were read from, and when.
 */
data class Preset(
    val cartridge: String,
    val title: String,
    val weightGr: Double,
    val bc: Double,
    val drag: DragModel,
    val velocityFps: Double,
    val barrelIn: Double? = null,
    val diameterIn: Double = 0.0,
    val lengthIn: Double = 0.0,
    val source: String,
) {
    val muzzleVelocity get() = velocityFps * Units.FPS

    fun toLoad(rifleId: String) = LoadProfile(
        rifleId = rifleId,
        name = title,
        weight = weightGr * Units.GRAIN,
        diameter = diameterIn * Units.INCH,
        length = lengthIn * Units.INCH,
        bc = bc,
        drag = drag,
        muzzleVelocity = muzzleVelocity,
        source = source + (barrelIn?.let { " Velocity from a ${it.toInt()} in test barrel." } ?: ""),
    )
}

/**
 * The factory loads offered under Loads > Factory Load: the makers' own published data (product page:
 * BCs, muzzle velocity, test barrel; diameter from the maker's bullet page). G7 where the maker states it,
 * else G1. Product names identify the product only; they are the makers' trademarks.
 */
object Presets {
    val all: List<Preset> = listOf(
        Preset(".223 Rem", "223 Rem 73 gr ELD Match", 73.0, 0.2, DragModel.G7, 2790.0, 24.0, 0.224, 0.0,
            "Hornady, 223 Rem 73 gr ELD Match (item 80269), https://www.hornady.com/ammunition/rifle/223-rem-73-gr-eld-match, read 2026-11-28. G1 BC 0.398."),
        Preset(".223 Rem", "223 Rem 50 gr CX Superformance", 50.0, 0.164, DragModel.G1, 3300.0, 24.0, 0.224, 0.0,
            "Hornady, 223 Rem 50 gr CX Superformance (item 83292), https://www.hornady.com/ammunition/rifle/223-rem-50-gr-cx-superformance, read 2026-11-28."),
        Preset("6.5 Creedmoor", "6.5 Creedmoor 140 gr ELD Match", 140.0, 0.326, DragModel.G7, 2710.0, 24.0, 0.264, 0.0,
            "Hornady, 6.5 Creedmoor 140 gr ELD Match (item 81500), https://www.hornady.com/ammunition/rifle/6-5-creedmoor-140-gr-eld-match, read 2026-11-28. G1 BC 0.646."),
        Preset("6.5 Creedmoor", "6.5 Creedmoor 143 gr ELD-X Precision Hunter", 143.0, 0.314, DragModel.G7, 2700.0, 24.0, 0.264, 0.0,
            "Hornady, 6.5 Creedmoor 143 gr ELD-X Precision Hunter (item 81499), https://www.hornady.com/ammunition/rifle/6-5-creedmoor-143-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.623."),
        Preset(".308 Win", "308 Win 168 gr ELD Match", 168.0, 0.263, DragModel.G7, 2700.0, 24.0, 0.308, 0.0,
            "Hornady, 308 Win 168 gr ELD Match (item 80966), https://www.hornady.com/ammunition/rifle/308-win-168-gr-eld-match, read 2026-11-28. G1 BC 0.523."),
        Preset(".308 Win", "308 Win 178 gr ELD-X Precision Hunter", 178.0, 0.278, DragModel.G7, 2600.0, 24.0, 0.308, 0.0,
            "Hornady, 308 Win 178 gr ELD-X Precision Hunter (item 80994), https://www.hornady.com/ammunition/rifle/308-win-178-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.552."),
        Preset(".30-06 Sprg", "30-06 Springfield 168 gr ELD M1 Garand", 168.0, 0.263, DragModel.G7, 2710.0, 24.0, 0.308, 0.0,
            "Hornady, 30-06 Springfield 168 gr ELD M1 Garand (item 81171), https://www.hornady.com/ammunition/rifle/30-06-springfield-168-gr-eld-m1-garand, read 2026-11-28. G1 BC 0.523."),
        Preset(".30-06 Sprg", "30-06 Springfield 178 gr ELD-X Precision Hunter", 178.0, 0.278, DragModel.G7, 2750.0, 24.0, 0.308, 0.0,
            "Hornady, 30-06 Springfield 178 gr ELD-X Precision Hunter (item 81174), https://www.hornady.com/ammunition/rifle/30-06-springfield-178-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.552."),
        Preset(".270 Win", "270 Win 145 gr ELD-X Precision Hunter", 145.0, 0.27, DragModel.G7, 2970.0, 24.0, 0.277, 0.0,
            "Hornady, 270 Win 145 gr ELD-X Precision Hunter (item 80536), https://www.hornady.com/ammunition/rifle/270-win-145-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.536."),
        Preset(".270 Win", "270 Win 130 gr SST Superformance", 130.0, 0.46, DragModel.G1, 3200.0, 24.0, 0.277, 0.0,
            "Hornady, 270 Win 130 gr SST Superformance (item 80543), https://www.hornady.com/ammunition/rifle/270-win-130-gr-sst-superformance, read 2026-11-28."),
        Preset(".300 Win Mag", "300 Win Mag 195 gr ELD Match", 195.0, 0.292, DragModel.G7, 2930.0, 24.0, 0.308, 0.0,
            "Hornady, 300 Win Mag 195 gr ELD Match (item 82180), https://www.hornady.com/ammunition/rifle/300-win-mag-195-gr-eld-match, read 2026-11-28. G1 BC 0.584."),
        Preset(".300 Win Mag", "300 Win Mag 200 gr ELD-X Precision Hunter", 200.0, 0.301, DragModel.G7, 2860.0, 24.0, 0.308, 0.0,
            "Hornady, 300 Win Mag 200 gr ELD-X Precision Hunter (item 82002), https://www.hornady.com/ammunition/rifle/300-win-mag-200-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.597."),
        Preset("7mm-08 Rem", "7mm-08 Rem 150 gr ELD-X Precision Hunter", 150.0, 0.289, DragModel.G7, 2770.0, 24.0, 0.284, 0.0,
            "Hornady, 7mm-08 Rem 150 gr ELD-X Precision Hunter (item 85578), https://www.hornady.com/ammunition/rifle/7mm-08-rem-150-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.574."),
        Preset("7mm-08 Rem", "7mm-08 Rem 139 gr SST Superformance", 139.0, 0.486, DragModel.G1, 2950.0, 24.0, 0.284, 0.0,
            "Hornady, 7mm-08 Rem 139 gr SST Superformance (item 80573), https://www.hornady.com/ammunition/rifle/7mm-08-rem-139-gr-sst-superformance, read 2026-11-28."),
        Preset(".243 Win", "243 Win 90 gr ELD-X Precision Hunter", 90.0, 0.409, DragModel.G1, 3150.0, 24.0, 0.243, 0.0,
            "Hornady, 243 Win 90 gr ELD-X Precision Hunter (item 80462), https://www.hornady.com/ammunition/rifle/243-win-90-gr-eld-x-precision-hunter, read 2026-11-28."),
        Preset(".243 Win", "243 Win 95 gr SST Superformance", 95.0, 0.355, DragModel.G1, 3185.0, 24.0, 0.243, 0.0,
            "Hornady, 243 Win 95 gr SST Superformance (item 80463), https://www.hornady.com/ammunition/rifle/243-win-95-gr-sst-superformance, read 2026-11-28."),
        Preset("6mm ARC", "6mm ARC 108 gr ELD Match", 108.0, 0.27, DragModel.G7, 2750.0, 24.0, 0.243, 0.0,
            "Hornady, 6mm ARC 108 gr ELD Match (item 81608), https://www.hornady.com/ammunition/rifle/6mm-arc-108-gr-eld-match, read 2026-11-28. G1 BC 0.536."),
        Preset("6mm ARC", "6mm ARC 103 gr ELD-X Precision Hunter", 103.0, 0.258, DragModel.G7, 2800.0, 24.0, 0.243, 0.0,
            "Hornady, 6mm ARC 103 gr ELD-X Precision Hunter (item 81602), https://www.hornady.com/ammunition/rifle/6mm-arc-103-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.512."),
        Preset(".350 Legend", "350 Legend 170 gr InterLock American Whitetail", 170.0, 0.215, DragModel.G1, 2200.0, 20.0, 0.0, 0.0,
            "Hornady, 350 Legend 170 gr InterLock American Whitetail (item 81196), https://www.hornady.com/ammunition/rifle/350-legend-170-gr-interlock-american-whitetail, read 2026-11-28."),
        Preset(".350 Legend", "350 Legend 165 gr FTX American Whitetail TIPPED", 165.0, 0.25, DragModel.G1, 2200.0, 24.0, 0.0, 0.0,
            "Hornady, 350 Legend 165 gr FTX American Whitetail TIPPED (item 81197), https://www.hornady.com/ammunition/rifle/350-legend-165-gr-ftx-tipped, read 2026-11-28."),
    )
}
