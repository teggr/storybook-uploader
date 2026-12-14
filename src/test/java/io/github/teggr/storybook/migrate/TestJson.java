package io.github.teggr.storybook.migrate;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.web.config.WebConfiguration;

import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

public final class TestJson {
    private TestJson() {}

    public static ObjectMapper mapper() {
        return new WebConfiguration().jsonMapper();
    }

    public static Map<String, Object> object(String text) {
        return mapper().readValue(text, new TypeReference<Map<String, Object>>() {});
    }

    public static String text(Map<String, Object> map, String key) {
        return Values.text(map, key);
    }
}
