package dev.teggr.storybook.server;

import com.codename1.backend.HttpServer;

final class Responses {
    private Responses() {}

    static HttpServer.Response json(int status, Object data) {
        return HttpServer.Response.json(status, Json.write(data)).header("Cache-Control", "no-store");
    }
}
