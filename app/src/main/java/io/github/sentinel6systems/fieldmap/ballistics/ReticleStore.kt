package io.github.sentinel6systems.fieldmap.ballistics

import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A pack on the phone: its folder (the id), what it holds, and when it was added. */
data class InstalledPack(val dir: String, val contents: PackContents, val added: Long, val builtIn: Boolean) {
    val name get() = contents.name
}

/**
 * The reticle packs on the phone, one folder each under `root`: the app's generic reticles (built in), the
 * person's own (My Reticles), and the packs they loaded. A loaded pack is checked and copied in; the files it
 * came from are not kept or changed. A bad pack never crashes anything: it is refused with a message.
 */
class ReticleStore(private val root: File) {
    sealed class Result {
        data class Loaded(val pack: InstalledPack, val replaced: Boolean) : Result()
        /** A pack with this name is there already; load again with replace = true to replace it. */
        data class SameName(val name: String) : Result()
        data class Refused(val why: String) : Result()
    }

    init { root.mkdirs(); writeGeneric() }

    fun packs(): List<InstalledPack> = (root.listFiles() ?: emptyArray()).filter { it.isDirectory && File(it, "pack.json").isFile }
        .mapNotNull { read(it) }
        .sortedWith(compareBy({ it.dir != GENERIC }, { it.dir != MINE }, { it.name.lowercase() }))

    private fun read(dir: File): InstalledPack? = try {
        val c = ReticlePacks.parse(File(dir, "pack.json").readText()) { f -> File(dir, f).takeIf { it.isFile }?.length() }
        InstalledPack(dir.name, c, File(dir, "pack.json").lastModified(), dir.name == GENERIC)
    } catch (e: Exception) { null }

    /** A reticle by its reference, "<pack folder>/<id>". */
    fun find(ref: String): Pair<InstalledPack, Reticle>? {
        val dir = ref.substringBefore('/'); val id = ref.substringAfter('/')
        val pack = File(root, dir).takeIf { it.isDirectory && !dir.contains("..") }?.let(::read) ?: return null
        return pack.contents.reticles.firstOrNull { it.id == id }?.let { pack to it }
    }

    /** A reticle's SVG text; null if it cannot be read. */
    fun svg(pack: InstalledPack, r: Reticle): String? = runCatching {
        File(File(root, pack.dir), r.file).takeIf { it.length() <= ReticlePacks.MAX_SVG_BYTES }?.readText()
    }.getOrNull()

    fun remove(dir: String) { if (dir != GENERIC && !dir.contains("..") && dir.isNotEmpty()) File(root, dir).deleteRecursively() }

    /** Loads a pack from a .zip (pack.json at its root, or in one folder at its root). */
    fun loadZip(input: InputStream, replace: Boolean): Result {
        val staging = staging()
        try {
            var total = 0L
            var count = 0
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (++count > 5000) return Result.Refused("The .zip has too many files.")
                    if (e.isDirectory) continue
                    if (!ReticlePacks.safePath(e.name)) return Result.Refused("The .zip has a file outside its folder (${e.name}).")
                    val out = File(staging, e.name)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > ReticlePacks.MAX_PACK_BYTES) return Result.Refused("The pack is larger than 20 MB.")
                            o.write(buf, 0, n)
                        }
                    }
                }
            }
            return install(staging, replace)
        } catch (e: Exception) {
            return Result.Refused("The file is not a readable .zip.")
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Loads a pack from a folder's files: relative path to its contents. */
    fun loadFiles(files: Map<String, () -> InputStream>, replace: Boolean): Result {
        val staging = staging()
        try {
            var total = 0L
            if (files.size > 5000) return Result.Refused("The folder has too many files.")
            for ((path, open) in files) {
                if (!ReticlePacks.safePath(path)) continue
                if (!(path == "pack.json" || path.endsWith(".svg", ignoreCase = true) || path.endsWith("/pack.json"))) continue
                val out = File(staging, path)
                out.parentFile?.mkdirs()
                open().use { input -> out.outputStream().use { o -> total += input.copyTo(o) } }
                if (total > ReticlePacks.MAX_PACK_BYTES) return Result.Refused("The pack is larger than 20 MB.")
            }
            return install(staging, replace)
        } catch (e: Exception) {
            return Result.Refused("The folder could not be read.")
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun staging() = File(root.parentFile, "reticles-staging").also { it.deleteRecursively(); it.mkdirs() }

    private fun install(staging: File, replace: Boolean): Result {
        // pack.json at the top, or inside one folder at the top.
        val top = staging.listFiles().orEmpty()
        val dir = when {
            File(staging, "pack.json").isFile -> staging
            top.size == 1 && top[0].isDirectory && File(top[0], "pack.json").isFile -> top[0]
            else -> return Result.Refused("No pack.json at the top of the pack.")
        }
        val contents = try {
            ReticlePacks.parse(File(dir, "pack.json").readText()) { f -> File(dir, f).takeIf { it.isFile }?.length() }
        } catch (e: ReticlePacks.Refused) { return Result.Refused(e.message ?: "Not a reticle pack.") }
        if (contents.reticles.isEmpty()) return Result.Refused("No usable reticles in the pack." + contents.skipped.firstOrNull()?.let { " $it" }.orEmpty())
        val existing = packs().firstOrNull { !it.builtIn && it.dir != MINE && it.name.equals(contents.name, ignoreCase = true) }
        if (existing != null && !replace) return Result.SameName(contents.name)
        existing?.let { remove(it.dir) }
        val target = File(root, folderFor(contents.name))
        target.deleteRecursively()
        // Only pack.json and the files its usable entries name are kept.
        target.mkdirs()
        File(dir, "pack.json").copyTo(File(target, "pack.json"))
        for (r in contents.reticles) File(dir, r.file).copyTo(File(target, r.file).apply { parentFile?.mkdirs() }, overwrite = true)
        return Result.Loaded(read(target)!!, existing != null)
    }

    private fun folderFor(name: String): String {
        val base = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "pack" }
        var n = base; var i = 2
        while (n == GENERIC || n == MINE || File(root, n).exists()) n = "$base-${i++}"
        return n
    }

    /* ---------- the app's own packs ---------- */

    private fun writeGeneric() {
        val dir = File(root, GENERIC)
        val list = ReticleDrawing.generic()
        val stamp = File(dir, "version")
        if (stamp.isFile && stamp.readText() == GENERIC_VERSION) return
        dir.deleteRecursively(); dir.mkdirs()
        for ((r, text) in list) File(dir, r.file).apply { parentFile?.mkdirs() }.writeText(text)
        File(dir, "pack.json").writeText(ReticlePacks.toJson("Generic", list.map { it.first }))
        stamp.writeText(GENERIC_VERSION)
    }

    /** My Reticles: adds or replaces one of the person's own reticles. */
    fun saveMine(r: Reticle, svg: String) {
        val dir = File(root, MINE).apply { mkdirs() }
        val now = read(dir)?.contents?.reticles.orEmpty().filter { it.id != r.id }
        File(dir, r.file).apply { parentFile?.mkdirs() }.writeText(svg)
        File(dir, "pack.json").writeText(ReticlePacks.toJson("My Reticles", now + r))
    }

    fun deleteMine(id: String) {
        val dir = File(root, MINE)
        val pack = read(dir) ?: return
        pack.contents.reticles.firstOrNull { it.id == id }?.let { File(dir, it.file).delete() }
        File(dir, "pack.json").writeText(ReticlePacks.toJson("My Reticles", pack.contents.reticles.filter { it.id != id }))
    }

    companion object {
        const val GENERIC = "_generic"
        const val MINE = "_mine"
        private const val GENERIC_VERSION = "2"
    }
}
