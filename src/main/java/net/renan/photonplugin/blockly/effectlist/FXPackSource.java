package net.renan.photonplugin.blockly.effectlist;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static java.util.Collections.singletonList;

final class FXPackSource extends FXSource<Map<Path, FXPackSource.Pack>> {

    static final String EXTENSION = ".fxpack";

    // Cap to guard against an .fxpack with an absurd number of entries.
    private static final int MAX_ENTRIES = 50_000;
    // Matches assets/<namespace>/fx/<path>.fx inside the zip, which becomes the id "namespace:path".
    private static final Pattern ENTRY = Pattern.compile("assets/([^/]+)/fx/(.+)\\.fx");

    FXPackSource() {
        super(Map.of(), "FX Pack", EXTENSION);
    }

    private static List<Path> keysOf(Collection<File> files) {
        return files == null ? List.of() : files.stream().map(FXSource::normalize).filter(Objects::nonNull).toList();
    }

    private static Map<Path, Pack> loadAll(Collection<File> files) {
        Map<Path, Pack> loaded = new HashMap<>();
        for (Path key : keysOf(files)) {
            if (!key.toString().endsWith(EXTENSION)) continue;
            load(key, null).ifPresent(pack -> {
                if (pack.names().isEmpty()) PhotonLog.warn("No FX entries found inside FX Pack: %s", key.getFileName());
                loaded.put(key, pack);
            });
        }
        return loaded;
    }

    // Reuses the cached Pack if the size and modified time haven't changed. If reading fails,
    // it keeps the old names as stale so the list doesn't suddenly go empty.
    private static Optional<Pack> load(Path file, Pack cached) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attrs.isRegularFile()) return Optional.empty();
            return Optional.of(cached != null && cached.isCurrent(attrs) ? cached
                    : new Pack(attrs.size(), attrs.lastModifiedTime().toMillis(), readNames(file)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            PhotonLog.warn("Failed to read FX Pack '%s': %s", file.getFileName(), e.toString());
            return Optional.of(Pack.stale(cached == null ? Set.of() : cached.names()));
        }
    }

    private static Set<String> readNames(Path pack) throws IOException {
        Set<String> names = new HashSet<>();
        int rejected = 0;
        // ISO_8859_1 accepts any byte, so entry names in any encoding won't make opening the zip fail.
        try (ZipFile zip = new ZipFile(pack.toFile(), StandardCharsets.ISO_8859_1)) {
            for (var entries = zip.entries(); entries.hasMoreElements(); ) {
                // some zips use '\' as the separator
                Matcher m = ENTRY.matcher(entries.nextElement().getName().replace('\\', '/'));
                if (!m.matches()) continue;
                if (!isSafeName(m.group(1)) || !isSafeName(m.group(2))) {
                    rejected++;
                } else if (names.size() < MAX_ENTRIES) {
                    names.add(m.group(1) + ':' + m.group(2));
                } else {
                    PhotonLog.warn("FX Pack '%s' has more than %d FX entries; the rest is ignored.", pack.getFileName(), MAX_ENTRIES);
                    break;
                }
            }
        }
        if (rejected > 0)
            PhotonLog.warn("FX Pack '%s': ignored %d entries with unsupported names.", pack.getFileName(), rejected);
        return Set.copyOf(names);
    }

    @Override
    Stream<String> entriesOf(Map<Path, Pack> packs) {
        return packs.values().stream().flatMap(pack -> pack.names().stream());
    }

    @Override
    boolean reconcile(Path workspace, List<Path> files) {
        Map<Path, Pack> known = state(workspace);
        Map<Path, Pack> next = new HashMap<>();
        for (Path file : files) load(file, known.get(file)).ifPresent(pack -> next.put(file, pack));
        return update(workspace, current -> Map.copyOf(next));
    }

    @Override
    boolean add(Path workspace, Collection<File> files) {
        return swap(workspace, List.of(), loadAll(files));
    }

    @Override
    boolean remove(Path workspace, Collection<File> files) {
        return swap(workspace, keysOf(files), Map.of());
    }

    @Override
    boolean rename(Path workspace, File from, File to) {
        return swap(workspace, keysOf(singletonList(from)), loadAll(singletonList(to)));
    }

    private boolean swap(Path workspace, Collection<Path> gone, Map<Path, Pack> born) {
        return update(workspace, current -> {
            Map<Path, Pack> next = new HashMap<>(current);
            gone.forEach(next::remove);
            next.putAll(born);
            return Map.copyOf(next);
        });
    }

    record Pack(long size, long modified, Set<String> names) {

        // A size of -1 never matches the real file, so the next sync re-reads the pack.
        static Pack stale(Set<String> names) {
            return new Pack(-1, 0, names);
        }

        boolean isCurrent(BasicFileAttributes attrs) {
            return size == attrs.size() && modified == attrs.lastModifiedTime().toMillis();
        }
    }
}