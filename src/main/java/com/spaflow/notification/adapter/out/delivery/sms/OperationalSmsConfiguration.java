package com.spaflow.notification.adapter.out.delivery.sms;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        prefix = "spaflow.notification.delivery.sms",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(
        OperationalSmsProperties.class
)
public class OperationalSmsConfiguration {

    @Bean("operationalSmsRestClient")
    public RestClient operationalSmsRestClient(
            OperationalSmsProperties properties
    ) {

        HttpClient httpClient = HttpClient.newBuilder()

                .connectTimeout(
                        properties.connectTimeout()
                )

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .build();

        JdkClientHttpRequestFactory requestFactory =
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

                .requestFactory(requestFactory)

                .defaultHeaders(headers -> {

                    headers.setBearerAuth(
                            properties.apiToken()
                    );

                    headers.setContentType(
                            MediaType.APPLICATION_JSON
                    );
                })

                .build();
    }
}
