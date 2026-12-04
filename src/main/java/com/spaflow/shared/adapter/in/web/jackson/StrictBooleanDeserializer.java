package com.spaflow.shared.adapter.in.web.jackson;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public final class StrictBooleanDeserializer extends ValueDeserializer<Boolean> {

    @Override
    public Boolean deserialize(
            JsonParser parser,
            DeserializationContext context
    ) {

        JsonToken token = parser.currentToken();

        if (token == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }

        if (token == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }

        return context.reportInputMismatch(
                Boolean.class,
                "O valor deve ser um booleano JSON: true ou false."
        );
    }
}
