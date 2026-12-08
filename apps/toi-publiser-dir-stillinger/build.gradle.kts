plugins {
    id("toi.rapids-and-rivers")
}

application {
    mainClass.set("no.nav.toi.stilling.publiser.dirstilling.ApplicationKt")
}

dependencies {
    implementation(project(":technical-libs:logging"))
    testImplementation(platform("org.testcontainers:testcontainers-bom:2.0.5"))
    testImplementation("org.testcontainers:testcontainers-kafka")
}
