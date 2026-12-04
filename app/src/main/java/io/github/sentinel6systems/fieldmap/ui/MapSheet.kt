package io.github.sentinel6systems.fieldmap.ui

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.server.StyleChoice
import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.mesh.MeshRadio
import io.github.sentinel6systems.fieldmap.offline.Areas
import io.github.sentinel6systems.fieldmap.offline.Estimate
import io.github.sentinel6systems.fieldmap.offline.RoutingFiles
import io.github.sentinel6systems.fieldmap.offline.SavedArea
import io.github.sentinel6systems.fieldmap.offline.StyleSources
import io.github.sentinel6systems.fieldmap.offline.Tiles
import io.github.sentinel6systems.fieldmap.offline.bytesText
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/**
 * Navigate's Map page: the panel with Map Style, Offline Areas and Layers; the Offline Areas list; and
 * Download Area, the frame over the map with its size worked out as the map moves.
 */
class MapSheet(private val a: MainActivity, private val p: Panels) {
    // The Download Area screen's moving parts.
    private var estimateJob: Job? = null
    private var estimateText: TextView? = null
    private var downloadButton: View? = null
    private var areaName: EditText? = null
    private var styleRow: LinearLayout? = null
    private val sources = StyleSources()

    private fun add(v: View) = p.add(v)
    private fun show(s: Screen) = p.show(s)
    private fun hideKeyboard() = p.hideKeyboard()
    private fun number(n: Long) = NumberFormat.getIntegerInstance().format(n)

    /** Download Area closes: its size estimate stops. */
    fun leave() { estimateJob?.cancel() }

    /* ---------- the Map panel ---------- */

    /** Map Style (a tap switches, the panel stays), Offline Areas, and the Layers drawn over the map. */
    fun map() {
        add(a.label("Map Style", top = 10))
        styles()
        add(a.label("Offline Areas"))
        val canSave = a.reachable && a.currentStyle() != null
        add(a.button("Download Area", Kind.PRIMARY) { a.startFraming() }.apply { enable(canSave) })
        val saved = a.areas.list
        add(a.row("Offline Areas", (if (saved.isEmpty()) "None" else "${saved.size} downloaded · ${bytesText(a.areas.storedBytes())}") +
            (a.areas.downloading?.let { " · Downloading ${it.percent}%" } ?: "")) { show(Screen.AREAS) }.apply { layoutParams = lp(top = a.dp(8)) })
        add(a.label("Layers"))
        val prefs = a.prefs
        add(a.check("MGRS Grid Lines", "100 km, 10 km, 1 km or 100 m lines by zoom, with their numbers at the top and left edges of the map.", prefs.gridLines) {
            prefs.gridLines = it; a.gridChanged(); p.rebuild(Screen.MAP)
        })
        add(a.check("Range Cards", "All range cards on this map: numbered targets, and each card's observation position with its rings and limits (blue: the card in use; gray: the other cards). A tap on a target opens it in the Range Card.", prefs.cardOnMap) {
            prefs.cardOnMap = it; a.rangeCard.draw(); p.rebuild(Screen.MAP)
        })
        if (MeshRadio.enabled && prefs.radioAddress != null) add(a.check("Mesh Nodes", "Other Meshtastic radios that report a location, as green triangles.", prefs.meshNodesOnMap) {
            prefs.meshNodesOnMap = it; a.nodesChanged(); p.rebuild(Screen.MAP)
        })
        add(a.check("Direction Indicators", "Chevrons along routes show the direction of travel.", prefs.routeDirection) { prefs.routeDirection = it; a.routesChanged(); p.rebuild(Screen.MAP) })
        add(a.check("Leg Distances on Map", "Each leg's distance as a label on the route.", prefs.routeLegLabels) { prefs.routeLegLabels = it; a.routesChanged(); p.rebuild(Screen.MAP) })
    }

    private fun styles() {
        val all = a.prefs.styles
        if (all.isEmpty()) {
            add(a.body("Connect to a server first. The map styles come from the server.", muted = true, top = 4))
            add(a.button("Server") { p.open(Screen.SERVER, Screen.MAP) }.apply { layoutParams = lp(top = a.dp(12)) })
            return
        }
        val current = a.currentStyle()
        val chosen = StyleChoice.chosen(all, a.prefs.styleId)
        // Automatic, where the server has the two styles made for it: by day and by night.
        val day = all.firstOrNull { it.id == StyleChoice.DAY }
        val dark = all.firstOrNull { it.id == StyleChoice.NIGHT }
        if (day != null && dark != null) add(a.row("Automatic", "${day.name} in the light theme, ${dark.name} in the dark theme" + (if (chosen == null && current != null) " · now ${current.name}" else ""),
            icon = if (chosen == null) R.drawable.ic_check else null) { a.chooseAutomatic() })
        for (style in all) {
            val saved = a.areas.list.count { it.styleUrl == style.url }
            val detail = if (saved > 0) "$saved offline area${if (saved == 1) "" else "s"}" else if (!a.reachable) "Not downloaded" else null
            // The tick is on what was chosen: with Automatic, on Automatic.
            val ticked = if (day != null && dark != null) style.id == chosen?.id else style.id == current?.id
            add(a.row(style.name, detail, icon = if (ticked) R.drawable.ic_check else null) { a.chooseStyle(style) }
                .apply { if (style.id != current?.id && saved == 0 && !a.reachable) alpha = 0.55f })
        }
    }

    /* ---------- saved areas ---------- */

    fun areas() {
        // Opening the list looks for new or missing routing files too (at most twice a minute).
        a.syncRouting(notWithin = 30_000)
        val canSave = a.reachable && a.currentStyle() != null
        add(a.button("Download Area", Kind.PRIMARY) { a.startFraming() }.apply { layoutParams = lp(top = a.dp(12)); enable(canSave) })
        if (!canSave) add(a.body("Connect to the server to download an area.", muted = true, top = 8))
        if (a.areas.list.isEmpty()) add(a.body("No offline areas. Download an area to use the map without a connection to the server.", muted = true, top = 14))
        else {
            add(a.label("Downloaded Areas"))
            for (area in a.areas.list) add(areaCard(area))
        }
        // The routing files that come with the areas and the routes, for routes along roads and trails.
        val routing = a.routingFiles
        add(a.row("Routing Data", routing.downloading?.let { "Downloading ${it.removeSuffix(".rd5")} · ${routing.percent}%" }
            ?: routing.stored().let { files ->
                val have = if (files.isEmpty()) "None" else "${files.size} file${if (files.size == 1) "" else "s"} · ${bytesText(routing.storedBytes())}"
                have + when (routing.check) {
                    RoutingFiles.Check.NOT_YET -> if (files.isEmpty()) " · Not checked yet" else ""
                    RoutingFiles.Check.NO_ANSWER -> " · No answer from the server"
                    RoutingFiles.Check.NONE_ON_SERVER -> " · The server has no routing data"
                    RoutingFiles.Check.NOT_COVERED -> " · The server's routing data does not cover your offline areas or routes"
                    RoutingFiles.Check.FAILED -> " · Download failed, retrying later"
                    RoutingFiles.Check.DONE -> ""
                }
            }, icon = null))
        if (a.areas.list.isEmpty()) return
        add(a.label("Updates"))
        add(a.body("When the server has new maps, update your offline areas. The app downloads all areas again.", muted = true))
        add(a.button("Update All") { confirmUpdate() }.apply { layoutParams = lp(top = a.dp(10)); enable(a.reachable && a.areas.downloading == null) })
    }

    private fun areaCard(area: SavedArea): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = lp()
        val detail = when {
            area.downloading -> "Downloading ${area.percent}% · ${bytesText(area.bytes)}" + if (area.waiting) " · Waiting for server" else ""
            !area.complete -> "Incomplete · ${bytesText(area.bytes)}"
            else -> "${area.styleName} · Detail ${area.maxZoom} · ${bytesText(area.bytes)} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(area.created))}"
        }
        addView(a.row(area.name, detail) { a.showArea(area) })
        if (area.downloading) addView(LinearLayout(a).apply {
            setBackgroundColor(a.color(R.color.line))
            addView(View(a).apply { setBackgroundColor(a.color(R.color.sig)) }, LinearLayout.LayoutParams(0, a.dp(6), area.percent.toFloat()))
            addView(View(a), LinearLayout.LayoutParams(0, a.dp(6), 100f - area.percent))
        }, lp())
        addView(a.button("Delete", Kind.DANGER) { confirmDelete(area) }.apply { layoutParams = lp(top = a.dp(8)).apply { bottomMargin = a.dp(14) } })
    }

    private fun confirmUpdate() {
        AlertDialog.Builder(a)
            .setTitle("Update All Areas?")
            .setMessage("The app downloads all offline areas again from the server. Keep the app open until the download completes.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Update") { _, _ -> a.areas.updateAll() }
            .show()
    }

    private fun confirmDelete(area: SavedArea) {
        AlertDialog.Builder(a)
            .setTitle("Delete \"${area.name}\"?")
            .setMessage("The maps for this area will be removed from this device.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> a.areas.delete(area); a.syncRouting(); a.ballistics.areaDeleted(area) }
            .show()
    }

    /* ---------- save a new area ---------- */

    fun save() {
        add(a.body("Move and zoom the map to fit the area in the frame.", top = 12))
        add(a.label("Area Name"))
        val used = a.areas.list.map { it.name }.toSet()
        val name = generateSequence(a.areas.list.size + 1) { it + 1 }.map { "Area $it" }.first { it !in used }
        areaName = a.field("Area Name", name, max = Drawings.MAX_LABEL) { hideKeyboard() }.also(::add)
        // The area downloads in the style on screen: chosen here too, without leaving the frame.
        if (a.prefs.styles.size > 1) {
            add(a.label("Map Style"))
            styleRow = a.row(a.currentStyle()?.name ?: "None", "The area downloads in this style. Download it again for another style.") { chooseStyle() }.also(::add)
        }
        add(a.label("Detail Level"))
        val depths = ArrayList<View>()
        add(LinearLayout(a).apply {
            for (z in Tiles.DEPTHS) addView(TextView(a).apply {
                text = z.toString()
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(a.color(R.color.ink))
                setBackgroundResource(R.drawable.bg_control)
                contentDescription = "Detail Level $z"
                isSelected = z == a.prefs.areaZoom
                setOnClickListener { hideKeyboard(); a.prefs.areaZoom = z; depths.forEach { it.isSelected = it === this }; estimate() }
                depths += this
            }, LinearLayout.LayoutParams(0, a.dp(52), 1f).apply { if (childCount > 0) marginStart = a.dp(6) })
        })
        add(a.body("Level 14 includes all map detail. Lower levels download faster but show less detail.", muted = true, top = 8))
        estimateText = a.mono("", 15f, muted = false).apply { layoutParams = lp(top = a.dp(14)); minLines = 2 }.also(::add)
        val download = a.button("Download", Kind.PRIMARY) { download() }
        downloadButton = download
        add(a.buttons(a.button("Cancel") { show(Screen.AREAS) }, download, top = 14))
        download.enable(false)
        estimate()
    }

    /** Map Style in Download Area: the map switches to it, and the size is worked out again. */
    private fun chooseStyle() {
        val all = a.prefs.styles
        AlertDialog.Builder(a)
            .setTitle("Map Style")
            .setSingleChoiceItems(all.map { it.name }.toTypedArray(), all.indexOfFirst { it.id == a.currentStyle()?.id }) { dialog, i ->
                dialog.dismiss()
                a.chooseStyle(all[i])
                // The row's name: the rest of the panel (the name being typed) stays as it is.
                (styleRow?.getChildAt(0) as? LinearLayout)?.let { (it.getChildAt(0) as? TextView)?.text = all[i].name }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Counts the tiles in the frame, then measures a sample of them on the server for the size. */
    fun estimate() {
        estimateJob?.cancel()
        val text = estimateText ?: return
        val button = downloadButton ?: return
        fun say(message: String, colour: Int = R.color.ink, ok: Boolean = false) {
            text.text = message
            text.setTextColor(a.color(colour))
            button.enable(ok)
        }
        val style = a.currentStyle()
        if (style == null || !a.reachable) return say("No connection to the server. You cannot download an area now.", R.color.warn)
        estimateJob = a.scope.launch {
            delay(350)
            val list = sources.of(style.url) ?: return@launch say("No response from the server.", R.color.warn)
            val box = a.frameBox() ?: return@launch say("Area too large. Zoom in.", R.color.warn)
            val depth = a.prefs.areaZoom
            val tiles = Tiles.count(list, box, depth)
            if (tiles > Areas.MAX_TILES) return@launch say("Area too large (${number(tiles)} tiles). Lower the detail level or zoom in.", R.color.warn)
            say("${number(tiles)} tiles. Calculating size…")
            // With the routing files the area touches that are not on the device yet.
            val routing = a.routingFiles.bytesFor(box)
            // With the elevation for the ballistic calculator's terrain, while it is on: measured alongside the map.
            val elevation = async { a.prefs.server?.let { a.ballistics.shot.elevation.estimate(it, box) } ?: 0L }
            val map = Estimate.bytes(list, box, depth)
            val elevationBytes = elevation.await()
            val bytes = map + routing + elevationBytes
            val free = a.filesDir.usableSpace
            val line = "Size: about ${bytesText(bytes)} · ${number(tiles)} tiles" + (if (routing > 0) " · routing data ${bytesText(routing)}" else "") +
                (if (elevationBytes > 0) " · elevation ${bytesText(elevationBytes)}" else "") +
                "\nFree space: ${bytesText(free)}"
            when {
                bytes > free - Areas.KEEP_FREE_BYTES -> say("$line\nNot enough free space. Select a smaller area.", R.color.warn)
                bytes > Areas.LARGE_BYTES -> say("$line\nLarge download. Use Wi-Fi.", R.color.amber, ok = true)
                else -> say(line, ok = true)
            }
        }
    }

    private fun download() {
        val style = a.currentStyle() ?: return
        val box = a.frameBox() ?: return
        val name = areaName?.text?.toString()?.trim().orEmpty().ifEmpty { "Area" }
        a.saveArea(name, style, box, a.prefs.areaZoom)
    }
}
