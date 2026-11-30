# fieldmap-android

Fieldmap is a small Android map app for the maps of a
[fieldmap-server](https://github.com/Sentinel6Systems/fieldmap-server). On the server's local network you browse
its maps and download the areas you need; away from it, the device shows those areas with your GPS position, with
no network at all.

It is made for driving, hiking and scouting: one map, a few large buttons, readable in sunlight and usable with
gloves. It shows where you are; it does not give turn-by-turn directions.

- **The server's maps**, in all its styles, drawn from vector tiles so they stay sharp at every zoom.
- **Offline Areas**: frame an area, choose the detail, check the size and download it.
- **Your position**: GPS position and accuracy always on screen, in MGRS, UTM or latitude/longitude; follow mode
  with north up or heading up.
- **Markers, arrows and shapes**: touch and hold the map and choose Marker, Arrow, Circle, Rectangle, Polygon or Route; 12 colors; GeoJSON files shared with the server's map.
- **Routes** along roads and trails, worked out on the device and offline, and **track recording** to GPX.
- **Remote access**: pair once on the local network, then reach the server over the internet. Encrypted, paired
  devices only, no account, no system VPN. Works through NetBird VPN too, with nothing to set up in the app.
- **Location Sharing and Messages**: see the other devices on the server, share markers and routes, and send
  messages, also with the app in the background. Off until you start it.
- **Mesh Radio**: pair a Meshtastic radio to keep sharing and messaging with nearby devices when nobody can reach
  the server.
- **Range Card**: your targets, saved and numbered on the map; each shows its range and the scope correction from
  where you are, with the direction, the shot angle from the elevation data, and whether the line of sight is clear.
  The map turns to your sector with range rings and limits, as on a paper card; several cards, as PDF or file.
- **Terrain**: viewshed (what can be seen from a point) and radio coverage (where a VHF or UHF radio can probably
  reach), colored on the map, worked out on the device from the server's elevation data.
- **Ballistics**: the scope correction for a rifle shot in MOA, MIL and clicks; a drop table on screen and as PDF.

No account, no advertising, no analytics. The app connects only to the server you set (and its NetBird network, if
the server owner set one up). It also works with other [TileServer GL](https://github.com/maptiler/tileserver-gl)
servers that have vector styles.

Status: version 0.9.5. Needs Android 8.0 or newer. See [what was tested](docs/testing.md).

## Install

From a fieldmap-server: connect the device to the server's local network, open the server in the browser, go
to **Admin** › **Devices** and press **Download App** under **Android App**. No app store or account needed.

Or download the `.apk` from the [latest release](https://github.com/Sentinel6Systems/fieldmap-android/releases/latest)
and open it on the device. The server gets the same release with `./scripts/app.sh fetch`. To build the app yourself,
see [building](docs/building.md).

## First steps

1. On the server's local network, open the app and press **Find Server** (or type the **Server Address** and
   press **Connect**).
2. Press **Download Area** (the Server panel offers it after the first connection; later: **Navigate** › **Map** ›
   **Download Area**), frame the area you need, and press **Download**.
3. Press **Lock** to show your position. Touch and hold the map to add a marker. Tap your position at the top
   to see and copy it in every coordinate format.

## Documentation

- [User guide](docs/user-guide.md): connect, offline areas, offline use, markers, pairing, location sharing, NetBird,
  permissions, troubleshooting.
- [Building](docs/building.md): build from source, the NetBird library, release signing, code layout.
- [Ballistics](docs/ballistics.md): the model, its sources and checks.
- [What was tested](docs/testing.md).
- The server: [fieldmap-server](https://github.com/Sentinel6Systems/fieldmap-server) and its user guide.

## Not built yet

- Sharing that starts by itself after a restart (needs "all the time" location permission).
- Downloads in the background.
- Groups within a server (today everyone on one server is one group).
- TAK compatibility (CoT): ATAK and other TAK apps can't join the server's location sharing.

## Attribution and licenses

- Map data: © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors (ODbL); tile schema:
  [OpenMapTiles](https://openmaptiles.org/). The app shows this line on the map.
- Map drawing and offline storage: [MapLibre Native](https://github.com/maplibre/maplibre-native) (BSD 2-Clause)
- AndroidX libraries, Kotlin coroutines and [OkHttp](https://github.com/square/okhttp) (Apache License 2.0)
- The NetBird client: [NetBird](https://github.com/netbirdio/netbird) (BSD 3-Clause; the app uses only the client
  part, and no part of NetBird's servers, which have a different license). The library that the build makes
  from it also contains the Go packages that the client needs. The largest are
  [wireguard-go](https://git.zx2c4.com/wireguard-go) (MIT), [gVisor](https://gvisor.dev) (Apache License 2.0),
  [Pion](https://github.com/pion) (MIT) and [gRPC-Go](https://github.com/grpc/grpc-go) (Apache License 2.0).
  [nblink/LICENSES.md](nblink/LICENSES.md) lists all of them with their licenses.
- Ballistics: the standard G1 and G7 drag tables as tabulated in
  [py-ballisticcalc](https://github.com/o-murphy/py-ballisticcalc) (LGPL-3.0); the World Magnetic Model of NOAA NCEI
  and the British Geological Survey (public domain); factory load data from the makers' published pages (product
  names are their owners' trademarks). See [Ballistics](docs/ballistics.md#sources-and-credits).
- Push-to-talk's Voice Quality Low and Minimum: [Codec 2](https://github.com/drowe67/codec2) by David Rowe
  and its contributors (GNU LGPL 2.1). The build fetches its sources at the release pinned in
  `app/build.gradle.kts`, checks them against their SHA-256, and builds only the speech codec into the app
  (`libfmcodec2.so`). The repository holds no Codec 2 files; the APK carries its licence (`codec2/COPYING.txt`).
- Meshtastic radios: the message definitions of [Meshtastic](https://github.com/meshtastic/protobufs) (GPL-3.0),
  downloaded by the build at a pinned release and made into Kotlin classes by [Wire](https://github.com/square/wire)
  (Apache License 2.0). The repository holds no Meshtastic files.

The code in this repository is under the GNU General Public License, version 3 (GPL-3.0). See
[LICENSE](LICENSE). Copies of the app from before November 2026, when it was under the MIT license, keep
that license.
