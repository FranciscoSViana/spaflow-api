package com.spaflow.tenant.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationApplicantDataTest {

    @Test
    void shouldCreateIndividualApplicant() {

        var applicant = new RegistrationApplicantData(
                RegistrationApplicantData.Type.INDIVIDUAL,
                null,
                null,
                null,
                null
        );

        assertThat(applicant.type())
                .isEqualTo(RegistrationApplicantData.Type.INDIVIDUAL);

        assertThat(applicant.cnpj()).isNull();

        assertThat(applicant.legalName()).isNull();

        assertThat(applicant.tradeName()).isNull();

        assertThat(applicant.cnaeCode()).isNull();
    }

    @Test
    void shouldNormalizeLegalEntityApplicant() {

        var applicant = new RegistrationApplicantData(
                RegistrationApplicantData.Type.LEGAL_ENTITY,
                "11.222.333/0001-81",
                " Empresa Teste LTDA ",
                " Spa de Teste ",
                "9602502"
        );

        assertThat(applicant.cnpj())
                .isEqualTo("11222333000181");

        assertThat(applicant.legalName())
                .isEqualTo("Empresa Teste LTDA");

        assertThat(applicant.tradeName())
                .isEqualTo("Spa de Teste");

        assertThat(applicant.cnaeCode())
                .isEqualTo("9602502");
    }

    @Test
    void shouldSupportAlphanumericCnpj() {

        var applicant = new RegistrationApplicantData(
                RegistrationApplicantData.Type.LEGAL_ENTITY,
                "12.abc.345/01de-35",
                "Empresa Teste",
                null,
                null
        );

        assertThat(applicant.cnpj())
                .isEqualTo("12ABC34501DE35");
    }

    @Test
    void shouldAllowAbsentOptionalCompanyFields() {

        var applicant = new RegistrationApplicantData(
                RegistrationApplicantData.Type.LEGAL_ENTITY,
                "11222333000181",
                "Empresa Teste",
                " ",
                ""
        );

        assertThat(applicant.tradeName()).isNull();

        assertThat(applicant.cnaeCode()).isNull();
    }

    @Test
    void shouldRejectMissingApplicantType() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        null,
                        null,
                        null,
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectCnpjForIndividualApplicant() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.INDIVIDUAL,
                        "11222333000181",
                        null,
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectLegalNameForIndividualApplicant() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.INDIVIDUAL,
                        null,
                        "Empresa Teste",
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectTradeNameForIndividualApplicant() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.INDIVIDUAL,
                        null,
                        null,
                        "Spa de Teste",
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectCnaeForIndividualApplicant() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.INDIVIDUAL,
                        null,
                        null,
                        null,
                        "9602502"
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "123",
            "11222333000180",
            "00000000000000"
    })
    void shouldRejectInvalidCompanyDocument(
            String cnpj
    ) {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        cnpj,
                        "Empresa Teste",
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t"
    })
    void shouldRejectMissingLegalName(
            String legalName
    ) {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11222333000181",
                        legalName,
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "123456",
            "12345678",
            "ABC1234",
            "9602-502"
    })
    void shouldRejectInvalidCnae(
            String cnae
    ) {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11222333000181",
                        "Empresa Teste",
                        null,
                        cnae
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectOversizedLegalName() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11222333000181",
                        "A".repeat(251),
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectControlCharacters() {

        assertThatThrownBy(() ->
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11222333000181",
                        "Empresa\nTeste",
                        null,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldNotExposeApplicantDataInToString() {

        var applicant = new RegistrationApplicantData(
                RegistrationApplicantData.Type.LEGAL_ENTITY,
                "11222333000181",
                "Empresa Teste",
                "Spa de Teste",
                null
        );

        assertThat(applicant.toString())

                .isEqualTo("RegistrationApplicantData[REDACTED]")

                .doesNotContain("11222333000181")

                .doesNotContain("Empresa Teste");
    }
}
