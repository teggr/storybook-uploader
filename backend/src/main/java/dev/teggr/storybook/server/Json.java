package dev.teggr.storybook.server;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;

final class Json {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static String write(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (IOException e) { throw new IllegalStateException("Could not encode application data", e); }
    }
    static Map<String, Object> object(String text) throws IOException {
        return MAPPER.readValue(text, new TypeReference<Map<String, Object>>() {});
    }
    static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String ? (String) value : "";
    }
    static int integer(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof Number n) || n.doubleValue() != n.intValue())
            throw new Problem(400, key + " must be a whole number.");
        return n.intValue();
    }
}
