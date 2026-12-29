package pl.pz.supplyblockchain.api.dto;

import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Keeps integer-only validation for stages 0..3 in the domain, while allowing the mixed scalar
 * types of profileDeliveryV1 (stage 4) to reach the profile validator.
 */
public class MeasurementsDeserializer extends ValueDeserializer<Map<String, Object>> {

    @Override
    public Map<String, Object> deserialize(JsonParser parser, DeserializationContext context)
            throws JacksonException {
        if (!parser.hasToken(JsonToken.START_OBJECT)) {
            return context.reportInputMismatch(Map.class, "report.measurements must be an object");
        }
        Map<String, Object> measurements = new LinkedHashMap<>();
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            String key = parser.currentName();
            JsonToken token = parser.nextToken();
            switch (token) {
                case VALUE_NUMBER_INT -> measurements.put(key, parser.getLongValue());
                case VALUE_NUMBER_FLOAT -> measurements.put(key, parser.getDoubleValue());
                case VALUE_STRING -> measurements.put(key, parser.getString());
                case VALUE_TRUE -> measurements.put(key, Boolean.TRUE);
                case VALUE_FALSE -> measurements.put(key, Boolean.FALSE);
                default -> {
                    return context.reportInputMismatch(Map.class,
                            "report.measurements values must be scalar JSON values");
                }
            }
        }
        return measurements;
    }
}
