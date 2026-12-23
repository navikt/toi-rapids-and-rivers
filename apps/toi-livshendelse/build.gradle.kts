plugins {
    id("toi.rapids-and-rivers")
    id("com.github.davidmc24.gradle.plugin.avro") version "1.9.1"
}

application {
    mainClass.set("no.nav.arbeidsgiver.toi.livshendelser.ApplicationKt")
}

dependencies {
    implementation(project(":technical-libs:logging"))
    implementation("org.apache.avro:avro:1.12.2")
    testImplementation("org.apache.avro:avro-idl:1.12.2")
    implementation("io.confluent:kafka-avro-serializer:8.3.2")
    implementation("io.javalin:javalin:7.3.0")
    implementation("tools.jackson.module:jackson-module-kotlin:3.3.1")
    implementation("no.nav.security:token-validation-core:7.1.10")

    testImplementation("no.nav.security:mock-oauth2-server:8.1.0")
    testImplementation("org.wiremock:wiremock-standalone:3.13.3")
    testImplementation("org.apache.avro:avro-compiler:1.12.2")
}
