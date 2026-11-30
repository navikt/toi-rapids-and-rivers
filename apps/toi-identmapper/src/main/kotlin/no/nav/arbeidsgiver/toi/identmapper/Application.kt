package no.nav.arbeidsgiver.toi.identmapper

import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import no.nav.arbeidsgiver.toi.logging.opprettRapidHvisJvmIkkeAvslutter
import no.nav.helse.rapids_rivers.RapidApplication
import javax.sql.DataSource

private val env = System.getenv()

fun main() {
    startApp(
        env["PDL_URL"]!!,
        env["NAIS_CLUSTER_NAME"]!!,
        hentDatabasekonfigurasjon(env),
        rapidsConnection() ?: return
    )
}

fun startApp(
    pdlUrl: String,
    cluster: String,
    dataSource: DataSource,
    rapidsConnection: RapidsConnection
) {
    configureAvroSecurityWhitelist()
    rapidsConnection.also {
        val accessTokenClient = AccessTokenClient(env)

        val pdlKlient = PdlKlient(pdlUrl, accessTokenClient)
        val repository = IdentRepository(dataSource)
        val identCache = IdentCache(
            repository,
            cluster == "dev-gcp",
            pdlKlient::hentAktørId,
            pdlKlient::hentFødselsnummer,
        )

        rapidsConnection.register(object: RapidsConnection.StatusListener {
            override fun onStartup(rapidsConnection: RapidsConnection) {
                repository.kjørFlywayMigreringer()
            }
        })

        listOf("fnr", "fodselsnr", "fodselsnummer").forEach { fnrKey ->
            AktørIdPopulator(fnrKey, rapidsConnection, cluster, identCache::hentAktørId)
        }

        FødselsnummerBehovLytter(
            rapidsConnection = rapidsConnection,
            cluster = cluster,
            hentFødselsnummer = identCache::hentFødselsnummer,
        )

        FødselsnummerlisteBehovLytter(
            rapidsConnection = rapidsConnection,
            cluster = cluster,
            hentFødselsnummer = identCache::hentFødselsnummer,
        )
    }.start()
}

fun rapidsConnection() = opprettRapidHvisJvmIkkeAvslutter { RapidApplication.create(System.getenv()) }

internal fun configureAvroSecurityWhitelist() {
    System.setProperty("org.apache.avro.SERIALIZABLE_PACKAGES", "no.nav.person.pdl.aktor.v2")
}