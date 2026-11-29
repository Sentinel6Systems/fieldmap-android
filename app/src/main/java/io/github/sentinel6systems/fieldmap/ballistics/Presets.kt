package io.github.sentinel6systems.fieldmap.ballistics

/**
 * A factory load as its maker publishes it. Imperial units, as printed on the box and the maker's page.
 *
 * @property velocityFps the muzzle velocity; with `at78Ft`, the velocity 78 ft from the muzzle, as the US Army
 *   specifies its ammunition (TM 43-0001-27), and the muzzle velocity is worked out from it with this BC.
 * @property source the pages the numbers were read from, and when.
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
    val at78Ft: Boolean = false,
) {
    val muzzleVelocity: Double by lazy { if (at78Ft) muzzleFrom78Ft() else velocityFps * Units.FPS }

    /** The muzzle velocity that leaves `velocityFps` at 78 ft, in the standard atmosphere, level. */
    private fun muzzleFrom78Ft(): Double {
        val at = velocityFps * Units.FPS
        var v = at
        repeat(6) {
            val load = Load(bc, drag, v, weightGr * Units.GRAIN, diameterIn * Units.INCH, lengthIn * Units.INCH)
            val p = Solver(Rifle(sightHeight = 0.0, zeroRange = 100.0), load).solve(Shot(), 0.0, 78 * Units.FOOT) ?: return v
            v += at - p.velocity
        }
        return v
    }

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
 * The factory loads offered under Loads > Load Library: the makers' own published data (product page:
 * BCs, muzzle velocity, test barrel; diameter from the maker's bullet page). G7 where the maker states it,
 * else G1. Product names identify the product only; they are the makers' trademarks.
 *
 * The US military loads: the velocity from the Army's published data (TM 43-0001-27, the PEO Ammunition
 * portfolio) or the ammunition maker, and the BC of the bullet from its maker or, where no maker publishes one,
 * as measured by the US Army Ballistic Research Laboratory. A load with no published BC is not offered.
 */
object Presets {
    val all: List<Preset> = listOf(
        Preset(".223 Rem", "223 Rem 73 gr ELD Match", 73.0, 0.2, DragModel.G7, 2790.0, 24.0, 0.224, 0.0,
            "Hornady, 223 Rem 73 gr ELD Match (item 80269), https://www.hornady.com/ammunition/rifle/223-rem-73-gr-eld-match, read 2026-11-28. G1 BC 0.398."),
        Preset(".223 Rem", "223 Rem 50 gr CX Superformance", 50.0, 0.164, DragModel.G1, 3300.0, 24.0, 0.224, 0.0,
            "Hornady, 223 Rem 50 gr CX Superformance (item 83292), https://www.hornady.com/ammunition/rifle/223-rem-50-gr-cx-superformance, read 2026-11-28."),
        Preset("5.56x45 NATO", "M193 55 gr FMJ", 55.0, 0.243, DragModel.G1, 3240.0, 20.0, 0.224, 0.0,
            "Hornady 5.56 NATO 55 gr FMJ-BT Frontier (made to the M193 pattern), https://www.hornady.com/ammunition/rifle/5.56-nato-55-gr-fmj-bt-frontier, " +
            "read 2026-11-28: BC and velocity. TM 43-0001-27 gives M193 3,250 fps 15 ft from the muzzle."),
        Preset("5.56x45 NATO", "M855 62 gr Penetrator", 62.0, 0.151, DragModel.G7, 3025.0, null, 0.224, 0.0,
            "Velocity: TM 43-0001-27 (Change 7), sheet 10-19, 3,025 fps 78 ft from the muzzle; the muzzle velocity is worked out from it " +
            "(the Army's 2012 M855A1 brief gives 3,113 fps at the muzzle from an M16, 2,916 from an M4). BC: measured by the US Army " +
            "Ballistic Research Laboratory, as tabled in A. G. Williams, p. 21, https://web.archive.org/web/20161027102254/http://www.quarryhs.co.uk/TNG.pdf, read 2026-11-28.",
            at78Ft = true),
        Preset("5.56x45 NATO", "Mk 262 Mod 1 77 gr SMK", 77.0, 0.182, DragModel.G7, 2750.0, 20.0, 0.224, 0.982,
            "Velocity: Black Hills Mk 262 Mod 1, https://www.black-hills.com/shop/mk-262-mod-1-c-mil-pack/556mm/. BC: Sierra 77 gr HPBT MatchKing, " +
            "https://sierrabullets.com/22-cal-77-gr-hpbt-matchking-smk/ (G1 0.372; Bryan Litz measured G7 0.190). Length: Federal GM223M3, " +
            "https://www.federalpremium.com/rifle/gold-medal/gold-medal-sierra-matchking/11-GM223M3.html. Read 2026-11-28."),
        Preset("6.5 Creedmoor", "6.5 Creedmoor 140 gr ELD Match", 140.0, 0.326, DragModel.G7, 2710.0, 24.0, 0.264, 0.0,
            "Hornady, 6.5 Creedmoor 140 gr ELD Match (item 81500), https://www.hornady.com/ammunition/rifle/6-5-creedmoor-140-gr-eld-match, read 2026-11-28. G1 BC 0.646."),
        Preset("6.5 Creedmoor", "6.5 Creedmoor 143 gr ELD-X Precision Hunter", 143.0, 0.314, DragModel.G7, 2700.0, 24.0, 0.264, 0.0,
            "Hornady, 6.5 Creedmoor 143 gr ELD-X Precision Hunter (item 81499), https://www.hornady.com/ammunition/rifle/6-5-creedmoor-143-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.623."),
        Preset(".308 Win", "308 Win 168 gr ELD Match", 168.0, 0.263, DragModel.G7, 2700.0, 24.0, 0.308, 0.0,
            "Hornady, 308 Win 168 gr ELD Match (item 80966), https://www.hornady.com/ammunition/rifle/308-win-168-gr-eld-match, read 2026-11-28. G1 BC 0.523."),
        Preset(".308 Win", "308 Win 178 gr ELD-X Precision Hunter", 178.0, 0.278, DragModel.G7, 2600.0, 24.0, 0.308, 0.0,
            "Hornady, 308 Win 178 gr ELD-X Precision Hunter (item 80994), https://www.hornady.com/ammunition/rifle/308-win-178-gr-eld-x-precision-hunter, read 2026-11-28. G1 BC 0.552."),
        Preset("7.62x51 NATO", "M80 146 gr Ball", 146.0, 0.2, DragModel.G7, 2750.0, null, 0.308, 0.0,
            "Velocity: TM 43-0001-27 (Change 7), sheet 11-17, and the PEO Ammunition portfolio 2012-13, p. 179: 2,750 fps 78 ft from the " +
            "muzzle; the muzzle velocity is worked out from it. BC: measured by the US Army Ballistic Research Laboratory, as tabled in " +
            "A. G. Williams, p. 21, https://web.archive.org/web/20161027102254/http://www.quarryhs.co.uk/TNG.pdf, read 2026-11-28.",
            at78Ft = true),
        Preset("7.62x51 NATO", "M118LR 175 gr SMK", 175.0, 0.25, DragModel.G7, 2580.0, null, 0.308, 1.242,
            "Velocity: PEO Ammunition portfolio 2012-13, p. 178, 2,580 fps 78 ft from the muzzle; the muzzle velocity is worked out from it " +
            "(TM 43-0001-27, Change 3, sheet 11-23 gives 2,640 fps). BC: Sierra 175 gr HPBT MatchKing, https://sierrabullets.com/30-cal-175-gr-hpbt-matchking-smk/ " +
            "(G1 0.505 above 2,800 fps; Bryan Litz measured G7 0.243). Length: Federal GM308M2, " +
            "https://www.federalpremium.com/rifle/gold-medal/gold-medal-sierra-matchking/11-GM308M2.html. Read 2026-11-28.",
            at78Ft = true),
        Preset("7.62x51 NATO", "M852 168 gr Match", 168.0, 0.224, DragModel.G7, 2550.0, null, 0.308, 1.22,
            "Velocity: TM 43-0001-27, sheet 11-31, 2,550 fps, at 78 ft from the muzzle as the Army measures it; the muzzle velocity is worked " +
            "out from it. BC: Sierra 168 gr HPBT MatchKing, https://sierrabullets.com/30-cal-168-gr-hpbt-matchking-smk/ (G1 0.462 above 2,600 fps). " +
            "Length: Federal GM308M, https://www.federalpremium.com/rifle/gold-medal/gold-medal-sierra-matchking/11-GM308M.html. Read 2026-11-28.",
            at78Ft = true),
        Preset("7.62x51 NATO", "Mk 316 Mod 0 175 gr SMK", 175.0, 0.25, DragModel.G7, 2600.0, null, 0.308, 1.242,
            "A Federal load with the Sierra 175 gr HPBT MatchKing (NSWC Crane, 2009). No velocity is published for Mk 316 Mod 0: this is the " +
            "muzzle velocity of Federal GM308M2 with the same bullet, https://www.federalpremium.com/rifle/gold-medal/gold-medal-sierra-matchking/11-GM308M2.html. " +
            "Chronograph it. BC: Sierra, https://sierrabullets.com/30-cal-175-gr-hpbt-matchking-smk/ (Bryan Litz measured G7 0.243). Read 2026-11-28."),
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
