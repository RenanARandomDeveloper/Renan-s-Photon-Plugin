package net.renan.photonplugin.ui.browser.fs;

import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import java.io.File;
import java.util.*;
import java.util.function.Function;

// Lists a folder in two phases: scan (I/O, off the EDT) and read (in-memory filtering).
public final class DirectoryListing {

    private static final long FNV_PRIME = 0x100000001b3L;

    private final Set<String> displayExtensions;
    private Snapshot snapshot = new Snapshot(null, List.of(), List.of(), 0L);

    public DirectoryListing(Set<String> displayExtensions) {
        this.displayExtensions = displayExtensions;
    }

    // FNV-style hash, used as a cheap signature to tell whether the listing changed.
    private static long mix(long hash, long value) {
        return (hash ^ value) * FNV_PRIME;
    }

    private static boolean matches(String name, String filterText) {
        return name.toLowerCase(Locale.ROOT).contains(filterText);
    }

    // Builds a snapshot from lists that are already sorted (e.g. virtual folders); the signature depends on the order, the folder paths and the files' names and mtimes.
    public static Snapshot snapshotOf(File dir, List<File> dirs, List<File> files) {
        long stamp = 0;
        for (File d : dirs) stamp = mix(stamp, d.getPath().hashCode());
        for (File f : files) stamp = mix(mix(stamp, f.getName().hashCode()), f.lastModified());
        return new Snapshot(dir, dirs, files, stamp);
    }

    private static List<File> sortedByName(List<Named> named) {
        named.sort(Comparator.comparing(Named::name, String.CASE_INSENSITIVE_ORDER));
        return named.stream().map(Named::file).toList();
    }

    public boolean accepts(File file) {
        return accepts(file.getName());
    }

    private boolean accepts(String fileName) {
        return displayExtensions == null || displayExtensions.stream().anyMatch(ext -> FileNameRules.hasExtension(fileName, ext));
    }

    // Filtered view of the latest installed snapshot; folderName gives the searchable name of each folder.
    public Entries read(File dir, String filterText, Function<File, String> folderName) {
        List<File> dirs = new ArrayList<>(snapshot.dirs());
        List<File> files = new ArrayList<>(snapshot.files());
        if (!filterText.isEmpty()) {
            dirs.removeIf(d -> !matches(folderName.apply(d), filterText));
            files.removeIf(f -> !matches(f.getName(), filterText));
        }
        long signature = mix(snapshot.stamp(), Objects.hashCode(dir));
        signature = mix(signature, filterText.hashCode());
        signature = mix(signature, dirs.size());
        return new Entries(dirs, files, mix(signature, files.size()));
    }

    public void install(Snapshot scanned) {
        snapshot = scanned;
    }

    public Snapshot scan(File dir) {
        List<Named> dirs = new ArrayList<>();
        List<Named> files = new ArrayList<>();
        long stamp = 0;
        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                String name = entry.getName();
                if (TemporaryArtifacts.isOwnName(name)) continue;
                if (entry.isDirectory()) {
                    dirs.add(new Named(name, entry));
                    stamp += mix(name.hashCode(), 1);
                } else if (accepts(name)) {
                    long modified = entry.lastModified();
                    if (modified == 0L && !entry.isFile()) continue;
                    files.add(new Named(name, entry));
                    stamp += mix(mix(name.hashCode(), 0), modified);
                }
            }
        }
        return new Snapshot(dir, sortedByName(dirs), sortedByName(files), stamp);
    }

    public record Snapshot(File dir, List<File> dirs, List<File> files, long stamp) {
    }

    public record Entries(List<File> dirs, List<File> files, long signature) {
    }

    private record Named(String name, File file) {
    }
}