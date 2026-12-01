package no.novari.flyt.archive.simulator

import com.github.tomakehurst.wiremock.WireMockServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.skyscreamer.jsonassert.JSONAssert
import org.skyscreamer.jsonassert.JSONCompareMode
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Year
import java.util.Base64

/**
 * The archive adapter flow archive-gateway uses, through the real WireMock server. The responses are compared with the
 * JSON in `src/test/resources/golden`, captured on Spring Boot 3 and Jackson 2 before the upgrade.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "wiremock.port=0",
        // The golden JSON has self links with the default host, also when SIMULATOR_BASE_URL is set locally.
        "simulator.base-url=http://fint-arkiv-adapter-simulator:9090",
        "simulator.admin.username=admin",
        "simulator.admin.password=secret",
    ],
)
class ArchiveAdapterSimulatorTest {
    @Autowired
    private lateinit var wireMockServer: WireMockServer

    @LocalServerPort
    private var port = 0

    private val http = HttpClient.newHttpClient()

    @Test
    fun `a sak and a journalpost are created and read back as before`() {
        send(post("/internal/mock/reset", "", adminPort = true), expectedStatus = 204)

        val sakStatus = send(post("/arkiv/noark/sak", golden("sak-request.json")), expectedStatus = 202)
        val sakPath = send(get(sakStatus.location()), expectedStatus = 201).location()
        val caseId = sakPath.substringAfter("/arkiv/noark/sak/")

        val journalpostStatus =
            send(put("/arkiv/noark/sak/mappeid/$caseId", golden("journalpost-request.json")), expectedStatus = 202)
        send(get(journalpostStatus.location()), expectedStatus = 201)

        assertGolden("sak-response.json", send(get(sakPath), expectedStatus = 200).body())
        assertGolden(
            "journalpost-response.json",
            send(get("$sakPath/journalpost/1"), expectedStatus = 200).body(),
        )
    }

    @Test
    fun `code lists are written as before`() {
        assertGolden(
            "administrativenhet-response.json",
            send(get("/arkiv/noark/administrativenhet?sinceTimeStamp=0"), expectedStatus = 200).body(),
        )
        assertGolden(
            "saksstatus-response.json",
            send(get("/arkiv/kodeverk/saksstatus?sinceTimeStamp=0"), expectedStatus = 200).body(),
        )
    }

    @Test
    fun `the admin endpoints need Basic Auth and answer as before`() {
        send(get("/internal/mock/behavior", adminPort = true, auth = false), expectedStatus = 401)
        assertGolden(
            "behavior-response.json",
            send(get("/internal/mock/behavior", adminPort = true), expectedStatus = 200).body(),
        )
        send(get("/internal/ui", adminPort = true), expectedStatus = 200)
    }

    @Test
    fun `the admin UI forms need a CSRF token, the JSON API does not`() {
        val page = send(get("/internal/ui", adminPort = true), expectedStatus = 200).body()
        assertTrue(page.contains("name=\"_csrf\""), "The UI forms carry Thymeleaf's CSRF token")
        send(post("/internal/ui/reset", "", adminPort = true), expectedStatus = 403)
        send(post("/internal/mock/reset", "", adminPort = true), expectedStatus = 204)
    }

    private fun get(
        path: String,
        adminPort: Boolean = false,
        auth: Boolean = true,
    ) = request(path, adminPort, auth).GET().build()

    private fun post(
        path: String,
        body: String,
        adminPort: Boolean = false,
    ) = request(path, adminPort).POST(BodyPublishers.ofString(body)).build()

    private fun put(
        path: String,
        body: String,
    ) = request(path).PUT(BodyPublishers.ofString(body)).build()

    private fun request(
        path: String,
        adminPort: Boolean = false,
        auth: Boolean = true,
    ): HttpRequest.Builder {
        val serverPort = if (adminPort) port else wireMockServer.port()
        return HttpRequest
            .newBuilder(URI.create("http://localhost:$serverPort$path"))
            .header("Content-Type", "application/json")
            .apply {
                if (adminPort && auth) {
                    header("Authorization", "Basic " + Base64.getEncoder().encodeToString("admin:secret".toByteArray()))
                }
            }
    }

    private fun send(
        request: HttpRequest,
        expectedStatus: Int,
    ): HttpResponse<String> =
        http.send(request, BodyHandlers.ofString()).also {
            assertEquals(expectedStatus, it.statusCode(), "${request.method()} ${request.uri()}: ${it.body()}")
        }

    private fun HttpResponse<String>.location(): String = headers().firstValue("Location").orElseThrow()

    private fun golden(name: String): String = javaClass.getResource("/golden/$name")!!.readText()

    /** Same fields, values and array order; field order may differ. The case ID's year is replaced first. */
    private fun assertGolden(
        name: String,
        actual: String,
    ) = JSONAssert.assertEquals(golden(name), actual.replace("${Year.now()}/", "YEAR/"), JSONCompareMode.STRICT)
}
