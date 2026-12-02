package uk.gov.hmcts.cp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.net.http.HttpClient;

@Configuration
public class AppConfig {

    @Value("${spring.application.name:service-cp-crime-prosecution-case-details}")
    private String applicationName;

    @Bean
    public RestTemplate restTemplate(final RestTemplateBuilder restTemplateBuilder,
                                     final OutboundTracingInterceptor outboundTracingInterceptor) {
        return restTemplateBuilder
                .additionalInterceptors(outboundTracingInterceptor)
                .build();
    }

    @Bean
    public HttpClient httpClient() {
        return HttpClient.newHttpClient();
    }
}

