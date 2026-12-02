package uk.gov.hmcts.cp.filters.tracing;

import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class UUIDService {

    public String randomString() {
        return UUID.randomUUID().toString();
    }
}
