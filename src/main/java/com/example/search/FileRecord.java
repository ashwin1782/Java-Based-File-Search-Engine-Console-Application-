package com.example.search;

public class FileRecord {
    public final long id;
    public final String path;
    public final String name;
    public final String extension;
    public final long size;
    public final long lastModified;

    public FileRecord(long id, String path, String name, String extension, long size, long lastModified) {
        this.id = id;
        this.path = path;
        this.name = name;
        this.extension = extension;
        this.size = size;
        this.lastModified = lastModified;
    }

    @Override
    public String toString() {
        return String.format("%s | %s | %d bytes | modified:%d", name, path, size, lastModified);
    }
}
