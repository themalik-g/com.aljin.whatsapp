import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.aljin.whatsapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aljin.whatsapp"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0-lite"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // Prebuilt binaries/libraries are already stripped and patched with patchelf;
            // running NDK llvm-strip collapses padding before appended PT_LOAD segments
            // and breaks p_offset/p_vaddr alignment, causing SIGSEGV (exit 139).
            keepDebugSymbols += listOf(
                "**/libnode_bin.so",
                "**/libbash_bin.so",
                "**/libbusybox_bin.so",
                "**/libt_*.so"
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.navigation:navigation-compose:2.8.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Room SQLite for local chats, messages, ghost recoveries, status cache
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // WorkManager watchdog
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Localhost bridge HTTP + WebSocket client & image server
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Image/Sticker rendering & QR generation
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")

    // Shizuku / Sui Superuser API
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}

// ---------------------------------------------------------------------------
// External binary resources (hosted in themalik-g/jin-resources)
// Automatically downloaded & SHA-256 verified during preBuild so this git
// repository stays pure source code (~2 MB).
// ---------------------------------------------------------------------------

val aljinRuntimeVersion = (findProperty("aljin.runtimeVersion") as String?) ?: "1.0.0-lite-4"
val aljinResourcesBaseUrl = ((findProperty("aljin.resourcesBaseUrl") as String?)
    ?: "https://raw.githubusercontent.com/themalik-g/jin-resources/main").trimEnd('/')

val aljinRuntimeUrl = (findProperty("aljin.runtimeUrl") as String?)
    ?: "$aljinResourcesBaseUrl/v$aljinRuntimeVersion/runtime-arm64-v8a-$aljinRuntimeVersion.tar.gz"
val aljinRuntimeSha256 = ((findProperty("aljin.runtimeSha256") as String?)
    ?: "3e61a5c6e2aa8b8b59764d54c9efdcc308d94e93346b5335ccaf06eeb3daa1a9").lowercase()

val aljinBotBundleUrl = (findProperty("aljin.botBundleUrl") as String?)
    ?: "$aljinResourcesBaseUrl/v$aljinRuntimeVersion/bot_bundle-$aljinRuntimeVersion.tgz"
val aljinBotBundleSha256 = ((findProperty("aljin.botBundleSha256") as String?)
    ?: "7fdb4c098099454842551cb9475a2d6bcfc47d2579679f8a8412259c82db76e2").lowercase()

val aljinBuildBotFromSource = ((findProperty("aljin.buildBotBundleFromSource") as String?) ?: "false").toBoolean()

val jniLibsDir = layout.projectDirectory.dir("src/main/jniLibs").asFile
val arm64LibsDir = File(jniLibsDir, "arm64-v8a")
val runtimeStampFile = File(jniLibsDir, ".aljin-runtime-stamp")

val assetsDir = layout.projectDirectory.dir("src/main/assets").asFile
val botBundleFile = File(assetsDir, "bot_bundle.tgz")
val botBundleStampFile = File(assetsDir, ".aljin-bot-bundle-stamp")

fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    BufferedInputStream(FileInputStream(file)).use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun downloadFileWithRedirects(urlString: String, dest: File, maxRedirects: Int = 5) {
    dest.parentFile?.mkdirs()
    val tmp = File(dest.parentFile, "${dest.name}.part")
    var currentUrl = urlString
    var redirects = 0
    try {
        while (true) {
            val conn = URI(currentUrl).toURL().openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 30_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("User-Agent", "AlJin-Gradle/1.0")
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                    ?: throw GradleException("HTTP $code redirect without Location for $currentUrl")
                conn.disconnect()
                if (++redirects > maxRedirects) {
                    throw GradleException("Too many redirects while downloading $urlString")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw GradleException("Failed to download $currentUrl (HTTP $code)")
            }
            val total = conn.contentLengthLong
            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var lastReport = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0 && downloaded - lastReport >= 5L * 1024 * 1024) {
                            lastReport = downloaded
                            logger.lifecycle(
                                "  ... ${downloaded / (1024 * 1024)} MB / ${total / (1024 * 1024)} MB"
                            )
                        }
                    }
                }
            }
            conn.disconnect()
            break
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    } catch (e: Throwable) {
        tmp.delete()
        throw e
    }
}

fun extractTarGz(archive: File, destDir: File) {
    destDir.mkdirs()
    val destCanonical = destDir.canonicalPath + File.separator
    val header = ByteArray(512)
    var longName: String? = null

    GZIPInputStream(BufferedInputStream(FileInputStream(archive))).use { gis ->
        fun readFully(buf: ByteArray, offset: Int, len: Int): Int {
            var total = 0
            while (total < len) {
                val n = gis.read(buf, offset + total, len - total)
                if (n < 0) break
                total += n
            }
            return total
        }

        fun parseString(buf: ByteArray, offset: Int, len: Int): String {
            var end = offset
            val limit = offset + len
            while (end < limit && buf[end].toInt() != 0) end++
            return String(buf, offset, end - offset, Charsets.UTF_8)
        }

        fun parseOctal(buf: ByteArray, offset: Int, len: Int): Long {
            val raw = parseString(buf, offset, len).trim()
            if (raw.isEmpty()) return 0L
            return raw.toLong(8)
        }

        while (true) {
            val got = readFully(header, 0, 512)
            if (got < 512 || header.all { it.toInt() == 0 }) break

            val rawName = parseString(header, 0, 100)
            val mode = parseOctal(header, 100, 8)
            val size = parseOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val prefix = parseString(header, 345, 155)

            val entryName = longName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            longName = null

            val padSize = ((512 - (size % 512)) % 512).toInt()

            when (typeFlag) {
                'L' -> {
                    val nameBytes = ByteArray(size.toInt())
                    readFully(nameBytes, 0, nameBytes.size)
                    longName = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000')
                    if (padSize > 0) readFully(ByteArray(padSize), 0, padSize)
                }
                'x', 'g', 'K' -> {
                    var rem = size + padSize
                    val skipBuf = ByteArray(8192)
                    while (rem > 0) {
                        val n = gis.read(skipBuf, 0, minOf(skipBuf.size.toLong(), rem).toInt())
                        if (n <= 0) break
                        rem -= n
                    }
                }
                '5' -> {
                    val outFile = File(destDir, entryName)
                    if (!outFile.canonicalPath.startsWith(destCanonical) && outFile.canonicalPath != destDir.canonicalPath) {
                        throw GradleException("Unsafe tar directory entry: $entryName")
                    }
                    outFile.mkdirs()
                    if (padSize > 0) readFully(ByteArray(padSize), 0, padSize)
                }
                '0', '\u0000' -> {
                    val outFile = File(destDir, entryName)
                    if (!outFile.canonicalPath.startsWith(destCanonical)) {
                        throw GradleException("Unsafe tar file entry: $entryName")
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var rem = size
                        val buf = ByteArray(64 * 1024)
                        while (rem > 0) {
                            val n = gis.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                            if (n <= 0) throw GradleException("Unexpected EOF extracting $entryName")
                            fos.write(buf, 0, n)
                            rem -= n
                        }
                    }
                    if ((mode and 0x49L) != 0L) {
                        outFile.setExecutable(true, false)
                    }
                    if (padSize > 0) readFully(ByteArray(padSize), 0, padSize)
                }
                else -> {
                    var rem = size + padSize
                    val skipBuf = ByteArray(8192)
                    while (rem > 0) {
                        val n = gis.read(skipBuf, 0, minOf(skipBuf.size.toLong(), rem).toInt())
                        if (n <= 0) break
                        rem -= n
                    }
                }
            }
        }
    }
}

val downloadRuntimeLibs by tasks.registering {
    group = "aljin resources"
    description = "Downloads and verifies prebuilt arm64-v8a native runtime libs from jin-resources."

    doLast {
        val expectedStamp = "$aljinRuntimeVersion:$aljinRuntimeSha256"
        val nodeSo = File(arm64LibsDir, "libnode_bin.so")
        if (runtimeStampFile.exists() && runtimeStampFile.readText().trim() == expectedStamp && nodeSo.exists()) {
            logger.lifecycle("Al-Jin runtime libs ($aljinRuntimeVersion) already up to date.")
            return@doLast
        }

        val tempArchive = File(temporaryDir, "runtime-arm64-v8a-$aljinRuntimeVersion.tar.gz")
        logger.lifecycle("Downloading Al-Jin runtime libs from $aljinRuntimeUrl ...")
        downloadFileWithRedirects(aljinRuntimeUrl, tempArchive)

        val actualSha = sha256Hex(tempArchive)
        if (aljinRuntimeSha256.isNotEmpty() && actualSha != aljinRuntimeSha256) {
            tempArchive.delete()
            throw GradleException(
                "SHA-256 mismatch for runtime archive!\n  expected: $aljinRuntimeSha256\n  actual:   $actualSha"
            )
        }

        logger.lifecycle("Extracting runtime libs to ${arm64LibsDir.absolutePath} ...")
        if (arm64LibsDir.exists()) arm64LibsDir.deleteRecursively()
        extractTarGz(tempArchive, jniLibsDir)
        tempArchive.delete()

        val soCount = arm64LibsDir.listFiles { f -> f.isFile && f.name.endsWith(".so") }?.size ?: 0
        if (soCount == 0 || !nodeSo.exists()) {
            throw GradleException("Runtime extraction failed: expected libnode_bin.so in ${arm64LibsDir.absolutePath}")
        }
        runtimeStampFile.writeText(expectedStamp)
        logger.lifecycle("Extracted $soCount native libraries (SHA-256 verified).")
    }
}

val downloadBotBundle by tasks.registering {
    group = "aljin resources"
    description = "Downloads and verifies prebuilt bot_bundle.tgz from jin-resources."

    doLast {
        val expectedStamp = "download:$aljinRuntimeVersion:$aljinBotBundleSha256"
        if (botBundleStampFile.exists() && botBundleStampFile.readText().trim() == expectedStamp && botBundleFile.exists()) {
            logger.lifecycle("Al-Jin bot bundle ($aljinRuntimeVersion) already up to date.")
            return@doLast
        }

        logger.lifecycle("Downloading Al-Jin bot bundle from $aljinBotBundleUrl ...")
        downloadFileWithRedirects(aljinBotBundleUrl, botBundleFile)

        val actualSha = sha256Hex(botBundleFile)
        if (aljinBotBundleSha256.isNotEmpty() && actualSha != aljinBotBundleSha256) {
            botBundleFile.delete()
            throw GradleException(
                "SHA-256 mismatch for bot_bundle.tgz!\n  expected: $aljinBotBundleSha256\n  actual:   $actualSha"
            )
        }

        botBundleStampFile.writeText(expectedStamp)
        logger.lifecycle("Downloaded bot_bundle.tgz (${botBundleFile.length() / (1024 * 1024)} MB, SHA-256 verified).")
    }
}

val buildBotBundleFromSource by tasks.registering {
    group = "aljin resources"
    description = "Builds app/src/main/assets/bot_bundle.tgz from local bot-src/ (requires Node.js + npm)."

    doLast {
        val botSrcDir = rootProject.file("bot-src")
        if (!botSrcDir.exists()) {
            throw GradleException("bot-src directory not found at ${botSrcDir.absolutePath}")
        }
        val stageDir = File(temporaryDir, "bot-stage")
        if (stageDir.exists()) stageDir.deleteRecursively()
        stageDir.mkdirs()

        project.copy {
            from(botSrcDir) {
                exclude("node_modules/**", ".git/**", ".env")
            }
            into(stageDir)
        }

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val npmCmd = if (isWindows) "npm.cmd" else "npm"
        logger.lifecycle("Installing bot-src dependencies via $npmCmd ci --omit=optional ...")
        project.exec {
            workingDir = stageDir
            commandLine(npmCmd, "ci", "--omit=optional")
        }

        assetsDir.mkdirs()
        logger.lifecycle("Packing ${botBundleFile.absolutePath} ...")
        project.exec {
            workingDir = stageDir
            commandLine("tar", "-czf", botBundleFile.absolutePath, ".")
        }
        botBundleStampFile.writeText("source:${System.currentTimeMillis()}")
        logger.lifecycle("Built bot_bundle.tgz (${botBundleFile.length() / (1024 * 1024)} MB) from bot-src/.")
    }
}

tasks.register("downloadAllResources") {
    group = "aljin resources"
    description = "Downloads both native runtime libraries and bot bundle from jin-resources."
    dependsOn(downloadRuntimeLibs, downloadBotBundle)
}

tasks.register<Delete>("cleanDownloadedResources") {
    group = "aljin resources"
    description = "Deletes downloaded native runtime libraries, bot_bundle.tgz, and stamp files."
    delete(
        fileTree(arm64LibsDir) { include("*.so") },
        runtimeStampFile,
        botBundleFile,
        botBundleStampFile
    )
}

tasks.named("preBuild") {
    dependsOn(downloadRuntimeLibs)
    if (aljinBuildBotFromSource) {
        dependsOn(buildBotBundleFromSource)
    } else {
        dependsOn(downloadBotBundle)
    }
}

