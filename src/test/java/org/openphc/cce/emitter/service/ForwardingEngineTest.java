package org.openphc.cce.emitter.service;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.cce.emitter.config.EmitterProperties;
import org.openphc.cce.emitter.config.RestClientConfig;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** The retry rules of the OpenHIM forward, now on RestClient. */
class ForwardingEngineTest {

    private static final String BODY = "{\"resourceType\":\"Encounter\",\"id\":\"e1\"}";

    private WireMockServer openhim;
    private ForwardingEngine engine;

    @BeforeEach
    void setUp() {
        openhim = new WireMockServer(options().dynamicPort());
        openhim.start();
        EmitterProperties properties = new EmitterProperties();
        properties.getOpenhim().setBaseUrl(openhim.baseUrl() + "/cce");
        properties.getOpenhim().getRetry().setMaxAttempts(3);
        properties.getOpenhim().getRetry().setBackoffMs(0);
        RestClient client = new RestClientConfig().restClient();
        engine = new ForwardingEngine(properties, client, client, mock(AuthService.class), new SimpleMeterRegistry());
    }

    @AfterEach
    void tearDown() {
        openhim.stop();
    }

    @Test
    void aServerErrorIsRetriedAndTheBodyIsSentAsItIs() {
        openhim.stubFor(post("/cce/Encounter").inScenario("retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("up"));
        openhim.stubFor(post("/cce/Encounter").inScenario("retry").whenScenarioStateIs("up")
                .willReturn(aResponse().withStatus(202)));

        ForwardResult result = engine.forward(BODY, "Encounter", "e1");

        assertEquals("forwarded", result.status());
        assertEquals(202, result.statusCode());
        openhim.verify(2, postRequestedFor(urlEqualTo("/cce/Encounter"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalTo(BODY)));
    }

    @Test
    void aClientErrorIsNotRetried() {
        openhim.stubFor(post("/cce/Encounter").willReturn(aResponse().withStatus(400).withBody("bad bundle")));

        ForwardResult result = engine.forward(BODY, "Encounter", "e1");

        assertEquals(400, result.statusCode());
        assertEquals("bad bundle", result.responseBody());
        openhim.verify(1, postRequestedFor(urlEqualTo("/cce/Encounter")));
    }

    @Test
    void tooManyRequestsIsRetriedUntilTheLastAttempt() {
        openhim.stubFor(post("/cce/Encounter").willReturn(aResponse().withStatus(429)));

        ForwardResult result = engine.forward(BODY, "Encounter", "e1");

        assertEquals(429, result.statusCode());
        openhim.verify(3, postRequestedFor(urlEqualTo("/cce/Encounter")));
    }

    @Test
    void noServerIsUnreachable() {
        openhim.stop();

        assertEquals("unreachable after 3 attempt(s)", engine.forward(BODY, "Encounter", "e1").status());
    }
}
