import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    namespace = "ru.health360.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "ru.health360.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 19
        versionName = "2.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // The remaining native libraries are supplied by OCR, SQLCipher and AndroidX AARs.
    // Keep only the approved 64-bit architectures.
    defaultConfig {
        ndk { abiFilters.addAll(listOf("arm64-v8a", "x86_64")) }
    }
    buildFeatures { compose = true }

    // Production signing is activated only in CI when all release secrets are supplied.
    val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
    if (!releaseKeystorePath.isNullOrBlank()) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("release")
                isMinifyEnabled = false
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // Pure Java offline presence check; no camera SDK, cloud model or network dependency.
    implementation("com.google.zxing:core:3.5.4")
    
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("net.zetetic:sqlcipher-android:4.21.0@aar")
    implementation("androidx.sqlite:sqlite:2.7.0")
    androidTestImplementation("androidx.sqlite:sqlite:2.7.0")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.3")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.code.gson:gson:2.12.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

/** Pin the exact licensed OCR data at build time, not when a patient opens a photograph. */
val ocrAssets = layout.buildDirectory.dir("generated/ocrAssets")
val prepareOcrAssets = tasks.register("prepareOcrAssets") {
    val revision = "65727574dfcd264acbb0c3e07860e4e9e9b22185"
    val models = mapOf("eng" to (4113088 to "bbef4675053b5b468cdb477053e28b1c698ba08e"),
        "rus" to (3861738 to "b146cb2263acbc6383f8e92ea0ce759537687bb8"))
    inputs.property("revision", revision)
    inputs.property("modelBlobs", models.toString())
    outputs.dir(ocrAssets)
    doLast {
        val dir = ocrAssets.get().dir("tessdata").asFile.apply { mkdirs() }
        fun hash(file: File): String {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(("blob " + file.length() + "\u0000").toByteArray(Charsets.UTF_8))
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        models.forEach { (language, spec) ->
            val file = dir.resolve("$language.traineddata")
            if (!file.isFile || file.length() != spec.first.toLong() || hash(file) != spec.second) {
                val tmp = dir.resolve("$language.tmp")
                val connection = URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$revision/$language.traineddata").openConnection() as HttpURLConnection
                connection.connectTimeout = 20000; connection.readTimeout = 60000; connection.instanceFollowRedirects = false
                try {
                    check(connection.responseCode == 200)
                    connection.inputStream.use { input -> tmp.outputStream().use { out ->
                        val buffer = ByteArray(65536); var total = 0L
                        while (true) {
                            val n = input.read(buffer); if (n < 0) break
                            total += n; check(total <= spec.first); out.write(buffer, 0, n)
                        }
                    } }
                    check(tmp.length() == spec.first.toLong() && hash(tmp) == spec.second) { "OCR data integrity check failed: $language" }
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally { connection.disconnect(); tmp.delete() }
            }
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(ocrAssets)
tasks.named("preBuild").configure { dependsOn(prepareOcrAssets) }
