package dev.teggr.storybook.server;

import com.codename1.backend.Config;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Sets environment-only upload limits before starting the generated application. */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> defaults = uploadDefaults(System.getenv());
        if (!defaults.isEmpty()) {
            runWithDefaults(args, defaults);
            return;
        }
        System.setProperty("log4j2.loggerContextFactory", "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        Config config = Config.load();
        Path web = Path.of(config.get("cn1.webapp.root", "webapp"));
        if (!Files.isRegularFile(web.resolve("index.html")))
            System.setProperty("cn1.webapp.enabled", "false");
        try {
            Class.forName("dev.teggr.storybook.server.BackendApplication")
                    .getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception exception) throw exception;
            if (cause instanceof Error fatal) throw fatal;
            throw new IllegalStateException("Could not start the generated backend.", cause);
        }
    }

    static Map<String, String> uploadDefaults(Map<String, String> environment) {
        Map<String, String> defaults = new LinkedHashMap<>();
        for (String key : List.of("CN1_HTTP_MAX_SPOOLED_BODY_MB", "CN1_HTTP_MAX_UPLOAD_MB")) {
            String value = environment.get(key);
            if (value == null || value.isBlank()) defaults.put(key, "251");
            else {
                try {
                    if (Integer.parseInt(value.trim()) < 251) throw new NumberFormatException();
                } catch (NumberFormatException error) {
                    throw new IllegalArgumentException(key + " must be an integer of at least 251 for 250 MiB MP3 imports.", error);
                }
            }
        }
        return defaults;
    }

    private static void runWithDefaults(String[] args, Map<String, String> defaults) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(Launcher.class.getName());
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
        builder.environment().putAll(defaults);
        Process child = builder.start();
        Thread shutdown = new Thread(child::destroy, "storybook-child-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        int exit;
        try {
            exit = child.waitFor();
        } finally {
            child.destroy();
            try { Runtime.getRuntime().removeShutdownHook(shutdown); }
            catch (IllegalStateException ignored) { /* Shutdown is already in progress. */ }
        }
        if (exit != 0) System.exit(exit);
    }
}
