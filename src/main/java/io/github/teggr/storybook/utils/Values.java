package io.github.teggr.storybook.utils;

import java.util.Map;

import io.github.teggr.storybook.utils.problems.Problem;

public final class Values {
    private Values() {}

    public static String env(String key, String fallback) {
        String s = System.getenv(key);
        return s == null || s.isBlank() ? fallback : s;
    }

    public static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String ? (String) value : "";
    }

    public static int integer(Object value, String key) {
        if (!(value instanceof Number n) || n.doubleValue() != n.intValue())
            throw new Problem(400, key + " must be a whole number.");
        return n.intValue();
    }
}
