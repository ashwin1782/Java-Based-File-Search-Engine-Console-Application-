package com.example.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.sql.Statement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static final Logger LOG = LoggerFactory.getLogger(Main.class);
    private static final String DB_PATH = "C:/sqlite/mydatabase.db";

    public static void main(String[] args) {
        
        System.out.println("JAVA BASED CONSOLE FILE SEARCH ENGINE");
        System.out.println("Type 'help' for commands.");
        try (DBHelper db = new DBHelper(DB_PATH)) {
            FileScanner scanner = new FileScanner();
            Indexer indexer = new Indexer(db);
            SearchEngine engine = new SearchEngine(db);

            Scanner in = new Scanner(System.in);
            List<SearchEngine.SearchResult> lastContentResults = null;
            List<FileRecord> lastMetadataResults = null;
            printHelp();

            while (true) {
                System.out.print("> ");
                String line = in.nextLine();
                if (line == null) break;
                line = line.trim();
                if (line.isEmpty()) continue;

                try {
                    if (line.equalsIgnoreCase("exit") || line.equalsIgnoreCase("quit")) {
                        LOG.info("User exit");
                        System.out.println("Bye.");
                        break;
                    } else if (line.equalsIgnoreCase("help")) {
                        printHelp();
                    } else if (line.startsWith("index ")) {
                        String dir = line.substring(6).trim();
                        try {
                            List<java.nio.file.Path> files = scanner.scanDirectory(dir);
                            System.out.println("Found " + files.size() + " files. Indexing...");
                            LOG.info("Starting indexing for {}", dir);
                            indexer.indexDirectory(files, scanner);
                            System.out.println("Indexing complete.");
                        } catch (Exception ex) {
                            LOG.error("Indexing failed: {}", ex.getMessage());
                            System.err.println("Indexing failed: " + ex.getMessage());
                        }
                    } else if (line.startsWith("metadata-search")) {
                        String[] parts = line.split("\\s+");
                        String name = null, ext = null, op = "AND";
                        Long min = null, max = null;
                        for (int i = 1; i < parts.length; i++) {
                            String p = parts[i];
                            if (p.startsWith("name=")) name = p.substring(5);
                            else if (p.startsWith("ext=")) ext = p.substring(4);
                            else if (p.startsWith("minsize=")) min = Long.parseLong(p.substring(8));
                            else if (p.startsWith("maxsize=")) max = Long.parseLong(p.substring(8));
                            else if (p.startsWith("op=")) op = p.substring(3).toUpperCase();
                        }
                        lastMetadataResults = engine.metadataSearch(name, ext, min, max, op);
                        System.out.println("Results: " + lastMetadataResults.size());
try {
    db.insertLogEvent("SEARCH_STARTED", "metadata-search in " +"console");
    String fileNameFilter = name;
    String fileTypeFilter = ext;
    String fileSizeFilter = null;
    if (min != null || max != null) {
        fileSizeFilter = (min != null ? (">=" + min) : "") + (max != null ? ("<=" + max) : "");
    }
    long searchId = db.insertSearchHistory("", fileNameFilter, fileTypeFilter, fileSizeFilter, op);
    db.insertFilesFoundBatch(searchId, lastMetadataResults);
    db.insertLogEvent("SEARCH_COMPLETED", "metadata-search completed, search_id=" + searchId + " results=" + lastMetadataResults.size());
} catch (Exception e) {
    try { db.insertLogEvent("ERROR", "metadata-search error: " + e.getMessage()); } catch (Exception ignore) {}
    LOG.error("Failed to persist metadata search info: {}", e.getMessage());
}

                        for (int i = 0; i < lastMetadataResults.size(); i++) {
                            System.out.printf("%d) %s%n", i + 1, lastMetadataResults.get(i));
                        }
                        LOG.info("Performed metadata-search with op {}", op);
                    } else if (line.startsWith("content-search ")) {
                        String q = line.substring("content-search ".length()).trim();
                        lastContentResults = engine.contentSearch(q, 50);
                        System.out.println("Results: " + lastContentResults.size());
List<FileRecord> filesList = lastContentResults.stream().map(r -> r.file).toList();

try {
    db.insertLogEvent("SEARCH_STARTED", "content-search '" + q + "'");
    long searchId = db.insertSearchHistory("", null, null, null, "AND"); // or record operator and filters as appropriate
    db.insertFilesFoundBatch(searchId, filesList);
    db.insertLogEvent("SEARCH_COMPLETED", "content-search completed, search_id=" + searchId + " results=" + filesList.size());
} catch (Exception e) {
    try { db.insertLogEvent("ERROR", "content-search error: " + e.getMessage()); } catch (Exception ignore) {}
    LOG.error("Failed to persist content search info: {}", e.getMessage());
}

                        for (int i = 0; i < lastContentResults.size(); i++) {
                            var r = lastContentResults.get(i);
                            System.out.printf("%d) score=%.6f %s%n", i + 1, r.score, r.file);
                        }
                        LOG.info("Performed content-search: '{}'", q);
                    } else if (line.startsWith("resort ")) {
                        String[] parts = line.split("\\s+");
                        if (parts.length < 2) { System.out.println("resort <metadata|content> by=<name|size|date> order=asc|desc"); continue; }
                        String which = parts[1];
                        String by = "name"; boolean asc = true;
                        for (int i = 2; i < parts.length; i++) {
                            String p = parts[i];
                            if (p.startsWith("by=")) by = p.substring(3);
                            else if (p.startsWith("order=")) asc = p.substring(6).equalsIgnoreCase("asc");
                        }
                        if ("metadata".equalsIgnoreCase(which) && lastMetadataResults != null) {
                            engine.resort(lastMetadataResults, by, asc);
                            System.out.println("Re-sorted metadata results:");
                            for (int i = 0; i < lastMetadataResults.size(); i++) {
                                System.out.printf("%d) %s%n", i + 1, lastMetadataResults.get(i));
                            }
                        } else if ("content".equalsIgnoreCase(which) && lastContentResults != null) {
                            List<FileRecord> files = lastContentResults.stream().map(r -> r.file).toList();
                            engine.resort(files, by, asc);
                            System.out.println("Re-sorted content results (by file metadata):");
                            for (int i = 0; i < files.size(); i++) {
                                System.out.printf("%d) %s%n", i + 1, files.get(i));
                            }
                        } else {
                            System.out.println("No previous results of that type to resort.");
                        }
                    } else if (line.equalsIgnoreCase("newsearch")) {
                        lastContentResults = null;
                        lastMetadataResults = null;
                        System.out.println("Cleared previous search results. Ready for a new search.");
                    } else if (line.equalsIgnoreCase("stats")) {
                        System.out.println("Indexed documents: " + db.getDocumentCount());
                    } else if (line.equalsIgnoreCase("clear")) {
                        db.clearAll();
                        System.out.println("Index cleared.");
                    }else if (line.equalsIgnoreCase("reports")) {
    try (Statement st = db.getConnection().createStatement()) {
        System.out.println("1) Average file size:");
        try (ResultSet rs = st.executeQuery("SELECT AVG(file_size) AS average_file_size FROM files_found")) {
            if (rs.next()) System.out.println("average_file_size = " + rs.getDouble("average_file_size"));
        }

        System.out.println("\n2) Directories with PDF files:");
        try (ResultSet rs = st.executeQuery("SELECT DISTINCT s.directory_path FROM search_history s JOIN files_found f ON s.search_id = f.search_id WHERE f.file_name LIKE '%.pdf'")) {
            while (rs.next()) System.out.println(rs.getString(1));
        }

        System.out.println("\n3) Error logs:");
        try (ResultSet rs = st.executeQuery("SELECT log_id, event_description, log_time FROM log_events WHERE event_type = 'ERROR' ORDER BY log_time DESC")) {
            while (rs.next()) System.out.printf("%d | %s | %s%n", rs.getInt(1), rs.getString(2), rs.getString(3));
        }

        System.out.println("\n4) Searches having at least one file > 1MB:");
        try (ResultSet rs = st.executeQuery("SELECT DISTINCT s.search_id, s.directory_path FROM search_history s JOIN files_found f ON s.search_id = f.search_id WHERE f.file_size > 1000000")) {
            while (rs.next()) System.out.printf("%d | %s%n", rs.getInt(1), rs.getString(2));
        }
    } catch (Exception ex) {
        LOG.error("Reports failed: {}", ex.getMessage());
        System.err.println("Reports failed: " + ex.getMessage());
    }
}
 else {
                        System.out.println("Unknown command. Type 'help'.");
                    }
                } catch (Exception ex) {
                    LOG.error("Error handling command '{}': {}", line, ex.getMessage());
                    System.err.println("Error: " + ex.getMessage());
                }
            }
            in.close();
        } catch (Exception e) {
            LOG.error("Fatal: {}", e.getMessage());
            e.printStackTrace();
        }
    }
    private static void printHelp() {
        System.out.println("Commands:");
        System.out.println("  index <dir>                     - index files under <dir> (metadata + content for text files)");
        System.out.println("  metadata-search name=<substr> ext=<ext> minsize=<bytes> maxsize=<bytes> op=AND|OR");
        System.out.println("                                   - search by name/type/size (combine filters with AND/OR)");
        System.out.println("  content-search <query>          - search file contents (TF-IDF)");
        System.out.println("  resort <metadata|content> by=<name|size|date> order=asc|desc");
        System.out.println("  newsearch                       - clear previous results (start a new search)");
        System.out.println("  stats                           - show index stats");
        System.out.println("  clear                           - clear index (delete all)");
        System.out.println("  help                            - show help");
        System.out.println("  exit                            - quit");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  metadata-search name=report ext=pdf minsize=1000 op=AND");
        System.out.println("  content-search java jdbc");
        System.out.println("  resort metadata by=size order=desc");
    }
}
