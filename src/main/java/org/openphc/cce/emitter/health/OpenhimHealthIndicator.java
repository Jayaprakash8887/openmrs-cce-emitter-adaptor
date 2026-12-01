package org.openphc.cce.emitter.health;

import lombok.RequiredArgsConstructor;
import org.openphc.cce.emitter.config.EmitterProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClient;

@Component("openhim")
// In Beckn mode OpenHIM is not on the path; OnixHealthIndicator checks the onix callers instead.
@ConditionalOnProperty(prefix = "emitter", name = "target", havingValue = "openhim")
public class OpenhimHealthIndicator implements HealthIndicator {

    private final EmitterProperties properties;
    private final RestClient restClient;
    private final RestClient trustAllRestClient;

    public OpenhimHealthIndicator(EmitterProperties properties,
                                  RestClient restClient,
                                  @Qualifier("trustAllRestClient") RestClient trustAllRestClient) {
        this.properties = properties;
        this.restClient = restClient;
        this.trustAllRestClient = trustAllRestClient;
    }

    @Override
    public Health health() {
        EmitterProperties.OpenhimConfig openhim = properties.getOpenhim();
        String url = openhim.getBaseUrl();
        RestClient client = openhim.isSslTrustAll() ? trustAllRestClient : restClient;
        long start = System.currentTimeMillis();
        try {
            ResponseEntity<Void> response = client.head().uri(url).accept(MediaType.APPLICATION_JSON, new MediaType("application", "*+json")).retrieve().toBodilessEntity();
            long elapsed = System.currentTimeMillis() - start;
            int code = response.getStatusCode().value();
            if (response.getStatusCode().is2xxSuccessful() || response.getStatusCode().is3xxRedirection()) {
                return Health.up()
                        .withDetail("openhimName", openhim.getName())
                        .withDetail("url", url)
                        .withDetail("responseTimeMs", elapsed)
                        .build();
            }
            return Health.unknown().withDetail("status", code).withDetail("url", url).build();
        } catch (RestClientResponseException e) {
            return Health.unknown().withDetail("status", e.getStatusCode().value()).withDetail("url", url).build();
        } catch (Exception e) {
            return Health.down(e).withDetail("url", url).build();
        }
    }
}
