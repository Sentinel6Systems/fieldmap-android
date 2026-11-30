import java.security.MessageDigest
import java.util.Locale
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.squareup.wire")
}

// Release signing is read from a file outside the repository (see README, "Release builds").
// Without it, release builds are left unsigned and debug builds work as usual.
val signingFile = (findProperty("fieldmap.signing") as String?)?.let { file(it) }
val signing = Properties().apply { if (signingFile?.isFile == true) signingFile.inputStream().use { load(it) } }

android {
    namespace = "io.github.sentinel6systems.fieldmap"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sentinel6systems.fieldmap"
        minSdk = 26
        targetSdk = 35
        versionCode = 32
        versionName = "0.9.14"
        // Push-to-talk's Codec2 (codec2/ below), built for the processor types the NetBird library has.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild { ndkBuild { arguments("CODEC2_DIR=" + layout.buildDirectory.dir("codec2").get().asFile.path) } }
    }

    ndkVersion = "28.2.13676358"
    externalNativeBuild { ndkBuild { path = file("src/main/cpp/Android.mk") } }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    // One APK for every device has the libraries of three processor types, and the NetBird
    // library is large (about 38 MB each). Compressed in the APK, the file to download is less
    // than half the size, and Android unpacks only the libraries of the device at install time.
    packaging { jniLibs { useLegacyPackaging = true } }
}

// The NetBird client of the app is a Go library (nblink/). It is built here from source, with
// NetBird and Go at the versions pinned in nblink/go.mod: the repository holds no built library.
// The task runs only when the library is missing or its sources changed. See README, "Build".
val nblink = tasks.register<Exec>("nblink") {
    val library = layout.projectDirectory.file("libs/nblink.aar")
    inputs.files(fileTree(rootProject.file("nblink")) { include("*.go", "_patch/*", "go.mod", "go.sum", "build.sh") })
    outputs.file(library)
    commandLine(rootProject.file("nblink/build.sh").path, library.asFile.path)
}
tasks.named("preBuild") { dependsOn(nblink) }

// The messages of Meshtastic radios (mesh/): Meshtastic's protobuf definitions, at the release
// pinned here and checked against its SHA-256, made into Kotlin classes by Wire. The repository
// holds none of Meshtastic's files. See README, "Build".
val meshtasticVersion = "2.8.3"
val meshtasticSha256 = "8d43d2927df93f7000e2473e40ecdaf3fc48992577582fb107979611dc44ee50"
val meshtasticFiles = listOf("admin", "atak", "channel", "config", "connection_status", "device_ui", "field_metadata", "mesh",
    "module_config", "portnums", "telemetry", "xmodem")
val meshtasticArchive = layout.buildDirectory.file("meshtastic/protobufs-$meshtasticVersion.tar.gz")
val meshtasticGet = tasks.register("meshtasticGet") {
    val archive = meshtasticArchive
    outputs.file(archive)
    doLast {
        val file = archive.get().asFile
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        if (file.isFile && sha256(file) == meshtasticSha256) return@doLast
        file.parentFile.mkdirs()
        uri("https://github.com/meshtastic/protobufs/archive/refs/tags/v$meshtasticVersion.tar.gz").toURL().openStream().use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val got = sha256(file)
        if (got != meshtasticSha256) {
            file.delete()
            throw GradleException("Meshtastic protobufs v$meshtasticVersion: SHA-256 is $got, expected $meshtasticSha256")
        }
    }
}
val meshtasticProtos = layout.buildDirectory.dir("meshtastic/proto")
val meshtasticUnpack = tasks.register<Sync>("meshtasticUnpack") {
    dependsOn(meshtasticGet)
    from(tarTree(resources.gzip(meshtasticArchive))) {
        include(meshtasticFiles.map { "*/meshtastic/$it.proto" })
        eachFile { path = path.substringAfter('/') }
    }
    includeEmptyDirs = false
    into(meshtasticProtos)
}

wire {
    sourcePath { srcDir(meshtasticProtos) }
    // Fieldmap's own messages over the mesh (app/src/main/proto/fieldmap/mesh.proto).
    sourcePath { srcDir("src/main/proto") }
    // Only what the app talks to its radio with, and what that reaches.
    root("meshtastic.ToRadio", "meshtastic.FromRadio", "meshtastic.AdminMessage", "meshtastic.Data", "meshtastic.Routing", "meshtastic.Telemetry", "fieldmap.MeshMessage")
    kotlin {}
}
tasks.matching { it.name.startsWith("generate") && it.name.endsWith("Protos") }.configureEach { dependsOn(meshtasticUnpack) }

// Routes that follow roads and trails (geo/Router.kt): the BRouter engine (MIT), its Java sources
// at the release pinned here and checked against its SHA-256, compiled with the app; and its car,
// hiking and bicycle (trekking) profiles, as assets. The repository holds none of BRouter's files. See README, "Build".
val brouterVersion = "1.7.10"
val brouterSha256 = "cb83f220332de8223476e029a9b075157fb74401c69a991ceaa013486c29760f"
val brouterModules = listOf("brouter-core", "brouter-util", "brouter-expressions", "brouter-codec", "brouter-mapaccess")
val brouterProfiles = listOf("lookups.dat", "car-vario.brf", "hiking-mountain.brf", "trekking.brf")
val brouterArchive = layout.buildDirectory.file("brouter/brouter-$brouterVersion.tar.gz")
val brouterGet = tasks.register("brouterGet") {
    val archive = brouterArchive
    outputs.file(archive)
    doLast {
        val file = archive.get().asFile
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        if (file.isFile && sha256(file) == brouterSha256) return@doLast
        file.parentFile.mkdirs()
        uri("https://github.com/abrensch/brouter/archive/refs/tags/v$brouterVersion.tar.gz").toURL().openStream().use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val got = sha256(file)
        if (got != brouterSha256) {
            file.delete()
            throw GradleException("BRouter v$brouterVersion: SHA-256 is $got, expected $brouterSha256")
        }
    }
}
val brouterJava = layout.buildDirectory.dir("brouter/java")
val brouterUnpack = tasks.register<Sync>("brouterUnpack") {
    dependsOn(brouterGet)
    from(tarTree(resources.gzip(brouterArchive))) {
        include(brouterModules.map { "*/$it/src/main/java/**" })
        eachFile { path = path.substringAfter("/src/main/java/") }
    }
    // The licence goes with the code, and into the APK with the profiles.
    from(tarTree(resources.gzip(brouterArchive))) {
        include("*/LICENSE")
        eachFile { path = "btools/LICENSE" }
    }
    includeEmptyDirs = false
    into(brouterJava)
}
val brouterAssets = layout.buildDirectory.dir("brouter/assets")
val brouterAssetsUnpack = tasks.register<Sync>("brouterAssets") {
    dependsOn(brouterGet)
    // Gradle does not see a change of the list in the includes below: a profile added comes with it.
    inputs.property("profiles", brouterProfiles)
    from(tarTree(resources.gzip(brouterArchive))) {
        include(brouterProfiles.map { "*/misc/profiles2/$it" } + "*/LICENSE")
        eachFile { path = "brouter/" + if (name == "LICENSE") "LICENSE.txt" else name }
    }
    includeEmptyDirs = false
    into(brouterAssets)
}
android.sourceSets.getByName("main") {
    java.srcDir(brouterJava)
    assets.srcDir(brouterAssets)
}
tasks.named("preBuild") { dependsOn(brouterUnpack, brouterAssetsUnpack) }

// Push-to-talk's low-bitrate voice (voice/Codec2.kt): Codec 2 (LGPL-2.1), its C sources at the release
// pinned here and checked against its SHA-256, built for the app by the NDK (src/main/cpp/Android.mk).
// Only the speech codec is built, not FreeDV or the modems. The repository holds none of Codec 2's files.
// The archive is kept in Gradle's own folder, so that a build after the first works without a network.
val codec2Version = "1.2.0"
val codec2Sha256 = "cbccae52b2c2ecc5d2757e407da567eb681241ff8dadce39d779a7219dbcf449"
val codec2Archive = File(gradle.gradleUserHomeDir, "fieldmap/codec2-$codec2Version.tar.gz")
val codec2Get = tasks.register("codec2Get") {
    outputs.file(codec2Archive)
    doLast {
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        if (codec2Archive.isFile && sha256(codec2Archive) == codec2Sha256) return@doLast
        codec2Archive.parentFile.mkdirs()
        uri("https://github.com/drowe67/codec2/archive/refs/tags/$codec2Version.tar.gz").toURL().openStream().use { input ->
            codec2Archive.outputStream().use { input.copyTo(it) }
        }
        val got = sha256(codec2Archive)
        if (got != codec2Sha256) {
            codec2Archive.delete()
            throw GradleException("Codec 2 $codec2Version: SHA-256 is $got, expected $codec2Sha256")
        }
    }
}
val codec2Dir = layout.buildDirectory.dir("codec2")
val codec2Unpack = tasks.register<Sync>("codec2Unpack") {
    dependsOn(codec2Get)
    from(tarTree(resources.gzip(codec2Archive))) {
        include("*/src/*.c", "*/src/*.h", "*/src/codebook/*.txt", "*/COPYING")
        eachFile { path = path.substringAfter("/") }
    }
    includeEmptyDirs = false
    into(codec2Dir)
}
// Codec 2's build makes C tables from its codebook files with a small program of its own; the same is
// done here, in Gradle, so that the build needs no compiler for this computer. The tables, as in
// Codec 2's src/CMakeLists.txt: (file made, table name, codebook files).
val codec2Tables = listOf(
    Triple("codebook.c", "lsp_cb", (1..10).map { "lsp$it.txt" }),
    Triple("codebookd.c", "lsp_cbd", (1..10).map { "dlsp$it.txt" }),
    Triple("codebookjmv.c", "lsp_cbjmv", (1..3).map { "lspjmv$it.txt" }),
    Triple("codebookge.c", "ge_cb", listOf("gecb.txt")),
    Triple("codebooknewamp1.c", "newamp1vq_cb", listOf("train_120_1.txt", "train_120_2.txt")),
    Triple("codebooknewamp1_energy.c", "newamp1_energy_cb", listOf("newamp1_energy_q.txt")),
    Triple("codebooknewamp2.c", "newamp2vq_cb", listOf("codes_450.txt")),
    Triple("codebooknewamp2_energy.c", "newamp2_energy_cb", listOf("newamp2_energy_q.txt")),
)
val codec2Generate = tasks.register("codec2Generate") {
    dependsOn(codec2Unpack)
    val dir = codec2Dir
    inputs.dir(dir.map { it.dir("src/codebook") })
    outputs.dir(layout.buildDirectory.dir("codec2/gen"))
    doLast {
        val src = dir.get().dir("src").asFile
        val gen = dir.get().dir("gen").asFile.apply { mkdirs() }
        // A number as Codec 2's generator reads it (strtod), "#" to the end of a line being a comment.
        val number = Regex("-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
        for ((out, table, files) in codec2Tables) {
            val text = StringBuilder("/* Made by Fieldmap's build from Codec 2's codebook files (LGPL-2.1, see COPYING). */\n\n#include \"defines.h\"\n\n")
            val books = files.map { name ->
                val values = File(src, "codebook/$name").readLines().flatMap { line -> number.findAll(line.substringBefore('#')).map { it.value }.toList() }
                val k = values[0].toDouble().toInt()
                val m = values[1].toDouble().toInt()
                Triple(k, m, values.drop(2).take(k * m).map { it.toFloat() }.also { check(it.size == k * m) { "$name: $k x $m values expected" } })
            }
            books.forEachIndexed { i, (k, _, cb) ->
                text.append("static float codes$i[] = {\n")
                cb.chunked(k).forEachIndexed { r, row -> text.append(row.joinToString(",") { "  %.6g".format(Locale.ROOT, it.toDouble()) }).append(if ((r + 1) * k < cb.size) ",\n" else "\n") }
                text.append("};\n")
            }
            text.append("\nconst struct lsp_codebook $table[] = {\n")
            books.forEachIndexed { i, (k, m, _) -> text.append("  { $k, ${Math.round(Math.log(m.toDouble()) / Math.log(2.0))}, $m, codes$i },\n") }
            text.append("  { 0, 0, 0, 0 }\n};\n")
            File(gen, out).writeText(text.toString())
        }
        // codec2.h includes <codec2/version.h>, which Codec 2's own build makes.
        File(gen, "codec2").mkdirs()
        File(gen, "codec2/version.h").writeText("#ifndef CODEC2_HAVE_VERSION\n#define CODEC2_HAVE_VERSION\n" +
            "#define CODEC2_VERSION_MAJOR 1\n#define CODEC2_VERSION_MINOR 2\n#define CODEC2_VERSION_PATCH 0\n#define CODEC2_VERSION \"$codec2Version\"\n#endif\n")
    }
}
// Codec 2's licence goes into the APK with it.
val codec2Assets = layout.buildDirectory.dir("codec2-assets")
val codec2AssetsUnpack = tasks.register<Sync>("codec2Assets") {
    dependsOn(codec2Get)
    from(tarTree(resources.gzip(codec2Archive))) {
        include("*/COPYING")
        eachFile { path = "codec2/COPYING.txt" }
    }
    includeEmptyDirs = false
    into(codec2Assets)
}
android.sourceSets.getByName("main") { assets.srcDir(codec2Assets) }
tasks.named("preBuild") { dependsOn(codec2AssetsUnpack) }
// The NDK build reads the sources when it is set up: they must be there before.
tasks.configureEach { if (name.startsWith("configureNdkBuild") || name.startsWith("buildNdkBuild")) dependsOn(codec2Generate) }

dependencies {
    implementation(files("libs/nblink.aar").builtBy(nblink))
    implementation("org.maplibre.gl:android-sdk:13.7.1")
    // The HTTP client MapLibre uses, at MapLibre's version: the app gives the map its own
    // client, so that the map's requests can go through the remote link too.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // Android's own org.json is a stub in unit tests: this is the same API, for the JVM.
    testImplementation("org.json:json:20231013")
}
