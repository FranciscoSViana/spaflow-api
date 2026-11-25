package com.spaflow.shared.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private final ClientIpResolver resolver =
            new ClientIpResolver();

    @Test
    void shouldResolveRemoteAddress() {

        var request = new MockHttpServletRequest();

        request.setRemoteAddr("192.0.2.10");

        assertThat(resolver.resolve(request))
                .isEqualTo("192.0.2.10");
    }

    @Test
    void shouldIgnoreUntrustedForwardedHeaders() {

        var request = new MockHttpServletRequest();

        request.setRemoteAddr("192.0.2.10");

        request.addHeader(
                "X-Forwarded-For",
                "192.0.2.99"
        );

        request.addHeader(
                "X-Real-IP",
                "192.0.2.98"
        );

        request.addHeader(
                "Forwarded",
                "for=192.0.2.97"
        );

        assertThat(resolver.resolve(request))
                .isEqualTo("192.0.2.10");
    }

    @Test
    void shouldNormalizeIpv6Address() {

        var request = new MockHttpServletRequest();

        request.setRemoteAddr("2001:db8::1");

        String first = resolver.resolve(request);

        request.setRemoteAddr(
                "2001:0db8:0:0:0:0:0:1"
        );

        assertThat(resolver.resolve(request))
                .isEqualTo(first)
                .isNotEqualTo("unknown");
    }

    @Test
    void shouldRejectHostname() {

        var request = new MockHttpServletRequest();

        request.setRemoteAddr("example.com");

        assertThat(resolver.resolve(request))
                .isEqualTo("unknown");
    }

    @Test
    void shouldRejectInvalidAddress() {

        var request = new MockHttpServletRequest();

        request.setRemoteAddr("999.999.999.999");

        assertThat(resolver.resolve(request))
                .isEqualTo("unknown");
    }
}
