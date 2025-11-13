package com.example.search;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.sql.*;
import java.util.List;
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
st.execute("""
    CREATE TABLE IF NOT EXISTS search_history (
        search_id INTEGER PRIMARY KEY AUTOINCREMENT,
        directory_path TEXT NOT NULL,
        file_name_filter TEXT,
        file_type_filter TEXT,
        file_size_filter TEXT,
        operator_used TEXT CHECK(operator_used IN ('AND', 'OR')),
        search_date DATETIME DEFAULT CURRENT_TIMESTAMP
    );
""");
st.execute("""
    CREATE TABLE IF NOT EXISTS files_found (
        file_id INTEGER PRIMARY KEY AUTOINCREMENT,
        search_id INTEGER,
        file_name TEXT NOT NULL,
        file_path TEXT NOT NULL,
        file_size INTEGER,
        date_modified DATETIME,
        FOREIGN KEY (search_id) REFERENCES search_history(search_id)
    );
""");
st.execute("""
    CREATE TABLE IF NOT EXISTS log_events (
        log_id INTEGER PRIMARY KEY AUTOINCREMENT,
        event_type TEXT,
        event_description TEXT,
        log_time DATETIME DEFAULT CURRENT_TIMESTAMP
    );
""");
st.execute("CREATE INDEX IF NOT EXISTS idx_files_found_search_id ON files_found(search_id);");
st.execute("CREATE INDEX IF NOT EXISTS idx_search_history_dir ON search_history(directory_path);");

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
public void insertLogEvent(String eventType, String description) throws SQLException {
    try (PreparedStatement p = conn.prepareStatement("INSERT INTO log_events(event_type, event_description) VALUES (?, ?)")) {
        p.setString(1, eventType);
        p.setString(2, description);
        p.executeUpdate();
    }
}
public long insertSearchHistory(String directoryPath, String fileNameFilter, String fileTypeFilter, String fileSizeFilter, String operatorUsed) throws SQLException {
    try (PreparedStatement p = conn.prepareStatement(
            "INSERT INTO search_history(directory_path, file_name_filter, file_type_filter, file_size_filter, operator_used) VALUES (?, ?, ?, ?, ?)",
            Statement.RETURN_GENERATED_KEYS)) {
        p.setString(1, directoryPath);
        p.setString(2, fileNameFilter);
        p.setString(3, fileTypeFilter);
        p.setString(4, fileSizeFilter);
        p.setString(5, operatorUsed);
        p.executeUpdate();
        try (ResultSet rs = p.getGeneratedKeys()) {
            if (rs.next()) return rs.getLong(1);
        }
    }
    return -1L;
}
public void insertFilesFoundBatch(long searchId, List<FileRecord> files) throws SQLException {
    String sql = "INSERT INTO files_found(search_id, file_name, file_path, file_size, date_modified) VALUES (?, ?, ?, ?, ?)";
    try (PreparedStatement p = conn.prepareStatement(sql)) {
        conn.setAutoCommit(false);
        for (FileRecord fr : files) {
            p.setLong(1, searchId);
            p.setString(2, fr.name);
            p.setString(3, fr.path);
            p.setLong(4, fr.size);
            p.setLong(5, fr.lastModified);
            p.addBatch();
        }
        p.executeBatch();
        conn.commit();
        conn.setAutoCommit(false);
    } catch (SQLException ex) {
        conn.rollback();
        throw ex;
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
