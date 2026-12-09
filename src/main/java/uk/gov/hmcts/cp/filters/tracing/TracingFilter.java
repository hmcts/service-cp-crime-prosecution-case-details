package uk.gov.hmcts.cp.filters.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.LOWEST_PRECEDENCE - 20)
@Slf4j
public class TracingFilter extends OncePerRequestFilter {

    public static final String TRACE_ID = "traceId";
    public static final String SPAN_ID = "spanId";
    public static final String APPLICATION_NAME = "applicationName";

    private final String applicationName;
    private final UUIDService uuidService;

    public TracingFilter(@Value("${spring.application.name}") final String applicationName,
                         final UUIDService uuidService) {
        super();
        this.applicationName = applicationName;
        this.uuidService = uuidService;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request,
                                    final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        final String previousApplicationName = MDC.get(APPLICATION_NAME);
        final String previousCorrelationId = MDC.get(CorrelationId.HEADER);
        final String previousTraceId = MDC.get(TRACE_ID);
        final String previousSpanId = MDC.get(SPAN_ID);
        try {
            MDC.put(APPLICATION_NAME, applicationName);
            final String correlationId = resolveCorrelationId(request);
            request.setAttribute(CorrelationId.HEADER, correlationId);
            MDC.put(CorrelationId.HEADER, correlationId);
            response.setHeader(CorrelationId.HEADER, correlationId);
            passThrough(request, response, TRACE_ID);
            passThrough(request, response, SPAN_ID);
            filterChain.doFilter(request, response);
        } finally {
            restore(APPLICATION_NAME, previousApplicationName);
            restore(CorrelationId.HEADER, previousCorrelationId);
            restore(TRACE_ID, previousTraceId);
            restore(SPAN_ID, previousSpanId);
        }
    }

    private String resolveCorrelationId(final HttpServletRequest request) {
        final Object alreadyResolved = request.getAttribute(CorrelationId.HEADER);
        String correlationId = alreadyResolved instanceof String resolved
                ? resolved
                : request.getHeader(CorrelationId.HEADER);
        if (!CorrelationId.isValid(correlationId)) {
            correlationId = uuidService.randomString();
            log.info("No usable X-Correlation-Id header. Generated correlationId:{}", correlationId);
        }
        return correlationId;
    }

    private void passThrough(final HttpServletRequest request,
                             final HttpServletResponse response,
                             final String header) {
        final String value = request.getHeader(header);
        if (value != null) {
            MDC.put(header, value);
            response.setHeader(header, value);
        }
    }

    // Spring Boot's OpenTelemetry integration owns traceId and spanId in MDC, so put back what was
    // there rather than clearing the key.
    private void restore(final String key, final String previous) {
        if (previous == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previous);
        }
    }
}
