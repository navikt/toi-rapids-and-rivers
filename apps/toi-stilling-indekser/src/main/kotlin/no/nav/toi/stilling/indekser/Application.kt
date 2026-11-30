package no.nav.toi.stilling.indekser

import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import no.nav.arbeidsgiver.toi.logging.opprettRapidHvisJvmIkkeAvslutter
import no.nav.helse.rapids_rivers.RapidApplication
import no.nav.pam.stilling.ext.avro.Ad
import no.nav.toi.stilling.indekser.eksternLytter.EksternStillingLytter
import no.nav.toi.stilling.indekser.eksternLytter.consumerConfig
import no.nav.toi.stilling.indekser.kandidatlisteInfo.KandidatlisteInfoLytter
import no.nav.toi.stilling.indekser.stillingsinfo.StillingsinfoClient
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.http.HttpClient
import kotlin.concurrent.thread

private val log = noClassLogger()

lateinit var rapidIsAlive: () -> Boolean

fun main() {
    val env = System.getenv()
    log.info("Starter app.")

    startApp(rapidsConnection(env) ?: return, env)
}

fun Map<String, String>.variable(felt: String) = this[felt] ?: error("$felt er ikke angitt")

fun startApp(rapidsConnection: RapidsConnection, env: MutableMap<String, String>) {
    configureAvroSecurityWhitelist()

    val objectMapper = JacksonConfig.objectMapper

    val httpClient: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.ALWAYS)
        .version(HttpClient.Version.HTTP_1_1)
        .build()

    val openSearchClient = OpenSearchConfig(env, objectMapper).openSearchClient()
    val indexClient = IndexClient(openSearchClient)
    val accessTokenClient = AccessTokenClient(env, httpClient, objectMapper)
    val stillingApiClient = StillingApiClient(env, httpClient, accessTokenClient)
    val openSearchService = OpenSearchService(indexClient, env)
    val stillingsinfoClient = StillingsinfoClient(env, httpClient, accessTokenClient, objectMapper)

    val reindekserEnabled = env.variable("REINDEKSER_ENABLED").toBooleanStrict()
    val reindekserIndeks = env.variable("REINDEKSER_INDEKS")

    val indeks = openSearchService.hentNyesteIndeks()

    try {
        rapidsConnection.also { rapid ->
            if(reindekserEnabled && !openSearchService.finnesIndeks(reindekserIndeks)) {
                //opprett indeks og trigg reindeksering
                openSearchService.opprettReindekserIndeks()
                stillingApiClient.triggSendingAvStillingerPåRapid()
            } else {
                if(openSearchService.opprettIndeks()) {
                    stillingApiClient.triggSendingAvStillingerPåRapid() // Initiell last
                }
            }

            if(indeks != openSearchService.hentGjeldendeIndeks()) {
                log.info("Skal bytte alias til å peke på indeks $indeks")
                openSearchService.byttTilNyIndeks()
            }

            if (reindekserEnabled && reindekserIndeks != indeks) {
                log.info("Reindeksering av alle stillinger starter på indeks $reindekserIndeks")
                val kafkaConsumer = KafkaConsumer<String, Ad>(consumerConfig(reindekserIndeks, env))
                val reindekserStillingConsumer = EksternStillingLytter(kafkaConsumer, openSearchService, stillingsinfoClient, rapidsConnection)

                val versjonTilGammelConsumer = openSearchService.hentGjeldendeIndeksversjon() ?: kanIkkeStarteReindeksering()
                val gammelKafkaConsumer = KafkaConsumer<String, Ad>(consumerConfig(versjonTilGammelConsumer, env))
                val gammelStillingConsumer = EksternStillingLytter(gammelKafkaConsumer, openSearchService, stillingsinfoClient, rapidsConnection)

                // Startet lytting på reindekseringsmeldinger fra rapid og les ekstern-topic fra start
                thread(name = "reindekserStillingConsumer") {
                    Thread.currentThread().setUncaughtExceptionHandler(::uncaughtExceptionHandler)
                    reindekserStillingConsumer.start(reindekserIndeks)
                }
                ReindekserStillingLytter(rapid, openSearchService, reindekserIndeks)

                // opprettholder at oppdateringer blir indeksert i den gamle indeksen fra rapid og ekstern-topic
                thread(name = "gammelStillingConsumer") {
                    Thread.currentThread().setUncaughtExceptionHandler(::uncaughtExceptionHandler)
                    gammelStillingConsumer.start(indeks)
                }
                IndekserStillingLytter(rapidsConnection = rapid, openSearchService = openSearchService, indeks = indeks)
                IndekserStillingsinfoLytter(rapidsConnection = rapid, openSearchService = openSearchService, indeks = indeks)
                KandidatlisteInfoLytter(
                    rapidsConnection = rapid,
                    openSearchService = openSearchService,
                    indeks = indeks
                )

                // passer på at oppdateringer på kandidatlisteInfo og Stillingsinfo blir oppdatert i den nye indeksen
                IndekserStillingsinfoLytter(rapidsConnection = rapid, openSearchService = openSearchService, indeks = reindekserIndeks)
                KandidatlisteInfoLytter(
                    rapidsConnection = rapid,
                    openSearchService = openSearchService,
                    indeks = reindekserIndeks
                )
            } else {
                // Initiell indeksering av stillinger, samt kontinuerlig lesing av oppdateringer på rapid og ekstern-topic
                log.info("Starter indeksering av stillinger på indeks $indeks")
                val versjonTilStillingConsumer = openSearchService.hentVersjonFraNaisConfig()
                val kafkaConsumer = KafkaConsumer<String, Ad>(consumerConfig(versjonTilStillingConsumer, env))
                val stillingConsumer = EksternStillingLytter(kafkaConsumer, openSearchService, stillingsinfoClient, rapidsConnection)

                IndekserStillingLytter(rapidsConnection = rapid, openSearchService = openSearchService, indeks = indeks)
                IndekserStillingsinfoLytter(rapidsConnection = rapid, openSearchService = openSearchService, indeks = indeks)
                KandidatlisteInfoLytter(
                    rapidsConnection = rapid,
                    openSearchService = openSearchService,
                    indeks = indeks
                )

                thread(name = "indekserStillingConsumer" ) {
                    Thread.currentThread().setUncaughtExceptionHandler(::uncaughtExceptionHandler)
                    stillingConsumer.start(indeks)
                }
            }
        }.start()
    } catch (t: Throwable) {
        LoggerFactory.getLogger("Applikasjon").error("Rapid-applikasjonen krasjet: ${t.message}", t)
    }
}

private fun uncaughtExceptionHandler(thread: Thread, err: Throwable) {
    log.error("Det skjedde en feil i tråden ${thread.name}: ${err.message}. Appen skal stoppe", err)
    Liveness.kill("Det skjedde en feil i tråden ${thread.name}: ${err.message}", err)
}

fun rapidsConnection(env: MutableMap<String, String>): RapidsConnection? {
    return opprettRapidHvisJvmIkkeAvslutter {
        RapidApplication.create(
                env = env,
                builder = {
                    withKtorModule {
                        configureRouting()
                    }
                },
            configure = { _, kafkarapid -> rapidIsAlive = kafkarapid::isRunning }
        )
    }
}


fun kanIkkeStarteReindeksering(): Nothing {
    throw Exception("Kan ikke starte reindeksering uten noen alias som peker på indeks")
}

val Any.log: Logger
    get() = LoggerFactory.getLogger(this::class.java)

/**
 * Convenience for å slippe å skrive eksplistt navn på Logger når Logger opprettes. Ment å tilsvare Java-måten, hvor
 * Loggernavnet pleier å være pakkenavn+klassenavn på den loggende koden.
 * Brukes til å logging fra Kotlin-kode hvor vi ikke er inne i en klasse, typisk i en "top level function".
 * Kalles fra den filen du ønsker å logg i slik:
 *```
 * import no.nav.yada.no.nav.toi.noClassLogger
 * private val no.nav.toi.log: Logger = no.nav.toi.noClassLogger()
 * fun myTopLevelFunction() {
 *      no.nav.toi.log.info("yada yada yada")
 *      ...
 * }
 *```
 *
 *@return En Logger hvor navnet er sammensatt av pakkenavnet og filnavnet til den kallende koden
 */
fun noClassLogger(): Logger {
    val callerClassName = Throwable().stackTrace[1].className
    return LoggerFactory.getLogger(callerClassName)
}

internal fun configureAvroSecurityWhitelist() {
    System.setProperty("org.apache.avro.SERIALIZABLE_PACKAGES", "no.nav.pam.stilling.ext.avro")
}