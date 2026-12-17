import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.20"
    kotlin("plugin.compose") version "2.1.20"
    kotlin("plugin.serialization") version "2.1.20"
    id("org.jetbrains.compose") version "1.7.3"
}

group = "com.prophecy.verse.windows"
version = "1.0.0"

repositories {
    mavenCentral()
    google()
    maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")

    // Ktor HTTP Client
    implementation("io.ktor:ktor-client-core:3.1.1")
    implementation("io.ktor:ktor-client-cio:3.1.1")
    implementation("io.ktor:ktor-client-content-negotiation:3.1.1")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.1.1")

    // Coil 3 Desktop Image Loading
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-ktor3:3.0.4")

    // VLCJ / libVLC Desktop Video & Audio Playback
    implementation("uk.co.caprica:vlcj:4.8.4")

    // Windows DPAPI + Authenticode JNA
    implementation("net.java.dev.jna:jna:5.16.0")
    implementation("net.java.dev.jna:jna-platform:5.16.0")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}

kotlin {
    jvmToolchain(21)
}

compose.desktop {
    application {
        mainClass = "com.prophecy.verse.windows.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "ProphecyVerse"
            packageVersion = "1.0.0"
            description = "ProphecyVerse — Anime, Movies, K-Drama, Manga, Music & Live Sports"
            vendor = "ProphecyVerse"

            windows {
                menuGroup = "ProphecyVerse"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "8d3f2c4a-9e1b-4c6a-b82d-1f4a5c7e9012"
                iconFile.set(project.file("packaging/windows/favicon.ico"))
            }
        }
    }
}
