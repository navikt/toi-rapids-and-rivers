plugins {
    id("toi.rapids-and-rivers")
}

application {
    mainClass.set("no.nav.arbeidsgiver.toi.ApplicationKt")
}

dependencies {
    implementation(project(":technical-libs:logging"))
    implementation("org.apache.httpcomponents.client5:httpclient5:5.6.5")
    testImplementation("com.github.tomakehurst:wiremock-jre8:3.0.1")
}
