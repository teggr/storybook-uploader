package io.github.teggr.storybook.migrate;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;

public final class Json {
   public  static final ObjectMapper MAPPER = new ObjectMapper();
   public  static String write(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (IOException e) { throw new IllegalStateException("Could not encode application data", e); }
    }
    public static Map<String, Object> object(String text) throws IOException {
        return MAPPER.readValue(text, new TypeReference<Map<String, Object>>() {});
    }
   public  static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String ? (String) value : "";
    }
   public  static int integer(Object value, String key) {
        if (!(value instanceof Number n) || n.doubleValue() != n.intValue())
            throw new Problem(400, key + " must be a whole number.");
        return n.intValue();
    }
}
