package com.spaflow.customer.adapter.out.notification.email;

import org.springframework.stereotype.Component;

@Component
public class OtpEmailTemplate {

    public String subject() {

        return "SpaFlow - Código de verificação";
    }

    public String body(String code) {

        if (code == null || !code.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid OTP code"
            );
        }

        return """
                Olá!
                
                Recebemos uma solicitação de verificação para
                realizar um agendamento pelo SpaFlow.
                
                Seu código de verificação é:
                
                %s
                
                Utilize este código para continuar seu agendamento.
                
                Por segurança:
                
                - Não compartilhe este código com outras pessoas.
                - Utilize o código antes que ele expire.
                - Caso não tenha solicitado esta verificação,
                  ignore esta mensagem.
                
                Atenciosamente,
                Equipe SpaFlow
                
                Esta é uma mensagem automática.
                Não responda a este e-mail.
                """.formatted(code);
    }
}
