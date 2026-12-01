# Archive Adapter Simulator

Spring Boot and WireMock simulator for the archive adapter API that `fint-flyt-archive-gateway` uses. See [docs/architecture.md](docs/architecture.md) for C4 diagrams.

## Contents
- [Ports](#ports)
- [Run locally](#run-locally)
- [Behaviour](#behaviour)
- [Hard-coded data and where to change it](#hard-coded-data-and-where-to-change-it)
- [Create a sak (end to end)](#create-a-sak-end-to-end)
- [Add a journalpost to a sak](#add-a-journalpost-to-a-sak)
- [Get a journalpost](#get-a-journalpost)
- [Upload a file and link it to a journalpost](#upload-a-file-and-link-it-to-a-journalpost)
- [Search for saker](#search-for-saker)
- [Resource and code list endpoints](#resource-and-code-list-endpoints)
- [Admin endpoints](#admin-endpoints)
- [Logging](#logging)
- [Prometheus](#prometheus)
- [Kubernetes routing](#kubernetes-routing)
- [Kubernetes autoscaling (HPA)](#kubernetes-autoscaling-hpa)
- [Dependency locking](#dependency-locking)

## Ports
- `8080`: Spring Boot (actuator, internal admin endpoints and UI)
- `9090`: WireMock (archive adapter endpoints)

## Run locally
```bash
SPRING_PROFILES_ACTIVE=local-staging ./gradlew bootRun
```

The `local-staging` profile sets the Basic Auth user for the admin endpoints in:
- `src/main/resources/application-local-staging.yaml`

## Behaviour
- `POST /arkiv/noark/sak` and `PUT /arkiv/noark/sak/mappeid/{caseId}` return `202 Accepted` with `Location` pointing to a status endpoint.
- Poll the status endpoint until you get `201 Created` with `Location` pointing to the resource.
- Sak IDs are generated as `YYYY/sequence` (for example `2026/1`).
- `POST /arkiv/noark/sak/$query` supports the OData filters the gateway uses (only `eq` and `and`).
- Dates are written as ISO 8601 in UTC with an offset, for example `2026-03-02T10:15:00.000+00:00`, as before Jackson 3.

## Hard-coded data and where to change it
- Static resources and code lists: `src/main/kotlin/no/novari/flyt/archive/simulator/simulation/ResourceCatalog.kt` (update the `definitions` list; each entry uses FINT model classes and adds `_links.self`).
- Sak, journalpost and file behaviour: `src/main/kotlin/no/novari/flyt/archive/simulator/wiremock/InMemoryStore.kt` (default titles, journalpost numbering, mapping from the request JSON).
- OData filters (sak search): `src/main/kotlin/no/novari/flyt/archive/simulator/simulation/CaseFilterSupport.kt`.
- Runtime configuration: `src/main/resources/application.yaml` (timeouts are set by `simulator.post-case-timeout` and `simulator.timeout-buffer`).
- Self links are built as `{simulator.base-url}/{path}/{identifier type}/{id}`, for example `http://fint-arkiv-adapter-simulator:9090/arkiv/noark/arkivressurs/systemid/AR-1`. `simulator.base-url` (env `SIMULATOR_BASE_URL`) must equal `novari.flyt.archive.gateway.client.fint-archive.base-url` in archive-gateway, so the IDs in the code lists match the URLs the frontend builds from `referenceTemplate`.

## Create a sak (end to end)
1. Create a sak (the same format the gateway sends, with `_links`):
```bash
curl -i -X POST http://localhost:9090/arkiv/noark/sak \
  -H "Content-Type: application/json" \
  -d '{
        "tittel": "Test-sak",
        "_links": {
          "administrativenhet": [{ "href": "/arkiv/noark/administrativenhet/adm-1" }],
          "arkivdel": [{ "href": "/arkiv/noark/arkivdel/ARK-1" }],
          "saksmappetype": [{ "href": "/arkiv/kodeverk/saksmappetype/SM-1" }],
          "saksstatus": [{ "href": "/arkiv/kodeverk/saksstatus/SAK-1" }]
        }
      }'
```
2. Poll the status:
```bash
curl -i http://localhost:9090/_status/sak/<statusId>
```
3. Get the sak:
```bash
curl -i http://localhost:9090/arkiv/noark/sak/2026/1
```

## Add a journalpost to a sak
The simulator expects the same wrapper the gateway sends:
```bash
curl -i -X PUT "http://localhost:9090/arkiv/noark/sak/mappeid/2026/1" \
  -H "Content-Type: application/json" \
  -d '{
        "journalpost": [
          {
            "tittel": "Inngående brev",
            "offentligTittel": "Brev",
            "journalposttype": [{ "href": "/arkiv/kodeverk/journalposttype/JT-1" }],
            "journalstatus": [{ "href": "/arkiv/kodeverk/journalstatus/JS-1" }],
            "tilgangsgruppe": [{ "href": "/arkiv/kodeverk/tilgangsgruppe/TG-1" }],
            "saksbehandler": [{ "href": "/arkiv/noark/arkivressurs/AR-1" }],
            "administrativEnhet": [{ "href": "/arkiv/noark/administrativenhet/adm-1" }]
          }
        ]
      }'
```
Then:
```bash
curl -i http://localhost:9090/_status/sak/<statusId>
curl -i http://localhost:9090/arkiv/noark/sak/2026/1
```

## Get a journalpost
```bash
curl -i http://localhost:9090/arkiv/noark/sak/2026/1/journalpost/1
```

## Upload a file and link it to a journalpost
1. Create a file:
```bash
curl -i -X POST http://localhost:9090/arkiv/noark/dokumentfil \
  -H "Content-Disposition: attachment; filename=test.pdf" \
  --data-binary "Hei Novari"
```
2. Poll the status:
```bash
curl -i http://localhost:9090/_status/dokumentfil/<statusId>
```
You get `Location: /arkiv/noark/dokumentfil/<fileId>`.

3. Link the file to a journalpost by referring to the dokumentfil in `dokumentobjekt`:
```bash
curl -i -X PUT "http://localhost:9090/arkiv/noark/sak/mappeid/2026/1" \
  -H "Content-Type: application/json" \
  -d '{
        "journalpost": [
          {
            "tittel": "Inngående brev",
            "_links": {
              "journalposttype": [{ "href": "/arkiv/kodeverk/journalposttype/JT-1" }],
              "journalstatus": [{ "href": "/arkiv/kodeverk/journalstatus/JS-1" }],
              "tilgangsgruppe": [{ "href": "/arkiv/kodeverk/tilgangsgruppe/TG-1" }],
              "saksbehandler": [{ "href": "/arkiv/noark/arkivressurs/AR-1" }],
              "administrativenhet": [{ "href": "/arkiv/noark/administrativenhet/adm-1" }]
            },
            "dokumentbeskrivelse": [
              {
                "tittel": "Dokument 1",
                "_links": {
                  "dokumenttype": [{ "href": "/arkiv/kodeverk/dokumenttype/DT-1" }],
                  "dokumentstatus": [{ "href": "/arkiv/kodeverk/dokumentstatus/DS-1" }]
                },
                "dokumentobjekt": [
                  {
                    "_links": {
                      "referanseDokumentfil": [{ "href": "/arkiv/noark/dokumentfil/<fileId>" }],
                      "variantformat": [{ "href": "/arkiv/kodeverk/variantformat/VF-1" }],
                      "filformat": [{ "href": "/arkiv/kodeverk/format/F-1" }]
                    }
                  }
                ]
              }
            ]
          }
        ]
      }'
```

## Search for saker
The gateway sends OData filters as a `text/plain` body to `/arkiv/noark/sak/$query`.
The simulator only supports `eq` and `and`, for the fields the gateway actually uses.

Supported fields:
- `arkivdel`
- `administrativenhet`
- `tilgangskode`
- `saksmappetype`
- `saksstatus`
- `tittel`
- `klassifikasjon/primar/ordning`
- `klassifikasjon/primar/verdi`
- `klassifikasjon/sekundar/ordning`
- `klassifikasjon/sekundar/verdi`
- `klassifikasjon/tertiar/ordning`
- `klassifikasjon/tertiar/verdi`

Examples:
```bash
curl -i -X POST "http://localhost:9090/arkiv/noark/sak/\$query" \
  -H "Content-Type: text/plain" \
  -d "saksstatus eq 'SAK-1'"
```

```bash
curl -i -X POST "http://localhost:9090/arkiv/noark/sak/\$query" \
  -H "Content-Type: text/plain" \
  -d "administrativenhet eq 'adm-1' and arkivdel eq 'ARK-1'"
```

```bash
curl -i -X POST "http://localhost:9090/arkiv/noark/sak/\$query" \
  -H "Content-Type: text/plain" \
  -d "klassifikasjon/primar/ordning eq 'KSS-1' and klassifikasjon/primar/verdi eq 'A-100'"
```

## Resource and code list endpoints
Collection requests on all resources need `sinceTimeStamp`.
```bash
curl -i "http://localhost:9090/arkiv/noark/arkivdel?sinceTimeStamp=0"
curl -i "http://localhost:9090/arkiv/noark/arkivdel/last-updated"
```

Resource paths:
- `/arkiv/noark/administrativenhet`
- `/arkiv/noark/klassifikasjonssystem`
- `/arkiv/noark/arkivdel`
- `/arkiv/noark/arkivressurs`
- `/arkiv/kodeverk/partrolle`
- `/arkiv/kodeverk/korrespondanseparttype`
- `/arkiv/kodeverk/saksstatus`
- `/arkiv/kodeverk/skjermingshjemmel`
- `/arkiv/kodeverk/tilgangsrestriksjon`
- `/arkiv/kodeverk/dokumentstatus`
- `/arkiv/kodeverk/dokumenttype`
- `/arkiv/kodeverk/journalposttype`
- `/arkiv/kodeverk/journalstatus`
- `/arkiv/kodeverk/variantformat`
- `/arkiv/kodeverk/format`
- `/arkiv/kodeverk/tilgangsgruppe`
- `/arkiv/kodeverk/saksmappetype`
- `/arkiv/kodeverk/tilknyttetregistreringsom`
- `/administrasjon/personal/personalressurs`
- `/administrasjon/personal/person`

## Admin endpoints
All admin endpoints are on port `8080`.
Everything under `/internal/*` needs Basic Auth.

Admin web UI:
- `http://localhost:8080/internal/ui` (with Basic Auth)

Example with `curl`:
```bash
curl -u admin:admin -i http://localhost:8080/internal/mock/behavior
```

Get the active overrides and the list of resource names and paths:
```bash
curl -u admin:admin -i http://localhost:8080/internal/mock/behavior
```

Reset everything (state and overrides):
```bash
curl -u admin:admin -i -X POST http://localhost:8080/internal/mock/reset
```

### One-time timeout (next POST /arkiv/noark/sak)
```bash
curl -u admin:admin -i -X POST http://localhost:8080/internal/mock/arm-timeout
```

### One-time timeout for a journalpost or file
```bash
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-timeout?group=journalpost"
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-timeout?group=file"
```

With a custom delay:
```bash
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-timeout?group=journalpost&delay=PT10S"
```

### One-time failure (next call)
```bash
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-fail?group=case&status=500&body=Simulert%20feil"
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-fail?group=journalpost&status=503"
curl -u admin:admin -i -X POST "http://localhost:8080/internal/mock/arm-fail?group=file&status=500"
```

### Set behaviour from now on
All requests use JSON:
```bash
curl -u admin:admin -i -X PUT http://localhost:8080/internal/mock/behavior \
  -H "Content-Type: application/json" \
  -d '{"group":"case","mode":"FAIL","status":500,"body":"Simulated failure"}'
```

```bash
curl -u admin:admin -i -X PUT http://localhost:8080/internal/mock/behavior \
  -H "Content-Type: application/json" \
  -d '{"group":"journalpost","mode":"TIMEOUT","delay":"PT30S"}'
```

```bash
curl -u admin:admin -i -X PUT http://localhost:8080/internal/mock/behavior \
  -H "Content-Type: application/json" \
  -d '{"group":"resource","resource":"arkivdel","mode":"EMPTY"}'
```

Groups:
- `case` (POST /arkiv/noark/sak)
- `journalpost` (PUT /arkiv/noark/sak/mappeid/{caseId})
- `file` (POST /arkiv/noark/dokumentfil)
- `query` (POST /arkiv/noark/sak/$query)
- `resource` (all resource paths listed above)

Modes:
- `NORMAL` (default)
- `FAIL` (returns an HTTP error with an optional body)
- `TIMEOUT` (delays the response; uses `delay` or the default timeout)
- `EMPTY` (resource collections only; returns an empty list)

`delay` uses the ISO 8601 duration format in JSON, for example `PT5S`.

### Reset behaviour
```bash
curl -u admin:admin -i -X DELETE "http://localhost:8080/internal/mock/behavior?group=case"
```

```bash
curl -u admin:admin -i -X DELETE "http://localhost:8080/internal/mock/behavior?group=resource&resource=arkivdel"
```

## Logging
Logs are JSON, through `kotlin-logging` and `logback.xml`:
- `src/main/resources/logback.xml`

## Prometheus
- Endpoint: `http://localhost:8080/actuator/prometheus`
- Turned on in:
  - `src/main/resources/application.yaml`
  - `build.gradle.kts` (`micrometer-registry-prometheus`)

## Kubernetes routing
- The ingress (`8080`) is only used for admin:
  - `/internal/ui`
  - `/internal/mock`
  - `/css/admin.css`
- The archive adapter API (`/arkiv/*`) is used inside the cluster through service port `9090`.
- Service name in the cluster: `fint-arkiv-adapter-simulator`

## Kubernetes autoscaling (HPA)
- Defined in `kustomize/base/hpa.yaml` with `autoscaling/v2`.
- `minReplicas: 1` and `maxReplicas: 3`.
- The CPU target is `averageUtilization: 90` on the Deployment `fint-arkiv-adapter-simulator`.
- The Deployment still has `replicas: 1` by default, and the HPA scales up under sustained load.
- The cluster needs the Metrics API (usually `metrics-server`) for the HPA to calculate CPU usage.

## Dependency locking

The build uses [Gradle dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html) for the project's dependencies, so every build resolves exactly the same direct and transitive versions. They are locked in the committed `gradle.lockfile`, so a PR shows every transitive version change it brings. `gradle/libs.versions.toml` sets all versions outside the Spring Boot BOM, including the Gradle plugins; the plugins' own transitive dependencies are not locked.

**Automatic (Dependabot):** Dependabot updates the lockfiles in its own PRs, so no manual steps are needed. If two Dependabot PRs conflict in a lockfile, Dependabot rebases the remaining one after the first is merged. If it doesn't, comment `@dependabot recreate` on the PR.

**Manual:** any change by hand that affects dependency resolution needs new lockfiles. That covers versions, constraints and added or removed dependencies:

```bash
./gradlew dependencies --write-locks
```

Commit the updated lockfiles with the change. If you forget, the build fails both locally and in CI with an error saying the resolved version "is not part of the dependency lock state".
