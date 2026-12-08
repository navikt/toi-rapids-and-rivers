plugins {
    id("toi.rapids-and-rivers")
}

application {
    mainClass.set("no.nav.arbeidsgiver.toi.ApplicationKt")
}

private val flywayVersion = "13.7.0"

dependencies {
    implementation(project(":technical-libs:logging"))
    implementation("org.postgresql:postgresql:42.7.11")
    implementation("org.flywaydb:flyway-core:$flywayVersion")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:$flywayVersion")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("io.javalin:javalin:7.3.0")
    implementation("tools.jackson.module:jackson-module-kotlin:3.1.3")
    implementation("no.nav.security:token-validation-core:7.1.2")
    implementation("no.nav.common:audit-log:4.2026.12.07_10.29-b73003f1f51c")

    testImplementation("no.nav.security:mock-oauth2-server:8.0.0")
    testImplementation("com.h2database:h2:2.3.232")
}
