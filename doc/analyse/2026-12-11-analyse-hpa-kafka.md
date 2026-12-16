# HPA og Kafka-last i rapids-appene

Analyse av hvordan HPA skalerer rapids-appene i `prod-gcp`, sett opp mot trafikken på `toi.rapid-1`. Tallene gjelder 4.–11. desember 2026 og er hentet fra Mimir. Stabiliseringsvinduet ble innført i PR [#279](https://github.com/navikt/toi-rapids-and-rivers/pull/279), og effekten er målt i «Resultat etter endringen».

## Kort fortalt

HPA skalerer de største rapids-appene opp 120–190 ganger i uka, men det ser ikke ut til at kapasiteten trengs. Apper som er låst til én replika, holder like godt følge med rapiden og har lavere lag. Skaleringen skyldes at terskelen er satt for lavt: 50 % av en CPU-request på 100m, altså 50m. Det gir mange JVM-oppstarter og rebalanseringer av consumer-gruppene, uten målbar gevinst.

Etter at vinduet på 300 s kom i prod 11. desember, skalerte appene opp 3 ganger på to hverdager med nesten lik trafikk, mot 953 ganger uka før. CPU gikk ned fra 76 til 15 kjernetimer, og lag holdt seg lavt.

## Oppsett før endringen

- Før PR #279 hadde ingen av rapids-appene `replicas.scalingStrategy`. Nais brukte da standardregelen: HPA skalerer opp når CPU-bruken går over 50 % av request.
- `toi.rapid-1` har 6 partisjoner. Flere enn 6 consumere i samme gruppe får ingen partisjoner.

| `max` i prod | Apper |
|---|---|
| 6 | toi-identmapper, toi-sammenstille-kandidat, toi-geografi, toi-hull-i-cv, toi-kandidat-indekser, toi-ontologitjeneste, toi-siste-oppfolgingsperiode-pond, toi-synlighetsmotor (min 2), toi-arbeidsgiver-notifikasjon (min 2) |
| 5 | toi-livshendelse (min 2) |
| 1 | De øvrige 11 rapids-appene |

## Trafikk på `toi.rapid-1`

I snitt kommer det 3,6 meldinger i sekundet, rundt 300 000 i døgnet. Trafikken kommer i korte trafikktopper:

| Vindu | 99. persentil | Høyeste |
|---|---|---|
| 1 minutt | 915 meldinger | 12 137 meldinger |
| 5 minutter | 5 250 | 36 417 |
| 1 time | 49 497 | 106 150 |

Den største toppen tilsvarer rundt 200 meldinger i sekundet, 60 ganger snittet.

## Lag per consumer-gruppe

Lag er summert over alle partisjoner. Kolonnen «over 1 000» viser hvor stor andel av tiden lagen var over 1 000 meldinger.

| Consumer-gruppe | Median | 99. persentil | Høyeste | Over 1 000 | 99. persentil i sekunder |
|---|---|---|---|---|---|
| toi-arbeidsgiver-notifikasjon-rapid-1 | 0 | 54 | 2 187 919¹ | 0,30 % | 59 |
| toi-arbeidssoekeropplysninger-rapidconsumer-1 | 0 | 0 | 10 866 | 0,03 % | 0 |
| toi-kandidat-indekser-rapidconsumer-1 | 0 | 29 | 4 792 | 0,03 % | 51 |
| toi-synlighetsmotor-rapidconsumer-4 | 0 | 0 | 2 587 | 0,01 % | 0 |
| toi-oppfølgingsinformasjon-rapidconsumer-4 | 0 | 0 | 2 395 | 0,12 % | 0 |
| toi-sammenstille-kandidat-rapidconsumer-1 | 0 | 16 | 2 366 | 0,01 % | 21 |
| toi-livshendelse-rapidconsumer-1 | 0 | 10 | 1 629 | 0,01 % | 23 |
| toi-identmapper-rapidconsumer-4 | 0 | 39 | 1 161 | 0,04 % | 42 |
| toi-ontologitjeneste-rapidconsumer-1 | 0 | 52 | 869 | 0 % | 69 |
| toi-geografi-rapidconsumer-1 | 0 | 45 | 830 | 0 % | 57 |
| toi-siste-oppfolgingsperiode-pond-rapidconsumer-1 | 0 | 25 | 568 | 0 % | 47 |
| toi-hull-i-cv-rapidconsumer-1 | 0 | 31 | 345 | 0 % | 45 |
| toi-helseapp-rapidconsumer-1 | 0 | 0 | 618 | 0 % | 0 |
| De øvrige appene med `max` 1 | 0 | 0 | 183–568 | 0 % | 0 |

¹ 8. desember kl. 12:29–12:39 norsk tid. Det ser ut som en reset eller replay av consumer-gruppen, ikke som vanlig trafikk.

Appene med `max` 1 har lavere lag enn appene som skalerer. `toi-helseapp` har én replika og tok unna toppen på 12 137 meldinger i minuttet med høyst 618 meldinger i lag.

## CPU og skalering per app

«Over terskel» er andelen av tiden der snittet per pod lå over 50 % av request, altså HPA-terskelen. Tallene bruker 5-minuttersoppløsning, så korte topper kommer ikke med.

| App | Request | CPU snitt | CPU p95 | Over terskel | Tid med flere enn 1 replika | Replikaer i snitt | Oppskaleringer per uke |
|---|---|---|---|---|---|---|---|
| toi-ontologitjeneste | 100m | 109m | 713m | 11 % | 39 % | 2,2 | 190 |
| toi-geografi | 100m | 102m | 591m | 11 % | 38 % | 2,1 | 186 |
| toi-siste-oppfolgingsperiode-pond | 100m | 126m | 769m | 11 % | 41 % | 2,0 | 176 |
| toi-kandidat-indekser | 100m | 98m | 557m | 10 % | 42 % | 2,1 | 174 |
| toi-hull-i-cv | 100m | 89m | 538m | 10 % | 34 % | 1,9 | 161 |
| toi-arbeidsgiver-notifikasjon | 100m | 85m | 538m | 8 % | 100 % (min 2) | 2,4 | 139 |
| toi-identmapper | 100m | 72m | 414m | 8 % | 20 % | 1,5 | 133 |
| toi-sammenstille-kandidat | 100m | 86m | 474m | 8 % | 24 % | 1,6 | 121 |
| toi-livshendelse | 200m | 188m | 554m | 6 % | 100 % (min 2) | 2,7 | 111 |
| toi-synlighetsmotor | 100m | 59m | 168m | 4 % | 100 % (min 2) | 2,2 | 58 |
| Appene med `max` 1 | 25–100m | 17–25m | 19–51m | – | 0 % | 1,0 | 0 |

- Rundt 25 oppskaleringer i døgnet per app betyr like mange JVM-oppstarter, som hver bruker opptil 1,6 kjerner, og like mange rebalanseringer av consumer-gruppen.
- Alle appene leser de samme meldingene, så de skalerer samtidig. Det øker presset på nodene, slik som under nedetiden 10. desember.
- HPA meldte `SCALING_FAILED` 75 ganger 10. desember fra kl. 17:31 norsk tid, fordi den ikke fikk lest metrikker.

## Anslag: hvor lang tid én pod bruker på en trafikktopp

CPU per melding er regnet som snittforbruk minus 17m i tomgang, delt på 3,56 meldinger i sekundet. Anslaget antar at podden får 1,5 kjerner og at arbeidet er CPU-bundet.

| App | CPU per melding | Typisk trafikktopp (5 250 meldinger på 5 min) | Største trafikktopp (36 417) |
|---|---|---|---|
| toi-livshendelse | 48 ms | ca. 3 min | ca. 19 min |
| toi-siste-oppfolgingsperiode-pond | 31 ms | ca. 2 min | ca. 12 min |
| toi-ontologitjeneste | 26 ms | ca. 1,5 min | ca. 10 min |
| toi-geografi, toi-kandidat-indekser, toi-hull-i-cv, toi-sammenstille-kandidat, toi-arbeidsgiver-notifikasjon | 19–24 ms | ca. 1–1,5 min | ca. 8–10 min |
| toi-identmapper | 15 ms | ca. 1 min | ca. 6 min |
| toi-synlighetsmotor | 12 ms | ca. 40 s | ca. 5 min |

Venter appene på database, Elasticsearch eller HTTP-kall, hjelper flere podder mindre enn tabellen tilsier.

## Alternativer

1. **Senk `max` til 1–2**, eller sett `min` lik `max`, for apper der det er greit at en trafikktopp tar noen minutter. Det er det enkleste tiltaket.
2. **Hev CPU-terskelen** med `replicas.scalingStrategy.cpu.thresholdPercentage`, for eksempel til 200–300 %. Da skalerer HPA bare ved vedvarende høy last. Tiltaket kan kombineres med høyere CPU-request, som også gir raskere oppstart.
3. **Skaler på Kafka-lag** med `replicas.scalingStrategy.kafka` (`topic`, `consumerGroup`, `threshold`). Da styrer lagen skaleringen, ikke CPU. Er både `cpu` og `kafka` satt, skalerer HPA når én av tersklene overskrides. Er bare `kafka` satt, får HPA ingen CPU-regel. Det er verifisert i koden til Naiserator.
4. **Lag en egen HPA** med `replicas.disableAutoScaling: true`. Da kan dere styre hvor raskt den skalerer, med `behavior.scaleUp.stabilizationWindowSeconds` og egne policies. Det gir mest kontroll, men er mer å vedlikeholde.
5. **Sett et stabiliseringsvindu for oppskalering** med `replicas.scalingStrategy.scaleUpStabilizationWindowSeconds` (standard 0 s). HPA skalerer da bare opp når CPU har ligget over terskelen gjennom hele vinduet, så korte topper gir ikke nye podder. Vinduet utsetter bare beslutningen: når HPA først skalerer, går det like raskt som før. Se «Stabiliseringsvindu for oppskalering».

Når `replicas.scalingStrategy` er satt, legger Naiserator bare til CPU-regelen hvis `scalingStrategy.cpu` finnes. Den utfasede `cpuThresholdPercentage` blir da ignorert. Setter man bare `scaleUpStabilizationWindowSeconds`, får HPA ingen metrikker. Sett derfor alltid `cpu.thresholdPercentage` sammen med vinduet.

Kilde: [Nais: Automatic scaling](https://doc.nais.io/workloads/application/reference/automatic-scaling/), [Nais: Application spec](https://doc.nais.io/workloads/application/reference/spec/), [Naiserator: horizontalpodautoscaler.go](https://github.com/nais/naiserator/blob/master/pkg/resourcecreator/horizontalpodautoscaler/horizontalpodautoscaler.go)

### Forslag

- Sett `max` til 1–2 for apper der noen minutters forsinkelse er akseptabelt. Tallene tilsier at det gjelder de fleste.
- Sett `scaleUpStabilizationWindowSeconds: 300` for apper som fortsatt skal kunne skalere. Da gir korte topper ikke nye podder, mens vedvarende last skalerer etter fem minutter. Se «Stabiliseringsvindu for oppskalering».
- For apper der forsinkelse merkes for brukerne, bruk lag-basert skalering med en terskel på noen tusen meldinger, og hev CPU-terskelen.
- Bruk samme oppsett i alle rapids-appene, siden de skalerer på samme trafikk.

Endringen gjelder prod-konfigurasjon og krever menneskelig review før merge.

## Stabiliseringsvindu for oppskalering

Vi målte hvor lenge CPU per pod ligger over HPA-terskelen i de 10 appene med HPA, 7 døgn i prod, med 30 sekunders oppløsning. HPA skalerer opp når snittet overstiger 55 % av request (50 % terskel pluss 10 % toleranse).

Varighet over terskelen:

| | Faktisk snitt per pod | Total CPU fordelt på min-podder |
|---|---|---|
| Antall perioder | 2 221 | 3 805 |
| Median | 90 s | 60–90 s |
| p75 | 120 s | 3–6 min |
| p90 | 210 s | 6–16 min |

Første kolonne er for lav, fordi oppskaleringen kutter perioden. Andre kolonne er for høy, fordi den tar med oppstarts-CPU fra de ekstra poddene. Den reelle varigheten ligger mellom.

Perioder som fortsatt ville utløst oppskalering (øvre grense, 7 døgn, alle 10 apper):

| Vindu | Perioder | Reduksjon |
|---|---|---|
| 0 s (i dag) | 3 805 | – |
| 120 s | 1 564 | ca. 60 % |
| 180 s | 1 169 | ca. 70 % |
| 300 s | 862 | ca. 77 % |
| 600 s | 545 | ca. 86 % |

Anbefaling:

- Sett `scaleUpStabilizationWindowSeconds: 300`, minst 180. Det filtrerer bort de fleste toppene, som varer et par minutter.
- Reell reduksjon er trolig større enn tabellen viser, siden oppstarts-CPU fra nye podder ikke kommer når HPA ikke skalerer.
- Vedvarende last skalerer fortsatt, bare fem minutter senere. Det tåler Kafka-konsumentene, siden median lag er 0 og én pod tar unna en typisk topp på noen minutter.
- 600 s eller mer gjør at reell overlast venter for lenge.
- Kombiner med lavere `max` (2–3) for appene som har 6.
- Branchen `hpa-stabiliseringsvindu` setter dette i `nais.yaml` for de 10 appene med HPA:

  ```yaml
      scalingStrategy:
        cpu:
          thresholdPercentage: 50
        scaleUpStabilizationWindowSeconds: 300
  ```

  `thresholdPercentage: 50` er samme terskel som i dag. `nais validate` godtar alle 10 manifestene i dev og prod. I dev er `min` lik `max`, så Nais lager ingen HPA der, og endringen virker bare i prod.
- Endre én ting om gangen. En simulering med CPU-terskel 75 % i tillegg til vinduet ga 657 perioder mot 862 med vinduet alene, og 3 750 mot 3 805 uten vindu. Terskelen gir lite, fordi toppene går langt over begge tersklene. Mål effekten av vinduet i en uke før terskelen eventuelt endres.

### toi-livshendelse

- Appen har min 2, max 5 og CPU-request 200m, ikke max 1.
- Fra 9. desember kl. 10 til 10. desember kl. 02 lå den på 3–5 podder med rundt 40 % CPU per pod. Total CPU var 0,22–0,44 kjerner, omtrent dobbelt så mye som ellers i uka. Den 15,8 timer lange perioden i målingen er derfor ikke én lang topp: målingen fordeler total CPU på min-podder, mens HPA så rundt 40 % per pod. Med tre podder ville snittet passert terskelen, så HPA ble stående på fire.
- Lag var 0 for begge consumer-gruppene (`pdl.leesah-v1` og `toi.rapid-1`). Trafikken på leesah var lav (0,1–0,4 meldinger i sekundet) og på rapid normal. Økningen skyldtes altså ikke mer trafikk.
- Appen hadde rundt 200 restarts på 7 døgn, 1–8 per pod fordelt på 7 ReplicaSets, alle med `last_terminated_reason=Error`. Poddene som ble deployet med startup-proben i PR [#278](https://github.com/navikt/toi-rapids-and-rivers/pull/278) har 0 restarts så langt (få timer data).
- Vurdering: restartene ga gjentatt oppstarts-CPU og løftet CPU-bruken mens trafikken var normal. Mønsteret ligner problemet startup-proben løser, men årsaken til hver restart er ikke verifisert. Følg med på restarts og CPU de neste dagene. Et stabiliseringsvindu hjelper ikke her, fordi lasten var vedvarende.

## Resultat etter endringen

`scaleUpStabilizationWindowSeconds: 300` kom i prod 11. desember kl. 16:54 med PR [#279](https://github.com/navikt/toi-rapids-and-rivers/pull/279). Ingen manifester er endret etter det. Tallene gjelder de 10 appene med HPA, sammenlignet med samme ukedager og klokkeslett uka før.

Mandag 14. desember kl. 08:15–09:45 var det problemer i prod-clusteret. Nais' trace-lagring (`tempo-ingester`) brukte opp minnet på flere noder, og nodene ble `NotReady`. Podder på disse nodene ble flyttet eller startet på nytt, også flere av appene våre. Appene våre var stabile igjen rundt kl. 09:45. Periodene er valgt slik at cluster-problemene er holdt utenfor:

- Helg: fredag kl. 17:30 til mandag kl. 07:00.
- Hverdager: mandag kl. 10:00 til onsdag kl. 12:00.

| | Helg før | Helg etter | Hverdager før | Hverdager etter |
|---|---|---|---|---|
| Meldinger på `toi.rapid-1` | 231 000 | 184 000 | 1 002 000 | 961 000 |
| Oppskaleringer | 298 | 0 | 953 | 3 |
| Ekstra pod-timer over `min` | 121 | 0 | 607 | 4 |
| CPU, kjernetimer | 26 | 10 | 76 | 15 |
| Restarts | 589 | 9 | 942 | 14 |
| Maks podder per app | 5–6 | `min` | 5–6 | 1–2 |

Trafikken var 20 % lavere i helgen etter og 4 % lavere på hverdagene etter. Det forklarer ikke at oppskaleringene nesten forsvant.

Alle appene lå på `min` gjennom helgen etter endringen. De tre oppskaleringene på hverdagene var mandag, og ingen gikk over 2 podder:

- `toi-geografi` lå på 2 podder allerede kl. 10:00, etter at HPA skalerte den opp under cluster-problemene.
- `toi-ontologitjeneste` og `toi-siste-oppfolgingsperiode-pond` skalerte opp kl. 13:40 og var tilbake på 1 pod innen kl. 15:40.

Lag etter endringen:

- p99 er 0 for alle appene i begge periodene. Uka før var p99 på hverdagene 11–100 meldinger.
- På hverdagene var høyeste topp 7 474 meldinger i `toi-kandidat-indekser` tirsdag kl. 00:09. Den var under 300 igjen kl. 00:20, uten oppskalering. `toi-sammenstille-kandidat` hadde en topp på 4 669 kl. 03:04. Begge toppene kom fra batchtrafikk om natta.
- Uka før var høyeste topp på hverdagene 4 792 meldinger, også i `toi-kandidat-indekser`.
- Summert over appene lå lag over 500 i 14 minutter på hverdagene etter, mot 16 minutter uka før.
- I helgen var høyeste lag 1 726 meldinger i `toi-identmapper`, og den lå over 500 i ett minutt. Uka før var høyeste 2 366, i `toi-sammenstille-kandidat`.
- Eldste melding ventet maks 200 s, det samme som uka før.
- `toi-arbeidsgiver-notifikasjon` er holdt utenfor lagtallene for hverdagene før. Tirsdag 8. desember kl. 12:11–12:40 hadde den lag på 2,2 millioner meldinger, og eldste melding var 3,7 døgn gammel. Det har ikke noe med HPA å gjøre.

Restarts:

- 12 av de 14 på hverdagene var i `toi-livshendelse`, tirsdag ettermiddag. Det er samme kjente feil som før.
- Nedgangen i restarts skyldes også startup-proben i PR [#278](https://github.com/navikt/toi-rapids-and-rivers/pull/278), som kom samme dag. Periodene før er fra før begge endringene.

Vurdering: vinduet fjerner nesten all kortvarig oppskalering, og lag øker ikke. CPU-terskelen trenger ikke endres nå.

## Forbehold og metode

- Kafka-metrikkene (`kafka_consumergroup_group_*` fra klag-exporter) inneholder både dev og prod. Tallene er filtrert på `k8s_cluster_name="prod"`.
- Offset- og lag-seriene får nye labels når podder byttes (`consumer_id`, `client_id`). Tallene er derfor aggregert per partisjon med `max by (group, partition)` før summering. `rate()` på offset gir feil tall.
- Flere apper har gamle consumer-grupper i tillegg til den aktive, for eksempel `toi-identmapper-rapidconsumer-5` og `toi-kvp-rapidconsumer-3`. Bare grupper med gjennomstrømning er tatt med.
- `kube_deployment_spec_replicas` har flere serier per deployment og er aggregert med `max by (deployment)`.
- CPU og replikaer er regnet med subquery og 5 minutters steg. Lag er regnet med 1 minutts steg.
- Varigheten over terskelen er regnet fra `rate(container_cpu_usage_seconds_total[1m])` med 30 sekunders steg. HPA leser CPU fra metrics-server med et annet vindu, så enkelte perioder kan telles annerledes.
- Resultatene etter endringen sammenligner like ukedager og klokkeslett. Helgen slutter mandag kl. 07:00 og hverdagene starter mandag kl. 10:00, slik at cluster-problemene mandag kl. 08:15–09:45 ikke er med. Oppskaleringer er talt som minutter der ønsket antall replikaer økte.
