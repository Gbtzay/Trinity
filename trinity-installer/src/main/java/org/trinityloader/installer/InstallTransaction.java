package org.trinityloader.installer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Keep displaced files on the instance volume until all replacements succeed. */
final class InstallTransaction implements AutoCloseable {
    private record Change(Path target, Path original) {}
    private final List<Change> changes = new ArrayList<>();
    private final Path target;
    private final Path work;
    private boolean committed;

    InstallTransaction(Path target) throws IOException {
        this.target = target;
        work = Files.createTempDirectory(Files.createDirectories(target.resolve(".trinity")), "install-");
    }

    Path stage() {
        return work.resolve("new");
    }

    Path destination(Path staged) {
        return target.resolve(stage().relativize(staged));
    }

    void retire(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Cannot replace non-regular file: " + file);
        }
        Path original = Files.move(file, work.resolve("previous-" + changes.size()));
        changes.add(new Change(file, original));
    }

    void publish(Path staged) throws IOException {
        Path file = destination(staged);
        Files.createDirectories(file.getParent());
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            retire(file);
            Files.move(staged, file);
        } else {
            Files.move(staged, file);
            changes.add(new Change(file, null));
        }
    }

    void commit() {
        committed = true;
    }

    @Override
    public void close() throws IOException {
        if (!committed) {
            IOException failure = null;
            for (Change change : changes.reversed()) {
                try {
                    Files.deleteIfExists(change.target());
                    if (change.original() != null) {
                        Files.move(change.original(), change.target());
                    }
                } catch (IOException ex) {
                    if (failure == null) {
                        failure = new IOException("Incomplete rollback. Retained files at " + work);
                    }
                    failure.addSuppressed(ex);
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
        try (var paths = Files.walk(work)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException ex) {
            System.err.println("[Trinity] Could not clean installation workspace " + work + ": " + ex);
        }
    }
}
