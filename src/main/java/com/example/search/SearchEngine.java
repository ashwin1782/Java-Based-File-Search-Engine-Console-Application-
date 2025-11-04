package com.example.search;

import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;

public class SearchEngine {
    private final DBHelper db;
    private static final Pattern TOKEN_SPLIT = Pattern.compile("\\W+");

    public SearchEngine(DBHelper db) {
        this.db = db;
    }

    // --- Metadata search with filters and logical operator ---
    // Filters: name substring, extension (type), size range (min,max in bytes)
    // op is "AND" or "OR" between filters (when multiple present). For simplicity:
    // - AND: all filters must match
    // - OR: any filter match (SQL uses OR)
    public List<FileRecord> metadataSearch(String nameSubstr, String extension, Long minSize, Long maxSize, String op) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT id, path, name, extension, size, last_modified FROM files WHERE 1=1 ");
        List<Object> params = new ArrayList<>();

        // build predicates; for OR we will combine using OR; for AND we just append AND clauses
        if ("OR".equalsIgnoreCase(op)) {
            // collect OR clauses
            List<String> orClauses = new ArrayList<>();
            if (nameSubstr != null && !nameSubstr.isBlank()) {
                orClauses.add("name LIKE ?");
                params.add("%" + nameSubstr + "%");
            }
            if (extension != null && !extension.isBlank()) {
                orClauses.add("extension = ?");
                params.add(extension.toLowerCase());
            }
            if (minSize != null || maxSize != null) {
                if (minSize == null) minSize = 0L;
                if (maxSize == null) maxSize = Long.MAX_VALUE;
                orClauses.add("(size BETWEEN ? AND ?)");
                params.add(minSize);
                params.add(maxSize);
            }
            if (!orClauses.isEmpty()) {
                sql.append(" AND (").append(String.join(" OR ", orClauses)).append(")");
            }
        } else {
            // AND (default)
            if (nameSubstr != null && !nameSubstr.isBlank()) {
                sql.append(" AND name LIKE ?");
                params.add("%" + nameSubstr + "%");
            }
            if (extension != null && !extension.isBlank()) {
                sql.append(" AND extension = ?");
                params.add(extension.toLowerCase());
            }
            if (minSize != null || maxSize != null) {
                if (minSize == null) minSize = 0L;
                if (maxSize == null) maxSize = Long.MAX_VALUE;
                sql.append(" AND size BETWEEN ? AND ?");
                params.add(minSize);
                params.add(maxSize);
            }
        }

        sql.append(" LIMIT 1000"); // safety limit
        Connection conn = db.getConnection();
        try (PreparedStatement p = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) p.setObject(i + 1, params.get(i));
            try (ResultSet rs = p.executeQuery()) {
                List<FileRecord> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new FileRecord(
                            rs.getLong("id"),
                            rs.getString("path"),
                            rs.getString("name"),
                            rs.getString("extension"),
                            rs.getLong("size"),
                            rs.getLong("last_modified")
                    ));
                }
                return out;
            }
        }
    }

    // --- Content search (TF-IDF) ---
    private List<String> tokenizeQuery(String q) {
        String[] parts = TOKEN_SPLIT.split(q.toLowerCase());
        List<String> tokens = new ArrayList<>();
        for (String t : parts) if (t != null && t.length() >= 2) tokens.add(t);
        return tokens;
    }

    public static class SearchResult {
        public final FileRecord file;
        public final double score;
        public SearchResult(FileRecord file, double score) { this.file = file; this.score = score; }
    }

    public List<SearchResult> contentSearch(String query, int topK) throws SQLException {
        List<String> qTokens = tokenizeQuery(query);
        if (qTokens.isEmpty()) return Collections.emptyList();
        Connection conn = db.getConnection();
        int N = db.getDocumentCount();
        if (N == 0) return Collections.emptyList();

        Map<Long, Double> scores = new HashMap<>();
        Map<Long, FileRecord> fileMap = new HashMap<>();

        for (String term : qTokens) {
            Long termId = null;
            int df = 0;
            try (PreparedStatement tps = conn.prepareStatement("SELECT id, doc_freq FROM terms WHERE term = ?")) {
                tps.setString(1, term);
                try (ResultSet rs = tps.executeQuery()) {
                    if (rs.next()) { termId = rs.getLong("id"); df = rs.getInt("doc_freq"); }
                }
            }
            if (termId == null) continue;
            double idf = Math.log((double) N / (1 + df));
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT p.file_id, p.term_freq, f.path, f.name, f.extension, f.size, f.last_modified " +
                            "FROM postings p JOIN files f ON p.file_id = f.id WHERE p.term_id = ?")) {
                ps.setLong(1, termId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        long fid = rs.getLong("file_id");
                        int tf = rs.getInt("term_freq");
                        double tfw = Math.log(1 + tf);
                        double score = tfw * idf;
                        scores.merge(fid, score, Double::sum);
                        if (!fileMap.containsKey(fid)) {
                            fileMap.put(fid, new FileRecord(fid, rs.getString("path"), rs.getString("name"), rs.getString("extension"), rs.getLong("size"), rs.getLong("last_modified")));
                        }
                    }
                }
            }
        }

        // convert to sorted list
        PriorityQueue<SearchResult> pq = new PriorityQueue<>(Comparator.comparingDouble(r -> -r.score));
        for (Map.Entry<Long, Double> e : scores.entrySet()) {
            FileRecord fr = fileMap.get(e.getKey());
            pq.add(new SearchResult(fr, e.getValue()));
        }
        List<SearchResult> out = new ArrayList<>();
        int count = 0;
        while (!pq.isEmpty() && count++ < topK) out.add(pq.poll());
        return out;
    }

    // --- re-sort helper ---
    public List<FileRecord> resort(List<FileRecord> results, String sortBy, boolean ascending) {
        Comparator<FileRecord> cmp;
        if ("size".equalsIgnoreCase(sortBy)) cmp = Comparator.comparingLong(r -> r.size);
        else if ("date".equalsIgnoreCase(sortBy) || "lastModified".equalsIgnoreCase(sortBy)) cmp = Comparator.comparingLong(r -> r.lastModified);
        else cmp = Comparator.comparing(r -> r.name.toLowerCase()); // default name

        if (!ascending) cmp = cmp.reversed();
        results.sort(cmp);
        return results;
    }
}
