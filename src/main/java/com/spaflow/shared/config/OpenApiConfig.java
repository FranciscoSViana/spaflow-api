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
                                - Autenticação JWT e renovação de sessão
                                - Gestão de estabelecimentos multi-tenant
                                - Controle de acesso baseado em papéis e permissões
                                - Gestão de clientes
                                - Catálogo de categorias e serviços
                                - Gestão de profissionais e especialidades
                                - Gestão de expedientes e bloqueios
                                - Consulta de disponibilidade
                                - Agendamentos administrativos e públicos
                                - Verificação de identidade por OTP
                                - Confirmação, cancelamento e reagendamento
                                - Finalização de atendimentos e registro de ausência
                                - Histórico de agendamentos
                                - Proteção contra conflitos de horários
                                - Idempotência nas operações de agendamento aplicáveis
                                
                                Segurança:
                                Os endpoints administrativos protegidos exigem
                                autenticação JWT Bearer e permissões específicas.
                                
                                O contexto do estabelecimento autenticado é
                                identificado pela claim tenant_id.
                                
                                Os fluxos públicos utilizam mecanismos específicos
                                de verificação de identidade e autorização.
                                
                                A autenticação baseada em cookies utiliza
                                proteção CSRF nas operações aplicáveis.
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