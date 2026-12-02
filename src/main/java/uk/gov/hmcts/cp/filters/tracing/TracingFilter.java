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
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class TracingFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_KEY = "X-Correlation-Id";
    public static final String APPLICATION_NAME = "applicationName";

    private static final String ACTUATOR_PATH = "/actuator";

    private final String applicationName;
    private final UUIDService uuidService;

    public TracingFilter(@Value("${spring.application.name}") final String applicationName,
                         final UUIDService uuidService) {
        super();
        this.applicationName = applicationName;
        this.uuidService = uuidService;
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request,
                                    final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        MDC.put(APPLICATION_NAME, applicationName);
        if (isUntracedPath(request.getRequestURI())) {
            filterChain.doFilter(request, response);
        } else {
            try {
                final String correlationId = correlationIdFrom(request);
                MDC.put(CORRELATION_ID_KEY, correlationId);
                response.setHeader(CORRELATION_ID_KEY, correlationId);
                filterChain.doFilter(request, response);
            } finally {
                MDC.remove(CORRELATION_ID_KEY);
            }
        }
    }

    private boolean isUntracedPath(final String path) {
        return "/".equals(path) || ACTUATOR_PATH.equals(path) || path.startsWith(ACTUATOR_PATH + "/");
    }

    private String correlationIdFrom(final HttpServletRequest request) {
        final String inbound = request.getHeader(CORRELATION_ID_KEY);
        final String correlationId;
        if (inbound == null || inbound.isBlank()) {
            correlationId = uuidService.randomString();
            log.info("No X-Correlation-Id header, generated {}", correlationId);
        } else {
            correlationId = inbound;
        }
        return correlationId;
    }
}
