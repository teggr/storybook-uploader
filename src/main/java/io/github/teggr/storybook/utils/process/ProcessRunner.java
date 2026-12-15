package io.github.teggr.storybook.utils.process;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class ProcessRunner {
    private static final Set<Process> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final Map<Thread, Process> BY_THREAD = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "media-timeout"); t.setDaemon(true); return t;
    });

    private ProcessRunner() {}

    public static String run(List<String> command, Duration timeout, Consumer<String> progress) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Media operation interrupted");
        Process process;
        try { process = new ProcessBuilder(command).redirectErrorStream(true).start(); }
        catch (IOException e) { throw new IOException("Could not run " + Path.of(command.get(0)).getFileName()
                + ". Install it or configure its executable path.", e); }
        ACTIVE.add(process);
        BY_THREAD.put(Thread.currentThread(), process);
        if (Thread.currentThread().isInterrupted()) terminate(process);
        var expired = new java.util.concurrent.atomic.AtomicBoolean();
        var alarm = WATCHDOG.schedule(() -> { expired.set(true); terminate(process); },
                timeout.toMillis(), TimeUnit.MILLISECONDS);
        StringBuilder output = new StringBuilder();
        try {
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    progress.accept(line);
                    if (output.length() + line.length() > 2_000_000) throw new IOException("Media tool output exceeded its limit.");
                    output.append(line).append('\n');
                }
            }
            int code = process.waitFor();
            if (expired.get()) throw new IOException("Media operation timed out.");
            if (code != 0) {
                String tail = output.substring(Math.max(0, output.length() - 1500)).strip();
                throw new IOException(Path.of(command.get(0)).getFileName() + " failed (" + code + "): " + tail);
            }
            return output.toString();
        } finally { alarm.cancel(false); if (process.isAlive()) terminate(process); ACTIVE.remove(process); BY_THREAD.remove(Thread.currentThread(), process); }
    }

    public static void stopAll() { for (Process p : ACTIVE) terminate(p); }

    public static void stopFor(Thread thread) {
        Process process = BY_THREAD.get(thread);
        if (process != null) terminate(process);
    }

    private static void terminate(Process p) {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
    }
}
