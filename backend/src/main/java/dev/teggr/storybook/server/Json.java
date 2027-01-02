package dev.teggr.storybook.server;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;

final class Json {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static String write(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (JacksonException e) { throw new IllegalStateException("Could not encode application data", e); }
    }
    static Map<String, Object> object(String text) {
        return MAPPER.readValue(text, new TypeReference<Map<String, Object>>() {});
    }
    static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String ? (String) value : "";
    }
    static int integer(Object value, String key) {
        if (!(value instanceof Number n) || n.doubleValue() != n.intValue())
            throw new Problem(400, key + " must be a whole number.");
        return n.intValue();
    }
}
