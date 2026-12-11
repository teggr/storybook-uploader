package dev.teggr.storybook;

import com.codename1.io.*;
import com.codename1.ui.CN;
import java.io.StringReader;
import java.util.*;

final class Api {
    interface Result { void complete(Map<String, Object> value, String error); }
    final String base;
    private final BrowserTools browser;
    String token = "";
    Api(String origin, BrowserTools browser) { base = origin; this.browser = browser; }

    void call(String method, String path, Map<String, Object> body, Result callback) {
        CN.scheduleBackgroundTask(() -> {
            Map<String, Object> result = null;
            String error = null;
            boolean unauthorized = false;
            try {
                ConnectionRequest request = new ConnectionRequest();
                request.setUrl(base + path);
                request.setPost("POST".equals(method));
                request.setHttpMethod(method);
                request.setFailSilently(true);
                request.setTimeout(120000);
                request.setReadTimeout(120000);
                request.addRequestHeader(Protocol.TOKEN_HEADER, token);
                if (body != null) {
                    request.setContentType("application/json");
                    request.setRequestBody(JSONParser.mapToJson(body));
                }
                NetworkManager.getInstance().addToQueueAndWait(request);
                unauthorized = request.getResponseCode() == 401;
                if (unauthorized) {
                    error = "Sign in to continue.";
                } else if (request.getResponseCode() == 403) {
                    error = "Request rejected. Reload the page and try again.";
                } else {
                    byte[] data = request.getResponseData();
                    if (data == null) throw new java.io.IOException("Cannot reach the backend. Check it is running, then retry.");
                    result = new JSONParser().parseJSON(new StringReader(new String(data, "UTF-8")));
                    if (request.getResponseCode() < 200 || request.getResponseCode() >= 300)
                        error = text(result, "error");
                }
                if (error != null && error.length() == 0) error = "The backend rejected the request.";
            } catch (Exception e) {
                error = e.getMessage() == null ? "The request failed." : e.getMessage();
            }
            final Map<String, Object> value = result;
            final String message = error;
            final boolean redirect = unauthorized;
            CN.callSerially(() -> {
                if (redirect && browser != null && browser.isSupported()) browser.redirectToLogin();
                callback.complete(value, message);
            });
        });
    }
    static String text(Map<String, Object> m, String key) {
        Object v = m.get(key); return v == null ? "" : String.valueOf(v);
    }
    static double number(Map<String, Object> m, String key) {
        Object v = m.get(key); return v instanceof Number ? ((Number) v).doubleValue() : 0;
    }
    static List<Map<String, Object>> items(Map<String, Object> m, String key) {
        List<Map<String, Object>> result = new ArrayList<>();
        Object v = m.get(key);
        if (v instanceof List) {
            for (Object item : (List<?>) v) {
                if (item instanceof Map) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> entry : ((Map<?, ?>) item).entrySet())
                        copy.put(String.valueOf(entry.getKey()), entry.getValue());
                    result.add(copy);
                }
            }
        }
        return result;
    }
    static String duration(double seconds) {
        int n = (int) Math.round(seconds);
        return (n / 60) + ":" + ((n % 60 < 10) ? "0" : "") + n % 60;
    }
}
