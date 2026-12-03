package no.nav.toi.stilling.publiser.arbeidsplassen

import no.nav.toi.stilling.publiser.arbeidsplassen.dto.ArbeidsplassenStilling

class ArbeidsplassenRestKlientMock: ArbeidsplassenRestKlient {
    val publiserteStillinger = mutableListOf<ArbeidsplassenStilling>()
    val avpubliserteStillinger = mutableListOf<ArbeidsplassenStilling>()

    override fun publiserStilling(stilling: ArbeidsplassenStilling) {
        println("Publiserer stilling til Arbeidsplassen: $stilling")
        publiserteStillinger.add(stilling)
    }
    override fun avpubliserStilling(stilling: ArbeidsplassenStilling) {
        println("Avpubliserer stilling fra Arbeidsplassen: $stilling")
        avpubliserteStillinger.add(stilling)
    }
}
