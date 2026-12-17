package no.nav.arbeidsgiver.toi.livshendelser

import AdressebeskyttelseLytter
import no.nav.toi.TestRapid
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.http.Fault
import com.github.tomakehurst.wiremock.stubbing.Scenario
import no.nav.person.pdl.leesah.Endringstype
import no.nav.person.pdl.leesah.Personhendelse
import no.nav.person.pdl.leesah.adressebeskyttelse.Adressebeskyttelse
import no.nav.person.pdl.leesah.adressebeskyttelse.Gradering
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.*
import java.io.IOException
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class HåndterPersonhendelserTest {

    companion object {
        private val pdlPort = 8084
        private val oAuthPort = 18302
        private val wiremock = WireMockServer(pdlPort).also(WireMockServer::start)
        private val mockOAuth2Server = WireMockServer(oAuthPort).also(WireMockServer::start)
        val envs = mapOf(
            "AZURE_OPENID_CONFIG_TOKEN_ENDPOINT" to "http://localhost:$oAuthPort/isso-idtoken/token",
            "AZURE_APP_CLIENT_SECRET" to "test1",
            "AZURE_APP_CLIENT_ID" to "test2",
            "PDL_SCOPE" to "test3",
        )
        val pdlKlient = PdlKlient("http://localhost:$pdlPort/graphql", AccessTokenClient(envs))
        val testRapid = TestRapid().also { AdressebeskyttelseLytter(pdlKlient, it) }

        val personhendelseService =
            PersonhendelseService(testRapid, pdlKlient)

        @AfterAll
        fun shutdown() {
            mockOAuth2Server.stop()
            wiremock.stop()
        }
    }

    @BeforeEach
    fun setUp() {
        testRapid.reset()
    }

    @AfterEach
    fun tearDown() {
        wiremock.resetAll()
    }

    @Test
    fun `sjekk at gradering er sendt for en hendelse med en ident`() {
        val aktørId = "123123123"
        stubOAtuh()
        wiremock.stubPdl(ident = aktørId)

        val personHendelse = personhendelse(personidenter = listOf(aktørId))

        personhendelseService.håndter(
            listOf(personHendelse)
        )

        val inspektør = testRapid.inspektør
        assertThat(inspektør.size).isEqualTo(1)
        val melding = inspektør.message(0)

        assertThat(melding["@event_name"].asString()).isEqualTo("adressebeskyttelse")
        assertThat(melding["aktørId"].asString()).isEqualTo(aktørId)
        assertThat(melding["adressebeskyttelse"].asString()).isEqualTo(Gradering.STRENGT_FORTROLIG.name)
    }

    @Test
    fun `sjekk at hendelser ikke sendes for andre opplysningstype`() {

        stubOAtuh()
        wiremock.stubPdl()

        val personHendelse = personhendelse(opplysningstype = "NOE_ANNET")

        personhendelseService.håndter(
            listOf(personHendelse)
        )

        val inspektør = testRapid.inspektør
        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `sjekk at en tom liste av hendelser håndteres korrekt`() {

        stubOAtuh()
        wiremock.stubPdl()

        personhendelseService.håndter(
            listOf()
        )

        val inspektør = testRapid.inspektør
        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `sjekk at gradering sendes per ident for en person med flere aktørider`() {

        stubOAtuh()
        wiremock.stubPdl(
            identSvar = """
            {
                "ident" : "987654321"
            },
            {
                "ident" : "987654322"
            }
        """.trimIndent()
        )

        val personHendelse = personhendelse()

        personhendelseService.håndter(
            listOf(personHendelse)
        )

        val inspektør = testRapid.inspektør
        assertThat(inspektør.size).isEqualTo(2)
        val meldinger = listOf(0, 1).map(inspektør::message)

        val keys = listOf(0, 1).map(inspektør::key)
        assertThat(keys).containsExactlyInAnyOrder("987654321", "987654322")

        meldinger.map { assertThat(it["@event_name"].asString()).isEqualTo("adressebeskyttelse") }
        meldinger.map { assertThat(it["adressebeskyttelse"].asString()).isEqualTo(Gradering.STRENGT_FORTROLIG.toString()) }
        assertThat(meldinger.map { it["aktørId"].asString() }).containsExactlyInAnyOrder("987654321", "987654322")
    }

    @Test
    fun `sjekk at gradering håndterer feil`() {

        stubOAtuh()
        stubPdlFeil()

        val personHendelse = personhendelse()


        assertThat(assertThrows<RuntimeException> {
            personhendelseService.håndter(
                listOf(personHendelse)
            )
        }).hasMessage("Noe feil skjedde ved henting av diskresjonskode: ")

        val inspektør = testRapid.inspektør
        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `legg på svar om første behov er adressebeskyttelse`() {
        val aktørId = "123123123"
        stubOAtuh()
        wiremock.stubPdl(ident = aktørId)

        testRapid.sendTestMessage(behovsMelding(ident = aktørId, behovListe = """["adressebeskyttelse"]"""))

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(1)
        val message = inspektør.message(0)
        assertThat(message["adressebeskyttelse"].asString()).isEqualTo("STRENGT_FORTROLIG")
    }

    @Test
    fun `ikke legg på svar om andre uløste behov enn adressebeskyttelse er først i listen`() {
        val aktørId = "123123123"
        stubOAtuh()
        wiremock.stubPdl(ident = aktørId)

        testRapid.sendTestMessage(behovsMelding(ident = aktørId, behovListe = """["noeannet", "adressebeskyttelse"]"""))

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `legg på svar om behov nummer 2 er adressebeskyttelse, dersom første behov har en løsning`() {
        val aktørId = "123123123"
        stubOAtuh()
        wiremock.stubPdl(ident = aktørId)

        testRapid.sendTestMessage(
            behovsMelding(
                ident = aktørId,
                behovListe = """["noeannet", "adressebeskyttelse"]""",
                løsninger = listOf("noeannet" to """{"noeannetsvar": 123}""")
            )
        )

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(1)
        val melding = inspektør.message(0)
        assertThat(melding["adressebeskyttelse"].asString()).isEqualTo("STRENGT_FORTROLIG")
        assertThat(melding["noeannet"]["noeannetsvar"].asInt()).isEqualTo(123)
    }

    @Test
    fun `ikke legg på svar om behov er en tom liste`() {
        testRapid.sendTestMessage(behovsMelding(behovListe = "[]"))

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `ikke legg på svar om svar allerede er lagt på`() {
        testRapid.sendTestMessage(
            behovsMelding(
                behovListe = """["adressebeskyttelse"]""",
                løsninger = listOf("adressebeskyttelse" to """"svar"""")
            )
        )

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `legg på svar om behov nummer 2 er adressebeskyttelse, dersom første behov har en løsning med null-verdi`() {
        val aktørId = "123123123"
        stubOAtuh()
        wiremock.stubPdl(ident = aktørId)

        testRapid.sendTestMessage(
            behovsMelding(
                ident = aktørId,
                behovListe = """["noeannet", "adressebeskyttelse"]""",
                løsninger = listOf("noeannet" to "null")
            )
        )

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(1)
        val melding = inspektør.message(0)
        assertThat(melding["adressebeskyttelse"].asString()).isEqualTo("STRENGT_FORTROLIG")
        assertThat(melding["noeannet"].isNull).isTrue
    }

    @Test
    fun `ikke legg på svar om svar allerede er lagt på med null-verdi`() {
        testRapid.sendTestMessage(
            behovsMelding(
                behovListe = """["adressebeskyttelse"]""",
                løsninger = listOf("adressebeskyttelse" to "null")
            )
        )

        val inspektør = testRapid.inspektør

        assertThat(inspektør.size).isEqualTo(0)
    }

    @Test
    fun `sjekk at hentGraderingPerAktørId returnerer UKJENT ved 'Fant ikke person' error`() {
        val ident = "111111111"
        stubOAtuh()
        stubPdlPersonNotFound(ident)
        val resultat = pdlKlient.hentGraderingPerAktørId(ident)
        assertThat(resultat).containsEntry(ident, "UKJENT")
    }

    @Test
    fun `sjekk at hentGraderingPerAktørId kaster exception ved annen error`() {
        val ident = "222222222"
        stubOAtuh()
        stubPdlOtherError(ident)
        assertThatThrownBy { pdlKlient.hentGraderingPerAktørId(ident) }
            .hasMessageContaining("Klarte ikke å hente gradering fra PDL-respons")
    }

    @Test
    fun `sjekk at hentGraderingPerAktørId prøver på nytt når tilkoblingen ikke gir svar`() {
        val ident = "555555555"
        stubOAtuh()
        wiremock.stubPdl(ident = ident)
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .atPriority(1)
                .inScenario("tom respons")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(WireMock.aResponse().withFault(Fault.EMPTY_RESPONSE))
                .willSetStateTo("svarer")
        )

        val resultat = pdlKlient.hentGraderingPerAktørId(ident)

        assertThat(resultat).containsEntry(ident, Gradering.STRENGT_FORTROLIG.name)
        wiremock.verify(2, WireMock.postRequestedFor(WireMock.urlEqualTo("/graphql")))
    }

    @Test
    fun `sjekk at hentGraderingPerAktørId kaster exception når alle forsøk feiler`() {
        stubOAtuh()
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .willReturn(WireMock.aResponse().withFault(Fault.EMPTY_RESPONSE))
        )

        assertThatThrownBy { pdlKlient.hentGraderingPerAktørId("666666666") }
            .hasMessage("Noe feil skjedde ved henting av diskresjonskode: ")
            .hasRootCauseInstanceOf(IOException::class.java)
        wiremock.verify(3, WireMock.postRequestedFor(WireMock.urlEqualTo("/graphql")))
    }

    @Test
    fun `sjekk at hentGraderingPerAktørId ikke prøver på nytt ved timeout`() {
        val ident = "777777777"
        stubOAtuh()
        wiremock.stubPdl(ident = ident)
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .atPriority(1)
                .willReturn(WireMock.aResponse().withStatus(200).withFixedDelay(2000))
        )
        val klientMedKortTimeout = PdlKlient(
            "http://localhost:$pdlPort/graphql",
            AccessTokenClient(envs),
            requestTimeout = Duration.ofMillis(300),
        )

        assertThatThrownBy { klientMedKortTimeout.hentGraderingPerAktørId(ident) }
            .hasMessage("Noe feil skjedde ved henting av diskresjonskode: ")
            .hasRootCauseInstanceOf(HttpTimeoutException::class.java)
        wiremock.verify(1, WireMock.postRequestedFor(WireMock.urlEqualTo("/graphql")))
    }

    @Test
    fun `sjekk at strengeste adressebeskyttelse velges når personen har flere graderinger`() {
        val ident = "333333333"
        stubOAtuh()
        wiremock.stubMedFlereGraderinger(
            ident = ident,
            graderinger = listOf("FORTROLIG", "STRENGT_FORTROLIG_UTLAND", "STRENGT_FORTROLIG")
        )
        val resultat = pdlKlient.hentGraderingPerAktørId(ident)
        assertThat(resultat).containsEntry(ident, Gradering.STRENGT_FORTROLIG_UTLAND.name)
    }

    @Test
    fun `sjekk at strengeste velges når kun graderte verdier finnes`() {
        val ident = "444444444"
        stubOAtuh()
        wiremock.stubMedFlereGraderinger(
            ident = ident,
            graderinger = listOf("UGRADERT", "FORTROLIG")
        )
        val resultat = pdlKlient.hentGraderingPerAktørId(ident)
        assertThat(resultat).containsEntry(ident, Gradering.FORTROLIG.name)
    }

    private fun stubPdlPersonNotFound(ident: String = "aktørId-nr") {
        val pesostegn = "$"
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .withHeader("Authorization", WireMock.equalTo("Bearer mockedAccessToken"))
                .withRequestBody(
                    WireMock.equalToJson(
                        """
                    {
                        "query": "query( ${pesostegn}ident: ID!) { hentPerson(ident: ${pesostegn}ident) { adressebeskyttelse(historikk: false) { gradering }} hentIdenter(ident: ${pesostegn}ident, grupper: [AKTORID], historikk: false) { identer { ident }} }",
                        "variables":{"ident":"$ident"}
                    }
                    """.trimIndent()
                    )
                )
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withBody(
                            """
                        {
                            "errors": [ { "message": "Fant ikke person" } ]
                        }
                        """.trimIndent()
                        )
                )
        )
    }

    private fun stubPdlOtherError(ident: String = "aktørId-nr") {
        val pesostegn = "$"
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .withHeader("Authorization", WireMock.equalTo("Bearer mockedAccessToken"))
                .withRequestBody(
                    WireMock.equalToJson(
                        """
                    {
                        "query": "query( ${pesostegn}ident: ID!) { hentPerson(ident: ${pesostegn}ident) { adressebeskyttelse(historikk: false) { gradering }} hentIdenter(ident: ${pesostegn}ident, grupper: [AKTORID], historikk: false) { identer { ident }} }",
                        "variables":{"ident":"$ident"}
                    }
                    """.trimIndent()
                    )
                )
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withBody(
                            """
                        {
                            "errors": [ { "message": "Noe annet error" } ]
                        }
                        """.trimIndent()
                        )
                )
        )
    }

    private fun stubPdlFeil() {
        val pesostegn = "$"
        wiremock.stubFor(
            WireMock.post(WireMock.urlEqualTo("/graphql"))
                .withHeader("Authorization", WireMock.equalTo("Bearer mockedAccessToken"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withBody(
                            """
                            {
                              "errors": [ "feil1", "feil2" ]
                            }
                        """.trimIndent()
                        )
                )
        )
    }

    private fun stubOAtuh() {
        val mockedAccessToken = """
            {
                "access_token": "mockedAccessToken",
                "expires_in": 36000
            }
        """.trimIndent()
        mockOAuth2Server.stubFor(
            WireMock.post(WireMock.urlEqualTo("/isso-idtoken/token")).willReturn(
                WireMock.aResponse()
                    .withStatus(200)
                    .withBody(mockedAccessToken)
            )
        )
    }
}

fun personhendelse(
    hendelseId: String = "id1",
    personidenter: List<String> = listOf("00000000014"),
    master: String = "testMaster",
    opprettet: Instant = LocalDateTime.of(2023, 1, 1, 0, 0).toInstant(ZoneOffset.UTC),
    opplysningstype: String = "ADRESSEBESKYTTELSE_V1",
    endringstype: Endringstype = Endringstype.OPPRETTET,
    tidligereHendelseId: String = "123",
    adressebeskyttelse: Adressebeskyttelse = Adressebeskyttelse(Gradering.STRENGT_FORTROLIG)
) = Personhendelse(
    hendelseId,
    personidenter,
    master,
    opprettet,
    opplysningstype,
    endringstype,
    tidligereHendelseId,
    adressebeskyttelse
)

private fun behovsMelding(
    ident: String = "aktørId-nr",
    behovListe: String,
    løsninger: List<Pair<String, String>> = emptyList(),
) = """
        {
            "aktørId":"$ident",
            "@behov":$behovListe
            ${løsninger.joinToString() { ""","${it.first}":${it.second}""" }}
        }
    """.trimIndent()
