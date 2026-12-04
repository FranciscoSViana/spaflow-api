package com.spaflow.shared.config;

import com.spaflow.identity.domain.model.RefreshSessionPolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(
        RefreshSessionProperties.class
)
public class RefreshSessionConfiguration {

    @Bean
    public RefreshSessionPolicy refreshSessionPolicy(
            RefreshSessionProperties properties
    ) {

        return new RefreshSessionPolicy(
                properties.tokenTtl(),
                properties.maximumFamilyTtl()
        );
    }
}
