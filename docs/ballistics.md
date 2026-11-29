# Ballistics: how it works

Fieldmap's ballistic calculator (**Ballistics** in the bar, its options under **Rifle and Load**) gives the scope
correction for a rifle shot. The [Range card](user-guide.md#range-card) uses it for targets on the map, and works
out each target's distance, angle and line of sight from the server's maps and elevation data. This page describes the model, its sources, how it was checked, and the reticle pack format. How
to use it is in the [user guide](user-guide.md#ballistics).

The calculator is a planning and field aid. Its numbers are only as good as the inputs: chronograph your rifle,
confirm the zero, and check the solution with live fire before relying on it.

## The trajectory

- **Point mass, 3 degrees of freedom.** The bullet is a point acted on by drag, gravity and the wind, integrated with the classical 4th-order Runge-Kutta method in time, 0.5 ms steps (halving
  the step changes the elevation at 1,000 yd by much less than 0.01 MOA). The model is the one in R. L. McCoy,
  *Modern Exterior Ballistics* (1999), ch. 5.
- **Drag**: the standard G1 and G7 drag functions (US Army Ballistic Research Laboratory tables), scaled by the
  bullet's ballistic coefficient and the air density, interpolated in Mach number with a monotone cubic
  (Fritsch and Carlson, 1980). A BC given against Army Standard Metro air is converted to ICAO.
- **Air**: density from station pressure, temperature and humidity (dry air and water vapor as ideal gases,
  saturation pressure by Buck, 1981); speed of sound from the temperature. Along the path the air thins and cools
  with height at the ICAO lapse rate. Without a pressure, the ICAO standard atmosphere for the altitude is used; a
  weather report's sea-level pressure is converted with the altitude.
- **Shot angle**: exact. The line of sight is tilted and gravity stays vertical; the scope stays on the rifle.
  No "rifleman's rule".
- **Zero**: the bore angle that puts the bullet on the line of sight at the zero distance, level, no wind, in the
  zero's own air (standard, or the day it was confirmed). An optional zero offset for a rifle zeroed off center.
- **Wind**: one wind along the whole path, from a clock direction, as air moving past the bullet (head and tail
  wind included).
- **Spin drift**: B. Litz's published approximation, 1.25 · (SG + 1.2) · t^1.83 inches, with the gyroscopic
  stability SG from D. Miller's twist rule ("A New Rule for Estimating Rifling Twist", *Precision Shooting*, 2005).
  It needs the bullet's length and the twist; without them it is left out and the calculator's Details say so.
- **Not included: Coriolis.** The Earth's rotation moves a bullet a few inches at 1,000 yd; the app leaves it out
  to keep the inputs simple.
- **Shot angle from the phone's tilt**: the angle of the phone's long edge to the horizontal, from its gravity
  sensor (or accelerometer), averaged over half a second while the phone lies still along the barrel.
- **Maximum point-blank range**: the farthest distance the path stays within half the kill zone of the line of
  sight, with the current zero, and the zero that gives the longest such range.

### How it was checked

`./gradlew testDebugUnitTest` runs the checks. Against an independent solver,
[py-ballisticcalc](https://github.com/o-murphy/py-ballisticcalc) 3.1.1 (its results are stored in
`app/src/test/resources/ballistics/`): five loads (.223 Rem 55 gr G1, .308 Win 175 gr G7, 6.5 Creedmoor 140 gr G7,
.300 Win Mag 200 gr G7, .270 Win 130 gr G1), standard air and hot/high air (95 °F, 24.0 inHg), level, ±20° and
10 mph wind cases, 100 to 1,000 yd. The largest differences: 0.008 MOA in elevation, 0.001 MOA in windage, 0.03 %
in velocity. One difference in the models is allowed for: py-ballisticcalc keeps the scope straight above the bore
on a slope, Fieldmap turns it with the rifle; that is sight height × (1 − cos angle), 0.11 MOA at 100 yd for a 2 in
sight height at 20°.

Other checks: the ICAO atmosphere tables, Buck's vapor pressure, the zero, spin drift's direction, the
point-blank range, the time step, and the angle from the phone's tilt.

## Shot geometry from the map (Range Card)

- **Heights** come from the server's elevation tiles (`data/elevation.json`, Mapbox terrain-RGB or Terrarium),
  decoded on the device and interpolated between pixel centers at the finest zoom the server has. Tiles that were
  looked at are cached; with Ballistics on, each Offline Area also keeps its elevation tiles, so the geometry works
  with no network there.
- **Distance and bearing**: on the WGS 84 ellipsoid by Vincenty's formulae (tested against Geoscience Australia's
  published worked example).
- **Shot angle**: from the shooter's eye to the target point, relative to the shooter's horizontal, with the Earth's
  curve (the target sits d²/2R lower than a flat-Earth view). No refraction: the bullet goes to the real point.
- **Line of sight**: the terrain between shooter and target with the Earth's curve as a bulge (radius 7/6 of the
  Earth's, sight with standard refraction, as the server's terrain tools use), the straight line between the two,
  and the worst clearance. This is the line of sight, not the bullet's path, which flies above it.
- **Magnetic bearing**: the World Magnetic Model (NOAA NCEI and BGS, public domain). The app carries WMM-2025 and
  uses the server's newer model when it has one (`/map/wmm/wmm.json`), as the server's print tool does. Checked
  against the [geomagnetism](https://github.com/naturalatlas/geomagnetism) package to 0.02°.
- **Accuracy**: the server's default elevation data, Copernicus GLO-30, is a surface model at 30 m: it holds part
  of the height of trees and roofs. The panel shows the expected error in height (±4 m for Copernicus, its product
  specification; ±2 m taken for USGS 3DEP) and the shot angle error this gives. A rangefinder reading always wins.

The map does not show what is behind or near the target.

## Reticle pack format, version 1

A pack is a folder or a `.zip` with `pack.json` at its top (or in one folder at its top) and one plain SVG file per
reticle:

```
my-pack/
  pack.json
  svg/<file>.svg
```

`pack.json`:

```json
{ "format": "reticle-pack", "version": 1, "name": "Pack name",
  "reticles": [ {
    "id": "unique-in-pack",
    "name": "Display name",
    "maker": "optional",
    "file": "svg/xxx.svg",
    "units": "MIL",
    "note": "optional free text",
    "center": [100, 100],
    "unit_px": 10,
    "focal_plane": "FFP",
    "calibrated_mag": null,
    "mag_range": [3.0, 18.0],
    "clicks": { "h": 0.1, "v": 0.1, "units": "MIL" }
  } ] }
```

| Field | Meaning |
|---|---|
| `units` | `"MIL"`, `"MOA"` or `"unknown"`. Unknown: the reticle is drawn, but no hold point, and the app says why. |
| `center` | The aim point, in the SVG's user units (its viewBox). |
| `unit_px` | SVG user units per 1 MIL (or 1 MOA) at the calibrated magnification. Not used when units are unknown. |
| `focal_plane` | `"FFP"`, `"SFP"` or `"unknown"` (drawn as FFP, with a note). An SFP entry without `calibrated_mag` is treated as unknown. |
| `calibrated_mag` | SFP only: the magnification at which the marks are true. |
| `mag_range`, `clicks`, `maker`, `note` | Optional. |

**Holds.** For a correction dialed (right, up), the hold is the reticle point opposite it: x = cx − right · unit_px,
y = cy + up · unit_px (SVG y points down). On a second-focal-plane scope at magnification m with calibrated
magnification M, one mark covers M/m true units, so the hold is drawn m/M as far out.

**Checks.** The whole pack is refused if it is not `"reticle-pack"` version 1. A bad entry is skipped with a
reason: no or repeated `id`, `file` missing or outside the pack, wrong `units`, `center` not two numbers, `unit_px`
not above 0, wrong `focal_plane`. Limits: 20 MB per pack, 2 MB per SVG, 2,000 entries. Scripts, pictures and
foreign objects in the SVG are not drawn; SVGs with DTD entities are refused.

The app ships only generic reticles drawn from simple geometry. Packs with makers' reticles are the user's own
files; reticle drawings and names may be protected by their makers.

## Sources and credits

- Drag tables: the standard G1 and G7 tables as tabulated in py-ballisticcalc (LGPL-3.0, o-murphy).
- Factory loads: the makers' published data (each preset names its page and date). Product names are their
  owners' trademarks and are used only to identify the product.
- US military loads: velocities from TM 43-0001-27 and the PEO Ammunition portfolio (given 78 ft from the muzzle;
  the muzzle velocity is worked out with the load's BC, and for M855 it comes within 5 fps of the Army's own muzzle
  figure); BCs from the bullet maker (Sierra) or, for M855 and M80, as measured by the US Army Ballistic Research
  Laboratory. Loads with no published BC are left out.
- World Magnetic Model: NOAA NCEI and the British Geological Survey (public domain).
- Open-source calculators looked at for how they model and present a solution: py-ballisticcalc, js-ballistics,
  ballistics-engine, Ballisto and Tirailleur. No code was taken from them; the drag table numbers are noted above.
