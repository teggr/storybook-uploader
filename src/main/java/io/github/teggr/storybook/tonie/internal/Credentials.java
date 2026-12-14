package io.github.teggr.storybook.tonie.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.springframework.stereotype.Service;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.utils.storage.FileStorage;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public final class Credentials {
    public record Account(String username, String password) {}
    private final Path file;
    private final ObjectMapper mapper;

    public Credentials(FileStorage storage, ObjectMapper mapper) throws IOException {
        file = storage.resolve("").resolve("tonie-credentials.json");
        this.mapper = mapper;
    }

   public  synchronized boolean configured() { return Files.exists(file); }

   public  synchronized Account get() throws IOException {
        if (!configured()) throw new Problem(503, "Enter your Tonie account credentials first.");
        Map<String, Object> data;
        try { data = mapper.readValue(Files.readString(file, StandardCharsets.UTF_8), new TypeReference<Map<String, Object>>() {}); }
        catch (IOException | JacksonException e) { throw new IOException("Could not read the Tonie credential file.", e); }
        if (data == null) throw new IOException("The Tonie credential file is invalid. Enter your credentials again.");
        String username = Values.text(data, "username"), password = Values.text(data, "password");
        if (username.isBlank() || password.isBlank()) throw new IOException("The Tonie credential file is invalid. Enter your credentials again.");
        return new Account(username, password);
    }

   public  synchronized void save(String username, String password) throws IOException {
        username = username.trim();
        if (username.isEmpty() || password.isBlank() || username.length() > 320 || password.length() > 1024)
            throw new Problem(400, "Enter a valid Tonie account username and password.");
        Path temp;
        if (Files.getFileStore(file.getParent()).supportsFileAttributeView("posix"))
            temp = Files.createTempFile(file.getParent(), ".tonie-credentials-", ".tmp",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        else temp = Files.createTempFile(file.getParent(), ".tonie-credentials-", ".tmp");
        try {
            Files.writeString(temp, mapper.writeValueAsString(Map.of("username", username, "password", password)), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
