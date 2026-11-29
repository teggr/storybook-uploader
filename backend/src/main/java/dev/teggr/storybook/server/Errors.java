package dev.teggr.storybook.server;

import com.codename1.backend.DataAccessException;
import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.ExceptionHandler;
import com.codename1.backend.annotations.RestControllerAdvice;
import com.codename1.backend.validation.ValidationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;

@RestControllerAdvice
public class Errors {
    @ExceptionHandler(Problem.class)
    public HttpServer.Response problem(Problem error) {
        return Responses.json(error.status, Map.of("error", error.getMessage()));
    }

    @ExceptionHandler(ValidationException.class)
    public HttpServer.Response validation(ValidationException error) {
        return Responses.json(400, Map.of("error", error.getFieldErrors().get(0).getMessage()));
    }

    @ExceptionHandler(JsonProcessingException.class)
    public HttpServer.Response upstreamJson(JsonProcessingException error) {
        System.err.println("Request failed: unexpected JSON from a backend service.");
        return Responses.json(502, Map.of("error", "A backend service returned an unexpected response."));
    }

    @ExceptionHandler(DataAccessException.class)
    public HttpServer.Response database(DataAccessException error) {
        System.err.println("Request failed: " + error.getClass().getName() + ": " + error.getMessage());
        return Responses.json(502, Map.of("error", "The backend could not complete this request. Check its log."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public HttpServer.Response malformed(IllegalArgumentException error) {
        return Responses.json(400, Map.of("error", "Malformed request."));
    }

    @ExceptionHandler(Exception.class)
    public HttpServer.Response unexpected(Exception error) {
        System.err.println("Request failed: " + error.getClass().getName() + ": " + error.getMessage());
        String message = error instanceof IOException
                ? Objects.toString(error.getMessage(), "Media service request failed.")
                : "The backend could not complete this request. Check its log.";
        return Responses.json(502, Map.of("error", message));
    }

    HttpServer.Response response(Exception error) {
        if (error instanceof Problem problem) return problem(problem);
        if (error instanceof ValidationException validation) return validation(validation);
        if (error instanceof JsonProcessingException json) return upstreamJson(json);
        if (error instanceof DataAccessException database) return database(database);
        if (error instanceof IllegalArgumentException malformed) return malformed(malformed);
        return unexpected(error);
    }
}
