package no.nav.arbeidsgiver.toi.evaluertdatalogger

import no.nav.arbeidsgiver.toi.logging.opprettRapidHvisJvmIkkeAvslutter
import no.nav.helse.rapids_rivers.RapidApplication

fun main() {
    (opprettRapidHvisJvmIkkeAvslutter { RapidApplication.create(System.getenv()) } ?: return).also { rapidsConnection ->
        EvaluertDataLytter(rapidsConnection)
    }.start()
}
