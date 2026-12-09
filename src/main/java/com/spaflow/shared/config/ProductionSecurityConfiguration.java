package com.spaflow.shared.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("prod | production")
public class ProductionSecurityConfiguration {

    @Bean
    static BeanFactoryPostProcessor
    productionSecurityValidation(
            Environment environment
    ) {

        return beanFactory -> {

            ProductionSecurityValidator validator =
                    new ProductionSecurityValidator(
                            environment
                    );

            validator.validate();

            HttpSecurityPolicy httpSecurityPolicy =
                    new HttpSecurityPolicy(environment);

            httpSecurityPolicy.allowedOrigins();
        };
    }
}
