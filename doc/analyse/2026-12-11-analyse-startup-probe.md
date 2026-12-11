# Startup-probe for rapids-appene etter nedetid i toi-identmapper

Analyse av nedetiden i `toi-identmapper` i `prod-gcp` 10. desember 2026, og endringen som ble merget i [navikt/toi-rapids-and-rivers#278](https://github.com/navikt/toi-rapids-and-rivers/pull/278).

## Kort fortalt

`toi-identmapper` hadde 0 tilgjengelige replikaer i 28 minutter, fra 20:17:30 til 20:45:30 norsk tid. Podden ble flyttet til en ny og overbelastet node. Der startet JVM-en så sakte at liveness-proben drepte containeren før appen rakk å svare. Appen havnet i CrashLoopBackOff.

Vi la til en startup-probe i 21 rapids-apper. Den gir appen 150 sekunder på å starte før Kubernetes restarter containeren. Vanlig oppstart oppdages like raskt som før.

## Hva som skjedde 10. desember

Tidene er norsk tid (UTC+1).

| Tid | Hendelse |
|---|---|
| 20:15:54 | GKE oppretter ny node, `…spm8`. |
| 20:16:57 | Podden `846875dfb4-27ctl` på node `…rmld` får SIGTERM. Noden blir cordonet kl. 20:18 og er borte kl. 20:25. |
| 20:16:57 | Erstatningspodden `dz7cc` havner på den nye noden. Noden får 91 podder og bruker 10–13 av 16 kjerner. |
| 20:22:48 | Første JVM-start i `dz7cc`, seks minutter etter at podden ble opprettet. Trolig måtte imaget lastes ned til den nye noden. |
| 20:22:50 | Første liveness-feil, to sekunder etter at JVM-en startet. |
| 20:22–20:44 | 11 restarts med `last_terminated_reason=Error`. 34 liveness-feil, 53 readiness-feil og til slutt `CRASH_LOOP`. |
| 20:44:37 | Appen starter og bruker 1,66 kjerner. HPA skalerer til 6 replikaer. |
| 20:45:30 | Appen har tilgjengelige replikaer igjen. |

Samtidig restartet `toi-synlighetsmotor`, `toi-geografi`, `toi-kandidat-indekser` og `rekrutteringsbistand-kandidatvarsel-api` 7–11 ganger hver.

### Rotårsak

- Liveness-proben hadde ingen `initialDelay` og begynte å sjekke med en gang containeren startet.
- JVM-en med otel-javaagenten trenger mye CPU ved oppstart. CPU-request var 100m, og på den overbelastede noden fikk containeren bare 200–700m.
- Liveness-proben drepte containeren omtrent hvert 40. sekund, før appen svarte. Ventetiden mellom restartene økte for hvert forsøk.
- Minnebruken lå på 16–30 % av limit, så det var ikke OOM.
- HPA kunne ikke hjelpe. Den fikk ingen metrikker så lenge ingen pod var klar, og meldte `SCALING_FAILED` 75 ganger.

### Datakilder

- Mimir: `kube_deployment_status_replicas_available`, `kube_pod_container_status_restarts_total`, `kube_pod_container_status_last_terminated_reason`, CPU- og minnebruk per container, og nodemetrikker.
- Loki: oppstartsmeldinger og nedstenging per pod.
- `nais app events toi-identmapper -t toi -e prod-gcp` for 19:10–19:50 UTC.

### Natt til 11. desember var det ingen nedetid

Mellom 01:00 og 02:00 norsk tid 11. desember var det en vanlig rullerende deploy fra Dependabot-PR [#277](https://github.com/navikt/toi-rapids-and-rivers/pull/277), pluss vanlig HPA-skalering. Readiness- og liveness-feilene i det tidsrommet kom fra podder som startet, mens de gamle poddene fortsatt tok trafikk.

## Hvorfor startup-probe og ikke `initialDelay`

| | `initialDelay` på liveness | Startup-probe |
|---|---|---|
| Rask oppstart | Liveness venter uansett hele forsinkelsen før den begynner å sjekke. | Proben lykkes ved første forsøk, og liveness overtar med en gang. |
| Treg oppstart | Appen blir drept hvis den bruker lenger tid enn forsinkelsen. | Appen får inntil `periodSeconds × failureThreshold` sekunder. |
| Heng etter oppstart | Oppdages som før. | Oppdages som før. Liveness og readiness er uendret. |
| Readiness | Trenger egen `initialDelay` for å unngå feilmeldinger under oppstart. | Kubernetes kjører ikke readiness før startup-proben har lyktes. |

Vi valgte startup-probe uten `initialDelay`, og lot liveness og readiness være som før.

Vi vurderte også å heve CPU-request fra 100m til 250m. Det ble droppet etter beslutning fra teamet. Startup-proben gir appen mer tid, men gjør ikke oppstarten raskere.

## Endringen

PR [#278](https://github.com/navikt/toi-rapids-and-rivers/pull/278) la til denne blokken i `apps/<app>/nais.yaml` for 21 apper:

```yaml
startup:
  path: /isalive        # samme sti som liveness
  periodSeconds: 5
  failureThreshold: 30
```

`toi-sammenstille-kandidat` fikk også `port: 8080`, fordi liveness bruker den porten.

Med 30 forsøk hvert 5. sekund får appen 150 sekunder på å starte. Under hendelsen ble containeren drept etter rundt 40 sekunder.

### Apper som fikk startup-probe

toi-arbeidsgiver-notifikasjon, toi-arbeidsmarked-cv, toi-arbeidssoekeropplysninger, toi-arbeidssoekerperiode, toi-evaluertdatalogger, toi-geografi, toi-helseapp, toi-hull-i-cv, toi-identmapper, toi-kandidat-indekser, toi-kvp, toi-livshendelse, toi-ontologitjeneste, toi-oppfolgingsinformasjon, toi-publiser-dir-stillinger, toi-publisering-til-arbeidsplassen, toi-sammenstille-kandidat, toi-siste-14a-vedtak, toi-siste-oppfolgingsperiode, toi-siste-oppfolgingsperiode-pond og toi-veileder.

### Apper som ikke ble endret

| App | Årsak |
|---|---|
| asr-domain | Har ikke Nais-manifest. |
| toi-stilling-indekser | Har allerede `initialDelay: 100` på liveness og readiness. |
| toi-synlighetsmotor | Har allerede `initialDelay: 20` på liveness og `60` på readiness. |

## Kontroller

- `nais validate` ble kjørt for alle 22 manifestene med både `nais-dev.yaml` og `nais-prod.yaml`, og alle var gyldige.
- Diffen er kontrollert. Den inneholder bare `startup`-blokkene, 85 nye linjer i 21 filer, og ingen fjernede linjer.

```sh
for d in apps/*/; do
  f="$d/nais.yaml"; [ -f "$f" ] || continue
  for env in dev prod; do
    v="$d/nais-$env.yaml"
    if [ -f "$v" ]; then nais validate "$f" -f "$v" --var image=test
    else nais validate "$f" --var image=test; fi
  done
done
```

## Status

- PR [#278](https://github.com/navikt/toi-rapids-and-rivers/pull/278) ble merget 11. desember kl. 13:04, rundt ett minutt etter at den ble opprettet. Ingen uavhengig review ble gjort før merge.
- Deploy fra `main` gikk gjennom for alle 20 appene. `toi-evaluertdatalogger` har ingen deploy-workflow og ble derfor ikke deployet.

## Åpne punkter

- Vurder om `toi-evaluertdatalogger` skal ha en deploy-workflow, eller om appen skal fjernes.
- Gjør en review av endringen i etterkant. Den gjelder prod-konfigurasjon og krever menneskelig review.
- I `toi-arbeidsgiver-notifikasjon` bruker liveness og startup port 8301, mens readiness bruker 8080. Slik var det også før endringen.
- Vurder å heve CPU-request for rapids-appene.
- Finn ut hvorfor GKE tømte noden `…rmld`. Det kan skyldes konsolidering i autoscaleren eller en oppgradering.
- HPA meldte `SCALING_FAILED` allerede fra kl. 17:31 norsk tid, før hendelsen. Se `2026-12-11-analyse-hpa-kafka.md`.
