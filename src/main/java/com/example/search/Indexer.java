package com.example.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;

public class Indexer {
    private static final Logger LOG = LoggerFactory.getLogger(Indexer.class);
    private final DBHelper db;
    private static final Pattern TOKEN_SPLIT = Pattern.compile("\\W+");
    private static final Set<String> STOPWORDS = Set.of("the","and","is","in","at","of","a","an","to","for","on","with","by","it","this","that");

    public Indexer(DBHelper db) {
        this.db = db;
    }

    // Insert or update file metadata
    public long upsertFileRecord(Path p, long lastModified, long size) throws SQLException {
        String absPath = p.toAbsolutePath().toString();
        Connection conn = db.getConnection();

        // Upsert file record: insert or update
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO files(path, name, extension, size, last_modified) VALUES (?, ?, ?, ?, ?) " +
                        "ON CONFLICT(path) DO UPDATE SET name=excluded.name, extension=excluded.extension, size=excluded.size, last_modified=excluded.last_modified")) {
            String name = p.getFileName().toString();
            String ext = "";
            int dot = name.lastIndexOf('.');
            if (dot >= 0) ext = name.substring(dot + 1).toLowerCase();
            ps.setString(1, absPath);
            ps.setString(2, name);
            ps.setString(3, ext);
            ps.setLong(4, size);
            ps.setLong(5, lastModified);
            ps.executeUpdate();
        }

        // get file id
        try (PreparedStatement q = conn.prepareStatement("SELECT id FROM files WHERE path = ?")) {
            q.setString(1, absPath);
            try (ResultSet rs = q.executeQuery()) {
                if (rs.next()) return rs.getLong(1);
            }
        }
        throw new SQLException("Failed to upsert file record for " + absPath);
    }

    // Tokenize simple text content
    private Map<String, Integer> tokenize(String content) {
        Map<String, Integer> freq = new HashMap<>();
        String[] parts = TOKEN_SPLIT.split(content.toLowerCase());
        for (String t : parts) {
            if (t == null || t.length() < 2) continue;
            if (STOPWORDS.contains(t)) continue;
            freq.merge(t, 1, Integer::sum);
        }
        return freq;
    }

    // Index content: remove old postings & update doc_freq properly
    public void indexContentForFile(long fileId, String content) throws SQLException {
        Connection conn = db.getConnection();

        // get existing terms for this file (to decrement doc_freq for removed ones)
        Set<Long> existingTermIds = new HashSet<>();
        try (PreparedStatement p = conn.prepareStatement("SELECT term_id FROM postings WHERE file_id = ?")) {
            p.setLong(1, fileId);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) existingTermIds.add(rs.getLong(1));
            }
        }

        // remove old postings
        try (PreparedStatement p = conn.prepareStatement("DELETE FROM postings WHERE file_id = ?")) {
            p.setLong(1, fileId);
            p.executeUpdate();
        }

        // decrement doc_freq for previous terms that no longer exist will be handled below using a safe approach:
        // we will recompute doc_freq by counting postings after insertion. (Simpler & safe for correctness.)
        // Insert new postings
        Map<String, Integer> freqs = tokenize(content);

        for (Map.Entry<String, Integer> e : freqs.entrySet()) {
            String term = e.getKey();
            int tf = e.getValue();
            long termId = -1;

            // insert term if not exists
            try (PreparedStatement insertTerm = conn.prepareStatement("INSERT OR IGNORE INTO terms(term, doc_freq) VALUES (?, 0)")) {
                insertTerm.setString(1, term);
                insertTerm.executeUpdate();
            }

            // get term id
            try (PreparedStatement q = conn.prepareStatement("SELECT id FROM terms WHERE term = ?")) {
                q.setString(1, term);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) termId = rs.getLong(1);
                }
            }

            // insert posting
            try (PreparedStatement p = conn.prepareStatement("INSERT INTO postings(term_id, file_id, term_freq) VALUES (?, ?, ?)")) {
                p.setLong(1, termId);
                p.setLong(2, fileId);
                p.setInt(3, tf);
                p.executeUpdate();
            }
        }

        // recompute doc_freq for all terms we touched (and optionally others). Simpler approach:
        // update terms.doc_freq = (SELECT COUNT(*) FROM postings WHERE term_id = terms.id)
        try (PreparedStatement upd = conn.prepareStatement("UPDATE terms SET doc_freq = (SELECT COUNT(*) FROM postings p WHERE p.term_id = terms.id) WHERE id IN (SELECT DISTINCT term_id FROM postings)")) {
            upd.executeUpdate();
        }
        db.commit();
        LOG.info("Indexed content for fileId {}", fileId);
    }

    // High-level: index file metadata and content (if text)
    public void indexFile(Path p, String content) {
        try {
            long fileId = upsertFileRecord(p, p.toFile().lastModified(), content.length());
            // if content non-empty, index content
            if (content != null && !content.isBlank()) {
                indexContentForFile(fileId, content);
            } else {
                db.commit();
            }
            LOG.info("Indexed file: {}", p);
        } catch (Exception ex) {
            LOG.error("Failed to index file {}: {}", p, ex.getMessage());
        }
    }

    public void indexDirectory(List<Path> files, FileScanner scanner) {
        for (Path p : files) {
            try {
                // simple: only index text content for files that look like text (endsWith .txt, .md etc.)
                String content = "";
                String name = p.getFileName().toString().toLowerCase();
                if (name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".java") || name.endsWith(".xml") || name.endsWith(".json")) {
                    try {
                        content = scanner.readFileUtf8(p);
                    } catch (Exception e) {
                        LOG.warn("Could not read content of {}: {}", p, e.getMessage());
                        content = "";
                    }
                }
                indexFile(p, content);
            } catch (Exception ex) {
                LOG.error("Failed indexing {}: {}", p, ex.getMessage());
            }
        }
    }
}
