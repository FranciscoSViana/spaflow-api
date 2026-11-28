package com.spaflow.customer.adapter.out.notification.sms;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class HttpSmsOtpSenderIntegrationTest {

    private static final int HTTP_PORT = 8080;

    private static final String MESSAGES_PATH = "/v1/messages";

    private static final String PHONE = "+5511999999999";

    private static final String CODE = "123456";

    private static final String TOKEN = "spaflow-integration-test-token";

    private static final String REDIRECT_PATH = "/unexpected-redirect";

    private final List<HttpClient> smsHttpClients = new ArrayList<>();

    @Container
    static final GenericContainer<?> WIREMOCK =
            new GenericContainer<>(
                    DockerImageName.parse(
                            "wiremock/wiremock:3.12.1"
                    )
            )
                    .withExposedPorts(HTTP_PORT)
                    .waitingFor(
                            Wait.forHttp("/__admin/mappings")
                                    .forPort(HTTP_PORT)
                                    .forStatusCode(200)
                    )
                    .withStartupTimeout(
                            Duration.ofSeconds(60)
                    );

    private final JsonMapper jsonMapper =
            JsonMapper.builder().build();

    private final HttpClient adminClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private HttpSmsOtpSender sender;

    @BeforeEach
    void setUp() throws Exception {

        resetWireMock();

        sender = createSender(
                Duration.ofSeconds(3),
                Duration.ofSeconds(5)
        );
    }

    @AfterEach
    void closeHttpClients() {

        try {

            for (HttpClient client : smsHttpClients) {

                client.shutdownNow();
            }

        } finally {

            smsHttpClients.clear();

            adminClient.shutdownNow();
        }
    }

    private String baseUrl() {

        return "http://"
                + WIREMOCK.getHost()
                + ":"
                + WIREMOCK.getMappedPort(HTTP_PORT);
    }

    private HttpSmsOtpSender createSender(
            Duration connectTimeout,
            Duration readTimeout
    ) {

        return createSender(
                URI.create(baseUrl()),
                connectTimeout,
                readTimeout
        );
    }

    private HttpSmsOtpSender createSender(
            URI providerBaseUrl,
            Duration connectTimeout,
            Duration readTimeout
    ) {

        var properties = new SmsNotificationProperties(
                providerBaseUrl,
                MESSAGES_PATH,
                TOKEN,
                connectTimeout,
                readTimeout
        );

        var config = new SmsHttpClientConfig();

        HttpClient httpClient =
                config.smsHttpClient(properties);

        smsHttpClients.add(httpClient);

        RestClient restClient =
                config.smsRestClient(
                        properties,
                        httpClient
                );

        return new HttpSmsOtpSender(
                restClient,
                properties,
                new OtpSmsTemplate(),
                new SmsFailureClassifier()
        );
    }

    private URI adminUri(String path) {

        return URI.create(
                baseUrl() + path
        );
    }

    private HttpResponse<String> adminRequest(
            String method,
            String path,
            Object body
    ) throws Exception {

        HttpRequest.Builder builder =
                HttpRequest.newBuilder()
                        .uri(adminUri(path))
                        .timeout(Duration.ofSeconds(5))
                        .header(
                                HttpHeaders.CONTENT_TYPE,
                                MediaType.APPLICATION_JSON_VALUE
                        );

        HttpRequest.BodyPublisher publisher =
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(
                        jsonMapper.writeValueAsString(body),
                        StandardCharsets.UTF_8
                );

        HttpRequest request =
                builder.method(method, publisher)
                        .build();

        return adminClient.send(
                request,
                HttpResponse.BodyHandlers.ofString(
                        StandardCharsets.UTF_8
                )
        );
    }

    private void resetWireMock() throws Exception {

        var response = adminRequest(
                "POST",
                "/__admin/reset",
                null
        );

        assertThat(response.statusCode())
                .isIn(200, 204);
    }

    private void registerStub(
            String method,
            String path,
            int status,
            Map<String, String> headers,
            String body
    ) throws Exception {

        Map<String, Object> response =
                new HashMap<>();

        response.put("status", status);

        response.put("headers", headers);

        if (body != null) {

            response.put("body", body);
        }

        Map<String, Object> mapping = Map.of(

                "request", Map.of(
                        "method", method,
                        "urlPath", path
                ),

                "response", response
        );

        var result = adminRequest(
                "POST",
                "/__admin/mappings",
                mapping
        );

        assertThat(result.statusCode())
                .isIn(200, 201);
    }

    private void stubSms(
            int status
    ) throws Exception {

        registerStub(
                "POST",
                MESSAGES_PATH,
                status,
                Map.of(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                ),
                """
                        {
                            "messageId": "integration-sms-001",
                            "status": "ACCEPTED"
                        }
                        """
        );
    }

    private void stubSmsWithRetryAfter(
            int status,
            String retryAfter
    ) throws Exception {

        registerStub(
                "POST",
                MESSAGES_PATH,
                status,
                Map.of(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE,

                        HttpHeaders.RETRY_AFTER,
                        retryAfter
                ),
                """
                        {
                            "error": "Temporary provider failure"
                        }
                        """
        );
    }

    private JsonNode findRequests(
            String path
    ) throws Exception {

        var response = adminRequest(
                "POST",
                "/__admin/requests/find",
                Map.of("urlPath", path)
        );

        assertThat(response.statusCode())
                .isEqualTo(200);

        JsonNode requests =
                jsonMapper.readTree(response.body())
                        .path("requests");

        assertThat(requests.isArray())
                .isTrue();

        return requests;
    }

    private void assertRequestCount(
            String path,
            int expected
    ) throws Exception {

        assertThat(
                findRequests(path).size()
        ).isEqualTo(expected);
    }

    private void assertSmsRequest(
            String destination,
            String code
    ) throws Exception {

        JsonNode requests =
                findRequests(MESSAGES_PATH);

        assertThat(requests.size())
                .isEqualTo(1);

        JsonNode request =
                requests.get(0);

        assertThat(
                request.path("method").stringValue()
        ).isEqualTo("POST");

        assertThat(
                request.path("url").stringValue()
        ).isEqualTo(MESSAGES_PATH);

        JsonNode headers =
                request.path("headers");

        assertThat(
                headerValue(
                        headers,
                        HttpHeaders.AUTHORIZATION
                )
        ).isEqualTo("Bearer " + TOKEN);

        assertThat(
                headerValue(
                        headers,
                        HttpHeaders.CONTENT_TYPE
                )
        ).startsWith(
                MediaType.APPLICATION_JSON_VALUE
        );

        assertThat(
                headerValue(
                        headers,
                        HttpHeaders.ACCEPT
                )
        ).contains(
                MediaType.APPLICATION_JSON_VALUE
        );

        JsonNode payload =
                jsonMapper.readTree(
                        request.path("body").stringValue()
                );

        assertThat(payload.isObject())
                .isTrue();

        assertThat(payload.size())
                .isEqualTo(2);

        assertThat(
                payload.path("to").stringValue()
        ).isEqualTo(destination);

        assertThat(
                payload.path("message").stringValue()
        ).isEqualTo(
                new OtpSmsTemplate().body(code)
        );

        assertThat(
                payload.path("message").stringValue()
        )
                .contains(code)
                .contains("Nao compartilhe");
    }

    private String headerValue(
            JsonNode headers,
            String name
    ) {

        for (var entry : headers.properties()) {

            if (entry.getKey().equalsIgnoreCase(name)) {

                JsonNode value = entry.getValue();

                if (value.isArray()) {

                    return value.path(0).stringValue();
                }

                return value.stringValue();
            }
        }

        return "";
    }

    private NotificationProviderException captureFailure(
            String phone,
            String code
    ) {

        var failure = catchThrowableOfType(
                NotificationProviderException.class,
                () -> sender.send(phone, code)
        );

        assertThat(failure)
                .isNotNull();

        return failure;
    }

    private void assertFailure(
            NotificationProviderException failure,
            boolean retryable,
            String errorCode
    ) {

        assertThat(failure.isRetryable())
                .isEqualTo(retryable);

        assertThat(failure.errorCode())
                .isEqualTo(errorCode);

        assertThat(failure.getMessage())
                .isEqualTo(errorCode);

        assertThat(failure.getCause())
                .isNull();
    }

    private void registerCustomSmsResponse(
            Map<String, Object> response
    ) throws Exception {

        Map<String, Object> mapping = Map.of(

                "request", Map.of(
                        "method", "POST",
                        "urlPath", MESSAGES_PATH
                ),

                "response", response
        );

        var result = adminRequest(
                "POST",
                "/__admin/mappings",
                mapping
        );

        assertThat(result.statusCode())
                .isIn(200, 201);
    }

    private int findUnusedLocalPort() throws Exception {

        try (ServerSocket socket = new ServerSocket(
                0,
                1,
                InetAddress.getByName("127.0.0.1")
        )) {

            return socket.getLocalPort();
        }
    }

    // CT01

    @Test
    void shouldSendOtpThroughRealHttpConnection()
            throws Exception {

        stubSms(202);

        sender.send(
                PHONE,
                CODE
        );

        assertSmsRequest(
                PHONE,
                CODE
        );
    }

    // CT02

    @Test
    void shouldPreserveLeadingZeros()
            throws Exception {

        stubSms(202);

        sender.send(PHONE, "000123");

        assertSmsRequest(PHONE, "000123");
    }

    // CT03

    @Test
    void shouldRejectInvalidPhoneWithoutHttpRequest()
            throws Exception {

        stubSms(202);

        var failure = captureFailure(
                "11999999999",
                CODE
        );

        assertFailure(
                failure,
                false,
                "SMS_INVALID_DESTINATION"
        );

        assertRequestCount(MESSAGES_PATH, 0);
    }

    // CT04

    @Test
    void shouldRejectInvalidOtpWithoutHttpRequest()
            throws Exception {

        stubSms(202);

        var failure = captureFailure(
                PHONE,
                "12345"
        );

        assertFailure(
                failure,
                false,
                "SMS_INVALID_OTP"
        );

        assertRequestCount(MESSAGES_PATH, 0);
    }

    // CT05 a CT12

    @ParameterizedTest
    @CsvSource({
            "400, false, SMS_INVALID_REQUEST",
            "401, false, SMS_AUTH_FAILED",
            "403, false, SMS_AUTH_FAILED",
            "404, false, SMS_ENDPOINT_NOT_FOUND",
            "429, true, SMS_RATE_LIMITED",
            "503, true, SMS_PROVIDER_UNAVAILABLE",
            "500, true, SMS_PROVIDER_UNAVAILABLE",
            "200, false, SMS_UNEXPECTED_STATUS"
    })
    void shouldClassifyRealHttpResponse(
            int status,
            boolean retryable,
            String errorCode
    ) throws Exception {

        stubSms(status);

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                retryable,
                errorCode
        );

        assertThat(failure.retryAfter())
                .isEmpty();

        assertSmsRequest(PHONE, CODE);
    }

    // CT13

    @Test
    void shouldPropagateRateLimitRetryAfter()
            throws Exception {

        stubSmsWithRetryAfter(
                429,
                "10"
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_RATE_LIMITED"
        );

        assertThat(failure.retryAfter())
                .contains(Duration.ofSeconds(10));

        assertRequestCount(MESSAGES_PATH, 1);
    }

    // CT14

    @Test
    void shouldPropagateUnavailableRetryAfter()
            throws Exception {

        stubSmsWithRetryAfter(
                503,
                "30"
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_PROVIDER_UNAVAILABLE"
        );

        assertThat(failure.retryAfter())
                .contains(Duration.ofSeconds(30));

        assertRequestCount(MESSAGES_PATH, 1);
    }

    // CT15

    @Test
    void shouldNotFollowUnexpectedRedirect()
            throws Exception {

        registerStub(
                "POST",
                MESSAGES_PATH,
                302,
                Map.of(
                        HttpHeaders.LOCATION,
                        baseUrl() + REDIRECT_PATH
                ),
                null
        );

        registerStub(
                "GET",
                REDIRECT_PATH,
                202,
                Map.of(),
                null
        );

        registerStub(
                "POST",
                REDIRECT_PATH,
                202,
                Map.of(),
                null
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                false,
                "SMS_UNEXPECTED_REDIRECT"
        );

        assertRequestCount(MESSAGES_PATH, 1);

        assertRequestCount(REDIRECT_PATH, 0);
    }

    // CT16

    @Test
    void shouldNotExposeSensitiveProviderResponse()
            throws Exception {

        String sensitiveResponse =
                jsonMapper.writeValueAsString(
                        Map.of(
                                "phone", PHONE,
                                "code", CODE,
                                "token", TOKEN
                        )
                );

        registerStub(
                "POST",
                MESSAGES_PATH,
                400,
                Map.of(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                ),
                sensitiveResponse
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                false,
                "SMS_INVALID_REQUEST"
        );

        assertThat(failure.toString())
                .doesNotContain(
                        PHONE,
                        CODE,
                        TOKEN
                );

        assertRequestCount(MESSAGES_PATH, 1);
    }

    // CT17

    @Test
    void shouldClassifyRealHttpReadTimeout()
            throws Exception {

        registerCustomSmsResponse(
                Map.of(
                        "status", 202,

                        "fixedDelayMilliseconds", 3000,

                        "headers", Map.of(
                                HttpHeaders.CONTENT_TYPE,
                                MediaType.APPLICATION_JSON_VALUE
                        ),

                        "body", """
                                {
                                    "status": "ACCEPTED"
                                }
                                """
                )
        );

        sender = createSender(
                Duration.ofSeconds(3),
                Duration.ofMillis(500)
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_TIMEOUT"
        );

        assertThat(failure.retryAfter())
                .isEmpty();

        assertThat(failure.toString())
                .doesNotContain(
                        PHONE,
                        CODE,
                        TOKEN
                );
    }

    // CT18

    @Test
    void shouldClassifyRealConnectionRefused()
            throws Exception {

        int unusedPort = findUnusedLocalPort();

        URI unavailableProvider = URI.create(
                "http://127.0.0.1:" + unusedPort
        );

        sender = createSender(
                unavailableProvider,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_CONNECTION_FAILED"
        );

        assertThat(failure.retryAfter())
                .isEmpty();

        assertThat(failure.toString())
                .doesNotContain(
                        PHONE,
                        CODE,
                        TOKEN
                );
    }

    // CT19

    @Test
    void shouldClassifyConnectionResetByProvider()
            throws Exception {

        registerCustomSmsResponse(
                Map.of(
                        "fault",
                        "CONNECTION_RESET_BY_PEER"
                )
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_TRANSPORT_ERROR"
        );

        assertThat(failure.retryAfter())
                .isEmpty();

        assertThat(failure.toString())
                .doesNotContain(
                        PHONE,
                        CODE,
                        TOKEN
                );
    }

    // CT20

    @Test
    void shouldSendAfterProviderRecoversFromUnavailable()
            throws Exception {

        stubSms(503);

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_PROVIDER_UNAVAILABLE"
        );

        assertRequestCount(
                MESSAGES_PATH,
                1
        );

        resetWireMock();

        stubSms(202);

        sender.send(
                PHONE,
                CODE
        );

        assertSmsRequest(
                PHONE,
                CODE
        );
    }

    // CT21

    @Test
    void shouldSendAfterProviderRecoversFromRateLimit()
            throws Exception {

        stubSmsWithRetryAfter(
                429,
                "10"
        );

        var failure = captureFailure(
                PHONE,
                CODE
        );

        assertFailure(
                failure,
                true,
                "SMS_RATE_LIMITED"
        );

        assertThat(failure.retryAfter())
                .contains(Duration.ofSeconds(10));

        assertRequestCount(
                MESSAGES_PATH,
                1
        );

        resetWireMock();

        stubSms(202);

        sender.send(
                PHONE,
                CODE
        );

        assertSmsRequest(
                PHONE,
                CODE
        );
    }
}
