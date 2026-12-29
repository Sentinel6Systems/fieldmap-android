# Fieldmap user guide

Fieldmap shows the maps of a [fieldmap-server](https://github.com/Sentinel6Systems/fieldmap-server) on an Android
phone or tablet, and keeps offline areas on the device for use with no network. In this guide, the **server** is
the fieldmap-server machine, and the **local network** is the Wi-Fi or home network the server is on.

## Contents

1. [Install the app](#install-the-app)
2. [Join the server](#join-the-server)
3. [Download offline areas](#download-offline-areas)
4. [Use the map offline](#use-the-map-offline)
5. [Read and write MGRS coordinates](#read-and-write-mgrs-coordinates)
6. [Markers, arrows and shapes](#markers-arrows-and-shapes)
7. [Groups](#groups)
8. [Routes](#routes)
9. [Track recording](#track-recording)
10. [Remote access](#remote-access)
11. [Your Display Name](#your-display-name)
12. [Location sharing](#location-sharing)
13. [Messages](#messages)
14. [Mesh radio](#mesh-radio)
15. [Push-to-talk](#push-to-talk)
16. [NetBird VPN](#netbird-vpn)
17. [Range card](#range-card)
18. [Ballistics](#ballistics)
19. [Terrain: viewshed and radio coverage](#terrain-viewshed-and-radio-coverage)
20. [Permissions and privacy](#permissions-and-privacy)
21. [Troubleshooting](#troubleshooting)

## Install the app

The easiest way is from the server, with no app store or account. Ask the server owner for a join code: they
press **Add Device** on the server (**Admin** › **Devices**) and show you a QR code.

1. Connect the device to the server's local network.
2. Scan the QR code with the device's camera. The join page opens in the browser.
3. Press **Download App** and open the file. Android asks once whether the browser may install apps: allow it.
4. Back on the join page, press **Open in Fieldmap**. The app joins the server: see the next section.

The code works once, for one device, for 10 minutes. To update the app, download and install it again over the
old one. Your offline areas and markers stay. You can also [build the app yourself](building.md). Fieldmap needs
Android 8.0 or newer.

## Join the server

**Open in Fieldmap** on the join page joins the server in one step. Without the QR code, type the join code:

1. Connect the device to the server's local network and open the app. The first time, it opens the **Server**
   panel (later: **Menu** › **Server**, or tap the status at the top).
2. Press **Find Server**, or type the **Server Address** (for example `192.168.1.10`).
3. Type the **Join Code** (for example `K7Q4-M2XD`) and press **Join Server**.

Joining also pairs the device for [remote access](#remote-access) when the server has it on. Then **Setup** opens:
your **Display Name**, the notifications, **Share My Location** and **Push-to-Talk** (the server owner may have
switched them on for new devices; you choose), and a reminder to download offline areas. Press **Skip** on any
page; change it all later in **Comms**, or with **Menu** › **Settings** › **Run Setup Again**.

To use the maps without a join code, press **Find Server**, or type the **Server Address** and press **Connect**.
The device is then not paired, and setup doesn't open.

The app remembers the server. The first time, the **Server** panel then shows **Next Step** with **Download
Area**: see the next section. **Navigate** › **Map** › **Map Style** changes the style. Until you choose one, the style is **Automatic**: on a
fieldmap-server, **Topo USGS** in the light theme and **Topo USGS Dark** in the dark theme. A style you choose
stays in both themes; **Automatic** at the top of the list goes back. Away from the server, Automatic shows the one
of the two that an offline area has, so download an area in both styles to have both in the field.

## Download offline areas

An offline area is part of the map that the app keeps on the device. Away from the server, the app shows your
offline areas. Download the areas you need before you leave the local network.

1. Move the map to the area you want.
2. Press **Navigate** › **Map** › **Download Area** (or, right after the first connection, **Download Area** in the **Server**
   panel).
3. Move and zoom until the area is in the frame, and enter an **Area Name**.
4. Choose a **Detail Level** from 11 to 14. Level 14 has every detail of the map; each level lower has about a
   quarter of the tiles.
5. Check the number of tiles and the download size, and press **Download**.

Keep the app open until the download finishes; the bar at the top shows progress and the screen stays on. Tap the
percentage at the top to open **Offline Areas**. If the
download stops, it carries on the next time the app is open on the local network.

The app downloads the area in the style on screen; with more than one style, **Map Style** in the Download Area
panel switches it there. Downloading the same area in a second style only adds that
style's small files, because tiles are shared.

The download includes the server's routing data for the area, for [routes](#routes) along roads and trails
offline. The size estimate shows it separately.

**Downloaded Areas** lists what is on the device. **Update All** downloads every area again; use it after the
server gets new maps. **Delete** removes an area and frees its space.

Limits: the app won't start a download that leaves less than 500 MB free, or one of more than 200,000 tiles (choose
a lower detail level or split the area). The size shown is an estimate. The app also keeps up to 200 MB of maps you
only looked at, but don't rely on that: download the areas you need.

## Use the map offline

With no connection, the top of the screen shows **Offline** and the map shows your offline areas. The top strip
always shows your GPS position and accuracy (for example **GPS ±5 m**), or **Acquiring GPS…** until the first fix.

The app uses the whole screen: Android's status bar and navigation buttons are hidden. Swipe in from the top or
bottom edge to show them for a moment. The top strip and the map's buttons are small and see-through, and the
scale and the map's credits are small outlined lettering in the corner, so that they hide little of the map.

| Button | What it does |
|---|---|
| **Lock** | Locks the map onto your location: shows it and keeps the map on it, **North Up**. Press again for **Heading Up** (direction of travel when driving, compass when walking), and once more to let go. The lock stays on until you press it off: drag the map to look around and it goes back to your position when you lift your finger; pinch (or the zoom buttons) to zoom with your position staying in its place. |
| **+** / **−** | Zoom. You can also pinch or double-tap. |

The bar along the foot of the map (down the left side when the phone lies on its side) holds the app's parts. A tap
opens that part's panel; a second tap closes it. The bar steps aside while a panel opened from the map (a marker, a
drawing, a route, a person) is open.

Drag a panel's heading (the short line at its top) up to make it taller, up to the strip, or down to make it
shorter so more map shows, for example on the range card. It settles at **Low**, **Normal** or
**Full**, and each part keeps its height until you exit. Drag a panel far down and it folds to its title and **Close** alone, with the whole map in view; tap the title to unfold it (opening a marker or a target unfolds it too). It stays until you press **Close** or another bar item. Each part of the app keeps the height you left its panel at, folded too: it is the same when you come back to it, also after the app was closed. With TalkBack, the panel's
title has **Taller** and **Shorter** actions.

| Bar | What is there |
|---|---|
| **Navigate** | Two pages side by side. **Markers**: **Record Track** (while recording: **Pause**, **Stop** and the **Point Interval**), a filter, your markers, arrows, routes, tracks and shapes by group, then **New Group**, **Import** and **Export**. **Map**: **Map Style**, **Offline Areas** (**Download Area** and the list), and **Layers**: **MGRS Grid Lines**, **Range Cards**, **Mesh Nodes** (with a paired radio), **Direction Indicators** and **Leg Distances on Map**. It opens on the page you used last. |
| **Comms** | Four pages: **Messages**, **Team** (sharing your location, and the other devices), **Mesh Radio** (when the server has the mesh radio on; see [Mesh radio](#mesh-radio)) and **Push-to-Talk** (see [Push-to-talk](#push-to-talk)). It opens on Messages. |
| **Range Card** | The map with your saved, numbered targets, each with its range and correction (see [Range card](#range-card)). |
| **Ballistics** | The ballistic calculator (see [Ballistics](#ballistics)). |
| **Menu** | **Server**, **Settings**, **Terrain** (under **Tools**: viewshed and radio coverage) and **Exit**. **Menu** stays green while Terrain is open. |

**Comms** and **Ballistics** need no map and open over the whole screen, under the top strip; drag the heading
down if you want the map beside them.

In Android's dark mode the app is dark too: near-black panels, white text, green for what is on or chosen. The map
keeps the look of the server's map style.

The top strip is also a set of buttons:

| Tap | What opens |
|---|---|
| Your position | **My Location**: your position in all four coordinate formats, each with **Copy** and **Use This Format**, the GPS accuracy, altitude and speed, and **Add Marker Here**. With no GPS fix it shows the map's center. |
| **Connected** / **Offline** / **No Server** | **Server**. During a download, the percentage opens **Offline Areas**. |
| **Sharing** | **Location Sharing**. |
| **Recording** / **Paused** | **Track Recording**. |
| **N New** | The conversation with new messages (**Messages** when several have some). |
| **Mesh** | **Mesh Radio** (with a paired radio): green when it is ready, red when it needs something. |

**Menu** › **Settings** › **Coordinate Format** sets how positions are shown: **MGRS**, **UTM**, **Decimal Degrees
(DD)** or **Degrees Minutes Seconds (DMS)**.

**Navigate** › **Map** › **MGRS Grid Lines** draws the MGRS grid on the map. The spacing follows the zoom: 100 km,
10 km, 1 km or 100 m. Zoomed far out, the map shows the grid zones (for example **13S**). Each line has its number
at the top or left edge of the map, and each 100 km square shows its name (for example **13S DC**). The grid is
drawn again each time the map stops moving.

## Read and write MGRS coordinates

MGRS is a way to give a location with letters and numbers. Many field maps, radios and TAK apps use it. An MGRS
reference names a square on the map. More digits give a smaller square, and so a more exact location.

**The parts of a reference.** Example: the summit of Pikes Peak, Colorado, is **13S DC 9616 9908**.

| Part | Example | What it is |
|---|---|---|
| Grid zone | 13S | A large area, about 6° wide and 8° high. |
| 100 km square | DC | A square of 100 × 100 km in that zone. |
| Easting | 9616 | How far right (east) in the 100 km square. |
| Northing | 9908 | How far up (north) in the 100 km square. |

The easting always comes first. The easting and the northing always have the same number of digits.

**How exact is it?** Each pair of digits makes the square 10 times smaller:

| Digits | Example | Size of the square |
|---|---|---|
| 2 | 13S DC 9 9 | 10 km |
| 4 | 13S DC 96 99 | 1 km |
| 6 | 13S DC 961 990 | 100 m |
| 8 | 13S DC 9616 9908 | 10 m |
| 10 | 13S DC 96162 99082 | 1 m |

For most uses, 6 digits (100 m) or 8 digits (10 m) are enough.

**Read a location from the map.** Remember the rule: **read right, then up.**

1. Under **Map**, set **MGRS Grid Lines** on.
2. Zoom in until you see the 1 km lines. Each line has a two-digit number at the edge of the map.
3. Find the name of the 100 km square near the location, for example **13S DC**.
4. Find the vertical line to the left of the location. Read its number at the top edge. Example: **96**.
5. Estimate how far the location is to the right of that line, in tenths of a square. Example: **1**.
6. Find the horizontal line below the location. Read its number at the left edge. Example: **99**.
7. Estimate how far the location is above that line, in tenths. Example: **0**.
8. Write the parts in this order: zone and square, then right, then up. Example: **13S DC 961 990**.

**Get the reference without reading it.** The top strip shows your own position; tap it to see it in every format
and to copy it. For another place, touch and hold the map: the **Add** menu shows the place's reference at the top,
and **Copy Location** copies it.

**Write and say a reference correctly:**

- Write the zone, the square, the easting and the northing, with a space between each.
- Keep the zeros at the start. Write **0412**, not **412**. A missing zero moves the location.
- Do not change the order. The easting (right) is always first, and the northing (up) is always second.

## Markers, arrows and shapes

**Add an item:** touch and hold the map until the ring around your finger fills (about half a second). The **Add**
menu shows the place's reference and its distance and bearing from you, and asks what to make. The place you hold
is its first point; to start at your own location, touch and hold the blue dot. Then tap the map for the rest, as
the panel says. You can move and zoom the map between taps. **Copy Location** copies the reference instead.
Tap your position in the top strip for **Add Marker Here**: a marker at your location (at the map's center with no GPS fix).

- **Marker:** a marker, at once.
- **Arrow:** starts where you held. Tap where it points. Its panel shows **Length and Bearing**, **Start** and
  **Head**; **Move Start** and **Move End** move its ends.
- **Circle:** its center is where you held. Tap the edge to set the radius.
- **Rectangle:** one corner is where you held. Tap the opposite corner.
- **Polygon:** its first corner is where you held. Tap each next corner (at most 199). To finish, tap the first
  corner again or press **Finish Shape**; a polygon needs at least 3 corners.
- **Route:** **New Route** with its first point where you held (see [Routes](#routes)).

**Bearings** on the map are given twice: magnetic (**M**, for a compass) and grid (**G**, for a protractor on the
MGRS grid), for example **045°M · 040°G**. This is so for the distance and bearing from you, arrows, route legs and
your direction of travel. Each is measured from where the line starts (your position, the arrow's start, the leg's
first point). Magnetic comes from the World Magnetic Model in the app, or the server's newer one; until it is
loaded, only grid shows. Near the poles, outside the MGRS grid, only magnetic shows.

**Cancel**, Back or closing the panel drops an arrow or shape that is not finished. New items go to
**Ungrouped**. If that group is hidden on the map, the app shows it again and says so.

- **Edit an item:** tap it. The panel lets you change the **Name**, **Color** (12 colors) and **Group** and shows
  its **Location**, distance and bearing. **Delete** removes it.
- **Items on top of each other:** when you tap where more than one item is (a marker on an arrow, a route through a
  shape), **Which One?** lists them with their name, kind and group. Tap the one you want.
- **Edit a shape:** tap its outline or its name. Its panel lets you change the **Name**, **Color** and **Group**, and
  shows its **Size** (radius or sides, and area) and **Center**. **Share with All Devices** works as for markers.
  **Show on Map** brings it into view, and **Delete** removes it. To change its outline, delete it and draw it again.
- **Move a marker:** press **Move** in its panel, then tap the new place (or tap the blue dot for your location).
  Back keeps it where it was.
- **Import / Export:** **Navigate** › **Markers** › **Export** writes a GeoJSON file. The server's map can import it
  with **Import** in its Markers tab, and so can QGIS and other map software. **Import** reads markers, arrows and routes
  from a file (shapes are skipped). Items keep their groups. A file from other software becomes a group named
  after the file (without the date at the end): **Trail Heads-2026-11-20.geojson** becomes **Trail Heads**.

## Groups

Groups keep items together for a task, for example **Water Points** or **Danger Areas**. They are the same groups
as on the server's map. **Navigate** › **Markers** lists the items under their groups: **Ungrouped** first (when it
has items), then each group.

- Type in **Filter by Name or Kind** to show only the items whose name or kind (Marker, Arrow, Route, Track,
  Circle…) has those words, folded groups included. Opening **Navigate** from the bar clears it.
- **New Group** adds an empty group. New items go to **Ungrouped**. To move an item, open it and tap **Group**
  (choose **New Group…** to make one and move the item into it).
- Tap a group's name to fold or open it. The box in front of it shows or hides the group's items on the map. The
  device remembers both.
- **⋮** beside a group: **Export Group** writes a GeoJSON file of that group only. **Rename Group** renames it,
  and its items move with it. **Delete Group** asks first, then deletes the group and its items. Shared items are
  deleted on all devices.
- A shared item that you move to another group moves on all devices.

**Shapes.** Circles, rectangles and polygons, drawn here or on the server's map and shared, show filled lightly in
their color, and in the list under their group. A shared one from the server's map can be renamed, recolored,
moved to another group or deleted here too, on all devices.

## Routes

A route is a line through up to 30 points, along roads and trails or straight between the points. The app works
it out on the device, so it also works offline.

> **Why 30 points?** A shared route must fit in one Meshtastic radio packet, so that devices off the network can
> still receive it over the mesh; 30 points is about what one packet holds. The app, the server and the server's
> map all keep to it, so a route looks the same everywhere. **For a longer route, make it as two or more routes
> that follow on from each other:** end the first where the next one starts (for example "Egress 1" and "Egress
> 2"), and keep them in the same group.

1. Touch and hold the map where the route starts and choose **Route**.
2. **Add Points at End** is on: tap the map to add each point, in order. Change the points as in **Edit a route**
   below.
3. Tap **Route Type** to choose **Driving**, **Walking**, **Bicycle** or **Straight Line**.
4. Optional: set the **Route Options** (see below).
5. Press **Done**.

**Route Options** (all types except Straight Line) are the same as on the server's map, so a shared route takes
the same roads on every device:

- **Driving:** **Avoid Highways**, **Allow Dirt Tracks**, **Avoid Big Towns** and **Fuel Saver** (a lower target
  speed).
- **Walking:** **Avoid Steps**, **Avoid Wet Ground**, and **Trail Difficulty**: **Easy**, **Moderate** (the default)
  or **Hard**. **Use Any Road or Trail** takes the shortest way on any road, track or trail open on foot, busy roads
  too; the other Walking options then do not apply.
- **Avoid Areas In:** a group from the server's map. The route keeps away from that group's markers (100 m around
  each), circles, rectangles and polygons, and does not cross its arrows. A group with more than 400 points in all is
  avoided only in part, and the route's panel says so.
- **Way:** **Best Way**, or the router's **Second Way**, **Third Way** or **Fourth Way**.

Tap the route to see its panel: **Route Type** with the options that are set, **Distance and Time** (set the **Speed** for the time estimate),
**Legs** with each leg's distance and bearing, **Start** and **End**. **Edit Route** changes it again; **Delete**
removes it.

**Navigate a route:** press **Navigate Route** in its panel. A box at the top of the map shows **To End**: the
distance left along the route to its last point, from the nearest place on the route to you. It shows on the
Navigate map, not on the other parts' maps, and stays on after the app is closed. When you are more than 50 m from
the route, the box says **Off Route** and how far the route is. Near the end it says **Arrived**. Tap the box to open
the route's panel, and press **Stop Navigating** to end it. Deleting the route ends it too.

**Reverse a route:** press **Reverse Route** in its panel. The last point becomes the first, and the legs are worked
out again from the new start (a road that is one-way can make the route back different). A shared route is reversed
on all devices.

**Edit a route:** press **Edit Route** in its panel.

- **Move a point:** drag it. A dashed line follows your finger; the route is worked out again when you lift it.
- **Add a point between two:** each leg has a small dot halfway along it. Drag the dot to where the new point
  goes, and lift your finger.
- **Add points at the start or the end:** press **Add Points at Start** or **Add Points at End**, then tap the map
  for each point. Press the button again to stop.
- **Remove points:** press **Remove Points**, then tap each point to remove. A route keeps at least two.
- **Undo** takes back the last change, **Done** keeps the route, and **Back** puts it back as it was (the app asks
  **Discard Changes?** first).

A tap on the map does nothing while you edit, unless you pressed Add Points first. The button that is on has a
green edge, and the text above the buttons says what a tap does now.

Legs along roads and trails are solid. Points stay where you put them: a point off a road or trail gets a line
along the road to the nearest place the route can reach, then a dashed straight line to the point. The panel counts
the legs that end more than about 100 m off the road. A leg the app can't work out is straight and dashed, and the
panel says why: no route was found there, or the device has no routing data for the area and the server is not in
reach. Routes look the same on the server's map in the browser.

While the app works out legs, a note at the bottom of the map says **Working out routes: N legs to go**, and the
route's panel says **Working out N legs…**. A leg still being worked out is not counted as "no route found". A long
leg can take up to 60 seconds.

**Routing data** comes with your offline areas: when you download an area, the app also downloads the server's
routing data for it. **Navigate** › **Map** › **Offline Areas** shows its state under **Routing Data**. The server owner has to
build the **Routing Data** layer on the server first.

Routing data also comes for your routes: while connected, the app downloads the server's routing data for the
places your own routes go (each routing file covers 5° by 5°; not for routes shared by other devices), so a route planned while connected can be changed and
worked out again later with no connection. A new route in a new place starts this download. When you delete the
last route and offline area in a place, the app removes its routing data.

Where the device has no routing data yet, or finds no way with what it has, the app asks the server to work out
the legs while the top of the screen shows **Connected**. When the server gets new routing data, the app asks it
again for the legs it worked out. With no connection, those legs stay straight and dashed, and the app works them out
when the server is back in reach.

> **Tip: place the points to fit the area.** Each leg between two points is worked out on its own, so the
> route takes the way it finds best between them. In a dense area, with many roads or trails close together (a
> town, a city, a network of paths), put the points closer together, at each turn you care about, to keep the
> route on the course you intend. In a sparse area (open country, a long road with few turns), the points can be
> far apart. If a leg takes a road you don't want, add a point on the road you do want. The route is then easy to
> fix by moving or adding one point, and every device draws the same route from the shared points.

**Navigate** › **Map** › **Direction Indicators** and **Leg Distances on Map** choose what a route shows on the map; **Menu** ›
**Settings** › **Route Panel** chooses **Total Distance and Time** and **Leg Details** in its panel.

To share a route, tick **Share with All Devices** in its panel (see [Location sharing](#location-sharing)).

## Track recording

A track is the path you actually travel, recorded from the GPS.

1. Press **Navigate** › **Markers** › **Record Track**. It records at the last **Point Interval** (30 s at first).
2. **Pause** and **Resume** as needed; press **Stop** to save. While recording, **Point Interval** (15 s, 30 s,
   1 min or 5 min) changes it from then on.

While recording, the top of the screen shows **Recording** (or **Paused**); tap it to open **Track Recording**. A saved track appears in the
**Markers** list with its distance and time. Its panel shows **Distance and Time**, moving and stopped time,
**Elevation** and when it was **Recorded**. **Export** sends it as a GPX file to another app. Tracks are not
shared with other devices.

## Remote access

If the server owner has enabled **Remote Connectivity**, a paired device can use the server over the internet. A
device is paired when it [joins the server](#join-the-server) with a join code on the local network. A device that
joined while remote connectivity was off, or connected without a code, is not paired: **Menu** › **Server** says so.
Ask the server owner for a new join code and join again.

Away from the local network the app connects through the internet by itself. The top still shows **Connected**,
and **Menu** › **Server** shows **Connected (remote)**. Maps load more slowly than on the local network. With no
internet, the app shows **Offline** and uses your offline areas.

The connection is encrypted, and the server only lets in devices it paired. This is not a system VPN: there's no
VPN icon, and other apps and VPNs aren't affected. If the server owner removes the device, the app tells you the
next time it tries from the internet; join again with a new code on the local network. **Unpair Device** removes the pairing from
the device. If the owner disables remote connectivity, the app says so and the device stays paired.

If a paired device can't reach the server from the internet, bring it to the local network once: the app then
learns the server's current addresses.

## Your Display Name

One name stands for you in all of **Comms**: on the others' maps (location sharing), in messages, on
push-to-talk, and on the mesh radio. Every **Comms** page (**Messages**, **Push-to-Talk**, **Mesh Radio** and
**Team**, in that order) has a **Display Name** row at the top: tap it, type up to 24 characters, and press
**Save**. All of them change at once.

The mesh radio shows a four-letter short name too. Fieldmap makes it from the Display Name: the initials when
it has several words ("Blue Team Lead" becomes BTL), otherwise its first four letters or digits ("Bravo"
becomes BRAV). With **Read Only** on, the radio keeps a factory-style name on the public channel instead.

## Location sharing

Devices connected to the same server can see each other's locations and share markers. The server owner must
first enable **Location Sharing and Messages** on the server's **Admin** › **Devices** page (step 2); otherwise
the app shows "Location sharing and messages are disabled on the server."

**Share your location:**

1. Set your **Display Name** (see above), if you haven't yet.
2. Go to **Comms** › **Team** and press **Start Sharing**.

A **Sharing** tag shows at the top: amber when your location reaches the server, gray when it doesn't (no
connection or no GPS fix). Tap it to open **Comms** › **Team**. Sharing continues in the background and with the screen off, with a **Location Sharing
Active** notification that has a **Stop Sharing** button. While sharing, Back leaves the app without closing it.

To stop, press **Stop Sharing**, or close the app with **Menu** › **Exit**. Leaving the app or swiping it away
does not stop sharing. When you stop, your location disappears from the other devices at once. The app remembers the setting: if you were sharing when you closed the
app, it starts sharing again the next time you open it.

**Other Devices** show as light blue diamonds with names. A diamond turns gray and fades when that device stops
sending. Tap one to see its **Shared Location**: name, last update, position, distance and bearing. **Comms** ›
**Team** lists them (only the devices of your server; mesh radios are under **Comms** › **Mesh Radio**). You see the others even when you're not sharing yourself.

**Share a marker, arrow, route or shape:** tap it and tick **Share with All Devices**. Every device (and browser on the
server's map) then has it and can change or delete it; the last change wins. Untick to keep it on your device only.
Deleting a shared item asks first and removes it everywhere. Shared items stay on the device when you're offline,
and changes you make offline are sent when the connection returns. With a paired mesh radio, markers, arrows and
routes also go over the mesh (shapes do not). A range card is shared the same way, from its own panel (see
[Range card](#range-card)).

**Battery:** in the background the app sends your location about three times a minute when you move and once a
minute when you don't, and turns the GPS off in between.

Not available yet: groups within a server, and connecting ATAK or other TAK apps.

## Messages

Short text messages between the devices and browsers on your server, and over the mesh radio when the server
can't be reached. Messages through the server need **Location Sharing and Messages** enabled on the server's
**Admin** › **Devices** page (step 2); you don't have to share your own location.

1. Go to **Comms** › **Messages**, or press **Send Message** on someone's **Shared Location** panel.
2. Choose a conversation: **Team Channel** goes to all devices of this server, through the server or over the
   server's private mesh channel; **Direct Messages** lists the people you can write to directly; **Public
   Meshtastic Channel** goes to any Meshtastic radio nearby, over the mesh only, never through the server (only
   with a paired radio).
3. Type up to 140 characters under **New Message** and press **Send**, or the keyboard's Enter. **Insert My
   Location** puts your GPS location, in the coordinate format in use, where the cursor is.

A line under the field says how the message will go (through the server, over the mesh, or waiting for either).
Each message shows **Waiting**, **Sent (Server)**, **Sent (Mesh)**, **Delivered**, or for a group **Delivered to
N**. A mesh message that isn't confirmed also goes through the server after a minute. The app keeps the last 1,000
messages. New messages arrive in the background with a notification until you **Exit**; the notification opens the
conversation. In the app, a **N New** tag at the top shows unread messages; tap it to read them. The **Comms** symbol in the bar
is red while messages are unread.

At the top of **Comms** › **Messages**, for all conversations at once:

- **Mark All Read** clears every **New** mark and the **N New** tag. The **Comms** symbol turns back from red,
  unless push-to-talk recordings are still waiting to be heard.
- **Delete All** deletes every message on this device, also those still waiting to be sent. It asks first and
  can't be undone. The server and the other devices keep their copies; a copy that arrives again later (for
  example over the mesh) stays out.

## Mesh radio

With a [Meshtastic](https://meshtastic.org) radio paired over Bluetooth, the app keeps sharing locations, markers,
routes and messages with nearby devices when nobody can reach the server.

The mesh radio is optional. The server's administrator switches it on under **Admin** › **Services** on the server.
Until then, the app shows nothing of the mesh: no **Mesh Radio** page, no **Public Meshtastic Channel**, and no
**Mesh Nodes** layer. The app remembers the setting while the server is out of reach. When the administrator
switches it off, the app lets go of the radio but keeps its pairing, so it connects again without pairing once
the mesh radio is back on.

**Pair a radio:**

1. Turn on the radio and the device's Bluetooth.
2. Go to **Comms** › **Mesh Radio** and press **Pair Radio**. Allow **Nearby Devices** when Android asks.
3. Tap your radio under **Radios Nearby**.
4. Enter the radio's PIN when Android asks (radios with a screen show it there; the factory PIN is often 123456).
   Fieldmap then sets a new PIN and shows it under **Bluetooth PIN**: note it to pair the radio again later.
5. If the status says **Region Required**, choose your **Region**.

The app sets the radio up as a **Client** and gives it the server's private channel. It gets that channel the first
time it connects to the server with location sharing enabled; until then the status says **Waiting for Server
Channel**. Locations and markers only travel on that private channel. **Read Only** keeps the radio quiet on the
**Public Meshtastic Channel**.

Over the mesh, your location goes out about once a minute while you move and every ten minutes while you don't.

**Comms** › **Mesh Radio** › **Mesh Nodes** lists other Meshtastic radios heard in the last two hours. **Comms** ›
**Team** lists only the devices of your server, not these radios. **Navigate** › **Map** › **Layers** › **Mesh
Nodes** draws those that report a location as green triangles. Tap one for its details; **Trace Route** shows the hops to it and back, with signal
strength.

**Details** shows the radio's **Model**, **Firmware**, **Battery**, **Region** and **Channel**. The battery level
updates each time the radio reports it to the device by itself; the app asks the radio for nothing, so this costs no
extra battery on the device or the radio. **Forget Radio**
unpairs it.

## Push-to-talk

Talk to your team like a radio, through the server. The server owner must first enable **Push-to-Talk** on the
server's **Admin** › **Services** page. It works on the server's network and, on a paired device, from outside.
It does not go over the mesh radio.

**Switch it on:**

1. Go to **Comms** › **Push-to-Talk** and tick **Push-to-Talk**. Allow the **Microphone** when Android asks.
2. If you have no **Display Name** yet, set it at the top of the page: the others hear you under it.
3. Under **Talk To**, tick **Team Channel** (all devices of this server) or one person. The list shows who is
   connected to push-to-talk now.

While it's on, a round **PTT** button floats on the map, in **Navigate** and **Range Card**, at the lower left.
It shows whom it talks to. Hold it to talk: it shows **Wait** while the server is asked; after the beep the
button and the strip at the top turn red, with **TX** and whom you talk to, and you're on the air. Speak; let go to stop. One person talks at a time; if
someone else is talking, you hear a low tone and the app says who. A transmission stops after 60 seconds.
**Comms** › **Push-to-Talk** has a **Hold to Talk** button too.

The button is red while you talk and amber with the speaker's name while you hear someone. While another device's
voice comes in, the strip at the top turns green and shows **RX** and that person's Display Name ("to you" when
they talk to you alone). The name stays for 10 seconds after they let go, or until the next voice starts. Voices play by
themselves, also with the app in the background or the screen off, until you **Exit**. A voice to you alone
plays over one to the team (that one is in **Recordings**).

**Recordings** lists every transmission to you, from you, and to the team, kept on the server for 7 days. Tap one
to play it, again to stop. One you missed (not heard live, not played yet) is marked **New**, and the **Comms**
symbol in the bar turns red until you play it.

**Weak connections.** Push-to-talk is made for poor mobile coverage: about half a kilobyte per second of
speech (see Voice Quality), and a voice is held back a little before it plays (more on a slow connection), so
that it plays without gaps. What you say is never lost:

- The microphone starts when you press, so your first words aren't cut off while the server is asked.
- If the connection breaks while you talk, the app keeps recording until you let go, then sends the whole
  transmission when the connection is back. It replaces the broken recording on the server, and the others
  see it as **New**.
- With no connection at all, the button shows **Rec** (amber, not red: you are not on the air). Hold it and
  speak; the recording goes to the server as soon as it can be reached. **Comms** › **Push-to-Talk** shows how
  many recordings are waiting to send. They are kept on the device for 7 days.
- A recording that didn't download completely continues where it stopped the next time you play it.

**Voice Quality** (under **Comms** › **Push-to-Talk**) sets what your device talks with. All three are
[Codec 2](https://github.com/drowe67/codec2), a speech codec made for radio links:

| Voice Quality | Codec 2 rate | Data per second of speech | Sound |
|---|---|---|---|
| **High** | 3200 bit/s | about 0.5 kB | the clearest |
| **Medium** (the default) | 1600 bit/s | about 0.4 kB | clear, with a robotic edge |
| **Low** | 700 bit/s | about 0.3 kB | the least data; takes getting used to |

Each device plays all three, so two devices may use different settings. The app sends half a second of
speech at a time, so the others hear you about half a second later.

Your voice goes to the server, which keeps each recording for 7 days. Anyone on the server's network can play the
recordings while push-to-talk is on there.

## NetBird VPN

Some internet connections, such as Starlink, don't let the server be reached through a router port. For those, the
server owner can choose **NetBird VPN** as the remote connectivity method. **There is nothing to set up in the
app.** The device gets what it needs when you pair it, or, if it was paired before, the next time it is on the
local network.

Away from the local network, the app tries the server's direct addresses first and uses NetBird only if none
answers. The top shows **Connected** either way, and **Menu** › **Server** says when the connection goes through
NetBird.

What to expect:

- Connecting takes a few seconds longer.
- It uses more battery while connected, because the NetBird client keeps a connection open. The client stops on
  the local network, when you exit the app, and one minute after the app leaves the screen (unless you're sharing).
- The map may load more slowly if the connection goes through a NetBird relay.
- The NetBird client is built into the app, not a system VPN, and adds about 65 MB to the app's size.

Download your offline areas on the local network, not over NetBird, when you can.

If the owner runs several servers in one NetBird account, each server can keep its devices apart from the others
(**Network Isolation** on the server). The app does the same either way: a device reaches only the server it is
paired with.

The server owner can see the device (as "Fieldmap" with its make and model) in their NetBird dashboard. The setup
key is stored encrypted on the device and never shown. **Unpair Device** deletes it.

## Range card

A range card is a map of the ground you cover, with targets you placed ahead of time. **Range Card** in the bar
puts the map in range card mode until you press another bar item:

- Every target is a numbered dot with a label beside it: its range, and the elevation correction for your rifle
  and load (for example **642 yd** / **U 5.1**). A target the terrain hides says **No LOS**.
- **Tap any spot** on the map: its range and correction show at once. **Keep as Target**, beside the spot's title, saves it
  with the next number; the panel's back arrow or **X** drops it. No typing is needed. A spot's panel is laid out
  as a target's, so the correction is in the same place either way.
- **Tap a target** (on the map or in the list): the correction in large type (up or down, left or right, and the
  clicks), then the range, the direction, the shot angle and whether the line of sight is clear. Directions are
  given twice: magnetic (**M**, for a compass) and grid (**G**, for a protractor on the MGRS grid), for example
  **156° M · 151° G**; so are the sector's limits, the list and the PDF.
  **Previous** and **Next** step through the targets. **Details** has the rest. Type a **Name** if you want one;
  **Delete Target** removes it (its number is not used again).
- **Measured Range**: type what a rangefinder reads for a target. Its correction then uses that range, not the
  map's. Empty the field to go back to the map's range.
- **Move**: press it in a target's panel, then tap the target's new place. A **Measured Range** it had is cleared:
  it was for the old place.
- **Color**: under **Details**, choose the target's color from the markers' twelve. Its dot on the map, its title
  in the panel and its dot in the list take it. A new target is red.
- **Touch and hold** the map for **Target** (kept at once) or **Observation Position**.

**The card's view.** As on a paper card, the map is drawn from your position:

- **Rings** every 200 yd (200 m in metric) out to 1,400, faint and dashed, each with its distance. With a
  sector they are arcs across it, a little past each limit; the limits run on a step past the last ring.
- **Observation Position** (or **Lock Position**) then asks for the sector, on a card that has none yet: **tap the
  left limit**, then **tap the right limit**. A card that has a sector keeps it; **Set Sector** asks again. The limits are the two lines of the V from your position; they are drawn out to the last ring.
  The map turns so that the middle of the sector is up, with your position at the bottom just above the panel,
  and zooms so that the last ring fits above it. **Skip Limits**: one tap on what you are watching is enough. **Use Compass**: point the phone that way.
- A small north arrow shows at the top left while the map is turned. Leave the Range Card and north is up again.
- **Lock** (the button on the map, under the zoom buttons) holds this view: your position stays at the bottom
  center whatever the panel does and however you turn the phone. It is on after you set the position or the sector.
  While it is on, drag the map with one finger to look around: it goes back when you lift the finger. Two fingers
  (and the zoom buttons) zoom in and out with your position staying in its place. Press **Lock** again to let go:
  the map then stays exactly where you put it, also after you used another part of the app and came back. Press
  **Lock** once more to return to the card's view, at the zoom the map has.
- **Set Sector** asks for the limits again; **Clear Sector** removes them. A target outside the limits says
  **Outside**.

**Targets and markers together.** The Range Card shows only the card in use. Navigate's map shows all your cards:
their targets as numbered dots with their names, the card in use with its locked observation position as a blue
dot with its rings and limits, and every other card's observation position as a gray square with the card's name,
with its rings and limits in thinner gray lines. So a leader sees at once which ground each position covers. The
other cards' ring distances and target names show from zoom 13 in, where they leave room for other labels. A tap on a target opens it in the Range Card; a tap on a gray square opens that card. Either
way that card becomes the one in use. Navigate's markers, routes and shapes show on the Range Card's map;
a tap on a marker there measures the marker's own place, and **Keep as Target** takes its name. A marker's panel
has **Add to Range Card**. Each side can hide the other: **Navigation Markers** in the Range Card's panel, and
**Navigate** › **Map** › **Layers** › **Range Card**.

The card's panel holds what all targets share:

- **The rifle and load** (tap to switch), and where the card is measured from.
- **Wind**: the speed with **−** and **+**, and the direction it comes from (N, NE, E…). Every target takes its own
  crosswind from it, so one change corrects them all.
- **Weather**: tap to update the temperature; the pressure is read from the phone's barometer. Weather
  updated more than 3 hours ago is marked in amber.
- **Lock Position**: by default the numbers follow your GPS position. Lock it once you are in place, so that the
  numbers stay put while the GPS position wanders. **Observation Position** in the Add menu locks the card to a spot on
  the map, to prepare a card before you are there. **Use GPS Position** goes back.

**Several cards, PDF and file.** The row with the card's name at the foot of the panel opens:

- **New Card** and **Rename**; with more than one card, the list to switch between them. **Delete Card** removes
  the one in use with its targets.
- **Export PDF**: the card as on paper. Targets not measured yet are measured first. The sector is drawn from your position (rings, limits, each target's number
  where it lies), with the table under it: number, description, direction, range, elevation, wind and notes.
- **Export File** and **Import File**: a card as a file, for another phone or as a copy. An imported card comes in
  as a new card; it never changes one you have.

**Sharing a card.** Tick **Share with All Devices** in the card's panel. The card then goes to every device of your
server, and over the mesh with a paired mesh radio, the way a shared marker does: everyone has it in their list of
cards, marked **shared**, and can change it or delete it, and the last change wins. A notice says when a card comes in
from another device; the card you are using stays open. What is shared: the card's name, its observation
position (when it is locked), its sector and wind, and each target with its number, name, color and measured range.
Each device keeps its own rifle, load and weather, so the corrections are worked out on each phone for its own
rifle. Untick to keep the card on your device only. **Delete Card** on a shared card deletes it on all devices.
Two people adding a target at the same moment can give two targets the same number. Over the mesh each target
is one message, sent about every 15 seconds, so a big card takes a few minutes to reach everyone. Older versions of
the app show shared targets as plain markers; editing one there can drop it from the card.

Without a rifle and load the card shows ranges and directions only. Without terrain heights for the area (an
offline area brings them), a target says **Level ground assumed**. The cards and their targets are saved on the phone. The line of sight is checked from an eye 1 ft above the ground to a point 2 ft
above it at the target. The default elevation data is a 30 m surface model that includes treetops and roofs: use
map distances to plan, and a rangefinder to shoot.

## Ballistics

A ballistic calculator for rifle shooters: key in a range and read the scope correction. It is **Ballistics** in
the bar. For targets on the map, use the [Range card](#range-card), which uses the same rifle, load and weather.
How it works and how it was checked: [Ballistics](ballistics.md).

Units are imperial (yards, inches, fps, °F, inHg) unless you choose **Metric** under **Ballistics** › **Rifle and
Load**; bullet weight is always in grains. Corrections show in the **Correction Units** you choose there (MOA,
MIL, or both), and in clicks of your turret.

### Set up

The first time, **Ballistics** shows **Set Up**. It takes three steps; the line at the top shows where you are (**1 Rifle › 2 Load › 3 Zero**):

1. **Rifle**: name, **Sight Height** (center of the bore to center of the scope), **Zero Distance**, **Twist Rate**
   and direction, **Turret Units** and **Click Value**.
2. **Load**: one from the **Load Library**, or your own: **Bullet Weight**, **Ballistic Coefficient (BC)** with its
   **Drag Model** (G1 or G7, as the maker gives it), **Muzzle Velocity**. **Bullet Length** is needed for spin
   drift. **Minimum Energy** and **Minimum Velocity** are optional warnings; **Kill Zone** sets the maximum
   point-blank range.

The **Load Library** (**Rifle and Load** › **Loads**) holds **My Loads** and the **Factory Loads**:

- **Factory Loads**: published data of common hunting and match loads, and of US military loads: 5.56x45 NATO
  (M193, M855, Mk 262 Mod 1) and 7.62x51 NATO (M80, M118LR, M852, Mk 316 Mod 0). Each names its sources under
  the load. A velocity is from the test barrel the source names (for military loads the Army measures it 78 ft from
  the muzzle, and the app works out the muzzle velocity from it): chronograph your rifle and change it. M855A1,
  M80A1, Mk 318 and the old M118 are not there, because no BC is published for them.
- **My Loads**: your own. Open a load and press **Add to My Loads** to keep a copy there, for example a factory
  load with your chronographed velocity. A load of the same name is replaced (**Update in My Loads**). Tap one in
  the library to **Use** it for the rifle you're setting up, or to remove it. My Loads stay when you delete a rifle.
3. **Zero**: the path at 25 to 300 yd, the **Maximum Point-Blank Range** for your kill zone, and the zero that gives
   the longest one. Shoot a group at the zero distance; if it hits where you aim, press **Confirm Zero**.

Rifles and loads can be added and changed later under **Ballistics** › **Rifle and Load**.

### The calculator

**Ballistics** in the bar opens one screen. The correction stays at the top:

- **UP 13.5 MOA · 54 Clicks**, **RIGHT 0.8 MOA · 3 Clicks**: dial these. With **MOA and MIL** chosen, the other unit
  is under them.

Under it, top to bottom:

- **The rifle and load**: tap to switch to another.
- **Range**: tap the field and type it on the phone's keyboard. The correction follows every digit.
- **Wind**: tap for **−** and **+** (the speed) and the clock (where it comes from: 12 from the target, 3 from the
  right, 9 from the left).
- **Shot Angle**: tap for **Up**, **Down** and **Level**, a degree at a time, or **Use Phone Tilt**: lay the phone on
  the rifle along the barrel, its top toward the target, hold it still and press **Use**.
- **Weather**: tap to update the temperature; the pressure is read from the phone's barometer.
- **Details**: drop, wind drift, velocity, energy and time of flight; the **Wind Bracket** (5, 10 and 15 mph full
  value); the **Lead** for a moving target; warnings (below your minimum energy or velocity, near the speed of sound,
  bullet not stable).
- **Drop Table** and **Rifle and Load**.

### Rifle and Load

**Rifles**, **Loads** and **Zero**, then **Units** and **Correction Units**. **Advanced** (closed until
you open it) holds what is seldom changed: **Spin Drift**, the **Wind Bracket**, **Target Speed**,
**Humidity**, and the **Pressure Type** with the **Pressure** (**Station** is the pressure where you are; a weather
report's is **Sea Level** and needs the **Altitude**).

### Drop table

**Ballistics** › **Drop Table** (at the foot of the calculator): four columns from **Start** to **End** every **Step**: the range, the dope (the
elevation correction), the wind correction for the **Wind** you set, and the velocity. The corrections are in the
**Correction Units** chosen in **Rifle and Load**: MOA, MIL, or both side by side. It uses the calculator's weather and shot angle. **Export PDF** saves a full page (Letter, or A4 in
metric) or a **3×5 Card** to tape to the stock.

## Terrain: viewshed and radio coverage

**Menu** › **Terrain** has the terrain tools of the server's map (its **Terrain** tab), worked out on the phone from
the same elevation data, with the same settings and colors:

- **Viewshed**: what can be seen from a point. Where to watch from, and what a position can and can't see.
- **Radio Coverage**: where a VHF or UHF radio can probably reach from a point.

1. Under **Analysis**, choose **Viewshed** or **Radio Coverage**.
2. Tap the map to place the **Observer** (the **Transmitter**), or press **Enter Coordinates** and type MGRS, UTM, or
   latitude and longitude (decimal degrees or degrees, minutes and seconds). Tap again to move it.
3. Set the heights and the range. Each height has presets and **Other** for any value.
   - Viewshed: **Observer Height (AGL)** (**Prone**, **Kneeling**, **Standing**) and **Target Height (AGL)**
     (**Ground** means "can I see the ground there"; **Person** or **Building**: something that tall standing there).
   - Radio Coverage: the **Frequency** (presets for MURS, 2 m and 70 cm amateur, GMRS/FRS and 915 MHz LoRa, or
     **Custom**), the **Transmitter Antenna Height** and the **Receiver Antenna Height** (**Handheld**, **Vehicle
     Roof**, **Mast**).
   - **Radius**: 1 km to 25 mi (40 km). A wide radius takes longer, most of all for Radio Coverage.
   - **Overlay Opacity**: how strongly the colors lie on the map, 0 to 50 %.

The result is worked out as soon as a point is placed, and again after every change.

**To find a good place**, for a radio or to watch from: keep the panel low or folded and tap one place after
another. Each tap moves the point there (**Tx** for a transmitter, **Obs** for an observer) and colors the map from
it. The line under the settings says how much of the circle is reached or seen, and the legend how much each color
covers: compare the numbers from one place to the next.

- **Viewshed**: purple is ground that is seen; orange is where the ground is hidden but the target shows; no
  color is not seen.
- **Radio Coverage**: green is clear (line of sight, 60 % of the Fresnel zone clear); yellow is marginal (line of
  sight, the zone partly blocked); orange is behind one ridge (up to 20 dB extra loss); no color is blocked.
- **Link Budget** (Radio Coverage): enter the transmit power, the antenna gains, the cable loss and the receiver
  sensitivity, and tick **Color by Link Margin**. The map is then colored by how much signal is to spare: 20 dB or
  more, 10 to 20 dB, 0 to 10 dB, none. The defaults are a 5 W handheld with its stock antenna and a receiver sensitivity of −100 dBm: cautious (a good receiver hears about −116 dBm), to leave room for noise and clutter.
- **Advanced**: the earth radius factor k for refraction (7/6 for sight, 4/3 for radio).

The colors lie on the ground of the map, lakes and rivers included, and under what is drawn on it: contour lines,
shores, streams, roads, trails, buildings and names stay on top and readable. A dashed circle marks the radius. The result stays on the map, also in Navigate and the Range Card and
after the app was closed, until you press **Clear**. The app does not have the server's point-to-point profile.

The elevation data comes from the server; away from it, the tools work where an offline area was downloaded.
Both are planning estimates from terrain alone: no trees, buildings or clutter loss, and for radio no reflection
or ducting and one ridge at most. Real coverage is usually worse in forest and towns. The radio model is for VHF
and UHF line of sight, not CB or HF. The grid is as fine as the data, and coarser for a large radius.

## Permissions and privacy

| Permission | Why |
|---|---|
| Location | To show where you are, and to share it with your team when sharing is on. Asked in setup when **Share My Location** is on, or the first time you press **Lock**; "while the app is in use" only. Your location stays on the device unless you start sharing. |
| Notifications | To tell you about new messages, and to show that sharing is on (Android 13 and newer). Asked when the app opens; after a join link, in setup instead, with this reason first. Sharing also works without it. |
| Microphone | To talk on push-to-talk, only while you hold the **PTT** button. Asked in setup when **Push-to-Talk** is on, or when you switch it on. |
| Nearby Devices (Bluetooth) | To find, pair and talk to a Meshtastic radio. Asked when you press **Pair Radio** or **Connect** under Mesh Radio. |
| Background location | To keep sharing when the app is not on screen, only while sharing. |
| Keep awake | For the few seconds it takes to send one location from the background. |
| Network | To reach your server. Plain `http` is allowed because a server on a local network has no certificate. |

Ballistics keeps your rifles and loads on the device only. The phone's barometer is read only when
you press **Update** under **Weather**, and its tilt sensor only while **Use Phone Tilt** is open.

The [debug log](#debug-log) is off unless you turn it on, stays on the device, and leaves it only when you share it.

There is no account, no advertising and no analytics. The app only connects to the server you set, and to the
server's NetBird network if the owner set one up. A join link only opens a server whose address is on a local network
(whatever the router calls it), and the join code is never written to a log.

**Find Server** checks up to 254 neighboring addresses on the Wi-Fi network for a server, on the web port and then
on port 8080. It only runs when you press the button, and only on a private network.

If the server's Wi-Fi has no internet, Android may send app traffic over mobile data instead. When the server
doesn't answer, the app reaches it over the Wi-Fi directly; there's nothing to set.

## Troubleshooting

| Problem | What to do |
|---|---|
| The top shows **No Server**. | Tap it (or go to **Menu** › **Server**) and connect. |
| **Find Server** finds nothing. | Check the device is on the local network, then type the **Server Address** and press **Connect** (or **Join Server** with a join code). |
| **Join Server** says the code isn't valid or has expired. | A code works once, for 10 minutes. Ask the server owner to press **Add Device** again. After several wrong codes the server waits 10 minutes before it takes another from this device. |
| **Open in Fieldmap** does nothing. | Install the app first (**Download App**), then press **Open in Fieldmap** again. Or type the code under **Menu** › **Server**. |
| A join link says it **is not for a server on a local network**. | The link's server name leads to an address on the internet, or to none from where you are. Connect to the server's network and open the link again, or type the **Server Address** and join code under **Menu** › **Server**. |
| The top shows **Offline**. | There's no connection to the server. Go back to the local network, or (if paired) to a place with internet. Your offline areas still work. |
| The map is blank offline. | That area isn't downloaded. Download offline areas on the local network before you go. |
| An area shows **Incomplete**. | Open the app on the local network; the download carries on. |
| **Menu** › **Server** says **Not paired**. | Ask the server owner to enable Remote Connectivity and press **Add Device**, then join again with the new code. |
| A paired device can't connect from the internet. | Bring it to the local network once so it learns the server's current addresses. |
| The app says location sharing and messages are disabled on the server. | The server owner must enable **Location Sharing and Messages** on the server's **Admin** › **Devices** page (step 2). |
| Nobody sees my location. | Check the **Sharing** tag is amber. The others must start sharing too. |
| A route has dashed straight legs. | No way was found, or there is no routing data there. Connect to the server: the app asks it for those legs and downloads the routing data for the route. Add points closer together (see [Routes](#routes)). |
| **Comms** has no **Mesh Radio** page. | The mesh radio is off on the server. Ask the server's administrator to switch it on under **Admin** › **Services**, then connect to the server once. |
| The mesh radio says **Waiting for Server Channel**. | Connect to the server once while Location Sharing and Messages is enabled on it. |
| The mesh radio can't be found or connect. | Turn on Bluetooth and the radio, allow **Nearby Devices**, and keep the radio close. To start over, press **Forget Radio** and pair again. |
| Sharing stops in the background. | Some phones' battery savers stop background apps. Open the app again, or exclude Fieldmap from battery saving. |
| Something else goes wrong. | Record a [debug log](#debug-log) and send it to whoever helps you. |

### Debug log

When something goes wrong and you want help, a debug log shows what the app did.

1. Go to **Menu** › **Settings** and turn on **Debug Log**.
2. Do again what went wrong.
3. Press **Share Log** and choose how to send it (email, a messenger, or save it to a file).
4. Turn **Debug Log** off again. **Delete Log** removes the log from the device.

While it is on, the app writes in detail what it does, also after a restart and while it runs in the background:
what you tapped and which panels opened, every request to the server with its answer and time, GPS fixes (their accuracy, not where), map
styles, the server connection, push-to-talk, MapLibre's messages, and crashes with their details. The **Settings**
row of the **Menu** shows **Debug Log On** as a reminder. The log keeps the newest 4 MB; older lines go first. Times are in
UTC.

The shared file is plain text: you can read it before you send it. No exact position goes into it: map taps and route points are rounded to
about 1 km. It holds the area you were in, the server's address
and what you did in the app. It never holds passwords, access codes, keys, certificates, or what you type into a
field; device IDs are cut to their last four characters. The log is for private troubleshooting only: send it
only to the person who helps you, and never post it anywhere public.

For developers: each part of the app logs under its own tag (for example `FieldmapVoice`, `FieldmapHttp`,
`FieldmapPanel`, `FieldmapGps`, `FieldmapUi`), also to Android's log while the debug log is on, so
`adb logcat -s FieldmapVoice` shows one part only.
