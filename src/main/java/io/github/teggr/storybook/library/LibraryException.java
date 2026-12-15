package io.github.teggr.storybook.library;

public final class LibraryException extends RuntimeException {
    public LibraryException(Throwable cause) {
        super("The library operation failed.", cause);
    }
}
