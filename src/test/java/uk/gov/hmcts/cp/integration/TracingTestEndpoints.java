package uk.gov.hmcts.cp.integration;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.atomic.AtomicReference;

import static uk.gov.hmcts.cp.filters.tracing.CorrelationId.HEADER;

@TestConfiguration
@RestController
public class TracingTestEndpoints {

    public static final String ECHO = "/test/echo";
    public static final String RECEIVED = "received";

    private final AtomicReference<String> lastCorrelationId = new AtomicReference<>();

    @GetMapping(ECHO)
    public String echoCorrelationId(final HttpServletRequest request) {
        lastCorrelationId.set(request.getHeader(HEADER));
        return RECEIVED;
    }

    public String lastCorrelationId() {
        return lastCorrelationId.get();
    }

    public void forget() {
        lastCorrelationId.set(null);
    }
}
