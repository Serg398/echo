import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
}

abstract class BumpAppVersion : DefaultTask() {
    @get:InputFile abstract val versionFile: RegularFileProperty
    @get:Input abstract val part: Property<String>

    @TaskAction fun bump() {
        val change = part.get()
        require(change in listOf("patch", "minor", "major")) { "Use -Ppart=patch, minor or major" }
        val file = versionFile.get().asFile
        val properties = Properties().apply { file.reader(Charsets.UTF_8).use { load(it) } }
        val name = properties.getProperty("versionName")
        require(name != null && name.matches(Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"))) { "Invalid versionName" }
        val numbers = name.split('.').map { it.toInt() }.toMutableList()
        val index = when (change) { "major" -> 0; "minor" -> 1; else -> 2 }
        numbers[index] = Math.addExact(numbers[index], 1)
        for (i in index + 1..2) numbers[i] = 0
        val previousCode = properties.getProperty("versionCode")?.toIntOrNull()
        require(previousCode != null && previousCode in 1 until 2_100_000_000) { "Invalid versionCode" }
        val nextName = numbers.joinToString(".")
        val nextCode = previousCode + 1
        val temporary = Files.createTempFile(file.parentFile.toPath(), "echo-version-", ".tmp")
        Files.writeString(temporary, "versionName=$nextName\nversionCode=$nextCode\n")
        Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        logger.lifecycle("Echo $nextName ($nextCode)")
    }
}

val appVersionFile = rootProject.layout.projectDirectory.file("version.properties")
val appVersion = Properties().apply {
    load(providers.fileContents(appVersionFile).asText.get().reader())
}
val appVersionName = appVersion.getProperty("versionName")
require(appVersionName != null && appVersionName.matches(Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"))) {
    "version.properties must contain versionName in MAJOR.MINOR.PATCH format"
}
val appVersionCode = appVersion.getProperty("versionCode")?.toIntOrNull()
require(appVersionCode != null && appVersionCode in 1..2_100_000_000) { "Invalid versionCode in version.properties" }

tasks.register<BumpAppVersion>("bumpVersion") {
    group = "versioning"
    description = "Increments the app version and Android version code; use -Ppart=patch|minor|major"
    versionFile.set(appVersionFile)
    part.set(providers.gradleProperty("part").orElse("patch"))
    doNotTrackState("Updates the source version.properties file on explicit request")
}

abstract class PrepareGigaAmModel : DefaultTask() {
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    @get:Internal abstract val downloadCache: DirectoryProperty

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @TaskAction fun prepare() {
        val baseUrl = "https://huggingface.co/ai-babai/gigaam-v4-onnx/resolve/d39e2a200f596315acef7003d246b65a73e9a327/ctc-e2e"
        val checksums = mapOf(
            "model.int8.onnx" to "0f61ec8ca69517cb68e24531c5000053b80ab84cf7071cc294571edfae493462",
            "tokens.txt" to "c6a37fab667d53c37e66835c90083808daa116c3993c5e93ce518b5a3896de6e",
        )
        val cache = downloadCache.get().asFile.apply { mkdirs() }
        val assets = outputDirectory.get().asFile.resolve("models/gigaam-v4-ctc-e2e").apply { mkdirs() }
        for ((name, checksum) in checksums) {
            val cached = cache.resolve(name)
            if (!cached.isFile || sha256(cached) != checksum) {
                logger.lifecycle("Downloading GigaAM-v4: $name")
                val part = cache.resolve("$name.part")
                val connection = URI("$baseUrl/$name").toURL().openConnection().apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                }
                connection.getInputStream().buffered().use { input -> part.outputStream().buffered().use { input.copyTo(it) } }
                check(sha256(part) == checksum) { "GigaAM-v4 checksum mismatch: $name" }
                Files.move(part.toPath(), cached.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            cached.copyTo(assets.resolve(name), overwrite = true)
        }
    }
}

abstract class RequireReleaseSigning : DefaultTask() {
    @get:Input abstract val ready: Property<Boolean>
    @TaskAction fun verify() {
        check(ready.get()) { "Configure release signing in key/signing.properties or ECHO_KEYSTORE_* environment variables" }
    }
}

abstract class StageRelease : DefaultTask() {
    @get:InputFile abstract val apk: RegularFileProperty
    @get:Input abstract val appVersion: Property<String>
    @get:Input abstract val appName: Property<String>
    @get:Internal abstract val destination: DirectoryProperty
    @get:OutputFile val stagedApk: File get() = destination.get().asFile.resolve("${appName.get()}-${appVersion.get()}.apk")
    @get:OutputFile val stagedChecksum: File get() = File(stagedApk.path + ".sha256")
    @TaskAction fun stage() {
        val directory = destination.get().asFile.apply { mkdirs() }
        val name = "${appName.get()}-${appVersion.get()}.apk"
        val output = directory.resolve(name)
        apk.get().asFile.copyTo(output, overwrite = true)
        val digest = MessageDigest.getInstance("SHA-256")
        output.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        directory.resolve("$name.sha256").writeText(digest.digest().joinToString("") { "%02x".format(it) } + "  $name\n")
        logger.lifecycle("Release APK: ${output.absolutePath}")
    }
}

val signingPropertiesFile = rootProject.layout.projectDirectory.file("key/signing.properties")
val signingPropertiesText = providers.fileContents(signingPropertiesFile).asText.orNull
val signingProperties = Properties().apply { signingPropertiesText?.reader()?.use { load(it) } }
val releaseStorePath = providers.environmentVariable("ECHO_KEYSTORE_PATH").orNull ?: signingProperties.getProperty("storeFile", "")
val releaseStorePassword = providers.environmentVariable("ECHO_KEYSTORE_PASSWORD").orNull ?: signingProperties.getProperty("storePassword", "")
val releaseKeyAlias = providers.environmentVariable("ECHO_KEY_ALIAS").orNull ?: signingProperties.getProperty("keyAlias", "")
val releaseKeyPassword = providers.environmentVariable("ECHO_KEY_PASSWORD").orNull ?: signingProperties.getProperty("keyPassword", "")
val releaseSigningReady = listOf(releaseStorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { it.isNotBlank() }
val requireReleaseSigning = tasks.register<RequireReleaseSigning>("requireReleaseSigning") {
    ready.set(releaseSigningReady)
}
tasks.matching { it.name in setOf("packageFullRelease", "packageLiteRelease", "signFullReleaseBundle", "signLiteReleaseBundle") }
    .configureEach { dependsOn(requireReleaseSigning) }
val releaseTasks = listOf("full", "lite").map { edition ->
    tasks.register<StageRelease>("prepare${edition.replaceFirstChar { it.uppercase() }}Release") {
        group = "distribution"
        description = "Builds a signed release APK with versioned name and SHA-256 checksum"
        dependsOn("assemble${edition.replaceFirstChar { it.uppercase() }}Release")
        apk.set(layout.buildDirectory.file("outputs/apk/$edition/release/app-$edition-release.apk"))
        appVersion.set(appVersionName)
        appName.set(if (edition == "full") "Echo" else "Echo-Lite")
        destination.set(rootProject.layout.buildDirectory.dir("release"))
    }
}
tasks.register("prepareRelease") {
    group = "distribution"
    description = "Builds both signed ARM editions with versioned names and SHA-256 checksums"
    dependsOn(releaseTasks)
}

val prepareGigaAmModel = tasks.register<PrepareGigaAmModel>("prepareGigaAmModel") {
    outputDirectory.set(layout.buildDirectory.dir("generated/gigaamAssets"))
    downloadCache.set(rootProject.layout.projectDirectory.dir(".gradle/echo-models/gigaam-v4-ctc-e2e-d39e2a2"))
}

androidComponents.onVariants { variant ->
    if (variant.productFlavors.any { it.second == "full" }) {
        variant.sources.assets?.addGeneratedSourceDirectory(prepareGigaAmModel, PrepareGigaAmModel::outputDirectory)
    }
}

android {
    namespace = "ru.echo.radio"
    compileSdk = 36
    buildFeatures { buildConfig = true }
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            buildConfigField("boolean", "SPEECH_RECOGNITION", "true")
        }
        create("lite") {
            dimension = "edition"
            applicationIdSuffix = ".lite"
            buildConfigField("boolean", "SPEECH_RECOGNITION", "false")
        }
    }
    androidResources {
        noCompress += "onnx"
    }
    defaultConfig {
        applicationId = "ru.echo.radio"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val targetAbi = providers.gradleProperty("targetAbi").getOrElse("arm")
        require(targetAbi in setOf("arm", "arm64-v8a", "armeabi-v7a"))
        ndk.abiFilters.addAll(if (targetAbi == "arm") listOf("arm64-v8a", "armeabi-v7a") else listOf(targetAbi))
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (releaseSigningReady) create("release") {
            storeFile = rootProject.file(releaseStorePath)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }
    buildTypes {
        release {
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")
    implementation("com.k2fsa:sherpa-onnx:2.0.4@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
