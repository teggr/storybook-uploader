package io.github.teggr.storybook.migrate;

public final class Problem extends RuntimeException {
    public final int status;
   public  Problem(int status, String message) { super(message); this.status = status; }
}
