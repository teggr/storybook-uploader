package dev.teggr.storybook.server;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

final class Responses {
    private Responses() {}

    static ResponseEntity<String> json(int status, Object data) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .header("Cache-Control", "no-store").body(Json.write(data));
    }
}
