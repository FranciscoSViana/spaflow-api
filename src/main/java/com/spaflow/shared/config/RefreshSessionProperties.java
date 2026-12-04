package com.spaflow.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(
        prefix = "spaflow.security.refresh"
)
public record RefreshSessionProperties(

        @DefaultValue("7d")
        Duration tokenTtl,

        @DefaultValue("30d")
        Duration maximumFamilyTtl

) {
}
