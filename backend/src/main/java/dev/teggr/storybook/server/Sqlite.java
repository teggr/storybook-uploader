package dev.teggr.storybook.server;

import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

final class Sqlite implements AutoCloseable {
    private final SingleConnectionDataSource source;
    private final JdbcTemplate jdbc;

    Sqlite(String path) throws IOException {
        try {
            source = new SingleConnectionDataSource(DriverManager.getConnection("jdbc:sqlite:" + path), true);
        } catch (SQLException error) {
            throw new Failure(error);
        }
        jdbc = new JdbcTemplate(source);
        try {
            jdbc.execute("PRAGMA journal_mode=WAL");
            jdbc.execute("PRAGMA synchronous=NORMAL");
            jdbc.execute("PRAGMA busy_timeout=5000");
        } catch (org.springframework.dao.DataAccessException error) {
            source.destroy();
            throw new Failure(error);
        }
    }

    int execute(String sql, Object[] args) throws IOException {
        try { return jdbc.update(sql, args); }
        catch (org.springframework.dao.DataAccessException error) { throw new Failure(error); }
    }

    List<Map<String, Object>> query(String sql, Object[] args) throws IOException {
        try { return jdbc.queryForList(sql, args); }
        catch (org.springframework.dao.DataAccessException error) { throw new Failure(error); }
    }

    Map<String, Object> queryOne(String sql, Object[] args) throws IOException {
        List<Map<String, Object>> rows = query(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void close() { source.destroy(); }

    static final class Failure extends IOException {
        Failure(Exception cause) { super("The database operation failed.", cause); }
    }
}
