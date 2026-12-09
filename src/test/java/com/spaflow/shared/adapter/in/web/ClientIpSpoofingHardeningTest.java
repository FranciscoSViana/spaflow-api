package com.spaflow.shared.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpSpoofingHardeningTest {

    private static final String REAL_IP =
            "192.0.2.10";

    private static final String SPOOFED_IP =
            "203.0.113.99";

    private final ClientIpResolver resolver =
            new ClientIpResolver();

    @ParameterizedTest
    @ValueSource(strings = {
            "X-Forwarded-For",
            "X-Real-IP",
            "X-Client-IP",
            "Client-IP",
            "True-Client-IP",
            "CF-Connecting-IP",
            "X-Cluster-Client-IP",
            "X-Original-Forwarded-For",
            "X-Envoy-External-Address"
    })
    void shouldIgnoreUntrustedIpHeaders(
            String headerName
    ) {

        MockHttpServletRequest request =
                requestWithRemoteAddress(REAL_IP);

        request.addHeader(
                headerName,
                SPOOFED_IP
        );

        assertEquals(
                REAL_IP,
                resolver.resolve(request)
        );
    }

    @Test
    void shouldIgnoreForwardedHeader() {

        MockHttpServletRequest request =
                requestWithRemoteAddress(REAL_IP);

        request.addHeader(
                "Forwarded",
                "for=" + SPOOFED_IP
                        + ";proto=https;host=spaflow.example"
        );

        assertEquals(
                REAL_IP,
                resolver.resolve(request)
        );
    }

    @Test
    void shouldIgnoreForwardedAddressChain() {

        MockHttpServletRequest request =
                requestWithRemoteAddress(REAL_IP);

        request.addHeader(
                "X-Forwarded-For",
                "203.0.113.99, 198.51.100.20"
        );

        assertEquals(
                REAL_IP,
                resolver.resolve(request)
        );
    }

    @Test
    void shouldIgnoreRepeatedForwardedHeaders() {

        MockHttpServletRequest request =
                requestWithRemoteAddress(REAL_IP);

        request.addHeader(
                "X-Forwarded-For",
                SPOOFED_IP
        );

        request.addHeader(
                "X-Forwarded-For",
                "198.51.100.20"
        );

        assertEquals(
                REAL_IP,
                resolver.resolve(request)
        );
    }

    @Test
    void shouldIgnoreConflictingProxyHeaders() {

        MockHttpServletRequest request =
                requestWithRemoteAddress(REAL_IP);

        request.addHeader(
                "X-Forwarded-For",
                SPOOFED_IP
        );

        request.addHeader(
                "X-Real-IP",
                "198.51.100.20"
        );

        request.addHeader(
                "Forwarded",
                "for=198.51.100.30"
        );

        request.addHeader(
                "CF-Connecting-IP",
                "198.51.100.40"
        );

        assertEquals(
                REAL_IP,
                resolver.resolve(request)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "unknown",
            "localhost",
            "example.com",
            "999.999.999.999",
            "192.0.2.10:8080",
            "192.0.2.10,203.0.113.99",
            "192.0.2.10/24",
            "192.0.2",
            "2130706433",
            "0x7f000001",
            "2001:db8::invalid",
            "fe80::1%eth0"
    })
    void shouldNeverFallbackToUntrustedHeaders(
            String invalidAddress
    ) {

        MockHttpServletRequest request =
                requestWithRemoteAddress(
                        invalidAddress
                );

        request.addHeader(
                "X-Forwarded-For",
                SPOOFED_IP
        );

        request.addHeader(
                "X-Real-IP",
                SPOOFED_IP
        );

        assertEquals(
                "unknown",
                resolver.resolve(request)
        );
    }

    @Test
    void shouldPreserveIpv6Loopback() {

        MockHttpServletRequest request =
                requestWithRemoteAddress("::1");

        request.addHeader(
                "X-Forwarded-For",
                SPOOFED_IP
        );

        assertEquals(
                "0:0:0:0:0:0:0:1",
                resolver.resolve(request)
        );
    }

    @Test
    void shouldRejectOversizedRemoteAddress() {

        MockHttpServletRequest request =
                requestWithRemoteAddress(
                        "1".repeat(65)
                );

        request.addHeader(
                "X-Forwarded-For",
                SPOOFED_IP
        );

        assertEquals(
                "unknown",
                resolver.resolve(request)
        );
    }

    private MockHttpServletRequest
    requestWithRemoteAddress(String address) {

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        request.setRemoteAddr(address);

        return request;
    }
}
