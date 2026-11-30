plugins {
    id("toi.app")
}

repositories {
    maven("https://jitpack.io")
    maven("https://github-package-registry-mirror.gc.nav.no/cached/maven-release")
}

dependencies {
    implementation("com.github.navikt.rapids-and-rivers:rapids-and-rivers:2026111908531795074794")
    testImplementation(project(":technical-libs:testrapid"))
}
