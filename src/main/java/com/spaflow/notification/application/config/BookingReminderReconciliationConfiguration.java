package com.spaflow.notification.application.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(
        BookingReminderReconciliationProperties.class
)
public class BookingReminderReconciliationConfiguration {
}
