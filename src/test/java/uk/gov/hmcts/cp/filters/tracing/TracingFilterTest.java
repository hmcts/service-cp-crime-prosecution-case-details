package uk.gov.hmcts.cp.filters.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.APPLICATION_NAME;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.CORRELATION_ID_KEY;

@ExtendWith(MockitoExtension.class)
class TracingFilterTest {

    private static final String CASE_PATH = "/cases/ABCD1234567";
    private static final String INBOUND_ID = "inbound-correlation-id";
    private static final String GENERATED_ID = "11111111-2222-3333-4444-555555555555";

    @Mock
    private UUIDService uuidService;

    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final Map<String, String> mdcDuringChain = new HashMap<>();
    private final FilterChain capturingChain = (req, res) -> mdcDuringChain.putAll(MDC.getCopyOfContextMap());

    @AfterEach
    void afterEach() {
        MDC.clear();
    }

    @Test
    void inbound_correlation_id_should_be_used_for_mdc_and_response() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);

        filter().doFilter(request, response, capturingChain);

        assertThat(mdcDuringChain).containsEntry(CORRELATION_ID_KEY, INBOUND_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(INBOUND_ID);
        verifyNoInteractions(uuidService);
    }

    @Test
    void missing_correlation_id_should_be_generated_for_mdc_and_response() throws ServletException, IOException {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);

        filter().doFilter(request, response, capturingChain);

        assertThat(mdcDuringChain).containsEntry(CORRELATION_ID_KEY, GENERATED_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blank_correlation_id_should_be_generated_for_mdc_and_response(final String blank) throws ServletException, IOException {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);
        request.addHeader(CORRELATION_ID_KEY, blank);

        filter().doFilter(request, response, capturingChain);

        assertThat(mdcDuringChain).containsEntry(CORRELATION_ID_KEY, GENERATED_ID);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isEqualTo(GENERATED_ID);
    }

    @Test
    void correlation_id_should_be_removed_from_mdc_after_the_request() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);

        filter().doFilter(request, response, capturingChain);

        assertThat(MDC.get(CORRELATION_ID_KEY)).isNull();
    }

    @Test
    void correlation_id_should_be_removed_from_mdc_when_the_chain_throws() {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);
        final FilterChain failingChain = (req, res) -> {
            throw new ServletException("downstream failure");
        };

        assertThrows(ServletException.class,
                () -> filter().doFilter(request, response, failingChain));

        assertThat(MDC.get(CORRELATION_ID_KEY)).isNull();
    }

    @Test
    void application_name_should_be_added_to_mdc() throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", CASE_PATH);
        request.addHeader(CORRELATION_ID_KEY, INBOUND_ID);

        filter().doFilter(request, response, capturingChain);

        assertThat(mdcDuringChain).containsEntry(APPLICATION_NAME, "myAppName");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/actuator", "/actuator/health"})
    void untraced_paths_should_keep_application_name_without_a_correlation_id(final String path) throws ServletException, IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", path);

        filter().doFilter(request, response, capturingChain);

        assertThat(mdcDuringChain)
                .containsEntry(APPLICATION_NAME, "myAppName")
                .doesNotContainKey(CORRELATION_ID_KEY);
        assertThat(response.getHeader(CORRELATION_ID_KEY)).isNull();
        verifyNoInteractions(uuidService);
    }

    private TracingFilter filter() {
        return new TracingFilter("myAppName", uuidService);
    }
}
