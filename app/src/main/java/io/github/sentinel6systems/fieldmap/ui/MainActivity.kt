package io.github.sentinel6systems.fieldmap.ui

import org.maplibre.android.style.layers.PropertyFactory.textMaxWidth
import org.maplibre.android.style.layers.PropertyFactory.textRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.textRotate
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import kotlin.math.roundToInt
import io.github.sentinel6systems.fieldmap.has
import io.github.sentinel6systems.fieldmap.mayLocate
import io.github.sentinel6systems.fieldmap.geo.Arrows
import io.github.sentinel6systems.fieldmap.geo.norm360
import io.github.sentinel6systems.fieldmap.geo.Routes
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import java.time.LocalDate
import io.github.sentinel6systems.fieldmap.data.PlannedRoute
import io.github.sentinel6systems.fieldmap.data.RouteType
import io.github.sentinel6systems.fieldmap.data.Recording
import io.github.sentinel6systems.fieldmap.geo.TrackPoint
import io.github.sentinel6systems.fieldmap.data.Gpx
import io.github.sentinel6systems.fieldmap.offline.RoutingFiles
import org.maplibre.android.style.layers.PropertyFactory.iconColor
import org.maplibre.android.style.layers.PropertyFactory.iconHaloColor
import org.maplibre.android.style.layers.PropertyFactory.iconHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.symbolPlacement
import org.maplibre.android.style.layers.PropertyFactory.symbolSpacing
import org.maplibre.geojson.LineString
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.location.Location
import android.os.Bundle
import android.os.Handler
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import io.github.sentinel6systems.fieldmap.R
import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.data.MarkerStore
import io.github.sentinel6systems.fieldmap.data.GroupState
import io.github.sentinel6systems.fieldmap.data.Groups
import io.github.sentinel6systems.fieldmap.data.Shape
import io.github.sentinel6systems.fieldmap.data.ShapeStore
import io.github.sentinel6systems.fieldmap.debug.DebugLog
import io.github.sentinel6systems.fieldmap.debug.LogFiles
import io.github.sentinel6systems.fieldmap.geo.Grid
import io.github.sentinel6systems.fieldmap.geo.Shapes
import io.github.sentinel6systems.fieldmap.databinding.ActivityMainBinding
import io.github.sentinel6systems.fieldmap.geo.GpsEngine
import io.github.sentinel6systems.fieldmap.geo.Coords
import io.github.sentinel6systems.fieldmap.mesh.MeshRadio
import io.github.sentinel6systems.fieldmap.mesh.MeshShare
import io.github.sentinel6systems.fieldmap.offline.Areas
import io.github.sentinel6systems.fieldmap.offline.Box
import io.github.sentinel6systems.fieldmap.offline.SavedArea
import io.github.sentinel6systems.fieldmap.offline.bytesText
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.github.sentinel6systems.fieldmap.remote.BlockAnswer
import io.github.sentinel6systems.fieldmap.remote.BlockChange
import io.github.sentinel6systems.fieldmap.remote.Endpoint
import io.github.sentinel6systems.fieldmap.remote.Enrolment
import io.github.sentinel6systems.fieldmap.remote.NetBirdBlock
import io.github.sentinel6systems.fieldmap.remote.NetBirdLink
import io.github.sentinel6systems.fieldmap.remote.RemoteAccess
import io.github.sentinel6systems.fieldmap.remote.Way
import io.github.sentinel6systems.fieldmap.remote.WayRules
import io.github.sentinel6systems.fieldmap.remote.blockChange
import io.github.sentinel6systems.fieldmap.server.Found
import io.github.sentinel6systems.fieldmap.server.Http
import io.github.sentinel6systems.fieldmap.server.MapStyle
import io.github.sentinel6systems.fieldmap.server.Net
import io.github.sentinel6systems.fieldmap.server.Route
import io.github.sentinel6systems.fieldmap.server.RouteService
import io.github.sentinel6systems.fieldmap.server.StyleChoice
import io.github.sentinel6systems.fieldmap.server.TileServer
import io.github.sentinel6systems.fieldmap.share.Ageing
import io.github.sentinel6systems.fieldmap.share.Fix
import io.github.sentinel6systems.fieldmap.share.Messaging
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.share.ShareService
import io.github.sentinel6systems.fieldmap.share.toFix
import io.github.sentinel6systems.fieldmap.voice.Voice
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.engine.LocationEngineRequest
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.fillOutlineColor
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textOpacity
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/** How the map follows the phone's position. */
enum class Follow { FREE, NORTH, HEADING }

/** In the Intent of a notification: the conversation (a partner) or the panel (a Screen's name) to open. */
const val OPEN_CHAT = "open-chat"
const val OPEN_PANEL = "open-panel"

/**
 * The one screen of the app: the map of a fieldmap-server box (or any TileServer GL), the
 * phone's position on it, coloured dot markers, and saved areas that work with no network.
 * The panels over the map are built in Panels.kt; sharing with other phones runs in Sharing.kt.
 */
class MainActivity : AppCompatActivity() {
    internal lateinit var b: ActivityMainBinding
    internal lateinit var prefs: Prefs
    internal lateinit var markers: MarkerStore
    /** The shared shapes in a group, for the routes that avoid them. */
    internal lateinit var shapes: ShapeStore
    internal lateinit var areas: Areas
    internal lateinit var sharing: Sharing
        private set
    internal lateinit var panels: Panels
    internal lateinit var bar: Bar
        private set
    internal val panelDrag = PanelDrag(this)
    /** The bar's Ballistics: the ballistic calculator's panels. */
    internal val ballistics by lazy { BallisticsUi(this) }
    /** The bar's Range Card: the saved targets on the map. */
    internal val rangeCard by lazy { RangeCardUi(this) }
    internal val terrain by lazy { TerrainUi(this) }
    internal val setup by lazy { Setup(this) }
    internal val ptt by lazy { PushToTalkUi(this) }
    internal val routeFollow by lazy { RouteFollow(this) }
    internal lateinit var routes: RouteEditor
        private set
    internal lateinit var drawer: Drawer
        private set
    internal lateinit var routeLines: RouteLines
        private set
    private var routingCheckedAt = 0L
    /** The routing files of the offline areas, for routes along roads and trails. */
    internal val routingFiles by lazy { RoutingFiles(filesDir) }
    internal val scope = MainScope()
    internal var map: MapLibreMap? = null
    private var style: Style? = null

    /** The server answered the last time it was asked. */
    internal var reachable = false
        private set
    private var probing = false
    private var viewedRefreshed = false
    private var pendingStyle: String? = null        // the style address being loaded
    private var shownStyle: String? = null          // the style address on screen; null is the blank map
    private val missingStyles = HashSet<String>()   // addresses that turned out not to be on the phone

    internal var follow = Follow.FREE
    /** A finger has pulled the map away from the followed position, to look around: it goes back when the finger lifts. */
    private var peeking = false
    /** The app itself is changing how the map follows: the map letting go is then not a finger's doing. */
    private var settingFollow = false
        private set
    private var locationOn = false
    private var headingByCourse = false
    private var zoomOnFix = false
    /** The marker whose panel is open. */
    internal var selected: String? = null
        private set
    /** The other phone whose panel is open. */
    internal var selectedPeer: String? = null
    /** Move in an arrow's panel moves its head (true) or its start (false). */
    internal var movingEnd = false
    /** The other Meshtastic radio whose panel is open (its node number). */
    internal var selectedNode: Int? = null
        private set

    private val ticker = Handler(Looper.getMainLooper())
    private var ticks = 0
    private var insets = androidx.core.graphics.Insets.NONE
    private var keyboard = 0
    internal val keyboardUp get() = keyboard > 0
    private var lastAreasDraw = 0L
    internal var mapPadding = DoubleArray(4)        // left, top, right, bottom
    private var remoteChecked = 0L
    /** The box's gateway said remote access is switched off (on its pages: Admin, Remote access). */
    internal var remoteSwitchedOff = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        // Until the server has answered, the map reads only what is on the phone.
        MapLibre.setConnected(false)
        // The map sends its requests through the app's own client, and so through the remote link too.
        HttpRequestUtil.setOkHttpClient(Http.client)
        Net.start(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // The map goes up beside a camera cut-out too; the strip keeps clear of it (insets).
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        hideSystemBars()
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, b.root).isAppearanceLightStatusBars = !night

        prefs = Prefs(this)
        applyRemote()
        markers = MarkerStore(File(filesDir, "markers.geojson"))
        shapes = ShapeStore(File(filesDir, "shapes.json"))
        areas = Areas(this)
        sharing = Sharing(this)
        panels = Panels(this)
        bar = Bar(this, b.bar) { panels.openSection(it) }
        routes = RouteEditor(this)
        drawer = Drawer(this)
        routeLines = RouteLines(this)
        routeLines.roadsNear = ::roadsNear
        routingFiles.onChange = { panels.refresh() }
        Recording.init(this)
        Recording.onChange = ::recordingChanged
        MeshRadio.init(this)
        MeshRadio.onChange = { panels.refresh(); nodesChanged(); updateStatus() }
        Messaging.init(this)
        Messaging.onChange = { panels.refresh(); updateStatus() }
        ptt.screenChanged()
        routeFollow.screenChanged()
        // The shared range cards travel as shared markers: their items are made from the cards when asked for.
        markers.cardItems = { rangeCard.items() }
        MeshShare.markers = { markers.all }
        MeshShare.onPeers = { peersChanged(); panels.refresh() }
        MeshShare.onMarker = { sharing.fromMesh(it) }
        MeshShare.inbox.toList().also { MeshShare.inbox.clear() }.forEach { sharing.fromMesh(it) }

        b.map.onCreate(savedInstanceState)
        b.map.addOnDidFailLoadingMapListener { DebugLog.w("FieldmapMap") { "Map failed to load: $it" }; pendingStyle?.let(::styleMissing) }
        b.map.getMapAsync(::setUpMap)
        @SuppressLint("ClickableViewAccessibility")       // watches only; the map still gets every touch
        b.map.setOnTouchListener { _, e -> watchHold(e) }

        b.zoomIn.setOnClickListener { zoomBy(1.0) }
        b.zoomOut.setOnClickListener { zoomBy(-1.0) }
        b.position.setOnClickListener { positionPressed() }
        // The strip: each part opens the panel that explains or changes it.
        b.readout.setOnClickListener { panels.show(Screen.POSITION) }
        b.statusBox.setOnClickListener { panels.open(if (areas.downloading != null) Screen.AREAS else Screen.SERVER, null) }
        b.sharing.setOnClickListener { panels.show(Screen.SHARING) }
        b.recording.setOnClickListener { panels.show(Screen.RECORD) }
        b.unread.setOnClickListener { openUnread() }
        b.mesh.setOnClickListener { panels.show(Screen.MESH) }
        b.panelClose.setOnClickListener { panels.show(Screen.NONE) }
        b.panelBack.setOnClickListener { panels.back() }
        panelDrag.attach(b.panelHead, b.panelTitle)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    panels.screen != Screen.NONE -> panels.back()
                    // While the position is shared, Back leaves the app as Home does: sharing goes on.
                    ShareService.running -> moveTaskToBack(true)
                    else -> finish()
                }
            }
        })

        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, wi ->
            insets = wi.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            keyboard = wi.getInsets(WindowInsetsCompat.Type.ime()).bottom
            place()
            wi
        }
        b.root.addOnLayoutChangeListener { _, l, t, r, bottom, ol, ot, or, ob -> if (r - l != or - ol || bottom - t != ob - ot) b.root.post { place() } }
        b.panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutMap() }
        b.top.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutMap() }

        areas.onChange = ::areasChanged
        areas.onSaved = { toast("Area downloaded: ${it.name} (${bytesText(it.bytes)})"); syncRouting(); ballistics.syncAreas() }
        areas.load()
        loadMagnetic()

        followChanged()
        updateStatus()
        if (prefs.server == null) panels.show(Screen.SERVER)
        opened(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened(intent)
    }

    /** A notification was pressed: its panel (a conversation, Location Sharing, Track Recording). Or a join link was opened. */
    private fun opened(intent: Intent?) {
        if (joinLink(intent)) return
        val chat = intent?.getStringExtra(OPEN_CHAT)
        val panel = intent?.getStringExtra(OPEN_PANEL)?.let { name -> Screen.entries.firstOrNull { it.name == name } }
        intent?.removeExtra(OPEN_CHAT)
        intent?.removeExtra(OPEN_PANEL)
        if (chat != null) panels.showChat(chat, fromPeer = false)
        else if (panel != null) panels.show(panel)
    }

    /** The New tag: the one conversation with new messages, or the list when there are several. */
    private fun openUnread() {
        val with = Messaging.store.partners().filter { Messaging.store.unread(it) > 0 }
        if (with.size == 1) panels.showChat(with[0], fromPeer = false) else panels.show(Screen.MESSAGES)
    }

    /* ---------- the map ---------- */

    private fun setUpMap(m: MapLibreMap) {
        map = m
        // North is up unless the position button says otherwise: no turning or tilting by hand.
        m.uiSettings.apply {
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
            isCompassEnabled = false
            isLogoEnabled = false
            isAttributionEnabled = false
        }
        m.setMaxZoomPreference(20.0)
        prefs.camera?.let { (lat, lon, zoom) -> m.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build() }
        m.addOnCameraMoveListener {
            updateReadout()
            // An arrow's head keeps its size on the screen as the zoom changes.
            if (abs(m.cameraPosition.zoom - arrowsZoom) > 0.05) style?.getSourceAs<GeoJsonSource>(ARROWS)?.setGeoJson(arrowsOnMap())
        }
        m.addOnCameraIdleListener {
            gridChanged()
            // After leaving heading-up, the map turns back to north.
            if (follow == Follow.FREE && m.cameraPosition.bearing != 0.0 && !rangeCard.turned) m.animateCamera(CameraUpdateFactory.bearingTo(0.0), 300)
            saveCamera()
            panels.cameraIdle()
            rangeCard.cameraIdle()
        }
        // A locked view (the range card's, or following the position): a finger moves the map to look around, and it goes back when the finger lifts.
        m.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: org.maplibre.android.gestures.MoveGestureDetector) {}
            override fun onMove(detector: org.maplibre.android.gestures.MoveGestureDetector) {}
            override fun onMoveEnd(detector: org.maplibre.android.gestures.MoveGestureDetector) { rangeCard.mapReleased(); mapReleased() }
        })
        m.addOnMapClickListener { tapped(it) }
        layoutMap()
        showStyle()
        probe()
    }

    /**
     * The style the person chose; else (Automatic) fieldmap-server's Topo USGS, its dark one in the dark
     * theme; else the first. Away from the server, Automatic keeps to what an offline area has.
     */
    internal fun currentStyle(): MapStyle? = StyleChoice.pick(prefs.styles, prefs.styleId, night()) { s -> reachable || areas.list.any { it.styleUrl == s.url } }

    /** The dark theme is on. */
    internal fun night() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Map Style › Automatic: the style follows the theme again. */
    internal fun chooseAutomatic() {
        prefs.styleId = null
        showStyle()
        panels.refresh()
    }

    /** Loads a style: the chosen one, or the one at `url`; null is the blank map. */
    internal fun showStyle(url: String? = currentStyle()?.url) {
        val m = map ?: return
        notice(null)
        // The old style must not be touched once a new one is loading (MapLibre throws), so
        // nothing draws until styleLoaded hands over the new one.
        style = null
        if (url == null) {
            pendingStyle = null
            shownStyle = null
            m.setStyle(Style.Builder().fromJson(BLANK.replace("#000000", hex(R.color.panel2))), ::styleLoaded)
            return
        }
        pendingStyle = url
        DebugLog.i("FieldmapMap") { "Style: loading ${LogFiles.redact(url)}${if (reachable) "" else " (server not in reach)"}" }
        m.setStyle(Style.Builder().fromUri(url)) { st ->
            if (pendingStyle == url) { pendingStyle = null; shownStyle = url; missingStyles.clear() }
            styleLoaded(st)
        }
        // With no server in reach a style that is not on the phone never arrives: MapLibre
        // waits for the network without a word. What is on the phone loads at once.
        if (!reachable) b.root.postDelayed({ if (!reachable) styleMissing(url) }, 2500)
    }

    /** A style could not be loaded: show a saved area's style instead, or say what is missing. */
    private fun styleMissing(url: String) {
        if (pendingStyle != url) return
        DebugLog.w("FieldmapMap") { "Style missing: ${LogFiles.redact(url)}, reachable $reachable, ${areas.list.size} offline areas" }
        if (reachable) { pendingStyle = null; showStyle(null); notice("The server does not have this map style. Select a different style under Navigate › Map › Map Style."); return }
        missingStyles += url
        val centre = map?.cameraPosition?.target
        val saved = areas.list.filter { it.styleUrl !in missingStyles }
        val other = saved.firstOrNull { centre != null && it.bounds?.contains(centre) == true } ?: saved.firstOrNull()
        if (other != null) {
            val name = prefs.styles.firstOrNull { it.url == url }?.name ?: "This map style"
            toast("$name is not downloaded. The map shows ${other.styleName.ifEmpty { "an offline area" }}.")
            showStyle(other.styleUrl)
            return
        }
        pendingStyle = null
        showStyle(null)
        notice(
            if (areas.list.isEmpty()) "No connection to the server and no offline areas on this device.\n\nConnect to the server, then press Navigate › Map › Download Area."
            else "This map style is not downloaded. Select an offline area under Navigate › Map › Offline Areas.",
        )
    }

    private fun styleLoaded(st: Style) {
        style = st
        DebugLog.i("FieldmapMap") { "Style: loaded ${st.uri.ifEmpty { "(blank)" }}, ${st.layers.size} layers, ${st.sources.size} sources" }
        // Our layers go under the position symbol when it is already there.
        val below = st.layers.firstOrNull { it.id.contains("location") }?.id
        fun add(layer: Layer) = if (below != null) st.addLayerBelow(layer, below) else st.addLayer(layer)

        // Names need a font the style has (and so one that is saved with an area).
        val fonts = st.layers.mapNotNull { (it as? SymbolLayer)?.textFont?.value }.filter { it.isNotEmpty() }
        val font = fonts.firstOrNull { f -> f[0].contains("bold", true) && !f[0].contains("italic", true) } ?: fonts.firstOrNull()
        // The terrain tools (Menu › Terrain): their colours lie on the map itself, under everything else of ours.
        terrain.addLayers(st, ::add)
        // The MGRS grid (Navigate › Map › Layers › MGRS Grid Lines), under the rest of ours, as on the map in the browser.
        st.addSource(GeoJsonSource(GRID, FeatureCollection.fromFeatures(emptyList())))
        val gridBlue = "#1f5fbf"
        add(LineLayer(GRID_LINES, GRID).withProperties(lineColor(gridBlue), lineOpacity(0.7f),
            lineWidth(Expression.match(Expression.get("kind"), Expression.literal(1.6f), Expression.stop("minor", 0.8f))))
            .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("LineString"))))
        if (font != null) {
            // Each line's digits at the top and left edges of the view, upright; the 100 km square's name.
            add(SymbolLayer("fm-grid-label", GRID).withProperties(
                textField(Expression.get("label")), textFont(font), textSize(12f), textAnchor(Expression.get("anchor")),
                textOffset(Expression.match(Expression.get("anchor"), Expression.literal(arrayOf(0.3f, 0f)), Expression.stop("top", Expression.literal(arrayOf(0f, 0.3f))))),
                textAllowOverlap(true), textIgnorePlacement(true), textColor(gridBlue), textHaloColor(Color.WHITE), textHaloWidth(2f),
            ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("edge"))))
            add(SymbolLayer("fm-grid-name", GRID).withProperties(
                textField(Expression.get("label")), textFont(font), textSize(15f), textAllowOverlap(false),   // two squares' names where zones meet: one shows
                textColor(gridBlue), textHaloColor(Color.WHITE), textHaloWidth(2.5f),
            ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("name"))))
        }
        st.addSource(GeoJsonSource(AREAS, areasOnMap()))
        st.addSource(GeoJsonSource(MARKERS, markersOnMap()))
        add(LineLayer("fm-areas-case", AREAS).withProperties(lineColor(Color.WHITE), lineWidth(4.5f), lineOpacity(0.7f)))
        add(LineLayer("fm-areas", AREAS).withProperties(lineColor("#3f7d1c"), lineWidth(2f), lineDasharray(arrayOf(3f, 2f))))
        // The shared shapes of the map in the browser: filled faintly in their color, outlined, named. Under the rest.
        st.addSource(GeoJsonSource(SHAPES, shapesOnMap()))
        val outline = Expression.eq(Expression.geometryType(), Expression.literal("Polygon"))
        add(FillLayer("fm-shapes-fill", SHAPES).withProperties(fillColor(Expression.get("color")), fillOpacity(0.12f)).withFilter(outline))
        add(LineLayer(SHAPE_LINES, SHAPES).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineJoin(Property.LINE_JOIN_ROUND)).withFilter(outline))
        if (font != null) add(SymbolLayer(SHAPE_NAMES, SHAPES).withProperties(
            textField(Expression.get("label")), textFont(font), textSize(13f), textAllowOverlap(true),
            textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.6f),
        ).withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
        // The print tool's arrows: a line in the colour with a white halo, a head of two strokes,
        // the name, length and bearing along it; the ends show while one is chosen. Under the dots.
        st.addSource(GeoJsonSource(ARROWS, arrowsOnMap()))
        st.addSource(GeoJsonSource(DRAG, FeatureCollection.fromFeatures(emptyList())))
        val shaft = Expression.eq(Expression.get("part"), Expression.literal("line"))
        val headPart = Expression.eq(Expression.get("part"), Expression.literal("head"))
        add(LineLayer("fm-arrows-halo", ARROWS).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineOpacity(0.6f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(shaft))
        add(LineLayer(ARROW_LINES, ARROWS).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(shaft))
        add(CircleLayer(ARROW_ENDS, ARROWS).withProperties(circleRadius(7f), circleColor(Color.WHITE), circleStrokeColor(Expression.get("color")),
            circleStrokeWidth(3f)).withFilter(arrowEndsFilter()))
        // The head over the handle at the tip, as on the map in the browser.
        add(LineLayer("fm-arrows-head-halo", ARROWS).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineOpacity(0.6f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(headPart))
        add(LineLayer(ARROW_HEADS, ARROWS).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(headPart))
        // While an arrow or a shape is being drawn: its points so far as dots, a polygon's corners joined
        // by dashed lines. While a route's point or dot is dragged: dashed lines from the points next to it to the finger.
        add(LineLayer("fm-drag", DRAG).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineDasharray(arrayOf(2f, 1.5f))))
        add(CircleLayer("fm-drag-dot", DRAG).withProperties(circleRadius(6f), circleColor(Color.WHITE), circleStrokeColor(Expression.get("color")),
            circleStrokeWidth(3f)).withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
        // Recorded tracks: a line in the colour with a white halo, a dot where it starts; the one
        // being recorded in the warning colour.
        st.addSource(GeoJsonSource(TRACKS, tracksOnMap()))
        fun trackPart(name: String) = Expression.eq(Expression.get("part"), Expression.literal(name))
        add(LineLayer("fm-tracks-halo", TRACKS).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineOpacity(0.6f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(trackPart("line")))
        add(LineLayer(TRACK_LINES, TRACKS).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(trackPart("line")))
        add(CircleLayer("fm-tracks-start", TRACKS).withProperties(circleRadius(5f), circleColor(Color.WHITE), circleStrokeColor(Expression.get("color")),
            circleStrokeWidth(3f)).withFilter(trackPart("start")))
        // The track being recorded, drawn the same, from its own two sources (drawRecording).
        for (source in listOf(RECORDING, RECORDING_TAIL)) {
            st.addSource(GeoJsonSource(source, FeatureCollection.fromFeatures(emptyList())))
            add(LineLayer("fm-tracks-$source-halo", source).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineOpacity(0.6f), lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND)).withFilter(trackPart("line")))
            add(LineLayer("fm-tracks-$source-line", source).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND)).withFilter(trackPart("line")))
            add(CircleLayer("fm-tracks-$source-start", source).withProperties(circleRadius(5f), circleColor(Color.WHITE), circleStrokeColor(Expression.get("color")),
                circleStrokeWidth(3f)).withFilter(trackPart("start")))
        }
        recordingHas = null
        drawRecording(st)
        // Routes: a line in the colour with a white halo, as the arrows, small chevrons along it the
        // way it goes, a dot where it starts; its points (numbered) while it is chosen or drawn, and
        // while it is drawn a small dot halfway along each leg.
        st.addImage(CHEVRON, chevronSymbol(), true)
        st.addSource(GeoJsonSource(ROUTES, routesOnMap()))
        fun part(name: String) = Expression.eq(Expression.get("part"), Expression.literal(name))
        add(LineLayer("fm-routes-halo", ROUTES).withProperties(lineColor(Color.WHITE), lineWidth(6f), lineOpacity(0.6f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(part("line")))
        // A leg not (yet) along a road or trail where its type says it should be: dashed.
        val dashed = Expression.toBool(Expression.get("dashed"))
        add(LineLayer(ROUTE_LINES, ROUTES).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND)).withFilter(Expression.all(part("line"), Expression.not(dashed))))
        add(LineLayer(ROUTE_DASHED, ROUTES).withProperties(lineColor(Expression.get("color")), lineWidth(3f), lineDasharray(arrayOf(2f, 1.5f)))
            .withFilter(Expression.all(part("line"), dashed)))
        add(SymbolLayer("fm-routes-way", ROUTES).withProperties(symbolPlacement(Property.SYMBOL_PLACEMENT_LINE), symbolSpacing(70f), iconImage(CHEVRON),
            iconColor(Expression.get("color")), iconHaloColor(Color.WHITE), iconHaloWidth(1.5f), iconAllowOverlap(true), iconIgnorePlacement(true),
            iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP)).withFilter(part("way")))
        add(CircleLayer("fm-routes-start", ROUTES).withProperties(circleRadius(5f), circleColor(Color.WHITE), circleStrokeColor(Expression.get("color")),
            circleStrokeWidth(3f)).withFilter(part("start")))
        // Edit Route: a small dot halfway along each leg; drag it for a new point there.
        add(CircleLayer("fm-routes-dot", ROUTES).withProperties(circleRadius(5f), circleColor(Color.WHITE),
            circleStrokeColor(Expression.get("color")), circleStrokeWidth(2f)).withFilter(part("dot")))
        add(CircleLayer("fm-routes-point", ROUTES).withProperties(circleRadius(11f), circleColor(Color.WHITE),
            circleStrokeColor(Expression.get("color")), circleStrokeWidth(3f)).withFilter(part("point")))
        // The dots of the print tool at half their size, to cover little of the map: the colour, a
        // white edge; a thin dark line keeps a white dot visible on a white map.
        add(CircleLayer("fm-markers-ring", MARKERS).withProperties(circleRadius(6.5f), circleColor("#111111"), circleOpacity(0.55f)))
        add(CircleLayer(MARKER_DOTS, MARKERS).withProperties(circleRadius(4.5f), circleColor(Expression.get("color")), circleStrokeColor(Color.WHITE), circleStrokeWidth(1.5f)))
        add(
            CircleLayer(MARKER_SELECTED, MARKERS).withProperties(circleRadius(11f), circleOpacity(0f), circleStrokeColor(color(R.color.sig)), circleStrokeWidth(2.5f))
                .withFilter(selectedFilter()),
        )
        if (font != null) st.addLayerBelow(
            SymbolLayer("fm-arrows-label", ARROWS).withProperties(
                textField(Expression.get("label")), textFont(font), textSize(12f), textOffset(arrayOf(0f, -1f)),
                textAllowOverlap(true), textIgnorePlacement(true), textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_MAP),
                textRotate(Expression.get("rotate")), textMaxWidth(60f), textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.6f),
            ).withFilter(Expression.eq(Expression.get("part"), Expression.literal("label"))), "fm-markers-ring",
        )
        if (font != null) {
            // A route's legs' lengths along them, its name beside its start, its points' numbers.
            st.addLayerBelow(
                SymbolLayer("fm-routes-leg", ROUTES).withProperties(
                    textField(Expression.get("label")), textFont(font), textSize(12f), textOffset(arrayOf(0f, -1f)),
                    textAllowOverlap(true), textIgnorePlacement(true), textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_MAP),
                    textRotate(Expression.get("rotate")), textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.6f),
                ).withFilter(Expression.eq(Expression.get("part"), Expression.literal("leg"))), "fm-markers-ring",
            )
            st.addLayerBelow(
                SymbolLayer("fm-tracks-name", TRACKS).withProperties(
                    textField(Expression.get("label")), textFont(font), textSize(15f), textOffset(arrayOf(0.9f, 0f)),
                    textAnchor(Property.TEXT_ANCHOR_LEFT), textAllowOverlap(true), textIgnorePlacement(true),
                    textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.8f),
                ).withFilter(Expression.eq(Expression.get("part"), Expression.literal("start"))), "fm-markers-ring",
            )
            st.addLayerBelow(
                SymbolLayer("fm-routes-name", ROUTES).withProperties(
                    textField(Expression.get("label")), textFont(font), textSize(15f), textOffset(arrayOf(0.9f, 0f)),
                    textAnchor(Property.TEXT_ANCHOR_LEFT), textAllowOverlap(true), textIgnorePlacement(true),
                    textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.8f),
                ).withFilter(Expression.eq(Expression.get("part"), Expression.literal("start"))), "fm-markers-ring",
            )
            add(
                SymbolLayer("fm-routes-number", ROUTES).withProperties(
                    textField(Expression.get("n")), textFont(font), textSize(12f), textAllowOverlap(true), textIgnorePlacement(true), textColor("#111111"),
                ).withFilter(Expression.eq(Expression.get("part"), Expression.literal("point"))),
            )
        }
        if (font != null) add(
            SymbolLayer("fm-markers-name", MARKERS).withProperties(
                textField(Expression.get("label")), textFont(font), textSize(13f), textOffset(arrayOf(0.8f, 0f)),
                textAnchor(Property.TEXT_ANCHOR_LEFT), textAllowOverlap(true),
                textColor("#111111"), textHaloColor(Color.WHITE), textHaloWidth(1.8f),
            ),
        )
        // The range card's targets, in range card mode.
        rangeCard.addLayers(st, ::add)
        terrain.addPoint(::add)
        // Other Meshtastic radios that the mesh radio hears and that say where they are: they may
        // pass our packets on. A green triangle under the markers and the people (name only: the rest is in its panel), and a faint circle
        // where a radio gives only a rough position.
        st.addImage(NODE, nodeSymbol())
        st.addSource(GeoJsonSource(NODES, nodesOnMap()))
        st.addLayerBelow(FillLayer(NODE_AREAS, NODES).withProperties(fillColor(MESHTASTIC_GREEN), fillOpacity(0.12f), fillOutlineColor(MESHTASTIC_GREEN))
            .withFilter(Expression.eq(Expression.get("kind"), Expression.literal("area"))), MARKER_DOTS)
        st.addLayerBelow(SymbolLayer(NODE_SYMBOLS, NODES).withProperties(iconImage(NODE), iconAllowOverlap(true), iconIgnorePlacement(true))
            .withFilter(Expression.eq(Expression.get("kind"), Expression.literal("node"))), MARKER_DOTS)
        if (font != null) st.addLayerBelow(
            SymbolLayer(NODE_NAMES, NODES).withProperties(
                textField(Expression.get("name")), textFont(font), textSize(12f), textOffset(arrayOf(1.0f, 0f)),
                textAnchor(Property.TEXT_ANCHOR_LEFT), textAllowOverlap(false), textColor("#1e6b3c"), textHaloColor(Color.WHITE), textHaloWidth(1.6f),
            ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("node"))), MARKER_DOTS,
        )
        // The other phones: a diamond with the name beside it, so that nobody takes one for a
        // marker or for the phone's own position. Grey and fading once it stops being heard from.
        st.addImage(PEER_FRESH, peerSymbol(Color.parseColor("#00b4d8")))
        st.addImage(PEER_OLD, peerSymbol(Color.parseColor("#8a8f8a")))
        st.addSource(GeoJsonSource(PEERS, peersOnMap()))
        add(
            CircleLayer(PEER_SELECTED, PEERS).withProperties(circleRadius(19f), circleOpacity(0f), circleStrokeColor(color(R.color.sig)), circleStrokeWidth(3f))
                .withFilter(peerFilter()),
        )
        add(SymbolLayer(PEER_SYMBOLS, PEERS).withProperties(iconImage(Expression.get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true), iconOpacity(Expression.get("opacity"))))
        // The name is a layer of its own: letters that are not on the phone must not hide the diamond.
        if (font != null) add(
            SymbolLayer("fm-peers-name", PEERS).withProperties(
                textField(Expression.get("name")), textFont(font), textSize(15f), textOffset(arrayOf(1.2f, 0f)),
                textAnchor(Property.TEXT_ANCHOR_LEFT), textAllowOverlap(true), textIgnorePlacement(true), textOpacity(Expression.get("opacity")),
                // In the diamond's own colour, darker: a person's name is not one of the map's place names.
                textColor("#004e63"), textHaloColor(Color.WHITE), textHaloWidth(2.2f),
            ),
        )
        startLocation(st)
        updateReadout()
        gridChanged()
        rangeCard.styleReady()
    }

    /**
     * The things navigated by (markers, arrows, routes, tracks and shapes) on the map or not: the
     * Range Card can hide them while it is open.
     */
    internal fun showNavigation(on: Boolean) {
        val st = style ?: return
        val to = if (on) Property.VISIBLE else Property.NONE
        for (l in st.layers) if (NAVIGATION.any { l.id.startsWith(it) } && l.visibility.value != to) l.setProperties(visibility(to))
    }

    /** The marker under a tap, for the Range Card: its spot is measured, not one beside it. */
    internal fun markerAt(around: RectF): Marker? =
        map?.queryRenderedFeatures(around, MARKER_DOTS)?.firstNotNullOfOrNull { it.getStringProperty("id")?.let(markers::get) }

    /** Where the phone's compass points, degrees from magnetic north; null while the position is off or the compass has no reading. */
    internal fun compassHeading(): Double? = if (!locationOn) null else runCatching {
        @Suppress("DEPRECATION") map?.locationComponent?.compassEngine?.lastHeading?.toDouble()
    }.getOrNull()?.let(::norm360)

    /** The symbol of another phone: a diamond in the given colour, white-edged like the markers. */
    private fun peerSymbol(fill: Int): Bitmap {
        val size = dp(30)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = size / 2f
        fun diamond(r: Float, colour: Int) {
            paint.color = colour
            canvas.drawPath(Path().apply { moveTo(c, c - r); lineTo(c + r, c); lineTo(c, c + r); lineTo(c - r, c); close() }, paint)
        }
        diamond(c, 0x8c111111.toInt())
        diamond(c - dp(2), Color.WHITE)
        diamond(c - dp(6), fill)
        return bitmap
    }

    /** Another Meshtastic radio: a small triangle (a mast) in Meshtastic's green, not a dot (marker) or a diamond (person). */
    private fun nodeSymbol(): Bitmap {
        val size = dp(22)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun triangle(inset: Float, colour: Int) {
            paint.color = colour
            canvas.drawPath(Path().apply { moveTo(size / 2f, inset); lineTo(size - inset, size - inset); lineTo(inset, size - inset); close() }, paint)
        }
        triangle(0f, 0x8c111111.toInt())
        triangle(dp(2).toFloat(), Color.WHITE)
        triangle(dp(5).toFloat(), Color.parseColor(MESHTASTIC_GREEN))
        return bitmap
    }

    /** A chevron pointing right (the way along a line), white: the map colours it per route. */
    private fun chevronSymbol(): Bitmap {
        val size = dp(14)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val m = dp(3).toFloat()
        Canvas(bitmap).drawPath(Path().apply { moveTo(m, m); lineTo(size - m, size / 2f); lineTo(m, size - m) }, paint)
        return bitmap
    }

    /**
     * The radios heard lately that say where they are; with their rough area when that is all
     * they give. Not the radios of Fieldmap devices: those devices are on the map themselves.
     */
    private fun nodesOnMap(): FeatureCollection = FeatureCollection.fromFeatures(
        if (!prefs.meshNodesOnMap) emptyList() else MeshRadio.nearby().filter { it.lat != null && it.lon != null && it.num !in MeshShare.fieldmapNodes }.flatMap { n ->
            val lat = n.lat!!
            val lon = n.lon!!
            val node = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
                addStringProperty("kind", "node")
                addStringProperty("name", n.name)
                addNumberProperty("num", n.num)
            }
            val r = n.radius
            if (r < 100) listOf(node) else listOf(node, Feature.fromGeometry(Polygon.fromLngLats(listOf((0..36).map { i ->
                val a = Math.toRadians(i * 10.0)
                Point.fromLngLat(lon + r * Math.sin(a) / (111_195.0 * Math.cos(Math.toRadians(lat))), lat + r * Math.cos(a) / 111_195.0)
            }))).apply { addStringProperty("kind", "area") })
        },
    )

    internal fun nodesChanged() {
        style?.getSourceAs<GeoJsonSource>(NODES)?.setGeoJson(nodesOnMap())
    }

    private fun peerFilter() = Expression.eq(Expression.get("id"), Expression.literal(selectedPeer ?: ""))

    private fun peersOnMap(): FeatureCollection = sharing.info.let { info ->
        FeatureCollection.fromFeatures(
            sharing.others().map { p ->
                Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                    addStringProperty("id", p.uid)
                    addStringProperty("name", p.name)
                    addStringProperty("icon", if (sharing.look(p) == Ageing.Look.FRESH) PEER_FRESH else PEER_OLD)
                    addNumberProperty("opacity", sharing.opacity(p))
                }
            },
        )
    }

    private fun selectedFilter() = Expression.eq(Expression.get("id"), Expression.literal(selected ?: ""))

    /** An arrow's ends show while it is the one chosen. */
    private fun arrowEndsFilter() = Expression.all(Expression.eq(Expression.get("part"), Expression.literal("end")), selectedFilter())

    /** An arrow's length and bearing, magnetic and grid from its start: "350 m · 045°M · 040°G". */
    private fun arrowText(m: Marker): String {
        val (distance, bearing) = Arrows.inverse(m.lat, m.lon, m.endLat ?: m.lat, m.endLon ?: m.lon)
        return distanceText(distance) + " · " + bearingText(bearing, m.lat, m.lon)
    }

    /** The magnetic model for Navigate's bearings (the server's when it is newer, else the app's WMM); null until it is loaded. */
    private var magneticModel: Magnetic? = null

    /** Loads it, again for a new server; the bearings on the map follow. */
    private fun loadMagnetic() {
        scope.launch { magneticModel = ballistics.shot.elevation.magnetic(prefs.server); markersChanged() }
    }

    /** A true bearing from a place as Navigate shows it: magnetic and grid, "045°M · 040°G". */
    internal fun bearingText(bearing: Double, lat: Double, lon: Double): String =
        Routes.bearingText(bearing, lat, lon, magneticModel?.declination(lat, lon, 0.0, Magnetic.year(LocalDate.now())))

    /** Feet and miles, or meters and kilometers. */
    internal fun distanceText(meters: Double): String = if (imperial) {
        val miles = meters / 1609.344
        if (miles < 0.1) "${(meters / 0.3048).toInt()} ft" else String.format(Locale.US, "%.1f mi", miles)
    } else {
        if (meters < 1000) "${meters.toInt()} m" else String.format(Locale.US, "%.1f km", meters / 1000)
    }

    /** A route's speed: "25 mph", with km/h beside it where distances are metric: "25 mph (40 km/h)". */
    internal fun speedText(mph: Int): String =
        if (imperial) "$mph mph" else String.format(Locale.US, "%d mph (%.0f km/h)", mph, mph * 1.609344)

    /** A height difference in feet or meters, as distances are shown. */
    internal fun heightText(meters: Double): String = if (imperial) "${(meters / 0.3048).roundToInt()} ft" else "${meters.roundToInt()} m"

    /** An arrow's length and bearing, for its panel and the Markers list. */
    internal fun arrowDetail(m: Marker): String = arrowText(m)

    /** The zoom the arrows' heads were last drawn for. */
    private var arrowsZoom = -1.0

    /** The arrows: line, head (Arrows.HEAD_PX on the screen at this zoom), label at the middle, and the two ends (shown for the chosen one). */
    private fun arrowsOnMap(): FeatureCollection = hiddenGroups().let { hidden -> FeatureCollection.fromFeatures(
        markers.markers.filter { it.isArrow && !it.isRoute && it.group !in hidden }.flatMap { m ->
            val endLat = m.endLat!!
            val endLon = m.endLon!!
            arrowsZoom = map?.cameraPosition?.zoom ?: 14.0
            val (h1, h2) = Arrows.head(m.lat, m.lon, endLat, endLon, Arrows.headLength(endLat, arrowsZoom))
            val bearing = Arrows.inverse(m.lat, m.lon, endLat, endLon).second
            fun part(f: Feature, name: String) = f.apply {
                addStringProperty("id", m.id); addStringProperty("color", m.color); addStringProperty("part", name)
            }
            listOf(
                part(Feature.fromGeometry(LineString.fromLngLats(listOf(Point.fromLngLat(m.lon, m.lat), Point.fromLngLat(endLon, endLat)))), "line"),
                part(Feature.fromGeometry(LineString.fromLngLats(listOf(Point.fromLngLat(h1.second, h1.first), Point.fromLngLat(endLon, endLat),
                    Point.fromLngLat(h2.second, h2.first)))), "head"),
                part(Feature.fromGeometry(Point.fromLngLat((m.lon + endLon) / 2, (m.lat + endLat) / 2)), "label").apply {
                    addStringProperty("label", (if (m.label.isNotEmpty()) m.label + "  " else "") + arrowText(m).replace(" · ", "  "))
                    addNumberProperty("rotate", Arrows.labelAngle(bearing))
                },
                part(Feature.fromGeometry(Point.fromLngLat(m.lon, m.lat)), "end"),
                part(Feature.fromGeometry(Point.fromLngLat(endLon, endLat)), "end"),
            )
        },
    ) }

    private fun markersOnMap(): FeatureCollection = hiddenGroups().let { hidden -> FeatureCollection.fromFeatures(
        markers.markers.filter { !it.isArrow && !it.isRoute && !it.isTrack && it.group !in hidden }.map { m ->
            Feature.fromGeometry(Point.fromLngLat(m.lon, m.lat)).apply {
                addStringProperty("id", m.id)
                addStringProperty("label", m.label)
                addStringProperty("color", m.color)
            }
        },
    ) }

    /**
     * The lines of the roads a Route Type can use near a point, from the map's own tiles
     * (OpenMapTiles' transportation layer, as on the map in the browser): only the tiles the map
     * has loaded, so the roads near what is on the screen.
     */
    private fun roadsNear(p: Pair<Double, Double>, type: RouteType): List<List<Pair<Double, Double>>> {
        val style = map?.style ?: return emptyList()
        if (type.roads.isEmpty()) return emptyList()
        val filter = Expression.any(*type.roads.map { Expression.eq(Expression.get("class"), it) }.toTypedArray())
        val out = ArrayList<List<Pair<Double, Double>>>()
        fun line(points: List<Point>) = points.map { it.latitude() to it.longitude() }
        for (source in style.sources.filterIsInstance<VectorSource>()) {
            val features = try { source.querySourceFeatures(arrayOf("transportation"), filter) } catch (e: Exception) { continue }
            for (f in features) when (val g = f.geometry()) {
                is LineString -> out += line(g.coordinates())
                is MultiLineString -> g.coordinates().forEach { out += line(it) }
                else -> {}
            }
        }
        return out
    }

    /** A route's length and time at its speed, as its legs are drawn now: "4.2 km · 50 min". */
    internal fun routeDetail(r: PlannedRoute): String =
        routeLines.legs(r, ask = false).sumOf { Routes.length(it.line) }.let { distanceText(it) + " · " + Routes.timeText(Routes.minutes(it, r.mph)) }

    /**
     * The routes: each leg's line (dashed while it is not along the roads or trails its type says),
     * chevrons, start (with the name), legs' lengths; the points of the chosen one; and the one being
     * drawn, with a small dot halfway along each leg as it is drawn. Each part as the settings say.
     */
    private fun routesOnMap(): FeatureCollection {
        val drawn = routes.route
        val hidden = hiddenGroups()
        val all = markers.markers.filter { it.isRoute && !(drawn != null && it.id == routes.editing) && it.group !in hidden }
            .map { Triple(it.id, it.color, it.label) to it.route!! }
            .plus(if (drawn != null) listOf(Triple(DRAWN, routes.editing?.let(markers::get)?.color ?: prefs.color, "") to drawn) else emptyList())
        return FeatureCollection.fromFeatures(all.flatMap { (about, route) ->
            val (id, color, label) = about
            val points = route.points
            fun part(f: Feature, name: String) = f.apply { addStringProperty("id", id); addStringProperty("color", color); addStringProperty("part", name) }
            fun at(p: Pair<Double, Double>) = Point.fromLngLat(p.second, p.first)
            val out = ArrayList<Feature>()
            val legs = routeLines.legs(route)
            for (leg in legs) {
                val line = LineString.fromLngLats(leg.line.map(::at))
                for ((piece, dashed) in leg.pieces)
                    out += part(Feature.fromGeometry(LineString.fromLngLats(piece.map(::at))), "line").apply { addBooleanProperty("dashed", dashed) }
                if (prefs.routeDirection) out += part(Feature.fromGeometry(line), "way")
                val middle = Routes.halfway(leg.line)
                if (prefs.routeLegLabels) out += part(Feature.fromGeometry(at(middle)), "leg").apply {
                    addStringProperty("label", distanceText(Routes.length(leg.line)))
                    addNumberProperty("rotate", Arrows.labelAngle(Routes.bearingAt(leg.line, 0.5)))
                }
                if (id == DRAWN) out += part(Feature.fromGeometry(at(middle)), "dot")
            }
            if (points.isNotEmpty() && id != DRAWN) out += part(Feature.fromGeometry(at(points[0])), "start").apply { addStringProperty("label", label) }
            if (id == DRAWN || id == selected) points.forEachIndexed { i, p ->
                out += part(Feature.fromGeometry(at(p)), "point").apply { addStringProperty("n", "${i + 1}") }
            }
            out
        })
    }

    /** The recorded tracks, each segment a line (the track being recorded is drawn apart: drawRecording). */
    private fun tracksOnMap(): FeatureCollection {
        val hidden = hiddenGroups()
        return FeatureCollection.fromFeatures(markers.markers.filter { it.group !in hidden }.flatMap { m ->
            m.track?.let { trackFeatures(m.id, m.color, m.label, it.segments, start = true) } ?: emptyList()
        })
    }

    /** A track's segments as lines, and (`start`) a dot where it starts, with its name. */
    private fun trackFeatures(id: String, color: String, label: String, segments: List<List<TrackPoint>>, start: Boolean): List<Feature> {
        fun part(f: Feature, name: String) = f.apply { addStringProperty("id", id); addStringProperty("color", color); addStringProperty("part", name) }
        val out = ArrayList<Feature>()
        for (s in segments) if (s.size >= 2) out += part(Feature.fromGeometry(LineString.fromLngLats(s.map { Point.fromLngLat(it.lon, it.lat) })), "line")
        if (start) segments.firstOrNull()?.firstOrNull()?.let { out += part(Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)), "start").apply { addStringProperty("label", label) } }
        return out
    }

    /** How much of the recording the RECORDING source has: its segments, and points of the last one; null: draw it all again. */
    private var recordingHas: Pair<Int, Int>? = null

    /**
     * The track being recorded, in two parts so that a new point costs the same however long the track
     * is: the tail (the points since the main part was last drawn, at most RECORDING_TAIL_POINTS) is drawn
     * again at each point; the main part only when the tail is full, at Pause, Resume and Stop, and with a new style.
     */
    private fun drawRecording(st: Style? = style) {
        st ?: return
        val on = Recording.state != Recording.State.OFF
        val earlier = Recording.earlier
        val current = Recording.current
        val color = hex(R.color.warn)
        val has = recordingHas
        if (has == null || !on || has.first != earlier.size || current.size < has.second || current.size - has.second > RECORDING_TAIL_POINTS) {
            recordingHas = earlier.size to current.size
            val all = if (on) earlier + listOf(current.toList()) else emptyList()
            st.getSourceAs<GeoJsonSource>(RECORDING)?.setGeoJson(FeatureCollection.fromFeatures(trackFeatures(RECORDING, color, "", all, start = true)))
        }
        val from = recordingHas!!.second
        // From the main part's last point on, so that the line goes on without a gap; the start dot while the main part has none.
        val tail = if (on) current.subList(maxOf(from - 1, 0), current.size).toList() else emptyList()
        st.getSourceAs<GeoJsonSource>(RECORDING_TAIL)?.setGeoJson(FeatureCollection.fromFeatures(
            trackFeatures(RECORDING, color, "", listOf(tail), start = from == 0 && earlier.isEmpty())))
    }

    /** The recording changed (a point, Pause, Resume, Stop): its line, the top bar, the panel. */
    private fun recordingChanged() {
        drawRecording()
        updateStatus()
        panels.refresh()
    }

    /** Starts recording this device's track. It needs the position, so the permission is asked for first. */
    internal fun startRecording() {
        val go = {
            Recording.start(prefs.recordInterval)
            notifyAsked = false
            keepRunning()
        }
        if (mayLocate()) go() else {
            afterLocation = go
            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    /** Ends the recording: it becomes a track (T1, T2, ...) in the Markers list, and its panel opens. */
    internal fun stopRecording(open: Boolean = true) {
        val track = Recording.stop()
        if (track == null) {
            if (open) toast("Nothing was recorded. A track needs at least two points.")
            return
        }
        val m = markers.addTrack(track, prefs.color)
        markersChanged()
        if (open) openMarker(m.id, fromList = true)
    }

    /** A track as a GPX file, handed to another app (or saved) through Android's share sheet. */
    internal fun exportTrack(m: Marker) {
        try {
            val dir = File(cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val name = m.label.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "track" }
            val file = File(dir, "$name.gpx").apply { writeText(Gpx.track(m)) }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/gpx+xml")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri).putExtra(android.content.Intent.EXTRA_SUBJECT, m.label)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(android.content.Intent.createChooser(send, "Export Track"))
        } catch (e: Exception) {
            toast("Couldn't export the track.")
        }
    }

    /** Draws the routes again: one changed, is being drawn, or the settings of what they show changed. */
    internal fun routesChanged() {
        if (!::routeLines.isInitialized) return
        style?.getSourceAs<GeoJsonSource>(ROUTES)?.setGeoJson(routesOnMap())
        routeLines.saveSoon()
        // While legs are worked out (a long one can take a while): how many are left, as on the map in the browser.
        val n = routeLines.working
        b.routeStatus.text = "Working out routes: $n leg${if (n == 1) "" else "s"} to go"
        b.routeStatus.visibility = if (n > 0) View.VISIBLE else View.GONE
        if (n > 0) placeRouteStatus()
    }

    /** How far up from the foot of the map the route status sits: above the panel, else above the scale and credits. */
    private var routeStatusBase = 0

    /** The push-to-talk button over the map (Comms, PushToTalk.kt), found by its description once it is there. */
    private var pttButton: View? = null

    /** The route status, above what is at the foot of the map, and above the push-to-talk button while it shows (it is at the same height). */
    private fun placeRouteStatus() {
        val ptt = pttButton ?: ArrayList<View>().also { b.root.findViewsWithText(it, "Push-to-Talk", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }
            .firstOrNull { it.parent === b.root }
            ?.also { pttButton = it; it.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeRouteStatus() } }
        val above = if (ptt != null && ptt.visibility == View.VISIBLE && ptt.height > 0) maxOf(routeStatusBase, b.root.height - ptt.top) else routeStatusBase
        b.routeStatus.translationY = -above.toFloat() - dp(10)
    }

    /* ---------- shared shapes, groups, the grid ---------- */

    /** The shared shapes: each outline (filled and lined in its color) and its name in the middle; not those of a hidden group. */
    private fun shapesOnMap(): FeatureCollection = hiddenGroups().let { hidden -> FeatureCollection.fromFeatures(
        shapes.shapes.filter { it.group !in hidden }.flatMap { s ->
            val ring = Shapes.ring(s).map { Point.fromLngLat(it.second, it.first) }
            val c = Shapes.center(s)
            listOf(
                Feature.fromGeometry(Polygon.fromLngLats(listOf(ring + ring.take(1)))),
                Feature.fromGeometry(Point.fromLngLat(c.second, c.first)).apply { addStringProperty("label", s.label) },
            ).onEach { it.addStringProperty("id", s.id); it.addStringProperty("color", s.color) }
        },
    ) }

    /** The groups of the Markers list in their order (Groups.known); one an item names for the first time is kept from now on. */
    internal fun groups(): List<GroupState> {
        val kept = prefs.groups
        val known = Groups.known(kept, markers.markers.map { it.group } + shapes.shapes.map { it.group })
        if (known.any { g -> kept.none { it.name == g.name } }) prefs.groups = kept + known.filter { g -> kept.none { it.name == g.name } }
        return known
    }

    /** What a group shows ("" is Ungrouped). */
    internal fun groupState(name: String) = prefs.groups.firstOrNull { it.name == name } ?: GroupState(name)

    internal fun hidden(group: String) = prefs.groups.any { it.name == group && it.hidden }

    /** The hidden groups' names: read once for all the items of a map layer. */
    private fun hiddenGroups(): Set<String> = prefs.groups.filter { it.hidden }.map { it.name }.toSet()

    /** A group shown or hidden, folded or opened; a new one (New Group) is added at the end. */
    internal fun setGroupState(g: GroupState) {
        val kept = prefs.groups
        prefs.groups = if (kept.any { it.name == g.name }) kept.map { if (it.name == g.name) g else it } else kept + g
        markersChanged()
    }

    /** Rename Group: its items go with it; shared ones, shapes too, change on all devices. */
    internal fun renameGroup(from: String, to: String) {
        prefs.groups = prefs.groups.map { if (it.name == from) it.copy(name = to) else it }
        markers.replaceAll(Groups.renamed(markers.markers, from, to).map { m -> if (m.group == to && m.shared && markers.get(m.id)?.group == from) sharing.edited(m) else m })
        for (s in shapes.shapes.filter { it.group == from }) changeShape(s.copy(group = to))
        markersChanged()
    }

    /** Delete Group: the group and its items; the shared ones (shapes too) from all devices. */
    internal fun deleteGroup(name: String) {
        for (m in markers.markers.filter { it.group == name && it.shared }) sharing.removed(m.id)
        markers.replaceAll(markers.markers.filter { it.group != name })
        for (s in shapes.shapes.filter { it.group == name }) { if (s.shared) sharing.removed(s.id); shapes.update(s.id, null) }
        prefs.groups = prefs.groups.filter { it.name != name }
        if (selected?.let(markers::get) == null) select(null)
        markersChanged()
    }

    /** The MGRS grid for the part of the map in view, when MGRS Grid Lines is on; drawn again each time the map comes to rest. */
    internal fun gridChanged() {
        val src = style?.getSourceAs<GeoJsonSource>(GRID) ?: return
        val m = map ?: return
        val w = b.root.width.toFloat()
        val h = b.root.height.toFloat()
        if (!prefs.gridLines || w == 0f) { src.setGeoJson(FeatureCollection.fromFeatures(emptyList())); return }
        // The part not under the top strip or a panel, so that the lines' digits sit on its edges.
        val open = b.panel.visibility == View.VISIBLE
        val top = b.top.bottom.toFloat()
        val right = if (open && sideways) b.panel.left.toFloat() else w
        val bottom = if (open && !sideways) b.panel.top.toFloat() else h
        val corners = listOf(PointF(0f, top), PointF(right, top), PointF(0f, bottom), PointF(right, bottom)).map { m.projection.fromScreenLocation(it) }
        val grid = Grid.features(corners.minOf { it.longitude }, corners.minOf { it.latitude }, corners.maxOf { it.longitude }, corners.maxOf { it.latitude },
            m.cameraPosition.zoom)
        src.setGeoJson(FeatureCollection.fromFeatures(grid.map { g ->
            val points = g.points.map { Point.fromLngLat(it.second, it.first) }
            Feature.fromGeometry(if (g.isLine) LineString.fromLngLats(points) else points[0]).apply {
                addStringProperty("kind", g.kind)
                addStringProperty("label", g.label)
                addStringProperty("anchor", g.anchor)
            }
        }))
    }

    private fun areasOnMap(): FeatureCollection = FeatureCollection.fromFeatures(
        areas.list.mapNotNull { it.bounds }.map { r ->
            val ring = listOf(
                Point.fromLngLat(r.longitudeWest, r.latitudeSouth), Point.fromLngLat(r.longitudeEast, r.latitudeSouth), Point.fromLngLat(r.longitudeEast, r.latitudeNorth),
                Point.fromLngLat(r.longitudeWest, r.latitudeNorth), Point.fromLngLat(r.longitudeWest, r.latitudeSouth),
            )
            Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))
        },
    )

    private fun hex(colorRes: Int) = String.format("#%06x", color(colorRes) and 0xffffff)

    /* ---------- where things sit ---------- */

    /** Feet and miles where they are used on the road, else metres and kilometres. */
    internal val imperial = Locale.getDefault().country in setOf("US", "GB", "LR", "MM")

    internal val sideways get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // What the bar covers: its height at the foot (upright) or its width at the left (on its side); 0 while it is away.
    private var barBottom = 0
    internal var barLeft = 0
        private set

    /** Puts the strip, the bar, the buttons and the panel inside the screen's edges and cut-outs. */
    internal fun place() {
        val m = dp(3)                             // the scale and the credits sit right in the corner
        val size = resources.getDimensionPixelSize(R.dimen.map_button)
        b.top.setPadding(insets.left + dp(12), insets.top + dp(1), insets.right + dp(10), dp(3))
        // The bar steps aside for a panel opened from the map, and under the keyboard.
        val barShown = panels.screen.section != Section.TASK && keyboard == 0
        b.bar.visibility = if (barShown) View.VISIBLE else View.GONE
        bar.orient(sideways)
        bar.update(panels.barSection)
        barBottom = if (barShown && !sideways) size + insets.bottom else 0
        barLeft = if (barShown && sideways) size + insets.left else 0
        b.bar.updateLayoutParams<FrameLayout.LayoutParams> {
            width = if (sideways) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
            height = if (sideways) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            gravity = if (sideways) Gravity.START else Gravity.BOTTOM
        }
        b.bar.setPadding(insets.left, 0, if (sideways) 0 else insets.right, insets.bottom)
        b.foot.updateLayoutParams<FrameLayout.LayoutParams> {
            leftMargin = maxOf(insets.left, barLeft) + m
            bottomMargin = maxOf(insets.bottom, barBottom) + m
        }
        // Upright, the buttons are a column up the right edge; on its side, a row along the bottom.
        b.controls.orientation = if (sideways) android.widget.LinearLayout.HORIZONTAL else android.widget.LinearLayout.VERTICAL
        b.controls.gravity = Gravity.BOTTOM or Gravity.END
        for ((i, button) in listOf(b.zoomIn, b.zoomOut, b.position).withIndex()) {
            val space = if (i == 0) 0 else if (i == 2) dp(22) else dp(10)
            button.updateLayoutParams<android.widget.LinearLayout.LayoutParams> { topMargin = if (sideways) 0 else space; leftMargin = if (sideways) space else 0 }
        }
        // Upright, the panel covers the lower part, above the bar; on its side, the right part.
        b.panel.updateLayoutParams<FrameLayout.LayoutParams> {
            // On its side, Comms and Ballistics take all the width beside the rail.
            width = if (!sideways) ViewGroup.LayoutParams.MATCH_PARENT else if (panelDrag.fills()) (b.root.width - barLeft).coerceAtLeast(dp(380)) else sidePanel()
            height = if (sideways) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            gravity = if (sideways) Gravity.END else Gravity.BOTTOM
            bottomMargin = barBottom
            // Filling the width, it starts under the strip: your position stays in view.
            topMargin = if (sideways && panelDrag.fills()) b.top.height else 0
        }
        b.panel.maxHeight = if (sideways) Int.MAX_VALUE else panelDrag.height() + keyboard
        // A part with pages side by side keeps one height, so that its tabs stay where the finger is; one that fills the screen too.
        b.panel.minimumHeight = if (!sideways && keyboard == 0 && (b.panelTabs.visibility == View.VISIBLE || panelDrag.fills() || panelDrag.folded)) b.panel.maxHeight else 0
        b.panelHandle.visibility = if (sideways) View.GONE else View.VISIBLE
        b.panel.setPadding(0, if (sideways && !panelDrag.fills()) insets.top else 0, if (sideways) insets.right else 0, if (barBottom > 0) 0 else maxOf(insets.bottom, keyboard))
        layoutMap()
    }

    /**
     * On its side, the panel's width: three eighths of the screen beside the rail, so that the map keeps
     * most of it. Lines too long for it get smaller type (fitWidth).
     */
    private fun sidePanel() = ((b.root.width - barLeft) * 3 / 8).coerceIn(dp(300), dp(360))

    /** Upright, the panel's usual height: some map always stays in view above it. */
    internal fun normalPanelHeight() = ((b.root.height - insets.top - barBottom) * 0.62f).toInt().coerceAtLeast(dp(260))

    /** Upright, all the room there is for the panel: between the strip and the bar. */
    internal fun panelRoom() = b.root.height - b.top.height - barBottom

    /**
     * Full screen: Android's status bar and navigation buttons stay away, for more map and no stray
     * touches. A swipe from the screen's edge shows them for a moment.
     */
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, b.root).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Back from a dialog, the keyboard or another app: the bars go again. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        b.root.post { place() }
    }

    /**
     * Tells the map which part of it is in view, so that its centre (the followed position)
     * is the centre of what can be seen, and sizes the frame to it.
     */
    internal fun layoutMap() {
        val w = b.root.width
        val h = b.root.height
        if (w == 0 || h == 0) return
        val top = b.top.bottom
        val open = b.panel.visibility == View.VISIBLE
        val left = barLeft
        val right = if (open && sideways) w - b.panel.left else 0
        // The keyboard does not move the map.
        val bottom = if (open && !sideways) (h - b.panel.top - (keyboard - insets.bottom).coerceAtLeast(0)).coerceAtLeast(0) else barBottom
        b.frame.setCovered(left, top, right, bottom)
        // On its side, the rail starts under the strip.
        if (sideways && (b.bar.layoutParams as FrameLayout.LayoutParams).topMargin != top) b.bar.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = top }
        if (!sideways && (b.bar.layoutParams as FrameLayout.LayoutParams).topMargin != 0) b.bar.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = 0 }
        val dx = (left - right) / 2f
        val dy = (top - bottom) / 2f
        b.notice.translationX = dx
        b.progress.translationY = top.toFloat()
        b.toast.translationY = top + dp(10).toFloat()
        b.toast.translationX = dx
        // Above the panel, else above the buttons at the foot of the map; and above the push-to-talk button.
        routeStatusBase = if (open && !sideways) bottom else h - b.foot.top
        placeRouteStatus()
        b.routeStatus.translationX = dx
        // The zoom buttons stay on the map beside or above an open panel, when there is room.
        val gap = dp(12)
        val beside = if (open && sideways) right + gap else insets.right + gap
        val above = if (open && !sideways) h - b.panel.top + gap else maxOf(insets.bottom, barBottom) + gap
        val lp = b.controls.layoutParams as FrameLayout.LayoutParams
        if (lp.rightMargin != beside || lp.bottomMargin != above) b.controls.updateLayoutParams<FrameLayout.LayoutParams> { rightMargin = beside; bottomMargin = above }
        val room = h - above - top >= 2 * resources.getDimensionPixelSize(R.dimen.map_control) + 3 * gap
        b.controls.visibility = if (room) View.VISIBLE else View.INVISIBLE
        val m = map ?: return
        // As the keyboard closes under a tall panel, the panel is for a moment still where the
        // keyboard held it: no map would be left in view, and the map would jump. Wait for the
        // panel's own layout, which comes here again.
        if (top + bottom > h - dp(40)) return
        // A panel over all of the map (Comms, Ballistics): the map stays as it was under it.
        if (left + right > w - dp(40)) return
        // While the panel is dragged, the map stays put; it moves once, where the panel settles.
        if (panelDrag.held != null) return
        val padding = doubleArrayOf(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())
        if (!padding.contentEquals(mapPadding)) {
            mapPadding = padding
            // While the map follows the phone, moving the camera ourselves would let go of it.
            if (follow != Follow.FREE && locationOn) m.locationComponent.paddingWhileTracking(padding)
            else m.moveCamera(CameraUpdateFactory.paddingTo(padding))
            // The range card's view is of the part of the map in view: it follows the panel.
            rangeCard.roomChanged()
        }
    }

    /** The area inside the frame. */
    internal fun frameBox(): Box? {
        val m = map ?: return null
        val r = b.frame.rect
        if (r.width() <= 0 || r.height() <= 0) return null
        val nw = m.projection.fromScreenLocation(PointF(r.left, r.top))
        val se = m.projection.fromScreenLocation(PointF(r.right, r.bottom))
        if (se.longitude <= nw.longitude || nw.latitude <= se.latitude) return null
        return Box(nw.longitude, se.latitude, se.longitude, nw.latitude)
    }

    /** The next start opens where the map was. */
    private fun saveCamera() {
        map?.cameraPosition?.let { c -> c.target?.let { prefs.camera = Triple(it.latitude, it.longitude, c.zoom) } }
    }

    private fun zoomBy(steps: Double) {
        val m = map ?: return
        val zoom = (m.cameraPosition.zoom + steps).coerceIn(m.minZoomLevel, m.maxZoomLevel)
        if (follow != Follow.FREE && locationOn) m.locationComponent.zoomWhileTracking(zoom, 250)
        else m.animateCamera(CameraUpdateFactory.zoomTo(zoom), 250)
    }

    /* ---------- the server ---------- */

    /**
     * Asks the server for its styles: this is how the app knows whether it is in reach. First
     * the way it is reached at home. If nothing answers there and this device is paired: the
     * box's direct addresses, and last the box's NetBird network, when its owner set one up.
     */
    internal fun probe() {
        val base = prefs.server
        if (base == null || probing) return
        probing = true
        scope.launch {
            val end = Http.remote
            val block = enrolment()?.netbird?.takeIf { NetBirdLink.possible }
            val now = SystemClock.elapsedRealtime()
            val plan = NetBirdLink.rules.plan(now, NetBirdLink.last.takeIf { reachable }, end != null && end.endpoints.isNotEmpty(),
                end != null && block != null, Net.internet(), NetBirdLink.on)
            var way: Way? = null
            var styles: List<MapStyle>? = null
            for (next in plan) {
                var refused = false
                when (next) {
                    Way.HOME -> styles = Net.reach { TileServer.styles(base, way = Route.LAN) }
                    Way.DIRECT -> if (end != null) {
                        Net.untie()
                        NetBirdLink.rules.directTried(now)
                        // Each address the box gave, the one that answered last first.
                        for (i in end.order) {
                            end.direct(i)
                            styles = TileServer.styles(base, 6000, Route.REMOTE)
                            if (styles != null) break
                            refused = gatewayRefused(base)
                            if (refused) break
                        }
                    }
                    Way.NETBIRD -> if (end != null && block != null) {
                        Net.untie()
                        val local = NetBirdLink.open(this@MainActivity, block, NetBirdLink.memberName(RemoteAccess.deviceName))
                        if (local != null && Http.remote === end) {
                            end.through(local)
                            // The first answer through NetBird can take some seconds: the two ends must find each other.
                            styles = TileServer.styles(base, NETBIRD_WAIT_MS, Route.REMOTE)
                            if (styles == null) refused = gatewayRefused(base)
                            if (styles != null || refused) NetBirdLink.rules.answered()
                            // The client runs, but the box does not answer through it: not for ever.
                            else if (NetBirdLink.rules.noAnswer(now)) { end.through(null); NetBirdLink.close() }
                        }
                    }
                }
                if (styles != null) way = next
                if (styles != null || refused) break
            }
            probing = false
            if (base != prefs.server) return@launch
            // The NetBird client costs battery and data: it runs only while it is the way to the box.
            if (WayRules.mustStop(way, enrolment()?.netbird != null, Net.internet(), NetBirdLink.inUse)) {
                Http.remote?.through(null)
                NetBirdLink.close()
            }
            if (!styles.isNullOrEmpty()) prefs.styles = styles
            val route = if (way == Way.HOME) Route.LAN else Route.REMOTE
            val changed = styles != null && (Http.route != route || NetBirdLink.last != way)
            if (styles != null) { Http.route = route; NetBirdLink.last = way }
            if (styles != null) remoteSwitchedOff = false
            setReachable(styles != null)
            if (changed) { updateStatus(); panels.refresh() }
            if (styles != null) refreshRemote(base, way == Way.HOME)
        }
    }

    /**
     * Nothing useful came through the gateway: did it refuse this device? It answers 403 to a
     * device its owner removed on the box, and 401 to everyone while remote access is switched
     * off on the box (Admin, Remote access). True when it did, and what follows is done.
     */
    private suspend fun gatewayRefused(base: String): Boolean {
        val answer = TileServer.status("${base}styles.json", 6000, Route.REMOTE)
        if (answer == 403 && base == prefs.server) {
            removeRemote()
            toast("The server removed this device. To connect remotely, pair this device again on the server's network.")
            return true
        }
        if (answer == 401) {
            if (!remoteSwitchedOff) toast("Remote connectivity is disabled on the server.")
            remoteSwitchedOff = true
            return true
        }
        return false
    }

    private fun setReachable(on: Boolean) {
        val was = reachable
        reachable = on
        if (on != was) DebugLog.i("FieldmapMap") { "Server ${if (on) "in reach" else "out of reach"} (route ${Http.route})" }
        // Out of reach, MapLibre is told so: it then draws from the phone at once and stops asking.
        MapLibre.setConnected(on)
        if (on == was) return
        updateStatus()
        if (on) {
            if (!viewedRefreshed) { viewedRefreshed = true; areas.refreshViewed() }
            syncRouting()
            ballistics.syncAreas()
            routeLines.serverBack()
            if (pendingStyle == null && shownStyle != currentStyle()?.url) showStyle()
        }
        panels.refresh()
    }

    /* ---------- the remote link ---------- */

    /** True while the server is reached through the remote link. */
    internal val remoteNow get() = reachable && Http.route == Route.REMOTE

    /** What this phone was given by the server it is set to, if it has been let in there. */
    internal fun enrolment(): Enrolment? = prefs.enrolment?.takeIf { it.home == prefs.server }

    /** True while the box is reached through its NetBird network. */
    internal val netbirdNow get() = remoteNow && Http.remote?.netbird != null

    /** Tells the client where home is and, when this phone has been let in, where the gateway is. */
    private fun applyRemote() {
        Http.setHome(prefs.server)
        val mine = enrolment()
        // No NetBird for this box (any more): the client stops, here and not at the next look.
        if (mine?.netbird == null) NetBirdLink.close()
        Http.remote = mine?.let(RemoteAccess::end)?.also { it.through(NetBirdLink.local) }
    }

    /**
     * Now and then: have the box's addresses from outside changed, or its NetBird network?
     * At home the box says so to everyone on its network, except for the NetBird block, which
     * only the gateway gives, and only to a paired device. From outside the app asks the gateway.
     */
    private fun refreshRemote(base: String, atHome: Boolean) {
        var mine = enrolment() ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - remoteChecked < REMOTE_CHECK_MS && remoteChecked != 0L) return
        remoteChecked = now
        scope.launch {
            var host = Http.remote?.endpoint?.host
            var port = Http.remote?.endpoint?.port ?: 0
            var ask = !atHome
            if (atHome) {
                val info = RemoteAccess.info(base) ?: return@launch
                if (base != prefs.server) return@launch
                if (info.endpoints != mine.endpoints || info.reach != mine.reach) {
                    mine = mine.copy(endpoints = info.endpoints, reach = info.reach)
                    prefs.enrolment = mine
                    applyRemote()
                    panels.refresh()
                }
                host = base.toHttpUrlOrNull()?.host
                port = info.gatewayPort
                ask = info.netbirdRev != null && info.netbirdRev != mine.netbird?.rev.orEmpty()
            }
            if (!ask || host == null || port !in 1..65535) return@launch
            // The gateway of the box as it is now: applyRemote may have made a new one above.
            val end = RemoteAccess.end(mine.copy(endpoints = listOf(Endpoint(host, port)))) ?: return@launch
            val (answer, block) = RemoteAccess.netbird(end, host, port)
            if (base != prefs.server || enrolment()?.id != mine.id) return@launch
            when (answer) {
                BlockAnswer.SET -> if (block != null) setNetBird(block)
                BlockAnswer.NONE -> if (mine.netbird != null) setNetBird(null)
                // The next look at the box finds the same, and says so to the person.
                BlockAnswer.REMOVED, BlockAnswer.KEEP -> {}
            }
        }
    }

    /** The box's NetBird network changed, came, or went (null). */
    private fun setNetBird(block: NetBirdBlock?) {
        val mine = enrolment() ?: return
        val change = if (block == null) BlockChange.REJOIN else blockChange(mine.netbird, block)
        if (change == BlockChange.SAME) return
        // The client stops. This device's NetBird identity stays: the next start uses it again on
        // the same network, and drops it for another one (NetBirdLink.open).
        if (change == BlockChange.REJOIN || change == BlockChange.RESTART) NetBirdLink.close()
        NetBirdLink.rules.reset()
        prefs.enrolment = mine.copy(netbird = block)
        applyRemote()
        panels.refresh()
    }

    /** Forgets the remote link on this phone. The server keeps the phone on its list until its owner removes it. */
    internal fun removeRemote() {
        // With it go the NetBird setup key and this device's membership of the NetBird network.
        NetBirdLink.forget(this)
        prefs.enrolment = null
        applyRemote()
        Http.route = Route.LAN
    }

    /** A server answered at the address typed or found: use it from now on. */
    internal fun useServer(found: Found) {
        DebugLog.i("FieldmapMap") { "Use server ${found.base} (was ${prefs.server}), styles ${found.styles.map { it.id }}" }
        val first = prefs.server != found.base
        if (first) sharing.serverChanged()
        prefs.server = found.base
        if (first) Voice.serverChanged()
        if (first) loadMagnetic()
        prefs.styles = found.styles
        Http.route = Route.LAN
        applyRemote()
        setReachable(true)
        updateStatus()
        showStyle()
        // The first time, the Server panel stays open with the next step: download an area.
        panels.show(if (areas.list.isEmpty() && currentStyle() != null) Screen.SERVER else Screen.NONE)
        val style = currentStyle()
        if (style == null) { notice("No map styles on this server."); return }
        scope.launch {
            val info = TileServer.info(style.url) ?: return@launch
            if (info.empty) notice("No maps installed. Build maps on the Map Builder page of the server.")
            // A new server: start on the area its base map covers.
            val c = info.coverage
            if (first && c != null) b.root.post { layoutMap(); map?.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(c.north, c.east, c.south, c.west), dp(24))) }
        }
    }

    internal fun chooseStyle(style: MapStyle) {
        prefs.styleId = style.id
        showStyle()
        // The Map panel stays open: the choice shows on the map beside it.
        panels.refresh()
    }

    internal fun updateStatus() {
        val saving = areas.downloading
        val (text, colour) = when {
            // Short: a wide tag cuts the grid reference beside it. The bar under the strip says "download".
            saving != null -> "${saving.percent}%" to R.color.amber
            prefs.server == null -> "No Server" to R.color.muted
            // The same word on the box's network and through the internet: the map works the
            // same. Menu › Server tells which way.
            reachable -> "Connected" to R.color.sig
            else -> "Offline" to R.color.muted
        }
        b.status.text = text
        b.status.setTextColor(color(colour))
        // A download also shows as a bar under the strip, whatever the panel shows.
        b.progress.visibility = if (saving != null) View.VISIBLE else View.GONE
        if (saving != null) b.progress.progress = saving.percent
        // While this phone's position is shared, the strip says so: amber while it is getting
        // through, grey while it is not (out of reach, no position yet).
        b.sharing.visibility = if (sharing.on) View.VISIBLE else View.GONE
        b.sharing.setTextColor(color(if (sharing.live) R.color.amber else R.color.muted))
        // A recording, amber while on, grey while paused.
        b.recording.text = when (Recording.state) { Recording.State.ON -> "Recording"; Recording.State.PAUSED -> "Paused"; else -> "" }
        b.recording.visibility = if (Recording.state != Recording.State.OFF) View.VISIBLE else View.GONE
        b.recording.setTextColor(color(if (Recording.state == Recording.State.ON) R.color.amber else R.color.muted))
        // New messages, until they are read.
        val unread = Messaging.store.unread()
        b.unread.text = "$unread New"
        b.unread.visibility = if (unread > 0) View.VISIBLE else View.GONE
        // The Comms item in the bar: red while messages are unread or voice recordings not heard.
        if (::bar.isInitialized) bar.alert(Section.COMMS, unread > 0 || Voice.unheardCount > 0)
        b.unread.setTextColor(color(R.color.sig))
        // A paired mesh radio: green when ready, red when it needs something, grey otherwise.
        b.mesh.visibility = if (prefs.radioAddress != null) View.VISIBLE else View.GONE
        b.mesh.setTextColor(color(when (MeshRadio.status) {
            MeshRadio.Status.READY -> R.color.sig
            MeshRadio.Status.FAILED, MeshRadio.Status.NEEDS_REGION, MeshRadio.Status.LOCKED -> R.color.warn
            else -> R.color.muted
        }))
        b.chips.visibility = if (listOf(b.sharing, b.recording, b.unread, b.mesh).any { it.visibility == View.VISIBLE }) View.VISIBLE else View.GONE
    }

    /* ---------- saved areas ---------- */

    private fun areasChanged() {
        updateStatus()
        keepScreenOn()
        // A download reports many times a second: draw at most four times.
        val now = System.currentTimeMillis()
        if (now - lastAreasDraw < 250 && areas.downloading != null) return
        lastAreasDraw = now
        style?.getSourceAs<GeoJsonSource>(AREAS)?.setGeoJson(areasOnMap())
        panels.refresh()
    }

    /** Goes to a saved area, in the style it was saved with. */
    internal fun showArea(area: SavedArea) {
        panels.show(Screen.NONE)
        setFollow(Follow.FREE)
        prefs.styles.firstOrNull { it.url == area.styleUrl }?.let { prefs.styleId = it.id }
        if (shownStyle != area.styleUrl) showStyle(area.styleUrl)
        area.bounds?.let { map?.animateCamera(CameraUpdateFactory.newLatLngBounds(it, dp(28)), 600) }
    }

    /** Shows the frame for choosing an area: north up, flat. */
    internal fun startFraming() {
        setFollow(Follow.FREE)
        map?.let { if (it.cameraPosition.bearing != 0.0) it.moveCamera(CameraUpdateFactory.bearingTo(0.0)) }
        panels.show(Screen.SAVE)
    }

    internal fun saveArea(name: String, style: MapStyle, box: Box, maxZoom: Int) {
        areas.save(name, style, LatLngBounds.from(box.north, box.east, box.south, box.west), maxZoom, resources.displayMetrics.density) {
            toast("Download failed. $it")
        }
        panels.show(Screen.AREAS)
        syncRouting(box)
    }

    /**
     * The routing files the offline areas (and `adding`, an area being saved) and the routes' points
     * touch, from the server: missing ones downloaded, ones nothing needs removed. So a route planned
     * while connected is worked out on the device later, with no connection. Routes are drawn again
     * when the files changed.
     */
    internal fun syncRouting(adding: Box? = null, notWithin: Long = 0) {
        val home = prefs.server ?: return
        if (!reachable) return
        // Checked lately (the list is small, the files only come when they changed): not again so soon.
        val now = SystemClock.elapsedRealtime()
        if (adding == null && routingCheckedAt != 0L && now - routingCheckedAt < notWithin) return
        routingCheckedAt = now
        val boxes = areas.list.mapNotNull { it.bounds }.map { Box(it.longitudeWest, it.latitudeSouth, it.longitudeEast, it.latitudeNorth) } +
            listOfNotNull(adding) + RoutingFiles.pointBoxes(routePoints())
        scope.launch { if (routingFiles.sync(home, boxes)) routeLines.dataChanged() }
    }

    /**
     * The points of this device's own routes that follow roads or trails, and of the route being
     * drawn or edited. Not those shared by other devices: a route far away would start a large
     * download (also over the remote link), and its going would remove the files again.
     */
    private fun routePoints(): List<Pair<Double, Double>> =
        (markers.markers.filter { !it.shared || it.by.isEmpty() || it.by == prefs.uid }.mapNotNull { it.route } + listOfNotNull(routes.route))
            .filter { it.type.profile != null }.flatMap { it.points }

    // The routing files the routes' points are in, as last asked for: a change asks the server again.
    private var routeSquares = emptySet<String>()

    /** A route came, went or moved into another routing file's square: its routing files are fetched. */
    private fun routeSquaresChanged() {
        if (!::routes.isInitialized || !::markers.isInitialized) return
        val now = routePoints().map { RouteService.fileFor(it) }.toSet()
        if (now == routeSquares) return
        routeSquares = now
        syncRouting()
    }

    /* ---------- markers ---------- */

    /** Add Marker Here: a marker at the GPS position, or at the map's center with no fix. */
    internal fun markHere() {
        val at = fix()?.let { it.lat to it.lon } ?: map?.cameraPosition?.target?.let { it.latitude to it.longitude } ?: return
        mark(at.first, at.second)
    }

    private fun mark(lat: Double, lon: Double) {
        val marker = markers.add(lat, lon, prefs.color)
        showGroup(marker.group)
        markersChanged()
        openMarker(marker.id, fromList = false)
    }

    // A long press on the map (as long as other apps take one), the one way to add an item: the Add
    // menu asks which kind, and the pressed spot is its first point (Drawer, RouteEditor). A ring
    // around the finger shows the press filling up; a finger that travels is moving the map.
    private var holdAt: PointF? = null
    private var holdSpot: LatLng? = null          // the press is done: the menu is open for this spot
    private val holdDone = Runnable {
        val at = holdAt ?: return@Runnable
        b.hold.stop()
        val spot = spotAt(at) ?: return@Runnable endHold()
        holdSpot = spot
        b.map.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // From here the map lets go of the finger, and does not move under it.
        val cancel = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, at.x, at.y, 0)
        b.map.onTouchEvent(cancel)
        cancel.recycle()
        chooseKind(spot)
    }

    /**
     * The Add menu: the pressed spot's position and how far it is from you, then what to make
     * there, in large buttons two by two, and Copy Location. On the map as it is, the things you
     * navigate by; in range card mode, a target or the observation position.
     */
    private fun chooseKind(spot: LatLng) {
        val first = spot.latitude to spot.longitude
        val kinds = if (rangeCard.active) listOf("Target", "Observation Position") else listOf("Marker", "Arrow", "Circle", "Rectangle", "Polygon", "Route")
        val where = coords(spot.latitude, spot.longitude)
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        fun make(kind: String) {
            dialog.dismiss()
            when (kind) {
                "Marker" -> mark(first.first, first.second)
                "Arrow" -> drawer.start(Drawer.Kind.ARROW, first)
                "Circle" -> drawer.start(Drawer.Kind.CIRCLE, first)
                "Rectangle" -> drawer.start(Drawer.Kind.RECT, first)
                "Polygon" -> drawer.start(Drawer.Kind.POLYGON, first)
                "Route" -> routes.start(null, first)
                "Target" -> rangeCard.addAt(first)
                "Observation Position" -> rangeCard.lockAt(first)
            }
        }
        val content = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
            addView(mono(where, 17f, muted = false))
            fromHere(spot.latitude, spot.longitude)?.let { addView(mono(it, 13f)) }
            for (pair in kinds.chunked(2)) addView(buttons(*pair.map { k -> button(k) { make(k) } }.toTypedArray(), top = 10))
            addView(button("Copy Location") { dialog.dismiss(); copyText("Location", where) }.apply { layoutParams = lp(top = dp(10)) })
        }
        dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Add")
            .setView(android.widget.ScrollView(this).apply { addView(content) })
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Puts a text on the clipboard, and says so. */
    internal fun copyText(what: String, text: String) {
        val clip = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clip.setPrimaryClip(android.content.ClipData.newPlainText(what, text))
        toast("Copied: $text")
    }

    /** The point under a finger. A finger on the position symbol means "where I am": the position itself. */
    private fun spotAt(at: PointF): LatLng? {
        val m = map ?: return null
        val here = lastLocation()?.let { LatLng(it.latitude, it.longitude) }
        if (here != null && m.projection.toScreenLocation(here).let { hypot(it.x - at.x, it.y - at.y) < dp(32) }) return here
        return m.projection.fromScreenLocation(at)
    }

    /** Watches a finger on the map. Returns true once a long press opened the Add menu (the map then does not see the rest). */
    private fun watchHold(e: MotionEvent): Boolean {
        // While a route is drawn, a finger on one of its points or dots drags it; the press does nothing.
        if (panels.screen == Screen.ROUTE) return routes.touch(e)
        val pressed = holdSpot != null
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (map != null && panels.screen != Screen.SAVE && panels.screen != Screen.MOVE && panels.screen != Screen.DRAW) {
                holdAt = PointF(e.x, e.y)
                val ms = ViewConfiguration.getLongPressTimeout().toLong()
                b.hold.start(e.x, e.y, ms)
                b.map.postDelayed(holdDone, ms)
            }
            MotionEvent.ACTION_MOVE -> {
                val at = holdAt ?: return false
                if (pressed) return true
                // A finger does not keep perfectly still; one that travels is moving the map.
                if (hypot(e.x - at.x, e.y - at.y) > dp(14)) endHold()
                return false
            }
            else -> {                               // lifted, a second finger, or the system took the touch
                endHold()
                return pressed
            }
        }
        return false
    }

    private fun endHold() {
        holdAt = null
        holdSpot = null
        b.map.removeCallbacks(holdDone)
        b.hold.stop()
    }

    /** While an arrow or a shape is drawn: dashed lines and the dots of its points so far, in the color new items get. */
    internal fun sketch(lines: List<List<LatLng>>, dots: List<LatLng>) {
        val features = lines.map { l ->
            Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.longitude, it.latitude) })).apply { addStringProperty("color", prefs.color) }
        } + dots.map { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)).apply { addStringProperty("color", prefs.color) } }
        style?.getSourceAs<GeoJsonSource>(DRAG)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    /** While a route's point or dot is dragged: dashed lines in the route's color (none: the preview goes). */
    internal fun preview(lines: List<List<LatLng>>) = drawLines(lines, routes.editing?.let(markers::get)?.color ?: prefs.color)

    private fun drawLines(lines: List<List<LatLng>>, color: String) {
        val features = lines.map { l ->
            Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.longitude, it.latitude) })).apply { addStringProperty("color", color) }
        }
        style?.getSourceAs<GeoJsonSource>(DRAG)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    /** A new arrow from its start to its head (Drawer). */
    internal fun arrow(from: LatLng, to: LatLng) {
        b.map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val m = markers.addArrow(from.latitude to from.longitude, to.latitude to to.longitude, prefs.color)
        showGroup(m.group)
        markersChanged()
        openMarker(m.id, fromList = false)
    }

    private fun tapped(at: LatLng): Boolean {
        DebugLog.d("FieldmapMap") { "Map tap near ${LogFiles.near(at.latitude, at.longitude)}, zoom ${map?.cameraPosition?.zoom}, panel ${panels.screen}" }
        val m = map ?: return false
        if (panels.screen == Screen.SAVE) return false
        val p = m.projection.toScreenLocation(at)
        // Menu › Terrain: a tap is where the observer or the transmitter is.
        if (terrain.open) { terrain.tapped(at); return true }
        // In range card mode, a tap opens a target or measures the spot.
        if (rangeCard.active) { dp(26).toFloat().let { rangeCard.tapped(at, RectF(p.x - it, p.y - it, p.x + it, p.y + it)) }; return true }
        // While a route is drawn, a tap is a new point with Add Points on, and otherwise nothing.
        if (panels.screen == Screen.ROUTE) { routes.tap(spotAt(p) ?: at); return true }
        // While an arrow or a shape is drawn, a tap is its next point; on a polygon's first corner, it closes it.
        if (panels.screen == Screen.DRAW) {
            val onFirst = drawer.first?.let { f -> m.projection.toScreenLocation(LatLng(f.first, f.second)).let { hypot(it.x - p.x, it.y - p.y) < dp(20) } } == true
            b.map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            drawer.tap(spotAt(p) ?: at, onFirst)
            return true
        }
        // After Move in a marker's panel, the next tap is the marker's new position.
        if (panels.screen == Screen.MOVE) {
            val spot = spotAt(p) ?: return true
            selected?.let(markers::get)?.let {
                // An arrow moves the end its panel chose: the start or the head.
                updateMarker(if (it.isArrow && movingEnd) it.copy(endLat = spot.latitude, endLon = spot.longitude) else it.copy(lat = spot.latitude, lon = spot.longitude))
            }
            b.map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            panels.show(Screen.MARKER)
            return true
        }
        val reach = dp(26).toFloat()                 // a gloved finger is not exact
        val around = RectF(p.x - reach, p.y - reach, p.x + reach, p.y + reach)
        // Every item under the finger: one opens; several on top of each other, a list to choose from.
        val hits = ArrayList<Pair<String, String>>()
        fun take(kind: String, vararg layers: String) { for (f in m.queryRenderedFeatures(around, *layers)) f.getStringProperty("id")?.let { hits += kind to it } }
        take(Pick.MARKER, MARKER_DOTS)
        take(Pick.ARROW, ARROW_LINES, ARROW_HEADS)
        take(Pick.ROUTE, ROUTE_LINES, ROUTE_DASHED)
        take(Pick.TRACK, TRACK_LINES)
        take(Pick.SHAPE, SHAPE_LINES, SHAPE_NAMES)
        val items = Pick.unique(hits, ignore = setOf(RECORDING, DRAWN))
        // A range card target shown on this map: its panel, in the Range Card.
        if (items.isEmpty() && rangeCard.openAt(around)) return true
        if (items.size == 1) { openItem(items[0].first, items[0].second); return true }
        if (items.size > 1) { chooseItem(items); return true }
        m.queryRenderedFeatures(around, PEER_SYMBOLS).firstOrNull()?.getStringProperty("id")?.let { openPeer(it, fromList = false); return true }
        m.queryRenderedFeatures(around, NODE_SYMBOLS).firstOrNull()?.getNumberProperty("num")?.let { openNode(it.toInt(), fromList = false); return true }
        return false
    }

    private fun openItem(kind: String, id: String) = if (kind == Pick.SHAPE) openShape(id, fromList = false) else openMarker(id, fromList = false)

    /** Several items under the finger: which one? Each with its name, kind and group. */
    private fun chooseItem(items: List<Pair<String, String>>) {
        val texts = items.map { (kind, id) ->
            val shape = if (kind == Pick.SHAPE) shapes.get(id) else null
            val m = if (shape == null) markers.get(id) else null
            Pick.text(shape?.label ?: m?.label.orEmpty(), if (shape != null) Shapes.name(shape) else Pick.title(kind), shape?.group ?: m?.group.orEmpty())
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Which One?")
            .setItems(texts.toTypedArray()) { _, i -> openItem(items[i].first, items[i].second) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** The shared shape whose panel is open. */
    internal var selectedShape: String? = null
        private set

    internal fun openShape(id: String, fromList: Boolean) {
        if (shapes.get(id) == null) return
        selectedShape = id
        panels.showShape(fromList)
    }

    /** Brings a shared shape into view, whole. */
    internal fun showShapeOnMap(id: String) {
        val ring = shapes.get(id)?.let(Shapes::ring) ?: return
        val bounds = LatLngBounds.from(ring.maxOf { it.first }, ring.maxOf { it.second }, ring.minOf { it.first }, ring.minOf { it.second })
        val m = map ?: return
        if (follow != Follow.FREE) setFollow(Follow.FREE)
        // Inside the part of the map in view (not under the top strip or the panel); the map's own padding stays as it is.
        val pad = IntArray(4) { mapPadding[it].toInt() + dp(40) }
        val fit = m.getCameraForLatLngBounds(bounds, pad) ?: return
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(fit.target).zoom(fit.zoom).build()), 400)
    }

    /** A new shape drawn here (Drawer): this device's own until it is shared, in Ungrouped; its panel opens. */
    internal fun addShape(kind: String, ring: List<Pair<Double, Double>> = emptyList(), center: Pair<Double, Double>? = null, radius: Double = 0.0) {
        b.map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val s = Shape(markers.newId(), "", ring, center, radius, kind, shapes.nextName(kind), prefs.color, shared = false)
        shapes.add(s)
        showGroup(s.group)
        markersChanged()
        openShape(s.id, fromList = false)
    }

    /** A shape changed here (name, color, group): a shared one on all devices. */
    internal fun changeShape(s: Shape) {
        val now = if (s.shared) {
            val at = ShareJson.time(System.currentTimeMillis())
            s.copy(feature = Drawings.editedShapeFeature(s, prefs.uid, at), updated = at, by = prefs.uid)
        } else s
        shapes.update(s.id, now)
        if (s.shared) sharing.shapeEdited(s.id)
        markersChanged()
    }

    /** Share with All Devices for a shape, or taken back: it then goes from the server and stays here. */
    internal fun shareShape(id: String, on: Boolean) {
        val s = shapes.get(id) ?: return
        if (on == s.shared) return
        val now = if (on) {
            val at = ShareJson.time(System.currentTimeMillis())
            val ready = s.copy(shared = true, updated = at, by = prefs.uid)
            ready.copy(feature = Drawings.sharedShapeFeature(ready, prefs.uid, at).toString())
        } else {
            sharing.removed(id)
            s.copy(shared = false, feature = "", updated = "", by = "")
        }
        shapes.update(id, now)
        if (on) sharing.shapeEdited(id)
        markersChanged()
    }

    /** A shape deleted here; a shared one from all devices. */
    internal fun deleteShape(id: String) {
        if (shapes.get(id)?.shared == true) sharing.removed(id)
        shapes.update(id, null)
        markersChanged()
    }

    /** A new item went into a hidden group: the group is shown, so that the item is seen. */
    internal fun showGroup(name: String) {
        if (!hidden(name)) return
        setGroupState(groupState(name).copy(hidden = false))
        toast("${name.ifEmpty { "Ungrouped" }} was hidden on the map. It is shown again.")
    }

    internal fun openMarker(id: String, fromList: Boolean) {
        val marker = markers.get(id) ?: return
        select(id)
        panels.showMarker(fromList)
        // Bring it into view (an arrow by its middle, a route by the middle of its box), unless the map is following the phone.
        val points = marker.route?.points ?: marker.track?.segments?.flatten()?.map { it.lat to it.lon }
        val lat = if (points != null) (points.minOf { it.first } + points.maxOf { it.first }) / 2 else if (marker.isArrow) (marker.lat + marker.endLat!!) / 2 else marker.lat
        val lon = if (points != null) (points.minOf { it.second } + points.maxOf { it.second }) / 2 else if (marker.isArrow) (marker.lon + marker.endLon!!) / 2 else marker.lon
        if (follow == Follow.FREE) b.root.post { map?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(lat, lon)), 400) }
    }

    internal fun select(id: String?) {
        selected = id
        style?.getLayerAs<CircleLayer>(MARKER_SELECTED)?.setFilter(selectedFilter())
        style?.getLayerAs<CircleLayer>(ARROW_ENDS)?.setFilter(arrowEndsFilter())
        routesChanged()
    }

    internal fun updateMarker(marker: Marker) {
        markers.update(if (marker.shared) sharing.edited(marker) else marker)
        prefs.color = marker.color
        markersChanged()
    }

    internal fun deleteMarker(id: String) {
        if (markers.get(id)?.shared == true) sharing.removed(id)
        markers.delete(id)
        select(null)
        markersChanged()
    }

    /**
     * Shares a marker with everyone who reaches the box, or takes it back: it then goes from
     * the box and stays on this phone.
     */
    internal fun shareMarker(id: String, on: Boolean) {
        val marker = markers.get(id) ?: return
        val now = if (on) {
            // The box takes only plain ids; a marker from a file may have another kind. A route gets one of
            // the app's short ids, so that it fits one mesh radio packet.
            sharing.edited(if (ShareJson.ID.matches(id) && (!marker.isRoute || id.length <= 16)) marker else marker.copy(id = markers.newId()))
        } else {
            sharing.removed(id)
            marker.copy(shared = false, updated = "", by = "")
        }
        markers.replaceAll(markers.markers.map { if (it.id == id) now else it })
        if (now.id != id && selected == id) select(now.id)
        markersChanged()
    }

    /** The markers after a round with the box: other phones' changes are in, deleted ones are out. */
    internal fun sharedMarkers(all: List<Marker>) {
        // The range cards' items go to the range cards; the rest are the markers.
        val (cardItems, list) = all.partition { it.card != null }
        rangeCard.shared(cardItems)
        val open = selected?.let(markers::get)
        markers.replaceAll(list)
        markersChanged()
        val now = open?.let { markers.get(it.id) }
        if (open != null && now == null) {
            if (panels.screen == Screen.MOVE) panels.show(Screen.MARKER)
            panels.back()
            toast("Another device deleted ${open.label.ifEmpty { "this marker" }}.")
        } else if (open != null && now != open.copy(updated = now?.updated.orEmpty(), by = now?.by.orEmpty())) {
            panels.rebuild(Screen.MARKER)
        }
        panels.refresh()
    }

    /* ---------- the other phones ---------- */

    /** Draws the other phones again: one came, went, moved or grew older. */
    internal fun peersChanged() {
        style?.getSourceAs<GeoJsonSource>(PEERS)?.setGeoJson(peersOnMap())
    }

    /** Sharing changed its state: the tag in the strip and the panels follow. */
    internal fun shareChanged() {
        updateStatus()
        panels.refresh()
    }

    internal fun openPeer(uid: String, fromList: Boolean) {
        val peer = sharing.other(uid) ?: return
        selectPeer(uid)
        panels.showPeer(fromList)
        if (follow == Follow.FREE) b.root.post { map?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(peer.lat, peer.lon)), 400) }
    }

    /** Another Meshtastic radio, tapped on the map or chosen in Nodes Nearby. */
    internal fun openNode(num: Int, fromList: Boolean) {
        val node = MeshRadio.state.nodes[num] ?: return
        selectedNode = num
        panels.showNode(fromList)
        val lat = node.lat ?: return
        val lon = node.lon ?: return
        if (follow == Follow.FREE) b.root.post { map?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(lat, lon)), 400) }
    }

    internal fun selectPeer(uid: String?) {
        selectedPeer = uid
        style?.getLayerAs<CircleLayer>(PEER_SELECTED)?.setFilter(peerFilter())
    }

    /**
     * Android 13 and later ask before an app may show a notification. Sharing goes on either
     * way; once allowed, the notification that says so is put up again, to be seen.
     */
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) keepRunning(); notifyDone?.invoke(); notifyDone = null }
    private var notifyAsked = false
    private var notifyDone: (() -> Unit)? = null

    /** True while Android (13 and later) still has to be asked before a notification shows. */
    internal fun needsNotifications() = Build.VERSION.SDK_INT >= 33 &&
        !has(Manifest.permission.POST_NOTIFICATIONS)

    /** Setup's Notifications page: Android's question, after the reason was shown; `done` after the answer. */
    internal fun askNotifications(done: () -> Unit) {
        notifyAsked = true
        notifyDone = done
        askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Has the position kept shared when the app leaves the screen. Only once the position
     * may be used, and only from here, with the app in view: Android allows no other start.
     */
    /**
     * Fieldmap runs in the background from the moment it is opened until Exit: location sharing
     * (while on), messages, the mesh radio. Called again when sharing or the radio changes, so
     * that the service says what it does now.
     */
    private fun keepRunning() {
        ShareService.start(this)
        // Its notification, and those of new messages, need their own permission on newer
        // Androids. Asked while it is missing, once each time the app is opened.
        // Not before a server is set: a device that joins is asked in setup, with the reason first.
        if (!notifyAsked && prefs.server != null && needsNotifications()) {
            notifyAsked = true
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Closes the app for good: the position goes from the others' maps, and nothing runs on. */
    internal fun quit() {
        // The one way to end Fieldmap: the background service stops too. A recording is kept as a track.
        if (Recording.state != Recording.State.OFF) stopRecording(open = false)
        sharing.closing()
        finishAndRemoveTask()
    }

    /** Switches sharing this phone's position on. It needs the position, so the permission is asked for first. */
    internal fun startSharing(name: String) {
        val go = {
            sharing.switchOn(name)
            panels.rebuild(Screen.SHARING)
            // Switched on by hand: worth asking about the notification again.
            notifyAsked = false
            keepRunning()
        }
        if (mayLocate()) {
            if (!locationOn) style?.let(::startLocation)
            go()
        } else {
            afterLocation = go
            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    /** The phone's position as it is shared; null without one. */
    internal fun fix(): Fix? = lastLocation()?.toFix()

    internal fun markersChanged() {
        style?.getSourceAs<GeoJsonSource>(SHAPES)?.setGeoJson(shapesOnMap())
        style?.getSourceAs<GeoJsonSource>(MARKERS)?.setGeoJson(markersOnMap())
        style?.getSourceAs<GeoJsonSource>(TRACKS)?.setGeoJson(tracksOnMap())
        style?.getSourceAs<GeoJsonSource>(ARROWS)?.setGeoJson(arrowsOnMap())
        routesChanged()
        routeSquaresChanged()
    }

    /** Distance and bearing (magnetic and grid) from the phone to a place, in words; null without a position. `brief`: for one line of a list. */
    internal fun fromHere(lat: Double, lon: Double, brief: Boolean = false): String? {
        val here = lastLocation() ?: return null
        val out = FloatArray(2)
        Location.distanceBetween(here.latitude, here.longitude, lat, lon, out)
        if (out[0] < 5) return "At your location"
        val bearing = bearingText((out[1] + 360) % 360.0, here.latitude, here.longitude)
        val far = distanceText(out[0].toDouble())
        return String.format(Locale.US, if (brief) "%s, bearing %s" else "%s from you, bearing %s", far, bearing)
    }

    /** The group Export Group writes (null: everything); "" is Ungrouped. */
    private var exporting: String? = null

    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri ->
        val group = exporting
        exporting = null
        if (uri == null) return@registerForActivityResult
        try {
            // A group's items with the group named at the top of the file (as Export in the browser writes it); else all, the shared shapes too.
            val list = markers.markers.filter { group == null || it.group == group }
            val shapeList = shapes.shapes.filter { group == null || it.group == group }
            val text = Drawings.toGeoJson(list, line = { m -> m.route?.let(routeLines::line) }, shapes = shapeList, group = group.orEmpty())
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            toast(if (group == null) "Markers exported." else "${group.ifEmpty { "Ungrouped" }} exported.")
        } catch (e: Exception) {
            toast("Couldn't save the file.")
        }
    }

    /** Where the drop table's PDF goes: the person picks the file, then `pdfWriter` fills it. */
    internal var pdfWriter: ((java.io.OutputStream) -> Unit)? = null
    internal val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val write = pdfWriter
        pdfWriter = null
        if (uri == null || write == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use(write)
            toast("PDF saved.")
        } catch (e: Exception) {
            toast("Couldn't save the file.")
        }
    }

    /** A range card's file (Range Card › Card › Export File, Import File). */
    internal var cardText: String? = null
    internal val saveCard = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = cardText
        cardText = null
        if (uri == null || text == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            toast("Range card exported.")
        } catch (e: Exception) {
            toast("Couldn't save the file.")
        }
    }
    internal val loadCard = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val text = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
        rangeCard.imported(text)
    }

    private val loadFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val loaded = Drawings.fromGeoJson(text, prefs.color, markers::newId)
            // A file from other software becomes a group named after the file, as on the map in the browser.
            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }.orEmpty()
            val items = Groups.imported(loaded, name)
            val added = markers.addAll(items)
            // The groups that get items are shown.
            for (g in items.map { it.group }.distinct()) if (hidden(g)) setGroupState(groupState(g).copy(hidden = false))
            markersChanged()
            panels.refresh()
            toast(
                "Imported $added marker${if (added == 1) "" else "s"}." +
                    (if (loaded.markers.size > added) " ${loaded.markers.size - added} already on this device." else "") +
                    (if (loaded.skipped > 0) " ${loaded.skipped} shape${if (loaded.skipped == 1) "" else "s"} skipped; the app shows markers, arrows and routes only." else ""),
            )
        } catch (e: IllegalArgumentException) {
            toast(e.message ?: "Couldn't read the file.")
        } catch (e: Exception) {
            toast("Couldn't read the file.")
        }
    }

    internal fun saveMarkersFile() { exporting = null; saveFile.launch("fieldmap-markers-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.geojson") }

    /** Export Group: a file of one group, named after it ("Water-Points-2026-11-27.geojson", as the map in the browser names it). */
    internal fun saveGroupFile(group: String) {
        exporting = group
        val base = java.text.Normalizer.normalize(group.ifEmpty { "Ungrouped" }, java.text.Normalizer.Form.NFKD)
            .replace(Regex("[^\\w\\s-]"), "").trim().replace(Regex("\\s+"), "-").take(40).ifEmpty { "map-drawings" }
        saveFile.launch("$base-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.geojson")
    }
    internal fun loadMarkersFile() = loadFile.launch(arrayOf("*/*"))

    /* ---------- the phone's position ---------- */

    /** What asked for the location permission when it was not the position button. */
    private var afterLocation: (() -> Unit)? = null

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val then = afterLocation
        afterLocation = null
        if (granted.values.any { it }) {
            style?.let(::startLocation)
            if (then != null) then() else if (locationOn) setFollow(Follow.NORTH)
        } else {
            toast(if (then != null) "This needs the Location permission." else "Showing your location needs the Location permission.")
        }
    }

    /** What asked for the Bluetooth permissions: a search for radios, or connecting to the paired one. */
    private var afterBluetooth: (() -> Unit)? = null

    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val then = afterBluetooth
        afterBluetooth = null
        if (granted.values.all { it }) then?.invoke() else toast("The mesh radio needs the Nearby Devices permission.")
    }

    private fun withBluetooth(then: () -> Unit) {
        if (!MeshRadio.bluetoothOn) return toast("Turn on Bluetooth to use the mesh radio.")
        if (MeshRadio.allowed()) return then()
        afterBluetooth = then
        askBluetooth.launch(MeshRadio.permissions)
    }

    /** Comms › Mesh Radio › Pair Radio. */
    internal fun searchRadios() = withBluetooth { MeshRadio.search() }

    /** Comms › Mesh Radio › Connect. */
    internal fun connectRadio() = withBluetooth { MeshRadio.retryNow() }

    @SuppressLint("MissingPermission")
    private fun startLocation(st: Style) {
        if (!mayLocate()) return
        val lc = map?.locationComponent ?: return
        if (!lc.isLocationComponentActivated) {
            // While the map follows, two fingers zoom about the position and it stays where it is.
            val options = LocationComponentOptions.builder(this).pulseEnabled(false).accuracyAlpha(0.18f).trackingGesturesManagement(true).build()
            val request = LocationEngineRequest.Builder(1000).setFastestInterval(500).setPriority(LocationEngineRequest.PRIORITY_HIGH_ACCURACY).build()
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, st).locationComponentOptions(options)
                    .useDefaultLocationEngine(false).locationEngine(GpsEngine(this)).locationEngineRequest(request).build(),
            )
            lc.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                // A finger pulled the map away: a look around, the map still follows and goes back when the finger
                // lifts (mapReleased). Only the button lets go of the position.
                override fun onCameraTrackingDismissed() {
                    if (!settingFollow && follow != Follow.FREE) peeking = true else { follow = Follow.FREE; followChanged() }
                }
                override fun onCameraTrackingChanged(currentMode: Int) {}
            })
        }
        lc.isLocationComponentEnabled = true
        lc.renderMode = RenderMode.COMPASS
        locationOn = true
    }

    private fun lastLocation(): Location? = if (locationOn) try { map?.locationComponent?.lastKnownLocation } catch (e: SecurityException) { null } else null

    /** One button: follow with north up, then with the direction of travel up, then let go. */
    private fun positionPressed() {
        // On a range card with a position or a sector, the button locks the card's view.
        if (rangeCard.holdsButton) return rangeCard.lockPressed()
        if (!locationOn) {
            if (mayLocate()) style?.let(::startLocation)
            else { askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return }
        }
        if (locationOn) setFollow(when (follow) { Follow.FREE -> Follow.NORTH; Follow.NORTH -> Follow.HEADING; Follow.HEADING -> Follow.FREE })
    }

    /** The finger that moved the map lifted: a map that follows the position goes back to it, at the zoom two fingers may have set. */
    private fun mapReleased() {
        if (!peeking) return
        peeking = false
        if (follow != Follow.FREE) setFollow(follow, back = true)
    }

    /** @param back the map goes back to the position after a look around: the zoom stays as the fingers left it. */
    internal fun setFollow(mode: Follow, back: Boolean = false) {
        val m = map
        peeking = false
        settingFollow = true
        if (m != null && locationOn) {
            val lc = m.locationComponent
            // From far out, following starts at a walking and driving zoom.
            val zoom = if (m.cameraPosition.zoom < 12 && !back) 15.0 else null
            // Without a position yet there is nothing to zoom to: do it when the first one comes.
            zoomOnFix = mode != Follow.FREE && zoom != null && lastLocation() == null
            when (mode) {
                Follow.FREE -> lc.cameraMode = CameraMode.NONE
                Follow.NORTH -> lc.setCameraMode(CameraMode.TRACKING, if (back) 350L else 600L, zoom, 0.0, null, null)
                Follow.HEADING -> lc.setCameraMode(if (headingByCourse) CameraMode.TRACKING_GPS else CameraMode.TRACKING_COMPASS, if (back) 350L else 600L, zoom, null, null, null)
            }
        }
        settingFollow = false
        follow = if (locationOn) mode else Follow.FREE
        followChanged()
        layoutMap()
    }

    internal fun followChanged() {
        if (rangeCard.holdsButton) return rangeCard.button()
        when (follow) {
            Follow.FREE -> b.position.set(R.drawable.ic_locate, getString(R.string.follow), false)
            Follow.NORTH -> b.position.set(R.drawable.ic_follow, getString(R.string.north_up), true)
            Follow.HEADING -> b.position.set(R.drawable.ic_heading, getString(R.string.head_up), true)
        }
        keepScreenOn()
        updateReadout()
    }

    /**
     * Heading-up turns the map by the direction of travel when moving at more than a brisk
     * walk (a phone in a car mount has no useful compass), and by the compass when slower.
     */
    private fun chooseHeadingSource() {
        val loc = lastLocation() ?: return
        if (zoomOnFix) {
            zoomOnFix = false
            if (follow != Follow.FREE) map?.locationComponent?.zoomWhileTracking(15.0, 600)
        }
        val byCourse = if (headingByCourse) loc.speed > 1.5f else loc.speed > 3f && loc.hasBearing()
        if (byCourse == headingByCourse) return
        headingByCourse = byCourse
        val lc = map?.locationComponent ?: return
        lc.renderMode = if (byCourse) RenderMode.GPS else RenderMode.COMPASS
        if (follow == Follow.HEADING) lc.cameraMode = if (byCourse) CameraMode.TRACKING_GPS else CameraMode.TRACKING_COMPASS
    }

    /** A position in the format chosen in Menu › Settings. */
    internal fun coords(lat: Double, lon: Double, brief: Boolean = false) = Coords.text(lat, lon, prefs.coordFormat, brief)

    /** The format of positions changed: the strip shows it at once, the panels when they are built again. */
    internal fun coordsChanged() = updateReadout()

    /** The strip at the top: the position of the device in the chosen format, how exact it is, and the scale bar. */
    private fun updateReadout() {
        val m = map ?: return
        // MapLibre counts in density-independent pixels; the bar is drawn in real ones.
        b.scale.setMetersPerPixel(m.projection.getMetersPerPixelAtLatitude(m.cameraPosition.target?.latitude ?: 0.0) / resources.displayMetrics.density)
        val here = lastLocation()
        if (here == null) {
            b.grid.text = "No GPS Fix"
            b.latlon.text = if (locationOn) "Acquiring GPS…" else "Press Lock to show your location"
            return
        }
        b.grid.text = coords(here.latitude, here.longitude)
        // Rounded up, never "±0": feet where the scale bar is in feet and miles.
        b.latlon.text = when {
            !here.hasAccuracy() -> "GPS"
            imperial -> "GPS ±${kotlin.math.ceil(here.accuracy / 0.3048).toInt().coerceAtLeast(1)} ft"
            else -> "GPS ±${kotlin.math.ceil(here.accuracy.toDouble()).toInt().coerceAtLeast(1)} m"
        }
    }

    /* ---------- small things ---------- */

    /** A card in the middle of the map; null takes it away. */
    internal fun notice(text: String?) {
        if (text != null) DebugLog.i("FieldmapMap") { "Notice: $text" }
        b.notice.text = text
        b.notice.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private val hideToast = Runnable { b.toast.visibility = View.GONE }

    /** A line under the top strip that goes away by itself. */
    internal fun toast(text: String) {
        DebugLog.i("FieldmapMap") { "Toast: $text" }
        b.toast.text = text
        b.toast.visibility = View.VISIBLE
        b.toast.removeCallbacks(hideToast)
        b.toast.postDelayed(hideToast, 4500)
    }

    /** The screen stays on while the map follows the phone and while an area is downloading. */
    private fun keepScreenOn() {
        if (follow != Follow.FREE || areas.downloading != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val tick = object : Runnable {
        override fun run() {
            updateReadout()
            chooseHeadingSource()
            sharing.tick()
            // The mesh radio carries the position too, at its own pace.
            MeshShare.offer(fix())
            panels.peerTick()
            // Every quarter of a minute, and more often right after opening while nothing answers.
            if (ticks % 15 == 0 || (ticks < 6 && !reachable)) probe()
            // Messages that wait try again, by whatever way there is now.
            if (ticks % 15 == 7) Messaging.push()
            rangeCard.tick()
            ptt.tick()
            routeFollow.tick()
            if (ticks % 15 == 3) Voice.kick()
            // The routing files: half a minute after opening, then every ten minutes (the server may have new ones).
            if (ticks % 60 == 30) syncRouting(notWithin = ROUTING_CHECK_MS)
            ticks++
            ticker.postDelayed(this, 1000)
        }
    }

    override fun onStart() {
        super.onStart()
        b.map.onStart()
        // In view, the app sends the position itself; the service waits, ready to take over.
        ShareService.shown(true)
        NetBirdLink.use(SCREEN)
        keepRunning()
        // The paired mesh radio is connected while the app is in view.
        MeshRadio.use()
        // In view, new messages show in the app; out of it, in a notification.
        Messaging.shown = true
        // Push-to-talk: the button is in reach.
        Voice.use(Voice.SCREEN)
    }

    override fun onResume() {
        super.onResume()
        b.map.onResume()
        ticks = 0
        ticker.post(tick)
    }

    override fun onPause() {
        ticker.removeCallbacks(tick)
        saveCamera()
        b.map.onPause()
        super.onPause()
    }

    override fun onStop() {
        b.map.onStop()
        // Out of view: from here on the service keeps the position shared.
        ShareService.shown(false)
        // Nobody looks at the map: the NetBird client stops (after a minute), unless the sharing service needs it.
        NetBirdLink.release(SCREEN, atOnce = isFinishing)
        MeshRadio.release()
        Messaging.shown = false
        Voice.release(Voice.SCREEN)
        super.onStop()
    }
    override fun onLowMemory() { super.onLowMemory(); b.map.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); b.map.onSaveInstanceState(outState) }

    override fun onDestroy() {
        // Closed for good: this phone's position goes from the box at once.
        scope.cancel()
        MeshRadio.onChange = {}
        MeshShare.markers = null
        MeshShare.onPeers = {}
        MeshShare.onMarker = null
        Recording.onChange = {}
        Messaging.onChange = {}
        Voice.onChange = null
        areas.onChange = {}
        areas.onSaved = {}
        b.map.onDestroy()
        super.onDestroy()
    }

    private companion object {
        /** What the layers of the things navigated by are named with. */
        val NAVIGATION = listOf("fm-markers", "fm-arrows", "fm-routes", "fm-tracks", "fm-shapes")
        const val AREAS = "fm-areas"
        const val MARKERS = "fm-markers"
        const val SHAPES = "fm-shapes"
        const val SHAPE_LINES = "fm-shapes-line"
        const val SHAPE_NAMES = "fm-shapes-name"
        const val GRID = "fm-grid"
        const val GRID_LINES = "fm-grid-line"
        const val ARROW_HEADS = "fm-arrows-head"
        const val ARROWS = "fm-arrows"
        const val ARROW_LINES = "fm-arrows-line"
        const val ARROW_ENDS = "fm-arrows-end"
        const val DRAG = "fm-drag"
        const val ROUTES = "fm-routes"
        const val ROUTE_LINES = "fm-routes-line"
        const val ROUTE_DASHED = "fm-routes-dashed"
        /** How often the routing files are checked against the server while it is reached. */
        const val ROUTING_CHECK_MS = 600_000L
        const val TRACKS = "fm-tracks"
        const val TRACK_LINES = "fm-tracks-line"
        /** The id on the map of the track being recorded. */
        const val RECORDING = "fm-recording"
        /** The newest points of the track being recorded, drawn apart (drawRecording); at most this many. */
        const val RECORDING_TAIL = "fm-recording-tail"
        const val RECORDING_TAIL_POINTS = 100
        const val CHEVRON = "fm-chevron"
        /** The id on the map of the route being drawn. */
        const val DRAWN = "fm-drawn"
        const val MARKER_DOTS = "fm-markers-dot"
        const val MARKER_SELECTED = "fm-markers-selected"
        const val PEERS = "fm-peers"
        const val NODES = "fm-nodes"
        /** The green of Meshtastic's logo. */
        const val MESHTASTIC_GREEN = "#67ea94"
        const val NODE = "fm-node"
        const val NODE_AREAS = "fm-nodes-area"
        const val NODE_SYMBOLS = "fm-nodes-symbol"
        const val NODE_NAMES = "fm-nodes-name"
        const val PEER_SYMBOLS = "fm-peers-symbol"
        const val PEER_SELECTED = "fm-peers-selected"
        const val PEER_FRESH = "fm-peer"
        const val PEER_OLD = "fm-peer-old"
        /** How often the app asks whether the box's addresses from outside, or its NetBird network, changed. */
        const val REMOTE_CHECK_MS = 600_000L
        /** How long the first answer through NetBird may take. */
        const val NETBIRD_WAIT_MS = 12_000
        /** The screen, as a user of the NetBird client. */
        const val SCREEN = "screen"
        /** The map before any server is known: one plain colour. */
        const val BLANK = """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"#000000"}}]}"""
    }
}
