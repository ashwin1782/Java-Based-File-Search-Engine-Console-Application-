package com.example.search;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

public class FileScanner {

    public List<Path> scanDirectory(String dir) throws IOException {
        List<Path> files = new ArrayList<>();
        Path start = Paths.get(dir);
        if (!Files.exists(start) || !Files.isDirectory(start)) {
            throw new IOException("Directory not found: " + dir);
        }
        Files.walk(start)
                .filter(Files::isRegularFile)
                .forEach(files::add);
        return files;
    }

    public String readFileUtf8(Path p) throws IOException {
        byte[] bytes = Files.readAllBytes(p);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
