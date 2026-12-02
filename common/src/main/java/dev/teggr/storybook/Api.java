package dev.teggr.storybook;

import com.codename1.io.*;
import com.codename1.ui.CN;
import java.io.StringReader;
import java.util.*;

final class Api {
    interface Result { void complete(Map<String, Object> value, String error); }
    interface ImageResult { void complete(byte[] data); }
    final String base;
    final BrowserTools browser;
    String token = "";
    private volatile int generation;
    Runnable onExpired;
    Api(String origin, BrowserTools browser) { base = origin; this.browser = browser; }
    void invalidate() { generation++; token = ""; }

    private ConnectionRequest request(String method, String path, Map<String, Object> body, boolean refresh, int current) throws Exception {
        if (!path.startsWith("/api/") || path.startsWith("//")) throw new java.io.IOException("Invalid API path.");
        if (current != generation) throw new java.io.IOException("Session ended.");
        String bearer = browser.accessToken(refresh);
        if (current != generation) throw new java.io.IOException("Session ended.");
        if (bearer == null || bearer.isEmpty() || bearer.startsWith("ERROR:"))
            throw new java.io.IOException("Sign-in expired. Please sign in again.");
        ConnectionRequest request = new ConnectionRequest();
        request.setUrl(base + path);
        request.setPost("POST".equals(method));
        request.setHttpMethod(method);
        request.setFailSilently(true);
        request.setFollowRedirects(false);
        request.setTimeout(120000);
        request.setReadTimeout(120000);
        request.addRequestHeader("Authorization", "Bearer " + bearer);
        request.addRequestHeader(Protocol.TOKEN_HEADER, token);
        if (body != null) {
            request.setContentType("application/json");
            request.setRequestBody(JSONParser.mapToJson(body));
        }
        NetworkManager.getInstance().addToQueueAndWait(request);
        return request;
    }

    private ConnectionRequest authorizedRequest(String method, String path, Map<String, Object> body, int current) throws Exception {
        ConnectionRequest request = request(method, path, body, false, current);
        if (request.getResponseCode() == 401) request = request(method, path, body, true, current);
        return request;
    }

    void call(String method, String path, Map<String, Object> body, Result callback) {
        final int requestGeneration = generation;
        CN.scheduleBackgroundTask(() -> {
            Map<String, Object> result = null;
            String error = null;
            try {
                ConnectionRequest request = authorizedRequest(method, path, body, requestGeneration);
                byte[] data = request.getResponseData();
                if (request.getResponseCode() == 401) throw new java.io.IOException("Sign-in expired. Please sign in again.");
                if (data == null) throw new java.io.IOException("Cannot reach the local backend. Check it is running, then retry.");
                result = new JSONParser().parseJSON(new StringReader(new String(data, "UTF-8")));
                if (request.getResponseCode() < 200 || request.getResponseCode() >= 300)
                    error = text(result, "error");
                if (error != null && error.length() == 0) error = "The backend rejected the request.";
            } catch (Exception e) {
                error = e.getMessage() == null ? "The request failed." : e.getMessage();
            }
            final Map<String, Object> value = result;
            final String message = error;
            CN.callSerially(() -> {
                if (requestGeneration != generation) return;
                if ("Sign-in expired. Please sign in again.".equals(message) && onExpired != null) {
                    invalidate(); onExpired.run(); return;
                }
                callback.complete(value, message);
            });
        });
    }
    void image(String path, ImageResult callback) {
        final int requestGeneration = generation;
        CN.scheduleBackgroundTask(() -> {
            byte[] data = null;
            boolean expired = false;
            try {
                ConnectionRequest request = authorizedRequest("GET", path, null, requestGeneration);
                if (request.getResponseCode() >= 200 && request.getResponseCode() < 300)
                    data = request.getResponseData();
                else expired = request.getResponseCode() == 401;
            } catch (Exception error) { expired = "Sign-in expired. Please sign in again.".equals(error.getMessage()); }
            final byte[] result = data;
            final boolean authExpired = expired;
            CN.callSerially(() -> {
                if (requestGeneration != generation) return;
                if (authExpired && onExpired != null) { invalidate(); onExpired.run(); return; }
                callback.complete(result);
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
