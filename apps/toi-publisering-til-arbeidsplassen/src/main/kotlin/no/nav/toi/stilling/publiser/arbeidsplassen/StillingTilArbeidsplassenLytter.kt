package no.nav.toi.stilling.publiser.arbeidsplassen

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.micrometer.core.instrument.MeterRegistry
import no.nav.toi.stilling.publiser.arbeidsplassen.dto.Location
import no.nav.toi.stilling.publiser.arbeidsplassen.dto.RapidHendelse

class StillingTilArbeidsplassenLytter(
    rapidsConnection: RapidsConnection,
    private val arbeidsplassenRestKlient: ArbeidsplassenRestKlient,
) : River.PacketListener  {
    init {
        River(rapidsConnection).apply {
            precondition {
                it.requireKey("direktemeldtStilling")
                it.requireKey("stillingsId")
                it.requireValue("@event_name", "publiserEllerAvpubliserTilArbeidsplassen")
                it.forbid("stilling") // Ikke les meldingen på nytt etter at den har vært innom stillingPopulator
            }
        }.register(this)
    }

    override fun onPacket(
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry
    ) {
        log.info("Mottok stilling ${packet.toJson()}")
        val stilling = RapidHendelse.fraJson(packet).direktemeldtStilling
        log.info("Mottok stilling med stillingsId ${stilling.stillingsId} status: ${stilling.status} privacy: ${stilling.innhold.privacy}")
        val arbeidsplassenStilling = konverterTilArbeidsplassenStilling(stilling)
        if (stilling.status.uppercase() == "ACTIVE" && stilling.innhold.privacy == "SHOW_ALL") {
            if (!harGyldigLokasjon(arbeidsplassenStilling.locationList)) {
                log.error("Publiserer ikke stilling ${stilling.stillingsId} til Arbeidsplassen: første lokasjon mangler postnummer, fylke og kommune og er ikke i utlandet")
                return
            }
            arbeidsplassenRestKlient.publiserStilling(arbeidsplassenStilling)
        } else {
            arbeidsplassenRestKlient.avpubliserStilling(arbeidsplassenStilling)
        }
    }
}

/**
 * Speiler valideringen i navikt/pam-import-api (`TransferLogService.validate`): bare første lokasjon
 * sjekkes, og den må ha postnummer, fylke eller kommune, eller ha et utenlandsk land.
 */
internal fun harGyldigLokasjon(locationList: List<Location>): Boolean {
    val første = locationList.firstOrNull() ?: return false
    val land = første.country
    val erUtland = !land.isNullOrBlank() && land.uppercase() !in listOf("NORGE", "NOREG", "NORWAY", "NO")
    return !første.postalCode.isNullOrBlank() ||
        !første.county.isNullOrBlank() ||
        !første.municipal.isNullOrBlank() ||
        erUtland
}
