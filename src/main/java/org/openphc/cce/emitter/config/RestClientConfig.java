package org.openphc.cce.emitter.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.DefaultUriBuilderFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.HttpURLConnection;
import java.security.cert.X509Certificate;
import java.time.Duration;

/**
 * The HTTP clients for OpenMRS and OpenHIM.
 *
 * <p>They are {@link RestClient}s. They replace the RestTemplates, which Spring Framework 7.1
 * deprecates. They send the same requests as the RestTemplates did:
 * <ul>
 *   <li>The same request factory and timeouts.</li>
 *   <li>The same URL encoding ({@code URI_COMPONENT}, RestTemplate's mode).</li>
 *   <li>The same default {@code Accept} header. A call that sets its own {@code Accept} keeps it.</li>
 *   <li>The same errors: a 4xx or 5xx throws {@code RestClientResponseException}, and a network
 *       failure throws {@code ResourceAccessException}.</li>
 * </ul>
 */
@Configuration
public class RestClientConfig {

    /** The {@code Accept} header RestTemplate sent when it read a response as a String. */
    static final String DEFAULT_ACCEPT = "text/plain, application/json, application/*+json, */*";

    private static final Logger log = LoggerFactory.getLogger(RestClientConfig.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    @Bean
    public RestClient restClient() {
        return newBuilder(defaultFactory()).build();
    }

    @Bean(name = "trustAllRestClient")
    public RestClient trustAllRestClient() {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{new TrustAllManager()}, new java.security.SecureRandom());
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
                @Override
                protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws java.io.IOException {
                    if (connection instanceof HttpsURLConnection https) {
                        https.setSSLSocketFactory(sslContext.getSocketFactory());
                        https.setHostnameVerifier((hostname, session) -> true);
                    }
                    super.prepareConnection(connection, httpMethod);
                }
            };
            applyTimeouts(factory);
            return newBuilder(factory).build();
        } catch (Exception e) {
            log.warn("Failed to build trust-all SSL context, falling back to the standard client: {}", e.getMessage());
            return newBuilder(defaultFactory()).build();
        }
    }

    /** A RestClient builder that sends requests the way RestTemplate did. */
    public static RestClient.Builder newBuilder(ClientHttpRequestFactory factory) {
        DefaultUriBuilderFactory uris = new DefaultUriBuilderFactory();
        uris.setEncodingMode(DefaultUriBuilderFactory.EncodingMode.URI_COMPONENT);
        return RestClient.builder()
                .requestFactory(factory)
                .uriBuilderFactory(uris)
                .defaultHeader(HttpHeaders.ACCEPT, DEFAULT_ACCEPT);
    }

    private static SimpleClientHttpRequestFactory defaultFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        applyTimeouts(factory);
        return factory;
    }

    private static void applyTimeouts(SimpleClientHttpRequestFactory factory) {
        factory.setConnectTimeout((int) CONNECT_TIMEOUT.toMillis());
        factory.setReadTimeout((int) READ_TIMEOUT.toMillis());
    }

    private static final class TrustAllManager implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) { }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) { }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
