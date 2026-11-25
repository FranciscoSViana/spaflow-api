package com.spaflow.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI spaflowOpenApi() {

        return new OpenAPI()
                .info(new Info()
                        .title("SpaFlow API")
                        .version("v1")
                        .description("""
                                API REST da plataforma SpaFlow.
                                
                                Funcionalidades:
                                - Autenticação JWT e refresh token
                                - Gestão de estabelecimentos
                                - Isolamento multi-tenant
                                - Cadastro de clientes
                                - Catálogo de categorias e serviços
                                - Gestão de profissionais e agendamentos
                                  (conforme implementação futura)
                                
                                Segurança:
                                Os endpoints protegidos exigem um JWT
                                Bearer válido. O tenant é identificado
                                pela claim tenant_id do token.
                                """)
                        .contact(new Contact()
                                .name("SpaFlow — Desenvolvimento"))
                        .license(new License()
                                .name("Uso interno — SpaFlow")))
                .components(new Components()
                        .addSecuritySchemes(
                                "bearerAuth",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description(
                                                "Informe o access token JWT."
                                        )
                        ));
    }
}