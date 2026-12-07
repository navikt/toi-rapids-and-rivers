package no.nav.arbeidsgiver.toi.arbeidsgiver.notifikasjon

import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import tools.jackson.module.kotlin.jacksonObjectMapper
import io.javalin.Javalin
import no.nav.arbeidsgiver.toi.logging.TeamLogLogger.Companion.teamlog
import no.nav.arbeidsgiver.toi.logging.noClassLogger
import no.nav.arbeidsgiver.toi.logging.opprettRapidHvisJvmIkkeAvslutter
import no.nav.helse.rapids_rivers.RapidApplication

private val log = noClassLogger()
private val teamlog = teamlog(log)
internal val objectMapper = jacksonObjectMapper()

fun startApp(
    notifikasjonKlient: NotifikasjonKlient,
    rapidsConnection: RapidsConnection,
    rapidIsAlive: () -> Boolean
) {
    opprettJavalin(rapidIsAlive)
    NotifikasjonLytter(rapidsConnection, notifikasjonKlient)
    KandidatlisteOpprettetLytter(rapidsConnection, notifikasjonKlient)
    KandidatlisteLukketLytter(rapidsConnection, notifikasjonKlient)
    StillingSlettetLytter(rapidsConnection, notifikasjonKlient)

    rapidsConnection.start()
}

fun opprettJavalin(rapidIsAlive: () -> Boolean, port: Int = 8301): Javalin =
    Javalin.create { config ->
        with(config.routes) {
            get("/isalive") { it.status(if (rapidIsAlive()) 200 else 500) }
            get("/template") { it.html(epostTemplate) }
        }
    }.start(port)

fun main() {
    log.info("Starter app.")
    teamlog.info("Starter app. Dette er ment å logges til Team Logs. Hvis du ser dette i den ordinære apploggen er noe galt, og sensitive data kan havne i feil logg.")

    val env = System.getenv()
    val accessTokenClient = AccessTokenClient(env)
    val notifikasjonKlient = NotifikasjonKlient(
        url = env["NOTIFIKASJON_API_URL"]!!,
        hentAccessToken = accessTokenClient::hentAccessToken
    )

    lateinit var rapidIsAlive: () -> Boolean
    val rapidsConnection = opprettRapidHvisJvmIkkeAvslutter {
        RapidApplication.create(env, configure = { _, kafkaRapid ->
            rapidIsAlive = kafkaRapid::isRunning
        })
    } ?: return

    startApp(notifikasjonKlient, rapidsConnection, rapidIsAlive)
}
