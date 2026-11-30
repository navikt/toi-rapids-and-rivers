plugins {
    id("toi.common")
}

repositories {
    maven("https://github-package-registry-mirror.gc.nav.no/cached/maven-release")
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.navikt.rapids-and-rivers:rapids-and-rivers:2026111908531795074794")
}