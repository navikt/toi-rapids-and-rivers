plugins {
    id("toi.app")
}

application {
    mainClass.set("no.nav.arbeidsgiver.toi.oppfolgingsperiode.ApplicationKt")
}

dependencies {
    implementation(project(":technical-libs:logging"))
    implementation("tools.jackson.module:jackson-module-kotlin:3.3.0")

    implementation("org.apache.kafka:kafka-streams:4.4.0")
    implementation("io.javalin:javalin:7.3.0")
}
