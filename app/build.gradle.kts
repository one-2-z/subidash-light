import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class PrepareHardwareAssetsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val activeObdCatalogFiles: ConfigurableFileCollection

    @get:Internal
    abstract val hardwareRoot: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        val root = hardwareRoot.get().asFile
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        sourceFiles.files.forEach { source ->
            val relative = source.relativeTo(root)
            val target = File(output, relative.path)
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
        }
        activeObdCatalogFiles.files.forEach { source ->
            source.copyTo(File(output, source.name), overwrite = true)
        }
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.o2z.subidash.light"
    // Compose 1.13 (BOM 2026.11.01, Material 3 1.5.0) must be compiled against API 37.1 (the 0.29 build said so: animation, foundation,
    // foundation-layout and ui all asked for it); targetSdk stays 34, the app behaves as before
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.o2z.subidash.light" // EXPERIMENTAL (0.57-ui.1): installs beside the regular app
        // minSdk 24: material3-ripple 1.5.0 (Material 3 1.5.0) declares 24 and the manifest merger stops below it. Android 6 units (API 23) are
        // no longer supported; the owner's head unit is Android 9. The way back for API 23 would be tools:overrideLibrary for that one library.
        minSdk = 24
        targetSdk = 34
        versionCode = 71
        versionName = "0.71"
        // Yandex Music's code sign-in («Войти с телефона») needs the official app's OAuth client secret. It is not in this
        // public repo: put yandexClientSecret=… into ~/.gradle/gradle.properties; without it that way in isn't offered
        // (the sign-in on Yandex's page and a pasted token need no secret)
        buildConfigField("String", "YANDEX_CLIENT_SECRET", "\"" + (project.findProperty("yandexClientSecret") as String? ?: "") + "\"")
    }

    // head units and phones are 32 or 64-bit ARM; the other copies of the native libraries only made the APK bigger.
    packaging {
        jniLibs {
            excludes += listOf("lib/x86/**", "lib/x86_64/**", "lib/armeabi/**", "lib/mips/**", "lib/mips64/**")
            useLegacyPackaging = true
        }
    }

    // A release also gets one APK per ABI, for Updater.pickApk. The universal APK stays the main file under its old name:
    // installs older than that function only look for it. Debug builds make the universal one alone.
    splits {
        abi {
            // -PnoSplits: only the universal APK (the one released), when the disk is tight
            isEnable = gradle.startParameter.taskNames.any { it.contains("Release") } && !project.hasProperty("noSplits")
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    // Only files the app opens at runtime belong in APK assets. Large ESP images are downloaded on demand;
    // the manifests stay embedded as the trusted size/SHA-256 catalogue for those downloads.
    val generatedHardwareAssets = layout.buildDirectory.dir("generated/hardwareAssets/main")
    val prepareHardwareAssets = tasks.register<PrepareHardwareAssetsTask>("prepareHardwareAssets") {
        hardwareRoot.set(layout.projectDirectory.dir("../hardware"))
        outputDirectory.set(generatedHardwareAssets)
        sourceFiles.from(fileTree("../hardware") {
            include("sensorbox/sensorbox.ino", "sensorbox/sensors-catalog.json")
            include("sensorbox/hex/sensorbox-*.hex")
            include("sensorbox/bin/manifest.json")
            include("usbscreen/bin/manifest.json", "usbscreen/bin/manifest-big.json")
        })
        activeObdCatalogFiles.from(fileTree("../docs/activeobd-catalog-export-2026-12-26") {
            include("activeobd_ssm2_catalog_3_8_6.json", "activeobd_aa_catalog_3_8_6.json")
        })
    }
    androidComponents.onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(prepareHardwareAssets) { it.outputDirectory }
    }
    val verifyHardwareAssets = tasks.register("verifyHardwareAssets") {
        dependsOn(prepareHardwareAssets)
        doLast {
            val root = generatedHardwareAssets.get().asFile
            val actual = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toSet()
            val expected = setOf(
                "sensorbox/sensorbox.ino", "sensorbox/sensors-catalog.json",
                "sensorbox/hex/sensorbox-nano.hex", "sensorbox/hex/sensorbox-uno.hex",
                "sensorbox/hex/sensorbox-32u4.hex", "sensorbox/hex/sensorbox-mega.hex",
                "sensorbox/bin/manifest.json", "usbscreen/bin/manifest.json", "usbscreen/bin/manifest-big.json",
                "activeobd_ssm2_catalog_3_8_6.json", "activeobd_aa_catalog_3_8_6.json",
            )
            check(actual == expected) {
                "Unexpected hardware assets. Missing=${expected - actual}; extra=${actual - expected}"
            }
        }
    }
    tasks.named("preBuild").configure { dependsOn(verifyHardwareAssets) }
    // a local arduino-cli compile leaves build/ (elf, map: tens of MB) next to the sketches: never into the APK
    androidResources.ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:<dir>build"

    // Release key lives outside the repo: SUBARU_RELEASE_STORE / _PASSWORD / _ALIAS in ~/.gradle/gradle.properties.
    // Without it (e.g. someone building from source) the debug key is used.
    val releaseStore = (project.findProperty("SUBARU_RELEASE_STORE") as String?)?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = project.property("SUBARU_RELEASE_PASSWORD") as String
            keyAlias = project.property("SUBARU_RELEASE_ALIAS") as String
            keyPassword = project.property("SUBARU_RELEASE_PASSWORD") as String
        }
    }

    // minSdk 24 (was 23, the budget head units of Android 6): a call above it compiles and crashes there, and no JVM test or new emulator
    // shows it. NewApi is fatal, so every release build (lintVitalRelease) stops on one; the other checks are left as they were.
    // abortOnError stays on: with it off a fatal issue no longer stops the release build either.
    lint {
        fatal += "NewApi"
    }
    buildTypes {
        debug {
            // Keep the developer build installable beside the separately signed production app.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // no core library desugaring: it was for NewPipe (the Video screen, gone); nothing left uses java.time or java.nio.file
    }
    // built-in Kotlin (AGP 9.0+) takes the JVM target from here; kotlinOptions {} is gone
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // JVM unit tests call Android stubs indirectly through libraries (media3 PlaybackException constructs itself using
    // SystemClock.elapsedRealtime). Default-value the Android layer so those tests work without Robolectric.
    testOptions { unitTests.isReturnDefaultValues = true }
}

tasks.register("printAppVersionName") {
    doLast { println(android.defaultConfig.versionName) }
}

// The APK is named after the app: subidash-light-<version>.apk, one per ABI subidash-light-<version>-arm64-v8a.apk. AGP 9 has no
// applicationVariants and no way to set the output file name: the files it made are renamed once assembleRelease is done.
// The applicationId is its own (Subidash Light): a new app for Android, it does not install over CarPulse/Subaru Dashboard.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    val ver = android.defaultConfig.versionName ?: "dev"
    val apkDir = layout.buildDirectory.dir("outputs/apk/release")
    doLast {
        apkDir.get().asFile.listFiles { f -> f.extension == "apk" && !f.name.startsWith("subidash-light-") }.orEmpty().forEach { f ->
            val abi = listOf("arm64-v8a", "armeabi-v7a").firstOrNull { f.name.contains(it) }
            val target = File(f.parentFile, if (abi == null) "subidash-light-$ver.apk" else "subidash-light-$ver-$abi.apk")
            target.delete()
            f.renameTo(target)
        }
    }
}

// R8 overwrites mapping.txt each time: the copies of its last 3 runs stay beside it, to read a stack trace from such a
// build's log (76 MB each). Named by the run itself: a build that didn't run R8 adds none.
val keepMapping by tasks.registering(Copy::class) {
    val mapping = layout.buildDirectory.file("outputs/mapping/release/mapping.txt")
    val kept = layout.buildDirectory.dir("outputs/mapping/builds")
    from(mapping)
    into(kept)
    outputs.upToDateWhen { false } // the trim below has to run even when there's nothing new to copy
    rename { "mapping-${android.defaultConfig.versionName}-${SimpleDateFormat("yyyyMMdd-HHmmss").format(Date(mapping.get().asFile.lastModified()))}.txt" }
    doLast {
        kept.get().asFile.listFiles { f -> f.name.startsWith("mapping-") }.orEmpty()
            .sortedBy { it.name.takeLast(19) }.dropLast(3).forEach { it.delete() }
    }
}
tasks.matching { it.name == "assembleRelease" }.configureEach { finalizedBy(keepMapping) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // TestUI (ui/theme, ui/components): the rounded icons of the reference navigation and banners,
    // and the @Preview annotations the component library's previews use (R8 keeps only what is drawn)
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.1")
    // KTX extensions are merged into androidx.core:core; core-ktx is now a compatibility-only artifact.
    implementation("androidx.core:core:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    // installs the baseline profile (src/main/baseline-prof.txt) on units without a store to do it
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // DebugWatch uses JankStats to measure frame timing in debug builds.
    debugImplementation("androidx.metrics:metrics-performance:1.0.0-beta01")
    implementation("com.github.mik3y:usb-serial-for-android:3.12.0")
    implementation("com.composables:icons-lucide:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // the Media screen's own player: files from a USB stick, SD card or memory, with a media session
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2") // Internet Radio stations may use HLS playlists
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // the QR code of the Telegram group in Настройки, Связь (encoder only, no camera)
    implementation("com.google.zxing:core:3.6.0")
    testImplementation("junit:junit:4.13.2")
    // the real org.json in unit tests (Android's is a stub there): the SensorBox catalogue is parsed with it
    testImplementation("org.json:json:20240303")
    // a real XmlPullParser in unit tests (Android's is a stub there): own RomRaider definitions are read with it
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
