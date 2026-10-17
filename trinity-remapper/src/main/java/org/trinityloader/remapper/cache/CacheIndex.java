package org.trinityloader.remapper.cache;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Metadata index for the persistent remapping cache, serialized as JSON.
 * Records mod ID, version, content SHA-256, file size, last modified timestamp,
 * and the Trinity remapper version.
 */
public class CacheIndex {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private String trinityVersion;
    private Map<String, Entry> entries;

    public static class Entry {
        private String modId;
        private String version;
        private String sha256;
        private long fileSize;
        private long lastModified;
        private String remappedFileName;

        public Entry() {
        }

        public Entry(String modId, String version, String sha256, long fileSize, long lastModified, String remappedFileName) {
            this.modId = modId;
            this.version = version;
            this.sha256 = sha256;
            this.fileSize = fileSize;
            this.lastModified = lastModified;
            this.remappedFileName = remappedFileName;
        }

        public String getModId() {
            return modId;
        }

        public String getVersion() {
            return version;
        }

        public String getSha256() {
            return sha256;
        }

        public long getFileSize() {
            return fileSize;
        }

        public long getLastModified() {
            return lastModified;
        }

        public String getRemappedFileName() {
            return remappedFileName;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Entry entry = (Entry) o;
            return fileSize == entry.fileSize &&
                    lastModified == entry.lastModified &&
                    Objects.equals(modId, entry.modId) &&
                    Objects.equals(version, entry.version) &&
                    Objects.equals(sha256, entry.sha256) &&
                    Objects.equals(remappedFileName, entry.remappedFileName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(modId, version, sha256, fileSize, lastModified, remappedFileName);
        }
    }

    public CacheIndex() {
        this("1.0.0", new HashMap<>());
    }

    public CacheIndex(String trinityVersion) {
        this(trinityVersion, new HashMap<>());
    }

    public CacheIndex(String trinityVersion, Map<String, Entry> entries) {
        this.trinityVersion = trinityVersion;
        this.entries = entries != null ? entries : new HashMap<>();
    }

    public String getTrinityVersion() {
        return trinityVersion;
    }

    public void setTrinityVersion(String trinityVersion) {
        this.trinityVersion = trinityVersion;
    }

    public Map<String, Entry> getEntries() {
        return entries;
    }

    public void putEntry(String key, Entry entry) {
        if (this.entries == null) {
            this.entries = new HashMap<>();
        }
        this.entries.put(key, entry);
    }

    public Entry getEntry(String key) {
        return this.entries != null ? this.entries.get(key) : null;
    }

    public void removeEntry(String key) {
        if (this.entries != null) {
            this.entries.remove(key);
        }
    }

    public static CacheIndex load(Path indexPath) {
        if (!Files.exists(indexPath)) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(indexPath)) {
            CacheIndex index = GSON.fromJson(reader, CacheIndex.class);
            if (index != null && index.entries == null) {
                index.entries = new HashMap<>();
            }
            return index;
        } catch (Exception e) {
            return null;
        }
    }

    public void save(Path indexPath) throws IOException {
        Path parent = indexPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (Writer writer = Files.newBufferedWriter(indexPath)) {
            GSON.toJson(this, writer);
        }
    }
}
