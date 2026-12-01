# Architecture

The simulator stands in for the FINT archive adapter, so FLYT can be tested end to end in fintlabs-no without a real
archive. Blue is the simulator, turquoise is other systems and people.

## C4 level 1: System context

```mermaid
C4Context
    title Archive adapter simulator

    System_Ext(gateway, "fint-flyt-archive-gateway", "Creates saker, journalposter, files.")
    Person_Ext(tester, "Developer or tester", "Sets behaviour, resets state.")
    System(simulator, "Archive adapter simulator", "WireMock on 9090, admin on 8080.")
    System_Ext(prometheus, "Prometheus", "Metrics.")

    Rel(gateway, simulator, "Archive API")
    Rel(tester, simulator, "Admin, Basic Auth")
    Rel(prometheus, simulator, "Scrapes")

    UpdateRelStyle(gateway, simulator, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(tester, simulator, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="20")
    UpdateRelStyle(prometheus, simulator, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="-35", $offsetY="-30")
    UpdateElementStyle(simulator, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(gateway, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(tester, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(prometheus, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")
```

- **Archive API:** archive-gateway calls port `9090` inside the cluster, with the same paths as the FINT archive
  adapter (`/arkiv/noark/sak`, `/arkiv/kodeverk/...`). There is no authentication on this port.
- **Admin:** port `8080` has the admin API and UI under `/internal/**`, behind Basic Auth (`simulator.admin.*`). The
  ingress only exposes the admin routes.

## C4 level 3: Components

```mermaid
C4Component
    title Components of the archive adapter simulator

    Component_Ext(gateway, "archive-gateway", "HTTP client", "Archive API calls.")
    Component_Ext(tester, "Developer or tester", "Browser, curl", "Admin calls.")
    Component(wiremock, "WireMock server", "WireMock", "Stubs and response transformers.")
    Component(admin, "Admin controllers", "Spring MVC", "Behaviour, reset, UI.")
    Component(store, "InMemoryStore", "Kotlin", "Saker, journalposter, files.")
    Component(behavior, "SimulatorBehaviorStore", "Kotlin", "Fail, timeout, empty.")
    Component(catalog, "ResourceCatalog", "Kotlin", "Code lists as FINT models.")

    Rel(gateway, wiremock, "HTTP")
    Rel(tester, admin, "Basic Auth")
    Rel(wiremock, store, "Reads, writes")
    Rel(wiremock, behavior, "Reads")
    Rel(admin, behavior, "Sets")
    Rel(store, catalog, "Code lists")

    UpdateRelStyle(gateway, wiremock, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(tester, admin, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(wiremock, store, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(wiremock, behavior, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="20")
    UpdateRelStyle(admin, behavior, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(store, catalog, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateElementStyle(wiremock, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(admin, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(store, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(behavior, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(catalog, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(gateway, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(tester, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")
```

- **WireMock server:** `WireMockConfig` starts WireMock on `wiremock.port` and registers one response transformer per
  route: create sak and dokumentfil (`202` with a status `Location`), status (`201` with the resource `Location`), get
  sak and journalpost, add journalpost, `$query` search and the code list collections.
- **InMemoryStore:** keeps saker, journalposter and files in memory, generates sak IDs as `YYYY/sequence` and reads
  the request JSON into FINT models with Spring Boot's `JsonMapper`. Everything is lost on restart.
- **SimulatorBehaviorStore:** the behaviour per group (`case`, `journalpost`, `file`, `query`, `resource`): `NORMAL`,
  `FAIL`, `TIMEOUT` or `EMPTY`, either from now on or for the next call only.
- **Admin controllers:** `MockAdminController` (`/internal/mock`, JSON) and `AdminUiController` (`/internal/ui`,
  Thymeleaf) set the behaviour and reset the store. `AdminSecurityConfig` requires Basic Auth on `/internal/**`.
- **ResourceCatalog:** the static code lists and resources (administrative units, arkivdel, saksstatus and so on), with
  self links built from `simulator.base-url`.
