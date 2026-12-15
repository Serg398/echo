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

val prepareGigaAmModel = tasks.register<PrepareGigaAmModel>("prepareGigaAmModel") {
    outputDirectory.set(layout.buildDirectory.dir("generated/gigaamAssets"))
    downloadCache.set(rootProject.layout.projectDirectory.dir(".gradle/echo-models/gigaam-v4-ctc-e2e-d39e2a2"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(prepareGigaAmModel, PrepareGigaAmModel::outputDirectory)
}

android {
    namespace = "ru.echo.radio"
    compileSdk = 37
    androidResources {
        noCompress += "onnx"
    }
    defaultConfig {
        applicationId = "ru.echo.radio"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Optional device-specific APK; the default build still supports all bundled ABIs.
        providers.gradleProperty("targetAbi").orNull?.let { targetAbi ->
            require(targetAbi in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"))
            ndk.abiFilters.add(targetAbi)
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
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
