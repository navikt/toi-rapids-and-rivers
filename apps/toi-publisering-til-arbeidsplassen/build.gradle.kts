plugins {
    id("toi.rapids-and-rivers")
}

application {
    mainClass.set("no.nav.toi.stilling.publiser.arbeidsplassen.ApplicationKt")
}

dependencies {
    implementation(project(":technical-libs:logging"))
}
