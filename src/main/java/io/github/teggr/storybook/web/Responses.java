package io.github.teggr.storybook.web;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import io.github.teggr.storybook.migrate.Json;

public final class Responses {
    private Responses() {}

    public static ResponseEntity<String> json(int status, Object data) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .header("Cache-Control", "no-store").body(Json.write(data));
    }
}
