package com.spaflow.customer.adapter.out.notification.sms;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(
        SmsNotificationProperties.class
)
public class SmsHttpClientConfig {

    @Bean(
            name = "smsHttpClient",
            destroyMethod = "close"
    )
    public HttpClient smsHttpClient(
            SmsNotificationProperties properties
    ) {

        return HttpClient.newBuilder()

                .version(
                        HttpClient.Version.HTTP_1_1
                )

                .connectTimeout(
                        properties.connectTimeout()
                )

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .build();
    }

    @Bean("smsRestClient")
    public RestClient smsRestClient(
            SmsNotificationProperties properties,

            @Qualifier("smsHttpClient")
            HttpClient httpClient
    ) {

        var requestFactory =
                new JdkClientHttpRequestFactory(
                        httpClient
                );

        requestFactory.setReadTimeout(
                properties.readTimeout()
        );

        return RestClient.builder()

                .baseUrl(
                        properties.baseUrl().toString()
                )

                .requestFactory(
                        requestFactory
                )

                .defaultHeader(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + properties.apiToken()
                )

                .defaultHeader(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                )

                .defaultHeader(
                        HttpHeaders.ACCEPT,
                        MediaType.APPLICATION_JSON_VALUE
                )

                .build();
    }
}
