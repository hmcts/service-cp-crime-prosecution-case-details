package uk.gov.hmcts.cp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.net.http.HttpClient;
import java.util.List;

@Configuration
public class AppConfig {

    @Value("${spring.application.name:service-cp-crime-prosecution-case-details}")
    private String applicationName;

    @Bean
    public RestTemplate restTemplate(final OutboundTracingInterceptor outboundTracingInterceptor) {
        final RestTemplate restTemplate = new RestTemplate();
        restTemplate.setInterceptors(List.of(outboundTracingInterceptor));
        return restTemplate;
    }

    @Bean
    public HttpClient httpClient() {
        return HttpClient.newHttpClient();
    }
}

