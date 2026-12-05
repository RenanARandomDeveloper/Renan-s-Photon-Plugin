package net.renan.photonplugin.blockly.effectlist;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.Collections.singletonList;

final class FXFileSource extends FXSource<Set<String>> {

    static final String EXTENSION = ".fx";

    FXFileSource() {
        super(Set.of(), "FX", EXTENSION);
    }

    private static Set<String> namesOf(Collection<File> files) {
        return files == null ? Set.of() : files.stream()
                .filter(Objects::nonNull)
                .map(file -> nameOf(file.getName()))
                .flatMap(Optional::stream)
                .collect(Collectors.toUnmodifiableSet());
    }

    // Only accepts .fx files with a safe name (minus the extension). Other extensions are skipped silently; unsafe names, with a warning.
    private static Optional<String> nameOf(String fileName) {
        if (!fileName.endsWith(EXTENSION)) return Optional.empty();
        String base = fileName.substring(0, fileName.length() - EXTENSION.length());
        if (isSafeName(base)) return Optional.of(base);
        PhotonLog.warn("Ignoring '%s': FX names may only contain letters, digits, '_', '-' and '.'.", fileName);
        return Optional.empty();
    }

    @Override
    Stream<String> entriesOf(Set<String> names) {
        return names.stream();
    }

    @Override
    boolean reconcile(Path workspace, List<Path> files) {
        Set<String> found = namesOf(files.stream().map(Path::toFile).toList());
        return update(workspace, current -> found);
    }

    @Override
    boolean add(Path workspace, Collection<File> files) {
        return edit(workspace, namesOf(files), Set.of());
    }

    @Override
    boolean remove(Path workspace, Collection<File> files) {
        return edit(workspace, Set.of(), namesOf(files));
    }

    @Override
    boolean rename(Path workspace, File from, File to) {
        Set<String> gone = namesOf(singletonList(from));
        Set<String> born = namesOf(singletonList(to));
        // if there's no valid name change, there's nothing to update
        return !gone.equals(born) && edit(workspace, born, gone);
    }

    // gone is removed before born is added, so a name that's in both stays.
    private boolean edit(Path workspace, Set<String> born, Set<String> gone) {
        return update(workspace, current -> {
            Set<String> next = new HashSet<>(current);
            next.removeAll(gone);
            next.addAll(born);
            return Set.copyOf(next);
        });
    }
}