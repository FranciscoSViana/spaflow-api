package com.spaflow.customer.integration.otp.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

public final class WireMockSmsTestClient {

    private static final String MESSAGES_PATH =
            "/v1/messages";

    private static final Pattern OTP_PATTERN =
            Pattern.compile("(?<![0-9])[0-9]{6}(?![0-9])");

    private final HttpClient client;
    private final JsonMapper mapper = new JsonMapper();
    private final String baseUrl;

    public WireMockSmsTestClient(
            HttpClient client,
            String baseUrl
    ) {
        this.client = client;
        this.baseUrl = baseUrl;
    }

    public void reset() throws Exception {

        post("/__admin/reset", null);
    }

    public void stubAccepted() throws Exception {

        stubResponse(202, null);
    }

    public void stubResponse(
            int status,
            String retryAfter
    ) throws Exception {

        Map<String, String> headers = new HashMap<>();

        headers.put(
                "Content-Type",
                "application/json"
        );

        if (retryAfter != null) {

            headers.put(
                    "Retry-After",
                    retryAfter
            );
        }

        Map<String, Object> response = new HashMap<>();

        response.put("status", status);
        response.put("headers", headers);

        response.put(
                "body",
                status == 202
                        ? """
                        {"messageId":"test-message","status":"ACCEPTED"}
                        """
                        : """
                        {"error":"test-provider-error"}
                        """
        );

        post(
                "/__admin/mappings",
                Map.of(
                        "request",
                        Map.of(
                                "method", "POST",
                                "urlPath", MESSAGES_PATH
                        ),
                        "response",
                        response
                )
        );
    }

    public JsonNode requests() throws Exception {

        String body = post(
                "/__admin/requests/find",
                Map.of(
                        "method", "POST",
                        "urlPath", MESSAGES_PATH
                )
        );

        JsonNode requests = mapper.readTree(body)
                .path("requests");

        assertThat(requests.isArray()).isTrue();

        return requests;
    }

    public void assertRequestCount(int expected)
            throws Exception {

        assertThat(requests().size())
                .isEqualTo(expected);
    }

    public String receivedOtp(String destination)
            throws Exception {

        JsonNode requests = requests();

        assertThat(requests.size()).isEqualTo(1);

        JsonNode request = requests.get(0);

        JsonNode body = mapper.readTree(
                request.path("body").asText()
        );

        assertThat(body.path("to").asText())
                .isEqualTo(destination);

        String message = body.path("message").asText();

        assertThat(message)
                .contains("SpaFlow")
                .contains("Nao compartilhe");

        var matcher = OTP_PATTERN.matcher(message);

        assertThat(matcher.find()).isTrue();

        return matcher.group();
    }

    private String post(
            String path,
            Object body
    ) throws Exception {

        HttpRequest.BodyPublisher publisher =
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(body)
                );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(5))
                .header(
                        "Content-Type",
                        "application/json"
                )
                .POST(publisher)
                .build();

        var response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        assertThat(response.statusCode())
                .isIn(200, 201, 204);

        return response.body();
    }
}
