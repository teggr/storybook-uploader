package dev.teggr.storybook.server;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.UUID;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteMigrationTest {
    @TempDir Path temp;

    @Test void migratesAudioArtworkJobsAndInterruptedDeletion() throws Exception {
        Path root = Files.createDirectory(temp.resolve("library"));
        String id = UUID.randomUUID().toString();
        byte[] artwork = {1, 2, 3};
        Files.writeString(root.resolve(id + ".deleting"), "audio");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
             var statement = db.createStatement()) {
            statement.execute("CREATE TABLE audio (id TEXT PRIMARY KEY,title TEXT,duration REAL,bytes INTEGER,created TEXT,source TEXT,creator TEXT,artwork BLOB)");
            try (var insert = db.prepareStatement("INSERT INTO audio VALUES (?, 'Story', 12.5, 5, '2020-01-01', 'source', 'Author', ?)")) {
                insert.setString(1, id);
                insert.setBytes(2, artwork);
                insert.executeUpdate();
            }
            statement.execute("CREATE TABLE jobs (id TEXT PRIMARY KEY,body TEXT)");
            statement.execute("INSERT INTO jobs VALUES ('one','{\"id\":\"one\",\"stage\":\"COMPLETE\"}')");
            statement.execute("INSERT INTO jobs VALUES ('two','{\"id\":\"two\",\"stage\":\"DOWNLOADING\",\"mode\":\"library\"}')");
        }
        migrate(root);
        assertTrue(Files.exists(root.resolve("library.db")));
        try (Library lib = new Library(root)) {
            assertEquals("Author", lib.get(id).creator());
            assertEquals(12.5, lib.get(id).duration());
            assertArrayEquals(artwork, lib.artwork(id));
            assertEquals("audio", Files.readString(lib.file(id)));
            assertEquals("two", lib.jobs().get(0).get("id"));
            assertEquals("INTERRUPTED", lib.jobs().get(0).get("stage"));
        }
        assertThrows(InvocationTargetException.class, () -> migrate(root));
    }

    @Test void migratesOlderSchemaAndRefusesIncompleteOrLockedLibraries() throws Exception {
        Path root = Files.createDirectory(temp.resolve("old"));
        String id = UUID.randomUUID().toString();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + root.resolve("library.db"));
             var statement = db.createStatement()) {
            statement.execute("CREATE TABLE audio (id TEXT PRIMARY KEY,title TEXT,duration REAL,bytes INTEGER,created TEXT,source TEXT)");
            statement.execute("INSERT INTO audio VALUES ('" + id + "', 'Old', 1, 3, '2020-01-01', 'import')");
        }
        assertThrows(InvocationTargetException.class, () -> migrate(root));
        assertFalse(Files.exists(root.resolve("records")));
        Files.writeString(root.resolve(id + ".mp3"), "old");
        try (var channel = FileChannel.open(root.resolve(".library.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            assertThrows(InvocationTargetException.class, () -> migrate(root));
            assertFalse(Files.exists(root.resolve("records")));
        }
        migrate(root);
        try (Library lib = new Library(root)) {
            assertEquals("", lib.get(id).creator());
            assertFalse(lib.get(id).artwork());
        }
    }

    private void migrate(Path root) throws Exception {
        Path source = Path.of("..", "scripts", "SqliteToFiles.java").toAbsolutePath().normalize();
        if (!Files.exists(source)) source = Path.of("scripts", "SqliteToFiles.java").toAbsolutePath();
        Path classes = Files.createTempDirectory(temp, "migration-classes-");
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Migration tests require a JDK");
        assertEquals(0, compiler.run(null, null, null, "-classpath",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                "-d", classes.toString(), source.toString()));
        try (var loader = new URLClassLoader(new java.net.URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
            loader.loadClass("SqliteToFiles").getMethod("main", String[].class)
                    .invoke(null, (Object) new String[] {root.toString()});
        }
    }
}
