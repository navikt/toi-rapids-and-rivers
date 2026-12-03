package no.nav.toi.stilling.publiser.arbeidsplassen

import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import no.nav.toi.TestRapid
import no.nav.toi.stilling.publiser.arbeidsplassen.dto.Location
import no.nav.toi.stilling.publiser.arbeidsplassen.dto.RapidHendelse
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tools.jackson.databind.cfg.EnumFeature

class RapidTest {

    private val jacksonMapper = JsonMapper.builder()
        .addModule(kotlinModule())
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        .configure(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL, true)
        .build()


    @Test
    fun `Melding blir sendt på rapid`() {
        testProgramMedHendelse(rapidHendelse) {
            assertThat(size).isEqualTo(0)
        }
    }

    @Test
    fun `Melding blir korrekt parset`() {
        jacksonMapper.readValue(rapidHendelse, RapidHendelse::class.java).also {
            assertEquals("123e4567-e89b-12d3-a456-426614174000", it.stillingsId)
            assertEquals("2025-10-15T00:00:00+02:00", it.direktemeldtStilling.utløpsdato)
        }
    }

    @Test
    fun `Melding blir korrekt parset med konverterTilArbeidsplassenStilling`() {
        konverterTilArbeidsplassenStilling(jacksonMapper.readValue(rapidHendelse, RapidHendelse::class.java).direktemeldtStilling).also {
            assertEquals("123e4567-e89b-12d3-a456-426614174000", it.reference)
            assertEquals("2025-10-15T00:00:00", it.expires)
        }
    }

    @Test
    fun `Stilling med bare Norge som lokasjon blir ikke publisert og kaster ikke`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(locationList = lokasjonMedBareLand), klient) {
            assertThat(size).isEqualTo(0)
        }
        assertThat(klient.publiserteStillinger).isEmpty()
        assertThat(klient.avpubliserteStillinger).isEmpty()
    }

    @Test
    fun `Stilling uten lokasjoner blir ikke publisert`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(locationList = "[]"), klient) {}
        assertThat(klient.publiserteStillinger).isEmpty()
    }

    @Test
    fun `Stilling med postnummer blir publisert`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(locationList = lokasjonMedPostnummer), klient) {}
        assertThat(klient.publiserteStillinger.map { it.reference })
            .containsExactly("123e4567-e89b-12d3-a456-426614174000")
    }

    @Test
    fun `Stilling med bare fylke og kommune blir publisert`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(locationList = lokasjonMedFylkeOgKommune), klient) {}
        assertThat(klient.publiserteStillinger.map { it.reference })
            .containsExactly("123e4567-e89b-12d3-a456-426614174000")
    }

    @Test
    fun `Stilling med bare utenlandsk land som lokasjon blir publisert`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(locationList = lokasjonMedBareLand("SVERIGE")), klient) {}
        assertThat(klient.publiserteStillinger.map { it.reference })
            .containsExactly("123e4567-e89b-12d3-a456-426614174000")
    }

    @Test
    fun `Inaktiv stilling med bare Norge som lokasjon blir avpublisert`() {
        val klient = ArbeidsplassenRestKlientMock()
        testProgramMedHendelse(rapidHendelse(status = "INACTIVE", locationList = lokasjonMedBareLand), klient) {}
        assertThat(klient.publiserteStillinger).isEmpty()
        assertThat(klient.avpubliserteStillinger.map { it.reference })
            .containsExactly("123e4567-e89b-12d3-a456-426614174000")
    }

    @Test
    fun `harGyldigLokasjon krever postnummer, fylke, kommune eller utenlandsk land på første lokasjon`() {
        assertThat(harGyldigLokasjon(emptyList())).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(country = "NORGE")))).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(country = "norway")))).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(country = "NO")))).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(postalCode = " ", county = "", municipal = null, country = "NORGE")))).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(postalCode = "0150")))).isTrue()
        assertThat(harGyldigLokasjon(listOf(Location(county = "VESTFOLD")))).isTrue()
        assertThat(harGyldigLokasjon(listOf(Location(municipal = "FÆRDER")))).isTrue()
        assertThat(harGyldigLokasjon(listOf(Location(country = "SVERIGE")))).isTrue()
    }

    @Test
    fun `harGyldigLokasjon sjekker bare første lokasjon`() {
        assertThat(harGyldigLokasjon(listOf(Location(country = "Norge"), Location(postalCode = "0150")))).isFalse()
        assertThat(harGyldigLokasjon(listOf(Location(postalCode = "0150"), Location(country = "Norge")))).isTrue()
    }

    private fun testProgramMedHendelse(
        hendelse: String,
        klient: ArbeidsplassenRestKlient = ArbeidsplassenRestKlientMock(),
        assertion: TestRapid.RapidInspector.() -> Unit,
    ) {
        val rapid = TestRapid()

        startApp(rapid, klient)

        rapid.sendTestMessage(hendelse)
        rapid.inspektør.assertion()
    }

    private val lokasjonMedFylkeOgKommune =
        """
            [
                {
                    "address": null,
                    "postalCode": null,
                    "county": "VESTFOLD",
                    "municipal": "FÆRDER",
                    "municipalCode": "3911",
                    "city": null,
                    "country": "NORGE",
                    "latitude": null,
                    "longitude": null
                }
            ]
        """.trimIndent()

    private val lokasjonMedPostnummer =
        """
            [
                {
                    "address": "Testveien 1",
                    "postalCode": "0150",
                    "county": null,
                    "municipal": null,
                    "municipalCode": null,
                    "city": "OSLO",
                    "country": "NORGE",
                    "latitude": null,
                    "longitude": null
                }
            ]
        """.trimIndent()

    private val lokasjonMedBareLand = lokasjonMedBareLand("NORGE")

    private fun lokasjonMedBareLand(land: String) =
        """
            [
                {
                    "address": null,
                    "postalCode": null,
                    "county": null,
                    "municipal": null,
                    "municipalCode": null,
                    "city": null,
                    "country": "$land",
                    "latitude": null,
                    "longitude": null
                }
            ]
        """.trimIndent()

    private val rapidHendelse = rapidHendelse()

    private fun rapidHendelse(
        status: String = "ACTIVE",
        locationList: String = lokasjonMedFylkeOgKommune,
    ) =
        """
            {
                "stillingsId": "123e4567-e89b-12d3-a456-426614174000",
                "direktemeldtStilling": {
                    "stillingsId": "123e4567-e89b-12d3-a456-426614174000",
                    "innhold": {
                        "title": "Utvikler (Frontend- og backend)",
                        "administration": {
                            "status": "DONE",
                            "comments": null,
                            "reportee": "Testreporter",
                            "remarks": [],
                            "navIdent": "T123456"
                        },
                        "contactList": [{
                            "name": "Testperson ",
                            "email": "",
                            "phone": "11111111",
                            "role": null,
                            "title": "Tester"
                        }],
                        "privacy": "SHOW_ALL",
                        "source": "DIR",
                        "medium": "DIR",
                        "reference": "123e4567-e89b-12d3-a456-426614174000",
                        "published": "2025-03-20T13:34:41.173316565Z",
                        "employer": {
                            "name": "Testarbeidsgiver AS",
                            "orgnr": "123456789",
                            "parentOrgnr": "987654321",
                            "publicName": "Testarbeidsgiver AS",
                            "orgform": "AS"
                        },
                        "locationList": $locationList,
                        "categoryList": [
                        {
                            "categoryType": "JANZZ",
                            "code": "386027",
                            "description": null,
                            "name": "Utvikler (Frontend- og backend)",
                            "parentId": null
                        },
                        {
                            "categoryType": "ESCO",
                            "code": "http://data.europa.eu/esco/occupation/f2b15a0e-e65a-438a-affb-29b9d50b77d1",
                            "description": null,
                            "name": "programvareutvikler",
                            "parentId": null
                        },
                        {
                            "categoryType": "STYRK08",
                            "code": "2512",
                            "description": null,
                            "name": "Programvareutviklere",
                            "parentId": null
                        }
                        ],
                        "properties": {
                            "extent": "Heltid",
                            "workhours": "[\"Dagtid\"]",
                            "applicationdue": "Snarest",
                            "workday": "[\"Ukedager\"]",
                            "positioncount": "1",
                            "engagementtype": "Fast",
                            "starttime": "08.04.2025",
                            "jobarrangement": "Skift",
                            "adtext": "<p>Jobb som utvikler </p>",
                            "tags": "[\"INKLUDERING__ARBEIDSTID\",\"TILTAK_ELLER_VIRKEMIDDEL__LØNNSTILSKUDD\",\"PRIORITERT_MÅLGRUPPE__UNGE_UNDER_30\"]",
                            "applicationemail": "test@test.no",
                            "searchtags": "[{\"label\":\"Utvikler (Frontend- og backend)\",\"score\":1.0}]",
                            "sector": "Privat"
                        },
                        "publishedByAdmin": "2023-01-01T12:00:00Z",
                        "businessName": "Testbedrift",
                        "firstPublished": true,
                        "deactivatedByExpiry": false,
                        "activationOnPublishingDate": true
                    },
                    "annonsenr": "R123456789",
                    "utløpsdato": "2025-10-15T00:00:00+02:00",
                    "opprettet": "2023-01-01T12:00:00Z",
                    "opprettetAv": "pam-rekrutteringsbistand",
                    "sistEndret": "2023-01-02T12:00:00Z",
                    "sistEndretAv": "pam-rekrutteringsbistand",
                    "status": "$status"
                },
                "@event_name": "publiserEllerAvpubliserTilArbeidsplassen"
            }
            """.trimIndent()

}
