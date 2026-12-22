package com.spaflow.tenant.domain.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationDocumentValidatorTest {

    @ParameterizedTest
    @CsvSource({
            "01001000,01001000",
            "01001-000,01001000",
            "01310100,01310100"
    })
    void shouldNormalizeCep(
            String input,
            String expected
    ) {

        assertThat(
                RegistrationDocumentValidator.normalizeCep(input)
        ).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "123",
            "123456789",
            "12345A78",
            "1234-5678",
            "abcdefgh",
            "../12345678",
            "12345 678"
    })
    void shouldRejectInvalidCep(String value) {

        assertThatThrownBy(() ->
                RegistrationDocumentValidator.normalizeCep(value)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "52998224725,52998224725",
            "529.982.247-25,52998224725"
    })
    void shouldNormalizeCpf(
            String input,
            String expected
    ) {

        assertThat(
                RegistrationDocumentValidator.normalizeCpf(input)
        ).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "00000000000",
            "11111111111",
            "99999999999",
            "52998224724",
            "52998224735",
            "123",
            "ABCDEFGHIJK",
            "529.982.247/25"
    })
    void shouldRejectInvalidCpf(String value) {

        assertThatThrownBy(() ->
                RegistrationDocumentValidator.normalizeCpf(value)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "11222333000181,11222333000181",
            "11.222.333/0001-81,11222333000181",
            "12ABC34501DE35,12ABC34501DE35",
            "12.ABC.345/01DE-35,12ABC34501DE35",
            "12.abc.345/01de-35,12ABC34501DE35"
    })
    void shouldNormalizeCnpj(
            String input,
            String expected
    ) {

        assertThat(
                RegistrationDocumentValidator.normalizeCnpj(input)
        ).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "00000000000000",
            "11111111111111",
            "99999999999999",
            "11222333000180",
            "11222333000191",
            "12ABC34501DE34",
            "12ABC34501DEAB",
            "12.ABC.345/01DE-AB",
            "123",
            "../11222333000181",
            "11-222-333-0001-81"
    })
    void shouldRejectInvalidCnpj(String value) {

        assertThatThrownBy(() ->
                RegistrationDocumentValidator.normalizeCnpj(value)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
