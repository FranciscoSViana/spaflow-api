package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.adapter.in.web.GlobalExceptionHandler;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicCustomerVerificationControllerTest {

    private static final String SLUG = "spa-da-lu";

    private static final String BASE_URL = "/api/v1/public/" + SLUG + "/customer-verifications";

    private static final UUID VERIFICATION_ID = UUID.randomUUID();

    private static final String EMAIL = "cliente@example.com";

    private static final String PHONE = "+5511999999999";

    private static final String VALID_CODE = "001234";

    private static final String TOKEN = "A".repeat(43);

    private PublicCustomerVerificationService service;

    private MockMvc mockMvc;

    private LocalValidatorFactoryBean validator;

    @MockitoBean
    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {

        service = mock(
                PublicCustomerVerificationService.class
        );

        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new PublicCustomerVerificationController(service)
                )
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @AfterEach
    void tearDown() {

        validator.close();
    }

    // CT01
    @Test
    void shouldStartEmailVerification() throws Exception {

        assertStartVerification(VerificationChannel.EMAIL);
    }

    // CT02
    @Test
    void shouldStartSmsVerification() throws Exception {

        assertStartVerification(VerificationChannel.SMS);
    }

    // CT03
    @Test
    void shouldRejectMissingName() throws Exception {

        String body = validStartRequest("EMAIL")
                .replace("Cliente Teste", "");

        assertInvalidStart(body);
    }

    // CT04
    @Test
    void shouldRejectInvalidEmail() throws Exception {

        String body = validStartRequest("EMAIL")
                .replace(EMAIL, "email-invalido");

        assertInvalidStart(body);
    }

    // CT05
    @Test
    void shouldRejectInvalidPhone() throws Exception {

        String body = validStartRequest("SMS")
                .replace(PHONE, "11999999999");

        assertInvalidStart(body);
    }

    // CT06
    @Test
    void shouldRejectMissingChannel() throws Exception {

        String body = """
                {
                    "fullName": "Cliente Teste",
                    "email": "%s",
                    "phone": "%s"
                }
                """.formatted(EMAIL, PHONE);

        assertInvalidStart(body);
    }

    // CT07
    @Test
    void shouldRejectUnsupportedChannel() throws Exception {

        assertInvalidStart(
                validStartRequest("WHATSAPP")
        );
    }

    // CT08
    @Test
    void shouldRejectMalformedJson() throws Exception {

        assertInvalidStart("{");
    }

    // CT09
    @Test
    void shouldReturnNotFoundForUnavailableTenant()
            throws Exception {

        when(service.start(eq(SLUG), any()))
                .thenThrow(
                        new ResponseStatusException(
                                NOT_FOUND,
                                "Estabelecimento não disponível"
                        )
                );

        mockMvc.perform(
                        post(BASE_URL)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validStartRequest("EMAIL"))
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    // CT10
    @Test
    void shouldVerifyValidOtpPreservingLeadingZeros()
            throws Exception {

        Instant expiresAt =
                Instant.now().plusSeconds(600);

        when(service.verify(
                SLUG,
                VERIFICATION_ID,
                VALID_CODE
        )).thenReturn(
                new PublicCustomerVerificationService.VerifyResult(
                        true,
                        TOKEN,
                        expiresAt
                )
        );

        mockMvc.perform(
                        post(verifyUrl())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"001234"}
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.verificationToken").value(TOKEN))
                .andExpect(jsonPath("$.tokenExpiresAt").exists())
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(service).verify(
                SLUG,
                VERIFICATION_ID,
                VALID_CODE
        );
    }

    // CT11
    @Test
    void shouldReturnGenericErrorForInvalidOtp()
            throws Exception {

        when(service.verify(
                SLUG,
                VERIFICATION_ID,
                VALID_CODE
        )).thenReturn(
                PublicCustomerVerificationService.VerifyResult.invalid()
        );

        mockMvc.perform(
                        post(verifyUrl())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"001234"}
                                        """)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(
                        "Código de verificação inválido ou expirado."
                ))
                .andExpect(jsonPath("$.verificationToken").doesNotExist())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    // CT12 a CT16
    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "12345",
            "1234567",
            "ABCDEF",
            "12 345"
    })
    void shouldRejectInvalidOtpFormat(String code)
            throws Exception {

        mockMvc.perform(
                        post(verifyUrl())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"%s"}
                                        """.formatted(code))
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(service);
    }

    // CT17
    @Test
    void shouldRejectMissingOtp() throws Exception {

        mockMvc.perform(
                        post(verifyUrl())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    // CT18
    @Test
    void shouldRejectMalformedVerificationId()
            throws Exception {

        mockMvc.perform(
                        post(BASE_URL + "/invalid-uuid/verify")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"001234"}
                                        """)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Parâmetro da requisição inválido."
                ));

        verifyNoInteractions(service);
    }

    // CT19
    @Test
    void shouldAcceptResend() throws Exception {

        when(service.resend(
                SLUG,
                VERIFICATION_ID
        )).thenReturn(true);

        mockMvc.perform(
                        post(resendUrl())
                )
                .andExpect(status().isAccepted())
                .andExpect(content().string(""))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(service).resend(
                SLUG,
                VERIFICATION_ID
        );
    }

    // CT20
    @Test
    void shouldRejectUnavailableResend()
            throws Exception {

        when(service.resend(
                SLUG,
                VERIFICATION_ID
        )).thenReturn(false);

        mockMvc.perform(
                        post(resendUrl())
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Não foi possível solicitar um novo código."
                ));
    }

    // CT21
    @Test
    void shouldRejectMalformedResendId()
            throws Exception {

        mockMvc.perform(
                        post(BASE_URL + "/invalid-uuid/resend")
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    private void assertStartVerification(
            VerificationChannel channel
    ) throws Exception {

        Instant expiresAt =
                Instant.now().plusSeconds(300);

        when(service.start(eq(SLUG), any()))
                .thenReturn(
                        new PublicCustomerVerificationService.StartResult(
                                VERIFICATION_ID,
                                channel,
                                expiresAt
                        )
                );

        mockMvc.perform(
                        post(BASE_URL)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validStartRequest(channel.name()))
                )
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.verificationId").value(
                        VERIFICATION_ID.toString()
                ))
                .andExpect(jsonPath("$.channel").value(channel.name()))
                .andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.verificationToken").doesNotExist())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(service).start(
                SLUG,
                new PublicCustomerVerificationService.StartCommand(
                        "Cliente Teste",
                        EMAIL,
                        PHONE,
                        channel
                )
        );
    }

    private void assertInvalidStart(String body)
            throws Exception {

        mockMvc.perform(
                        post(BASE_URL)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(service);
    }

    private String validStartRequest(String channel) {

        return """
                {
                    "fullName": "Cliente Teste",
                    "email": "%s",
                    "phone": "%s",
                    "channel": "%s"
                }
                """.formatted(EMAIL, PHONE, channel);
    }

    private String verifyUrl() {

        return BASE_URL + "/" + VERIFICATION_ID + "/verify";
    }

    private String resendUrl() {

        return BASE_URL + "/" + VERIFICATION_ID + "/resend";
    }
}
