package uk.gov.hmcts.cp.integration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uk.gov.hmcts.cp.config.AppPropertiesBackend;
import uk.gov.hmcts.cp.filters.tracing.UUIDService;
import uk.gov.hmcts.cp.security.TestJwksConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.CORRELATION_ID_KEY;
import static uk.gov.hmcts.cp.security.TestTokens.validBearer;

// Captures System.out and asserts on the exact log lines one request emits, so it needs a context
// of its own rather than sharing IntegrationTestBase's.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
        "management.tracing.enabled=true",
        "auth.mode=ENFORCE",
        "auth.tenant-id=11111111-1111-1111-1111-111111111111",
        "auth.audience=22222222-2222-2222-2222-222222222222",
        "auth.roles=app.read"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestJwksConfig.class)
class TracingIntegrationTest {

    private static final int BACKEND_PORT = 8081;
    private static final String CASE_URN = "ABCD1234567";
    private static final String CASE_ID = "6c7fd04c-0dae-4c96-aaff-bc60f4e0d431";
    private static final String INBOUND_CORRELATION_ID = "12345678-1234-1234-1234-123456789012";
    private static final String GENERATED_CORRELATION_ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final String CLIENT_LOGGER = "uk.gov.hmcts.cp.clients.CaseUrnMapperClient";
    private static final String ROOT_LOGGER = "uk.gov.hmcts.cp.controllers.RootController";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Value("${spring.application.name}")
    private String springApplicationName;

    @Resource
    private MockMvc mockMvc;

    @Resource
    private AppPropertiesBackend appProperties;

    @MockitoBean
    private UUIDService uuidService;

    private final PrintStream originalStdOut = System.out;
    private WireMockServer wireMockServer;

    @BeforeEach
    void beforeEach() throws IOException, URISyntaxException {
        wireMockServer = new WireMockServer(WireMockConfiguration.options().port(BACKEND_PORT));
        wireMockServer.start();
        stubBackends();
    }

    @AfterEach
    void afterEach() {
        System.setOut(originalStdOut);
        wireMockServer.stop();
    }

    @Test
    void inbound_correlation_id_should_be_echoed_logged_and_forwarded_to_both_backends() throws Exception {
        final ByteArrayOutputStream capturedStdOut = captureStdOut();

        final MvcResult result = mockMvc.perform(caseRequest().header(CORRELATION_ID_KEY, INBOUND_CORRELATION_ID))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_CORRELATION_ID);
        assertThat(findLogLine(capturedStdOut, CLIENT_LOGGER))
                .containsEntry(CORRELATION_ID_KEY, INBOUND_CORRELATION_ID)
                .containsEntry("applicationName", springApplicationName);
        verifyBothBackendsReceived(INBOUND_CORRELATION_ID);
    }

    @Test
    void missing_correlation_id_should_be_generated_echoed_logged_and_forwarded_to_both_backends() throws Exception {
        when(uuidService.randomString()).thenReturn(GENERATED_CORRELATION_ID);
        final ByteArrayOutputStream capturedStdOut = captureStdOut();

        final MvcResult result = mockMvc.perform(caseRequest())
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_CORRELATION_ID);
        assertThat(findLogLine(capturedStdOut, CLIENT_LOGGER))
                .containsEntry(CORRELATION_ID_KEY, GENERATED_CORRELATION_ID);
        verifyBothBackendsReceived(GENERATED_CORRELATION_ID);
    }

    @Test
    void root_request_should_log_with_application_name() throws Exception {
        final ByteArrayOutputStream capturedStdOut = captureStdOut();

        mockMvc.perform(get("/")).andExpect(status().isOk());

        final Map<String, Object> rootLog = findLogLine(capturedStdOut, ROOT_LOGGER);
        assertThat((String) rootLog.get("message")).startsWith("START");
        assertThat(rootLog).containsEntry("applicationName", springApplicationName);
    }

    private MockHttpServletRequestBuilder caseRequest() {
        return get("/cases/{case_urn}", CASE_URN)
                .accept(MediaType.APPLICATION_JSON)
                .header(AUTHORIZATION, validBearer());
    }

    private void stubBackends() throws IOException, URISyntaxException {
        wireMockServer.stubFor(WireMock.get(urlEqualTo(mapperPath()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(String.format("{\"caseUrn\":\"%s\", \"caseId\":\"%s\"}", CASE_URN, CASE_ID))));
        wireMockServer.stubFor(WireMock.get(urlEqualTo(progressionPath()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(readResource("cp_response.json"))));
    }

    private void verifyBothBackendsReceived(final String correlationId) {
        wireMockServer.verify(1, getRequestedFor(urlEqualTo(mapperPath()))
                .withHeader(CORRELATION_ID_KEY, equalTo(correlationId)));
        wireMockServer.verify(1, getRequestedFor(urlEqualTo(progressionPath()))
                .withHeader(CORRELATION_ID_KEY, equalTo(correlationId)));
    }

    private String mapperPath() {
        return String.format("%s/%s", appProperties.getCaseMapperPath(), CASE_URN);
    }

    private String progressionPath() {
        return String.format("%s/%s", appProperties.getProgressionPath(), CASE_ID);
    }

    private ByteArrayOutputStream captureStdOut() {
        final ByteArrayOutputStream capturedStdOut = new ByteArrayOutputStream();
        System.setOut(new PrintStream(capturedStdOut, true, StandardCharsets.UTF_8));
        return capturedStdOut;
    }

    private Map<String, Object> findLogLine(final ByteArrayOutputStream buf, final String loggerName) throws IOException {
        for (final String rawLine : buf.toString(StandardCharsets.UTF_8).split("\\R")) {
            final String line = rawLine.trim();
            if (line.startsWith("{") && line.endsWith("}")) {
                final Map<String, Object> parsed = OBJECT_MAPPER.readValue(line, new TypeReference<>() {
                });
                if (loggerName.equals(parsed.get("logger_name"))) {
                    return parsed;
                }
            }
        }
        throw new IllegalStateException("No JSON log line from " + loggerName + " on STDOUT");
    }

    private String readResource(final String name) throws IOException, URISyntaxException {
        return Files.readString(Path.of(Objects.requireNonNull(getClass().getClassLoader().getResource(name)).toURI()));
    }
}
