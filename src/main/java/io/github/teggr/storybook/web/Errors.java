package io.github.teggr.storybook.web;

import com.fasterxml.jackson.core.JsonProcessingException;

import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.utils.problems.Problem;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class Errors {
    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> response(Exception error) {
        if (error instanceof Problem problem) return problem(problem);
        if (error instanceof MethodArgumentNotValidException validation)
            return Responses.json(400, Map.of("error", Objects.requireNonNull(validation.getBindingResult().getFieldError()).getDefaultMessage()));
        if (error instanceof HttpMessageNotReadableException)
            return Responses.json(400, Map.of("error", "Malformed JSON request."));
        if (error instanceof HttpMediaTypeNotSupportedException)
            return Responses.json(415, Map.of("error", "Expected application/json."));
        if (error instanceof MaxUploadSizeExceededException)
            return Responses.json(413, Map.of("error", "MP3 files must be at most 250 MiB."));
        if (error instanceof MultipartException)
            return Responses.json(400, Map.of("error", "Choose an MP3 file."));
        if (error instanceof NoResourceFoundException)
            return Responses.json(404, Map.of("error", "Not found."));
        if (error instanceof HttpRequestMethodNotSupportedException)
            return Responses.json(405, Map.of("error", "Method not allowed."));
        if (error instanceof IllegalArgumentException)
            return Responses.json(400, Map.of("error", "Malformed request."));
        if (error instanceof JsonProcessingException || error instanceof tools.jackson.core.JacksonException) {
            LOG.error("Request failed: unexpected JSON from a backend service.");
            return Responses.json(502, Map.of("error", "A backend service returned an unexpected response."));
        }
        LOG.error("Request failed: {}", error.getClass().getName(), error);
        String message = error instanceof IOException && !(error instanceof FileStore.Failure)
                ? Objects.toString(error.getMessage(), "Media service request failed.")
                : "The backend could not complete this request. Check its log.";
        return Responses.json(502, Map.of("error", message));
    }

    public ResponseEntity<Object> problem(Problem error) {
        return Responses.json(error.status, Map.of("error", error.getMessage()));
    }
}
