package com.spaflow.shared.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;

@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest request) {

        String address = request.getRemoteAddr();

        if (address == null
                || address.isBlank()
                || address.length() > 64) {

            return "unknown";
        }

        if (!address.matches("[0-9a-fA-F:.]+")) {
            return "unknown";
        }

        if (!address.contains(":")
                && !address.matches(
                "[0-9]{1,3}(\\.[0-9]{1,3}){3}"
        )) {

            return "unknown";
        }

        try {

            return InetAddress
                    .getByName(address)
                    .getHostAddress();

        } catch (UnknownHostException exception) {

            return "unknown";
        }
    }
}
