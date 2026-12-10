package uk.gov.hmcts.cp.filters.tracing;

import org.springframework.stereotype.Service;

import java.util.UUID;

// Wraps UUID.randomUUID() so it can be mocked in unit tests
@Service
public class UUIDService {

    public String randomString() {
        return UUID.randomUUID().toString();
    }
}
