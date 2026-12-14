package io.github.teggr.storybook.utils.problems;

public final class Problem extends RuntimeException {
    public final int status;
   public  Problem(int status, String message) { super(message); this.status = status; }
}
