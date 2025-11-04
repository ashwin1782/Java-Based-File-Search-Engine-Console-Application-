package com.example.search;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;

public class DBHelper implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(DBHelper.class);
    private final Connection conn;

    public DBHelper(String dbPath) throws SQLException,Exception {
    	Class.forName("org.sqlite.JDBC");
        String url = "jdbc:sqlite:" + dbPath;
        this.conn = DriverManager.getConnection(url);
        
        initSchema();
        this.conn.setAutoCommit(false);
        LOG.info("Database initialized successfully at {}", dbPath);
    }

    private void initSchema() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
            st.execute("PRAGMA journal_mode = WAL;");
            st.execute("""
                CREATE TABLE IF NOT EXISTS files (
                  id INTEGER PRIMARY KEY,
                  path TEXT UNIQUE,
                  name TEXT,
                  extension TEXT,
                  size INTEGER,
                  last_modified INTEGER
                );
            """);
            st.execute("""
                CREATE TABLE IF NOT EXISTS terms (
                  id INTEGER PRIMARY KEY,
                  term TEXT UNIQUE,
                  doc_freq INTEGER DEFAULT 0
                );
            """);
            st.execute("""
                CREATE TABLE IF NOT EXISTS postings (
                  term_id INTEGER,
                  file_id INTEGER,
                  term_freq INTEGER,
                  PRIMARY KEY (term_id, file_id),
                  FOREIGN KEY(term_id) REFERENCES terms(id) ON DELETE CASCADE,
                  FOREIGN KEY(file_id) REFERENCES files(id) ON DELETE CASCADE
                );
            """);
            st.execute("CREATE INDEX IF NOT EXISTS idx_terms_term ON terms(term);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_files_name ON files(name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_files_extension ON files(extension);");
        }catch (SQLException e) {
            LOG.error("Schema initialization failed", e);
            throw e;
        }
        LOG.info("Schema initialized successfully.");
    }


    public Connection getConnection() {
        return conn;
    }

    public void commit() throws SQLException {
        conn.commit();
    }

    public void clearAll() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("DELETE FROM postings;");
            st.execute("DELETE FROM terms;");
            st.execute("DELETE FROM files;");
        }
        conn.commit();
    }

    public int getDocumentCount() throws SQLException {
        try (PreparedStatement p = conn.prepareStatement("SELECT COUNT(*) FROM files");
             ResultSet rs = p.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    @Override
    public void close() throws SQLException {
        if (!conn.getAutoCommit()) {
            conn.commit();
        }
        conn.close();
        LOG.info("Database connection closed.");
    }
}
