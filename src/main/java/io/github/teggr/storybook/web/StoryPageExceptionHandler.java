package io.github.teggr.storybook.web;

import io.github.teggr.storybook.library.internal.FileStore;
import io.github.teggr.storybook.utils.problems.Problem;
import java.io.IOException;
import java.util.Objects;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import static j2html.TagCreator.*;

@ControllerAdvice(assignableTypes = {
        HomeController.class,
        io.github.teggr.storybook.web.library.LibraryPagesController.class,
        io.github.teggr.storybook.web.tonie.ToniePagesController.class,
        io.github.teggr.storybook.web.youtube.YouTubePagesController.class,
        io.github.teggr.storybook.web.jobs.JobsController.class
})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class StoryPageExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(StoryPageExceptionHandler.class);

    @ExceptionHandler(Problem.class)
    @ResponseBody
    String problem(Problem error, HttpServletResponse response) {
        response.setStatus(error.status);
        return errorPage(response, error.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseBody
    String oversized(HttpServletResponse response) {
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        return errorPage(response, "MP3 files must be at most 250 MiB.");
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            MultipartException.class})
    @ResponseBody
    String invalid(HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        return errorPage(response, "Check the form and try again.");
    }

    @ExceptionHandler(Exception.class)
    @ResponseBody
    String failure(Exception error, HttpServletResponse response) {
        LOG.error("Story page request failed", error);
        response.setStatus(HttpStatus.BAD_GATEWAY.value());
        String message = error instanceof IOException && !(error instanceof FileStore.Failure)
                ? Objects.toString(error.getMessage(), "The operation failed.")
                : "The operation failed. Check the server log.";
        return errorPage(response, message);
    }

    private static String errorPage(HttpServletResponse response, String message) {
        response.setContentType("text/html;charset=UTF-8");
        return document(html(head(title("Storybook error"), link().withRel("stylesheet").withHref("/assets/app.css")),
                body(header(a("storybook").withClass("brand").withHref("/stories")),
                        main(div(h1("Something went wrong"), p(message).withClass("notice"),
                                button("Go back").withType("button").attr("onclick", "history.back()"),
                                a("Start a new story").withHref("/stories").withClass("button"))))));
    }
}
