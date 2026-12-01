package org.openphc.cce.emitter.config;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.cce.emitter.config.EmitterProperties.OAuth2Config;
import org.openphc.cce.emitter.service.AuthService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The RestClients must send what the RestTemplates sent: the same URL encoding, the same Accept
 * header and the same form body, and fail with the same exceptions.
 */
class RestClientConfigTest {

    private WireMockServer server;
    private final RestClient client = new RestClientConfig().restClient();

    @BeforeEach
    void start() {
        server = new WireMockServer(options().dynamicPort());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void keepsRestTemplatesUrlEncodingAndAcceptHeader() {
        server.stubFor(any(anyUrl()).willReturn(okJson("{}")));

        client.get().uri(server.baseUrl() + "/ws/rest/v1/encounter/e1?v=custom:(uuid,orders:(uuid,action))&q=a b")
                .retrieve().toEntity(String.class);

        LoggedRequest request = only();
        // Measured with RestTemplate before the change: the same URL and the same Accept header.
        assertEquals("/ws/rest/v1/encounter/e1?v=custom:(uuid,orders:(uuid,action))&q=a%20b", request.getUrl());
        assertEquals(RestClientConfig.DEFAULT_ACCEPT, request.getHeader(HttpHeaders.ACCEPT));
    }

    @Test
    void aCallThatSetsItsOwnAcceptHeaderKeepsIt() {
        server.stubFor(any(anyUrl()).willReturn(okJson("{}")));
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));

        client.get().uri(server.baseUrl() + "/fhir").headers(h -> h.addAll(headers)).retrieve().toEntity(String.class);

        assertEquals("application/json", only().getHeader(HttpHeaders.ACCEPT));
    }

    @Test
    void aJsonBodyIsSentAsItIs() {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(202)));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String json = "{\"resourceType\":\"Encounter\",\"id\":\"e1\"}";

        client.post().uri(server.baseUrl() + "/openhim/Encounter").headers(h -> h.addAll(headers)).body(json)
                .retrieve().toEntity(String.class);

        LoggedRequest request = only();
        assertEquals(json, request.getBodyAsString());
        assertEquals("application/json", request.getHeader(HttpHeaders.CONTENT_TYPE));
    }

    @Test
    void theTokenRequestIsAForm() {
        server.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":300}")));
        OAuth2Config oauth2 = new OAuth2Config();
        oauth2.setTokenUrl(server.baseUrl() + "/token");
        oauth2.setClientId("emitter");
        oauth2.setClientSecret("s3cret");
        oauth2.setScope("read write");

        assertEquals("t1", new AuthService(client).getOAuth2Token(oauth2));

        LoggedRequest request = only();
        assertEquals("grant_type=client_credentials&client_id=emitter&client_secret=s3cret&scope=read+write",
                request.getBodyAsString());
        assertTrue(request.getHeader(HttpHeaders.CONTENT_TYPE).startsWith("application/x-www-form-urlencoded"));
    }

    @Test
    void aServerErrorThrowsAsBefore() {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(500).withBody("boom")));

        HttpServerErrorException e = assertThrows(HttpServerErrorException.class,
                () -> client.get().uri(server.baseUrl() + "/x").retrieve().toEntity(String.class));
        assertEquals("boom", e.getResponseBodyAsString());
    }

    @Test
    void noServerThrowsResourceAccessException() {
        String url = server.baseUrl() + "/x";
        server.stop();

        assertThrows(ResourceAccessException.class, () -> client.get().uri(url).retrieve().toEntity(String.class));
    }

    @Test
    void theTrustAllClientWorksToo() {
        server.stubFor(any(anyUrl()).willReturn(okJson("{}")));

        assertEquals(200, new RestClientConfig().trustAllRestClient().get().uri(server.baseUrl() + "/x")
                .retrieve().toEntity(String.class).getStatusCode().value());
    }

    private LoggedRequest only() {
        List<LoggedRequest> requests = server.findAll(anyRequestedFor(anyUrl()));
        assertEquals(1, requests.size());
        return requests.get(0);
    }
}
