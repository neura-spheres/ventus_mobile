import com.android.build.api.variant.HostTestBuilder
import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val upgradeTarget = providers.gradleProperty("ardiaUpgradeTarget").orNull
require(upgradeTarget in listOf(null, "dev", "store", "play")) { "Expected ardiaUpgradeTarget=dev, store or play" }
val storeUpgrade = upgradeTarget == "store"
val playStore = upgradeTarget == "play"
val releaseTarget = storeUpgrade || playStore
val nativePackage = when (upgradeTarget) {
    "store", "play" -> "com.neuraspheres.ventus"
    "dev" -> "com.neuraspheres.ventus.dev"
    else -> "com.neuraspheres.ventus.debug"
}
val phoneShared = projectDir.resolve("../../../packages/phone")

@Suppress("UNCHECKED_CAST")
val phoneTests = JsonSlurper().parse(phoneShared.resolve("android/test-modules.json")) as Map<String, List<String>>

apply(from = "../gradle/phone-tests.gradle.kts")

abstract class GenerateSeededSchemes : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val schemes: RegularFileProperty

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @TaskAction
    fun generate() {
        val text = schemes.get().asFile.readText()
        val seedLine = Regex("""^\s+(\w+): \{ seed: "(#[0-9A-Fa-f]{6})", light: \{ ([^}]*) \}, dark: \{ ([^}]*) \} \},?$""", RegexOption.MULTILINE)
        val pair = Regex("""(\w+): "#([0-9A-Fa-f]{6})"""")
        fun roles(body: String): String = pair.findAll(body).joinToString(", ") { "\"${it.groupValues[1]}\" to 0xFF${it.groupValues[2].uppercase()}" }
        val entries = seedLine.findAll(text).map { match ->
            val (name, seed, light, dark) = match.destructured
            "        \"$name\" to SeededScheme(0xFF${seed.drop(1).uppercase()}, mapOf(${roles(light)}), mapOf(${roles(dark)})),"
        }.toList()
        if (entries.size < 2) throw GradleException("found no seeded schemes in ${schemes.get().asFile}")
        val out = destination.get().asFile.resolve("com/ardia/android/theme")
        out.mkdirs()
        out.resolve("SeededSchemes.kt").writeText(
            buildString {
                appendLine("package com.ardia.android.theme")
                appendLine()
                appendLine("class SeededScheme(val seed: Long, val light: Map<String, Long>, val dark: Map<String, Long>)")
                appendLine()
                appendLine("object SeededSchemes {")
                appendLine("    val all: Map<String, SeededScheme> = linkedMapOf(")
                entries.forEach(::appendLine)
                appendLine("    )")
                appendLine("}")
            },
        )
    }
}

abstract class ShareLauncherIcon : DefaultTask() {
    @get:Input
    abstract val targetPackage: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val shortcuts: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val systemResources: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun share() {
        files.sync {
            from(source) {
                include(
                    "mipmap-anydpi-v26/ic_launcher*.xml",
                    "drawable/ic_launcher_*.xml",
                    "drawable-xxxhdpi/ic_launcher_*.webp",
                    "values/colors.xml",
                    "values-night/colors.xml",
                )
            }
            from(systemResources) {
                include(
                    "drawable/shortcut_*.xml",
                    "drawable/ic_shortcut_*.xml",
                    "drawable/widget_*.xml",
                    "drawable-nodpi/widget_*.webp",
                    "layout/widget_*.xml",
                    "xml/*_widget_info.xml",
                    "values/strings.xml",
                    "values/colors.xml",
                )
                rename("colors.xml", "system_colors.xml")
            }
            from(shortcuts) {
                into("xml")
                val target = targetPackage.get()
                filter { line: String -> line.replace("android:targetPackage=\"com.ardia.browser.android\"", "android:targetPackage=\"$target\"") }
            }
            into(destination)
        }
    }
}

val shareLauncherIcon = tasks.register<ShareLauncherIcon>("shareLauncherIcon") {
    val shared = phoneShared.resolve("android")
    source.set(shared.resolve("res-launcher"))
    shortcuts.set(shared.resolve("res-shortcuts/xml/phone_shortcuts.xml"))
    systemResources.set(shared.resolve("res-system"))
    targetPackage.set(nativePackage)
    destination.set(layout.buildDirectory.dir("generated/launcher"))
}

abstract class SharePhoneSources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:Input
    abstract val shared: ListProperty<String>

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun share() {
        files.sync {
            from(source) { include(shared.get()) }
            into(destination.dir("com/ardia"))
        }
    }
}

val sharePhoneSources = tasks.register<SharePhoneSources>("sharePhoneSources") {
    source.set(phoneShared.resolve("android/src/main/java/com/ardia"))
    shared.set(
        listOf(
            "sync/GoogleDriveClient.kt",
            "sync/core/SyncStorage.kt",
            "sync/SyncJoin.kt",
            "sync/core/RecoveryPhrase.kt",
            "sync/core/Wordlist.kt",
            "settings/SyncCodeReading.kt",
            "settings/SyncCodeCamera.kt",
            "chatgpt/ChatGPTAuth.kt",
            "chatgpt/ChatGPTResponses.kt",
            "research/EarListening.kt",
            "research/SpokenAnswer.kt",
            "talk/Phonon.kt",
            "talk/TalkAudioRoute.kt",
            "talk/TalkRecorder.kt",
            "talk/TalkSpeaker.kt",
            "talk/TalkSpeakerAndroid.kt",
            "talk/TalkToMe.kt",
            "talk/TalkToMeVoice.kt",
            "talk/TalkVoiceDownload.kt",
            "talk/TalkVoiceFiles.kt",
            "talk/TalkVoiceFolder.kt",
            "talk/TalkVoiceHttp.kt",
            "talk/TalkVoicePack.kt",
            "research/ResearchAddressPolicy.kt",
            "research/ResearchFetch.kt",
            "research/ResearchSearch.kt",
            "research/ResearchDigest.kt",
            "research/ResearchAnswer.kt",
            "research/PageSummaryDigest.kt",
            "phone/GlassEffects.kt",
            "phone/LiquidGlass.kt",
            "phone/GlassReadability.kt",
            "phone/AppUpdateHandoff.kt",
            "phone/AppUpdateInstaller.kt",
            "phone/HostTrips.kt",
            "phone/OnDeviceWriter.kt",
            "phone/PagePinchWatcher.kt",
            "phone/LinkKey.kt",
            "appmodel/SystemLink.kt",
            "design/FaviconPixels.kt",
            "phone/AppIconChoices.kt",
        ),
    )
    destination.set(layout.buildDirectory.dir("generated/phone"))
}

val sharePhoneTests = tasks.register<SharePhoneSources>("sharePhoneTests") {
    source.set(phoneShared.resolve("android/src/test/java/com/ardia"))
    shared.set(phoneTests.getValue("app").map { it.removePrefix("com/ardia/") })
    destination.set(layout.buildDirectory.dir("generated/phone-tests"))
}

val generateSeededSchemes = tasks.register<GenerateSeededSchemes>("generateSeededSchemes") {
    schemes.set(phoneShared.resolve("src/materialSchemes.ts"))
    destination.set(layout.buildDirectory.dir("generated/schemes"))
}

android {
    namespace = "com.ardia.android"
    compileSdk = 37
    ndkVersion = "29.0.14206865"
    val architectures = providers.gradleProperty("ardia.core.abis").orElse("arm64-v8a,x86_64").get().split(",")
    val phonon = providers.gradleProperty("ardiaPhononDir").orNull?.let { file(it) }
    // Without the voice engine, Talk to Me hides itself.
    if (phonon != null) {
        require(phonon.resolve("assets/phonon/THIRD_PARTY_NOTICES.txt").isFile())
        architectures.forEach { abi -> require(phonon.resolve("jniLibs/$abi/libptts_ffi.so").isFile()) }
        sourceSets.getByName("main") {
            jniLibs.directories.add(phonon.resolve("jniLibs").path)
            assets.directories.add(phonon.resolve("assets").path)
        }
        externalNativeBuild.cmake.path = file("CMakeLists.txt")
    }
    defaultConfig {
        applicationId = nativePackage
        val clientVariable = if (releaseTarget) "ARDIA_GOOGLE_DRIVE_ANDROID_CLIENT_ID" else "ARDIA_RUST_GOOGLE_DRIVE_ANDROID_CLIENT_ID"
        val client = providers.environmentVariable(clientVariable).orElse("").get()
        require(client.isEmpty() || client.matches(Regex("[0-9]+-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com"))) {
            "$clientVariable must be a Google OAuth client ID"
        }
        buildConfigField("String", "ARDIA_GOOGLE_DRIVE_ANDROID_CLIENT_ID", "\"$client\"")
        buildConfigField("boolean", "ARDIA_SELF_UPDATE_ENABLED", "$storeUpgrade")
        // cloud.env is the same file Ventus for desktop builds with. Without it, accounts are left out.
        val cloud = providers.fileContents(rootProject.layout.projectDirectory.file("../../cloud.env")).asText.orElse("").get().lines()
            .filter { "=" in it && !it.trimStart().startsWith("#") }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().trim('"', '\'') }
        mapOf(
            "VENTUS_API_KEY" to "FIREBASE_API_KEY",
            "VENTUS_PROJECT_ID" to "FIREBASE_PROJECT_ID",
            "VENTUS_AUTH_DOMAIN" to "FIREBASE_AUTH_DOMAIN",
            "VENTUS_APP_ID" to "FIREBASE_APP_ID",
            "VENTUS_PHOTO_CLOUD" to "CLOUDINARY_CLOUD_NAME",
            "VENTUS_PHOTO_PRESET" to "CLOUDINARY_UPLOAD_PRESET",
        ).forEach { (field, name) ->
            val value = cloud[name].orEmpty()
            require(value.matches(Regex("[A-Za-z0-9_.:-]*"))) { "$name in cloud.env has characters that do not belong there" }
            buildConfigField("String", field, "\"$value\"")
        }
        manifestPlaceholders["ardiaLabel"] = if (releaseTarget) "Ventus" else "@string/app_name"
        minSdk = 29
        targetSdk = 36
        versionCode = if (releaseTarget) providers.gradleProperty("ardiaVersionCode").get().toInt() else if (upgradeTarget == "dev") 2 else 1
        versionName = if (releaseTarget) providers.gradleProperty("ardiaVersionName").get() else rootProject.layout.projectDirectory.file("../../version.env").asFile.readLines().first { it.startsWith("VENTUS_VERSION=") }.substringAfter('=').trim()
        if (releaseTarget) {
            val commit = providers.gradleProperty("ardiaCommit").orNull
            require(commit == null || commit.matches(Regex("[0-9a-f]{40}"))) { "-PardiaCommit takes the full commit this builds" }
            if (commit != null) resValue("string", "ardia_build_commit", commit)
            resValue("string", "ardia_release_version", versionName!!)
        }
        ndk {
            abiFilters += architectures
        }
    }
    if (storeUpgrade) {
        sourceSets.getByName("release") {
            manifest.srcFile("src/store/AndroidManifest.xml")
        }
    }
    if (upgradeTarget == "dev") {
        val sharedDevKeystore = phoneShared.resolve("android/debug.keystore")
        require(sharedDevKeystore.isFile()) { "Expected the shared development keystore at $sharedDevKeystore" }
        signingConfigs.getByName("debug") {
            storeFile = sharedDevKeystore
        }
    }
    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!releaseTarget) signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

val mobileCore = project(":ardia-mobile")

tasks.withType<Test>().configureEach {
    systemProperty("jna.library.path", mobileCore.projectDir.resolve("core/host").path)
    jvmArgs("--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED")
    // MainThreadWatch follows file access with a security manager, which newer Java versions only allow when asked.
    systemProperty("java.security.manager", "allow")
    dependsOn(mobileCore.tasks.matching { it.name == "buildArdiaHostCore" })
}

androidComponents {
    beforeVariants(selector().withBuildType("debug")) { variant ->
        if (releaseTarget) variant.enable = false
    }
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(generateSeededSchemes, GenerateSeededSchemes::destination)
        variant.sources.res?.addGeneratedSourceDirectory(shareLauncherIcon, ShareLauncherIcon::destination)
        variant.sources.java?.addGeneratedSourceDirectory(sharePhoneSources, SharePhoneSources::destination)
        variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.sources?.java?.addGeneratedSourceDirectory(sharePhoneTests, SharePhoneSources::destination)
    }
}

dependencies {
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.google.android.gms:play-services-auth:21.5.1")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.camera:camera-core:1.6.0")
    implementation("androidx.camera:camera-camera2:1.6.0")
    implementation("androidx.camera:camera-lifecycle:1.6.0")
    implementation("androidx.camera:camera-view:1.6.0")
    implementation("com.google.zxing:core:3.5.4")
    implementation(project(":design"))
    implementation(project(":engine"))
    implementation(project(":ardia-mobile"))
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material3.adaptive:adaptive-layout:1.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    testImplementation("org.json:json:20250517")
    testImplementation("net.java.dev.jna:jna:5.19.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
