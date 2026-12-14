package io.github.teggr.storybook.web;

import com.fasterxml.jackson.core.JsonProcessingException;

import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.utils.problems.Problem;

import java.io.IOException;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class Errors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception error, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        String detail = null;
        if (error instanceof MethodArgumentNotValidException validation) {
            var fieldError = validation.getBindingResult().getFieldError();
            detail = fieldError == null ? "Invalid request." : fieldError.getDefaultMessage();
            if (detail == null) detail = "Invalid request.";
        } else if (error instanceof HttpMessageNotReadableException) {
            detail = "Malformed JSON request.";
        } else if (error instanceof HttpMediaTypeNotSupportedException) {
            detail = "Expected application/json.";
        } else if (error instanceof MaxUploadSizeExceededException) {
            detail = "MP3 files must be at most 250 MiB.";
        } else if (error instanceof NoResourceFoundException) {
            detail = "Not found.";
        } else if (error instanceof HttpRequestMethodNotSupportedException) {
            detail = "Method not allowed.";
        }
        if (detail != null) body = ProblemDetail.forStatusAndDetail(status, detail);
        return super.handleExceptionInternal(error, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.setCacheControl("no-store");
        return super.createResponseEntity(body, responseHeaders, status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> response(Exception error, WebRequest request) {
        int status;
        String message;
        if (error instanceof Problem problem) {
            status = problem.status;
            message = problem.getMessage();
        } else if (error instanceof MultipartException) {
            status = 400;
            message = "Choose an MP3 file.";
        } else if (error instanceof IllegalArgumentException) {
            status = 400;
            message = "Malformed request.";
        } else if (error instanceof JsonProcessingException || error instanceof tools.jackson.core.JacksonException) {
            LOG.error("Request failed: unexpected JSON from a backend service.");
            status = 502;
            message = "A backend service returned an unexpected response.";
        } else {
            LOG.error("Request failed: {}", error.getClass().getName(), error);
            status = 502;
            message = error instanceof IOException && !(error instanceof FileStore.Failure)
                    ? Objects.toString(error.getMessage(), "Media service request failed.")
                    : "The backend could not complete this request. Check its log.";
        }
        var statusCode = HttpStatusCode.valueOf(status);
        return handleExceptionInternal(error, ProblemDetail.forStatusAndDetail(statusCode, message),
                new HttpHeaders(), statusCode, request);
    }
}
