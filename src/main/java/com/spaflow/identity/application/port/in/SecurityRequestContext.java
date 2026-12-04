package com.spaflow.identity.application.port.in;

public record SecurityRequestContext(
        String ipAddress,
        String userAgent
) {

    public static SecurityRequestContext empty() {

        return new SecurityRequestContext(
                null,
                null
        );
    }

    public SecurityRequestContext {

        if (ipAddress != null) {

            ipAddress = ipAddress.strip();

            if (ipAddress.isBlank()
                    || ipAddress.equalsIgnoreCase("unknown")
                    || ipAddress.length() > 64
                    || !ipAddress.matches("[0-9a-fA-F:.]+")) {

                ipAddress = null;
            }
        }

        if (userAgent != null) {

            userAgent = userAgent
                    .replaceAll("\\p{Cntrl}", "")
                    .strip();

            if (userAgent.isBlank()) {

                userAgent = null;

            } else if (
                    userAgent.codePointCount(
                            0,
                            userAgent.length()
                    ) > 500
            ) {

                userAgent = userAgent.substring(
                        0,
                        userAgent.offsetByCodePoints(0, 500)
                );
            }
        }
    }

    @Override
    public String toString() {

        return "SecurityRequestContext[" +
                "ipAddress=REDACTED" +
                ", userAgent=REDACTED" +
                "]";
    }
}
