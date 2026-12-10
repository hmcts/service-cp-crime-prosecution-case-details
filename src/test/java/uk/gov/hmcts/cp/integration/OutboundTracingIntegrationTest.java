package uk.gov.hmcts.cp.integration;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.filters.tracing.CorrelationId.HEADER;
import static uk.gov.hmcts.cp.filters.tracing.CorrelationId.isValid;
import static uk.gov.hmcts.cp.integration.TracingTestEndpoints.ECHO;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"auth.mode=OFF",
                "auth.tenant-id=11111111-1111-1111-1111-111111111111",
                "auth.audience=22222222-2222-2222-2222-222222222222",
                "auth.roles=app.read"})
@ActiveProfiles("test")
@Import(TracingTestEndpoints.class)
class OutboundTracingIntegrationTest {

    private static final String VALID_NON_UUID_ID = "abc.123_XYZ-7.abc.123_XYZ-7.abc1";
    private static final String TOO_SHORT_ID = "abc.123_XYZ-7.abc.123_XYZ-7.abc";

    @Resource
    private RestTemplate restTemplate;

    @Resource
    private TracingTestEndpoints downstream;

    @LocalServerPort
    private int port;

    @BeforeEach
    void setUp() {
        MDC.clear();
        downstream.forget();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void outbound_call_should_carry_the_correlation_id_held_in_mdc() {
        MDC.put(HEADER, VALID_NON_UUID_ID);

        assertThat(correlationIdReceivedDownstream()).isEqualTo(VALID_NON_UUID_ID);
    }

    @Test
    void outbound_call_without_mdc_should_carry_a_generated_correlation_id() {
        assertThat(isValid(correlationIdReceivedDownstream())).isTrue();
    }

    @Test
    void outbound_call_with_an_invalid_mdc_value_should_carry_a_generated_correlation_id() {
        MDC.put(HEADER, TOO_SHORT_ID);

        final String received = correlationIdReceivedDownstream();

        assertThat(received).isNotEqualTo(TOO_SHORT_ID);
        assertThat(isValid(received)).isTrue();
    }

    private String correlationIdReceivedDownstream() {
        restTemplate.getForEntity("http://localhost:" + port + ECHO, String.class);
        return downstream.lastCorrelationId();
    }
}
