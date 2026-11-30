package org.openphc.cce.emitter.beckn;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.cfg.JsonNodeFeature;

/**
 * The JSON mapper of the Beckn path. Decimals are read as exact {@code BigDecimal}s so that the
 * FHIR resource travels as the emitter encoded it ({@code 1.50} stays {@code 1.50}).
 */
public final class BecknJson {

    // Jackson 2 defaults, as before the move to Jackson 3: the Beckn messages stay the same.
    public static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            // Jackson 3 replaces JsonNodeFactory.withExactBigDecimals(true) with this feature.
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();

    private BecknJson() {
    }

    public static JsonNode parse(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    public static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new IllegalStateException("Cannot write JSON: " + e.getOriginalMessage(), e);
        }
    }

    /** The text of a field, or null when it is missing, not text, or blank. */
    public static String text(JsonNode node, String field) {
        if (node == null) return null;
        JsonNode v = node.get(field);
        if (v == null || !v.isValueNode() || v.isNull()) return null;
        String s = v.asString();
        return s.isBlank() ? null : s;
    }
}
