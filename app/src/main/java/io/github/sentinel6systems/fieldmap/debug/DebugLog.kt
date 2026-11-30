package io.github.sentinel6systems.fieldmap.debug

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.sentinel6systems.fieldmap.BuildConfig
import io.github.sentinel6systems.fieldmap.ui.Prefs
import org.maplibre.android.log.Logger
import org.maplibre.android.log.LoggerDefinition
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/**
 * Menu › Settings › Debug Log: while it is on, the app writes in detail what it does to a file on
 * the phone (and to Android's log under the same tags), to be shared for troubleshooting: what was
 * pressed, which panels opened, every request to the server and its answer, GPS fixes (how good, not where), the map's
 * styles, MapLibre's own messages, and crashes with their stack trace. Off by default; it stays
 * on, also after a restart, until it is turned off. Never written: passwords, access codes, keys,
 * certificates, or what is typed into a field.
 *
 * Each part of the app logs under its own tag ("FieldmapVoice"): `DebugLog.d(TAG) { "…" }`. The
 * words are only built while the log is on.
 */
object DebugLog {
    /** Each file's size; the log keeps two. */
    const val MAX_FILE_BYTES = 2L * 1024 * 1024

    private var app: Context? = null
    private lateinit var own: SharedPreferences
    private lateinit var files: LogFiles
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "debug-log").apply { isDaemon = true } }

    /** True while the log is on. */
    @Volatile
    var on = false
        private set

    /** Called once, when the app's process starts (FieldmapApp). */
    fun init(application: Application) {
        if (app != null) return
        app = application
        own = application.getSharedPreferences("debug-log", Context.MODE_PRIVATE)
        files = LogFiles(File(application.filesDir, "debug-log"), MAX_FILE_BYTES)
        on = own.getBoolean("on", false)
        crashes()
        Logger.setLoggerDefinition(MapLibreLog)
        application.registerActivityLifecycleCallbacks(Watch)
        application.registerComponentCallbacks(Watch)
        if (on) i(TAG) { "Process started (pid ${Process.myPid()})\n" + state(application) }
    }

    /** Debug Log on or off. Turned on, it starts with what the phone and the app are like. */
    fun set(value: Boolean) {
        val c = app ?: return
        if (value == on) return
        if (value) {
            on = true
            own.edit { putBoolean("on", true) }
            i(TAG) { "Debug log turned on\n" + state(c) }
        } else {
            i(TAG) { "Debug log turned off" }
            on = false
            own.edit { putBoolean("on", false) }
            writer.execute { files.close() }
        }
    }

    fun d(tag: String, message: () -> String) = write('D', tag, null, message)
    fun i(tag: String, message: () -> String) = write('I', tag, null, message)
    fun w(tag: String, error: Throwable? = null, message: () -> String) = write('W', tag, error, message)
    fun e(tag: String, error: Throwable? = null, message: () -> String) = write('E', tag, error, message)

    private fun write(level: Char, tag: String, error: Throwable?, message: () -> String) {
        if (!on) return
        val text = try { message() } catch (e: Exception) { "(could not be written: $e)" }
        val line = LogFiles.line(System.currentTimeMillis(), level, tag, Thread.currentThread().name, text, error)
        logcat(level, tag, text, error)
        writer.execute { files.append(line) }
    }

    private fun logcat(level: Char, tag: String, text: String, error: Throwable?) {
        when (level) {
            'E' -> Log.e(tag, text, error)
            'W' -> Log.w(tag, text, error)
            'I' -> Log.i(tag, text, error)
            else -> Log.d(tag, text, error)
        }
    }

    /* ---------- the log as a whole ---------- */

    /** How much the log holds (bytes). */
    fun size(): Long = if (app == null) 0 else files.size()

    /** When its oldest line was written (ms), or null when it is empty. */
    fun since(): Long? = if (app == null) null else files.since()

    /** Deletes the log. It goes on writing if it is on. */
    fun delete() {
        if (app == null) return
        writer.submit { files.clear() }.get(5, TimeUnit.SECONDS)
        if (on) i(TAG) { "Debug log deleted, goes on\n" + state(app!!) }
    }

    /**
     * The log as one text file to share: what the phone and the app are like now, the log, and
     * Android's own log of the app (its last lines). Takes a while: not on the main thread.
     */
    fun export(context: Context): File {
        i(TAG) { "Debug log shared" }
        writer.submit {}.get(5, TimeUnit.SECONDS)
        val stamp = LogFiles.line(System.currentTimeMillis(), ' ', "", "", "").take(19).replace(Regex("[^0-9]"), "")
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "fieldmap-debug-log-$stamp.txt")
        file.bufferedWriter().use { out ->
            out.write("Fieldmap debug log\n\nPrivate: for troubleshooting only. It holds the server's address, the area this device was in (to about 1 km) and what was done in the app.\nSend it only to the person who helps you, and do not post it anywhere public.\n\n== Phone and app now ==\n")
            out.write(state(context))
            out.write("\n\n== Log (times in UTC) ==\n")
            out.write(files.read().ifEmpty { "(empty)\n" })
            out.write("\n== Android log of the app ==\n")
            out.write(logcatDump())
        }
        return file
    }

    private fun logcatDump(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "4000", "--pid=${Process.myPid()}").redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor(5, TimeUnit.SECONDS)
        text.ifEmpty { "(empty)\n" }
    } catch (e: Exception) { "(could not be read: $e)\n" }

    /** What the phone and the app are like: the first thing in the log, and in a shared one. */
    fun state(c: Context): String {
        val lines = ArrayList<String>()
        lines += "App: Fieldmap ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), ${BuildConfig.BUILD_TYPE}, ${c.packageName}"
        lines += "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.joinToString()}"
        val r = c.resources
        val dm = r.displayMetrics
        lines += "Screen: ${dm.widthPixels}×${dm.heightPixels} px, ${dm.densityDpi} dpi, font scale ${r.configuration.fontScale}, " +
            (if (r.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "on its side" else "upright") + ", " +
            (if (r.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) "dark" else "light") +
            ", language ${r.configuration.locales[0].toLanguageTag()}"
        fun has(p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
        val perms = listOfNotNull(
            "Location (precise)" to Manifest.permission.ACCESS_FINE_LOCATION,
            "Location (approximate)" to Manifest.permission.ACCESS_COARSE_LOCATION,
            if (Build.VERSION.SDK_INT >= 29) "Background location" to Manifest.permission.ACCESS_BACKGROUND_LOCATION else null,
            if (Build.VERSION.SDK_INT >= 33) "Notifications" to Manifest.permission.POST_NOTIFICATIONS else null,
            if (Build.VERSION.SDK_INT >= 31) "Nearby devices (scan)" to Manifest.permission.BLUETOOTH_SCAN else null,
            if (Build.VERSION.SDK_INT >= 31) "Nearby devices (connect)" to Manifest.permission.BLUETOOTH_CONNECT else null,
            "Microphone" to Manifest.permission.RECORD_AUDIO,
        )
        lines += "Permissions: " + perms.joinToString { (name, p) -> "$name ${if (has(p)) "allowed" else "not allowed"}" }
        val power = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        lines += "Battery: saver ${if (power.isPowerSaveMode) "on" else "off"}, Fieldmap ${if (power.isIgnoringBatteryOptimizations(c.packageName)) "not optimized" else "optimized"}"
        lines += "Network: " + network(c)
        val mem = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        lines += "Memory: ${mem.availMem / MB} of ${mem.totalMem / MB} MB free${if (mem.lowMemory) ", low" else ""}; storage ${c.filesDir.usableSpace / MB} MB free"
        val p = Prefs(c)
        lines += "Server: ${p.server ?: "none"}, ${p.styles.size} map styles (${p.styles.joinToString { it.id }}), style chosen: ${p.styleId ?: "Automatic"}"
        lines += "Paired for remote access: ${if (p.enrolment != null) "yes" else "no"}; coordinate format ${p.coordFormat.title}"
        lines += "Device ID: ${LogFiles.shortId(p.uid)}"
        lines += "Debug log: ${size() / 1024} KB"
        return lines.joinToString("\n")
    }

    private fun network(c: Context): String = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (caps == null) "none" else listOfNotNull(
            "Wi-Fi".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) },
            "mobile data".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) },
            "VPN".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) },
            "Ethernet".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) },
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "internet" else "no internet",
        ).joinToString(", ")
    } catch (e: Exception) { "unknown ($e)" }

    /* ---------- crashes ---------- */

    /** A crash is written at once, with its stack trace, before Android ends the app. */
    private fun crashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (on) try {
                files.append(LogFiles.line(System.currentTimeMillis(), 'E', TAG, thread.name, "CRASH", error))
            } catch (e: Throwable) {}
            before?.uncaughtException(thread, error)
        }
    }

    /* ---------- MapLibre's own messages ---------- */

    private object MapLibreLog : LoggerDefinition {
        private const val ML = "FieldmapMapLibre"
        override fun v(tag: String, msg: String) { Log.v(tag, msg) }
        override fun v(tag: String, msg: String, tr: Throwable) { Log.v(tag, msg, tr) }
        override fun d(tag: String, msg: String) { Log.d(tag, msg); DebugLog.d(ML) { "$tag: $msg" } }
        override fun d(tag: String, msg: String, tr: Throwable) { Log.d(tag, msg, tr); DebugLog.d(ML) { "$tag: $msg: $tr" } }
        override fun i(tag: String, msg: String) { Log.i(tag, msg); DebugLog.i(ML) { "$tag: $msg" } }
        override fun i(tag: String, msg: String, tr: Throwable) { Log.i(tag, msg, tr); DebugLog.i(ML) { "$tag: $msg: $tr" } }
        override fun w(tag: String, msg: String) { Log.w(tag, msg); DebugLog.w(ML) { "$tag: $msg" } }
        override fun w(tag: String, msg: String, tr: Throwable) { Log.w(tag, msg, tr); DebugLog.w(ML, tr) { "$tag: $msg" } }
        override fun e(tag: String, msg: String) { Log.e(tag, msg); DebugLog.e(ML) { "$tag: $msg" } }
        override fun e(tag: String, msg: String, tr: Throwable) { Log.e(tag, msg, tr); DebugLog.e(ML, tr) { "$tag: $msg" } }
    }

    /* ---------- what the person does ---------- */

    /**
     * The app's screens coming and going, the phone turned or short of memory, and every tap,
     * swipe and key: which button or row it was, by its words. What is typed is not written.
     */
    private object Watch : Application.ActivityLifecycleCallbacks, ComponentCallbacks2 {
        private const val UI = "FieldmapUi"
        override fun onActivityCreated(a: Activity, saved: Bundle?) {
            i(UI) { "${a.javaClass.simpleName} created${if (saved != null) " again (restored)" else ""}" }
            watch(a)
        }
        override fun onActivityStarted(a: Activity) = i(UI) { "${a.javaClass.simpleName} started (in view)" }
        override fun onActivityResumed(a: Activity) = i(UI) { "${a.javaClass.simpleName} resumed" }
        override fun onActivityPaused(a: Activity) = i(UI) { "${a.javaClass.simpleName} paused" }
        override fun onActivityStopped(a: Activity) = i(UI) { "${a.javaClass.simpleName} stopped (out of view)" }
        override fun onActivitySaveInstanceState(a: Activity, out: Bundle) {}
        override fun onActivityDestroyed(a: Activity) = i(UI) { "${a.javaClass.simpleName} destroyed${if (a.isFinishing) " (closed)" else " (to be made again)"}" }
        override fun onConfigurationChanged(c: Configuration) = i(UI) {
            "Configuration: " + (if (c.orientation == Configuration.ORIENTATION_LANDSCAPE) "on its side" else "upright") +
                ", ${c.screenWidthDp}×${c.screenHeightDp} dp, " + (if (c.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) "dark" else "light")
        }
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = w(UI) { "Low memory" }
        override fun onTrimMemory(level: Int) = i(UI) { "Trim memory, level $level" }

        /** Wraps the screen's window: every touch and key passes here on its way, unchanged. */
        private fun watch(a: Activity) {
            val window = a.window ?: return
            val inner = window.callback ?: return
            var down: MotionEvent? = null
            window.callback = object : Window.Callback by inner {
                override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                    if (on) when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { down?.recycle(); down = MotionEvent.obtain(ev) }
                        MotionEvent.ACTION_POINTER_DOWN -> d(UI) { "Second finger down (pinch or two-finger gesture)" }
                        MotionEvent.ACTION_UP -> down?.let { d0 ->
                            val moved = hypot(ev.rawX - d0.rawX, ev.rawY - d0.rawY)
                            val held = ev.eventTime - d0.downTime
                            val what = describe(window.decorView, d0.rawX, d0.rawY)
                            d(UI) {
                                (if (moved > a.resources.displayMetrics.density * 12) "Swipe on $what, ${moved.toInt()} px" else if (held > 500) "Long press on $what" else "Tap on $what") +
                                    " at ${d0.rawX.toInt()},${d0.rawY.toInt()} px, $held ms"
                            }
                        }
                    }
                    return inner.dispatchTouchEvent(ev)
                }

                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (on && event.action == KeyEvent.ACTION_UP && !event.isPrintingKey) d(UI) { "Key ${KeyEvent.keyCodeToString(event.keyCode)}" }
                    return inner.dispatchKeyEvent(event)
                }
            }
        }

        /** The view under a point, in words: the deepest one there that can be pressed, or the deepest of all. */
        private fun describe(root: View, x: Float, y: Float): String {
            var found: View? = null
            var pressable: View? = null
            fun walk(v: View) {
                if (v.visibility != View.VISIBLE) return
                val at = IntArray(2).also(v::getLocationOnScreen)
                if (x < at[0] || y < at[1] || x >= at[0] + v.width || y >= at[1] + v.height) return
                found = v
                if (v.isClickable || v.isLongClickable) pressable = v
                if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) {
                    val before = found
                    walk(v.getChildAt(i))
                    // The child on top takes the touch: the others under it are not looked at.
                    if (found !== before) break
                }
            }
            walk(root)
            val v = pressable ?: found ?: return "nothing"
            return name(v)
        }

        private fun name(v: View): String {
            val id = if (v.id != View.NO_ID) try { v.resources.getResourceEntryName(v.id) } catch (e: Exception) { null } else null
            val words = when {
                v is EditText -> "text field" + (v.hint?.let { " \"$it\"" } ?: "")
                !v.contentDescription.isNullOrEmpty() -> "\"${v.contentDescription}\""
                v is TextView -> "\"${v.text.toString().take(60)}\""
                v is ViewGroup -> firstText(v)?.let { "\"${it.take(60)}\"" }
                else -> null
            }
            return listOfNotNull(v.javaClass.simpleName, id?.let { "#$it" }, words).joinToString(" ")
        }

        private fun firstText(g: ViewGroup): String? {
            for (i in 0 until g.childCount) {
                val c = g.getChildAt(i)
                if (c is EditText) continue
                if (c is TextView && c.text.isNotEmpty()) return c.text.toString()
                if (c is ViewGroup) firstText(c)?.let { return it }
            }
            return null
        }
    }

    private const val TAG = "Fieldmap"
    private const val MB = 1024 * 1024
}
