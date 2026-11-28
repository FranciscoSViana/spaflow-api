package com.spaflow.customer.integration.otp.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

public final class MailpitTestClient {

    private static final Pattern OTP_PATTERN = Pattern.compile("(?<![0-9])[0-9]{6}(?![0-9])");

    private final HttpClient client;
    private final JsonMapper mapper = new JsonMapper();
    private final String baseUrl;

    public MailpitTestClient(
            HttpClient client,
            String baseUrl
    ) {
        this.client = client;
        this.baseUrl = baseUrl;
    }

    public void clear() throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/v1/messages"))
                .timeout(Duration.ofSeconds(5))
                .DELETE()
                .build();

        var response = client.send(
                request,
                HttpResponse.BodyHandlers.discarding()
        );

        assertThat(response.statusCode())
                .isIn(200, 204);
    }

    public JsonNode messages() throws Exception {

        return get("/api/v1/messages");
    }

    public void assertNoMessages() throws Exception {

        assertThat(messages().path("total").asInt(-1))
                .isZero();
    }

    public String awaitOtp(String destination) {

        return await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(250))
                .until(
                        () -> findOtp(destination),
                        code -> code != null
                );
    }

    private String findOtp(String destination)
            throws Exception {

        JsonNode messages = messages().path("messages");

        assertThat(messages.isArray()).isTrue();

        for (JsonNode summary : messages) {

            String id = summary.path("ID").stringValue();

            JsonNode message =
                    get("/api/v1/message/" + id);

            JsonNode recipients = message.path("To");

            for (JsonNode recipient : recipients) {

                if (destination.equals(
                        recipient.path("Address").stringValue()
                )) {

                    String text =
                            message.path("Text").stringValue();

                    var matcher = OTP_PATTERN.matcher(text);

                    assertThat(matcher.find()).isTrue();

                    return matcher.group();
                }
            }
        }

        return null;
    }

    private JsonNode get(String path) throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        var response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        assertThat(response.statusCode())
                .isEqualTo(200);

        return mapper.readTree(response.body());
    }
}
