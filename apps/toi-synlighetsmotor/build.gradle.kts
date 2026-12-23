plugins {
    id("toi.rapids-and-rivers")
}

application {
    mainClass.set("no.nav.arbeidsgiver.toi.ApplicationKt")
}

private val flywayVersion = "13.15.0"

dependencies {
    implementation(project(":technical-libs:logging"))
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("org.flywaydb:flyway-core:$flywayVersion")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:$flywayVersion")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("io.javalin:javalin:7.3.0")
    implementation("tools.jackson.module:jackson-module-kotlin:3.3.1")
    implementation("no.nav.security:token-validation-core:7.1.10")
    implementation("no.nav.common:audit-log:4.2026.12.20_12.50-3ebaa3e587c8")

    testImplementation("no.nav.security:mock-oauth2-server:8.1.0")
    testImplementation("com.h2database:h2:2.5.252")
}
