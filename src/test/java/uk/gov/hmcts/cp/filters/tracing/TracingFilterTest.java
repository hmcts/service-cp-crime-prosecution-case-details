package uk.gov.hmcts.cp.filters.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.filters.tracing.CorrelationId.HEADER;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.APPLICATION_NAME;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.SPAN_ID;
import static uk.gov.hmcts.cp.filters.tracing.TracingFilter.TRACE_ID;

@ExtendWith(MockitoExtension.class)
class TracingFilterTest {

    private static final String APP_NAME = "myAppName";
    private static final String VALID_NON_UUID_ID = "abc.123_XYZ-7.abc.123_XYZ-7.abc1";
    private static final String TOO_SHORT_ID = "abc.123_XYZ-7.abc.123_XYZ-7.abc";
    private static final String GENERATED_ID = "99999999-8888-7777-6666-555555555555";

    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;
    @Mock
    private FilterChain filterChain;
    @Mock
    private UUIDService uuidService;

    private TracingFilter tracingFilter;

    @BeforeEach
    void setUp() {
        MDC.clear();
        tracingFilter = new TracingFilter(APP_NAME, uuidService);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void filter_should_use_incoming_traceId() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(null);
        when(request.getHeader(TRACE_ID)).thenReturn("incoming-traceId");
        when(request.getHeader(SPAN_ID)).thenReturn("incoming-spanId");
        when(uuidService.randomString()).thenReturn(GENERATED_ID);

        final Map<String, String> mdc = mdcDuringChain();

        assertThat(mdc).containsEntry(APPLICATION_NAME, APP_NAME)
                .containsEntry(TRACE_ID, "incoming-traceId")
                .containsEntry(SPAN_ID, "incoming-spanId");
        verify(response).setHeader(TRACE_ID, "incoming-traceId");
        verify(response).setHeader(SPAN_ID, "incoming-spanId");
    }

    @Test
    void filter_without_trace_headers_should_not_echo_them() throws Exception {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);

        final Map<String, String> mdc = mdcDuringChain();

        assertThat(mdc).doesNotContainKey(TRACE_ID).doesNotContainKey(SPAN_ID);
        verify(response, never()).setHeader(TRACE_ID, null);
        verify(response, never()).setHeader(SPAN_ID, null);
    }

    @Test
    void a_valid_correlation_id_header_should_be_logged_and_echoed() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(VALID_NON_UUID_ID);

        assertThat(mdcDuringChain()).containsEntry(HEADER, VALID_NON_UUID_ID);
        verify(response).setHeader(HEADER, VALID_NON_UUID_ID);
    }

    @Test
    void a_missing_correlation_id_header_should_be_replaced_with_a_generated_one() throws Exception {
        when(uuidService.randomString()).thenReturn(GENERATED_ID);

        assertThat(mdcDuringChain()).containsEntry(HEADER, GENERATED_ID);
        verify(response).setHeader(HEADER, GENERATED_ID);
    }

    @Test
    void a_blank_correlation_id_header_should_be_replaced_with_a_generated_one() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(" ".repeat(40));
        when(uuidService.randomString()).thenReturn(GENERATED_ID);

        assertThat(mdcDuringChain()).containsEntry(HEADER, GENERATED_ID);
        verify(response).setHeader(HEADER, GENERATED_ID);
    }

    @Test
    void a_correlation_id_header_that_breaks_the_rule_should_be_replaced_with_a_generated_one() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(TOO_SHORT_ID);
        when(uuidService.randomString()).thenReturn(GENERATED_ID);

        assertThat(mdcDuringChain()).containsEntry(HEADER, GENERATED_ID);
        verify(response).setHeader(HEADER, GENERATED_ID);
    }

    @Test
    void an_error_dispatch_should_reuse_the_id_already_resolved_for_the_request() throws Exception {
        when(request.getAttribute(HEADER)).thenReturn(VALID_NON_UUID_ID);

        assertThat(mdcDuringChain()).containsEntry(HEADER, VALID_NON_UUID_ID);
        verify(response).setHeader(HEADER, VALID_NON_UUID_ID);
    }

    @Test
    void a_finished_request_should_leave_nothing_in_mdc_for_the_next_one() throws Exception {
        when(request.getHeader(TRACE_ID)).thenReturn("incoming-traceId");
        when(request.getHeader(SPAN_ID)).thenReturn("incoming-spanId");
        when(request.getHeader(HEADER)).thenReturn(VALID_NON_UUID_ID);

        tracingFilter.doFilterInternal(request, response, filterChain);

        assertThat(MDC.get(APPLICATION_NAME)).isNull();
        assertThat(MDC.get(HEADER)).isNull();
        assertThat(MDC.get(TRACE_ID)).isNull();
        assertThat(MDC.get(SPAN_ID)).isNull();
    }

    @Test
    void a_request_that_fails_should_still_leave_nothing_in_mdc() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(VALID_NON_UUID_ID);
        doAnswer(invocation -> {
            throw new IllegalStateException("downstream blew up");
        }).when(filterChain).doFilter(request, response);

        try {
            tracingFilter.doFilterInternal(request, response, filterChain);
        } catch (IllegalStateException expected) {
            assertThat(expected).hasMessage("downstream blew up");
        }

        assertThat(MDC.get(HEADER)).isNull();
    }

    private Map<String, String> mdcDuringChain() throws Exception {
        final AtomicReference<Map<String, String>> captured = new AtomicReference<>(Map.of());
        doAnswer(invocation -> {
            final Map<String, String> snapshot = MDC.getCopyOfContextMap();
            captured.set(snapshot == null ? Map.of() : snapshot);
            return null;
        }).when(filterChain).doFilter(request, response);

        tracingFilter.doFilterInternal(request, response, filterChain);

        return captured.get();
    }
}
