package net.renan.photonplugin.references;

import net.mcreator.ui.MCreator;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.component.EdtSupport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Finds the FX names used in the Java sources MCreator generates for the workspace's mod elements, and rewrites them
// when an FX is renamed. Each source file is attributed to the mod element it was generated for, by its file name.
public final class SourceScanner {

    // Folders that aren't scanned, wherever they are. photon_plugin is the name of Photon's own dependency
    private static final Set<String> SKIP_DIRS = Set.of("photon_plugin");
    private static final String JAVA_EXTENSION = ".java";

    // Matches the generated calls, like SummonFXEntityServer.create(...).name("key") or
    // CheckFXBlock.check(...).name("key"). Group 1 is the content of the string literal as it's written in the source
    private static final Pattern FX_ACTION_PATTERN = Pattern.compile(
            "\\b(?:(?:Summon|Remove|Modify)FX(?:Entity|Block)(?:Server|Client)\\s*\\.\\s*(?:create|destroy|modify)"
                    + "|CheckFX(?:Entity|Block)\\s*\\.\\s*check)"
                    + "\\s*\\([^;{}]*\\)\\s*\\.\\s*name\\s*\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*\\)"
    );

    private SourceScanner() {
    }

    // Reports, for each mod element, the FX names used by its generated sources, by the saved procedure blocks and by
    // the Blockly editors that are open (including procedures that haven't been saved yet)
    public static void scan(MCreator mcreator, BiConsumer<ModElement, Set<String>> onReferences) {
        forEachOwnedSource(mcreator, (owner, file) -> {
            Set<String> keys = extractKeys(file);
            if (!keys.isEmpty()) onReferences.accept(owner, keys);
        });
        ProcedureBlockScanner.scan(mcreator, onReferences);
    }

    // Rewrites the FX names in renames (old to new) in every owned source and returns how many files changed. Entries
    // that don't change the name are ignored
    public static int renameReferences(MCreator mcreator, Map<String, String> renames) {
        Map<String, String> changes = new HashMap<>(renames);
        changes.entrySet().removeIf(entry -> entry.getKey().equals(entry.getValue()));
        if (changes.isEmpty()) return 0;
        AtomicInteger updated = new AtomicInteger();
        forEachOwnedSource(mcreator, (owner, file) -> {
            if (rewriteKeys(file, changes)) updated.incrementAndGet();
        });
        return updated.get();
    }

    // Visits every .java file under the mod elements package that belongs to a mod element. The workspace is read on the
    // event thread, the walk (which follows symlinks) runs on the calling thread
    private static void forEachOwnedSource(MCreator mcreator, BiConsumer<ModElement, Path> action) {
        Snapshot snapshot = EdtSupport.onEdt(() -> {
            Workspace workspace = mcreator.getWorkspace();
            String modPackage = workspace.getWorkspaceSettings().getModElementsPackage();
            return new Snapshot(List.copyOf(workspace.getModElements()),
                    new File(workspace.getWorkspaceFolder(), "src/main/java/" + modPackage.replace('.', '/')).toPath());
        });
        if (snapshot == null || !Files.isDirectory(snapshot.sourceDir())) return;

        Map<String, ModElement> byName = new HashMap<>();
        for (ModElement element : snapshot.elements()) {
            byName.put(element.getName(), element);
        }

        try {
            Files.walkFileTree(snapshot.sourceDir(), EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            boolean skipped = !dir.equals(snapshot.sourceDir()) && SKIP_DIRS.contains(dir.getFileName().toString());
                            return skipped ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            String fileName = file.getFileName().toString();
                            if (!fileName.endsWith(JAVA_EXTENSION)) return FileVisitResult.CONTINUE;
                            ModElement owner = owningElement(
                                    fileName.substring(0, fileName.length() - JAVA_EXTENSION.length()), byName);
                            if (owner != null) action.accept(owner, file);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            PhotonLog.warn("Failed to visit " + file + " while searching FX usages: " + exc.getMessage());
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            PhotonLog.warn("Failed to scan " + snapshot.sourceDir() + " while searching FX usages: " + e.getMessage());
        }
    }

    // A generated file is named after its mod element plus a suffix starting with an uppercase letter. Returns the
    // element with the longest name that fits that way, or null
    private static ModElement owningElement(String baseName, Map<String, ModElement> byName) {
        for (int end = baseName.length(); end > 0; end--) {
            if (end < baseName.length() && !Character.isUpperCase(baseName.charAt(end))) continue;
            ModElement owner = byName.get(baseName.substring(0, end));
            if (owner != null) return owner;
        }
        return null;
    }

    private static Set<String> extractKeys(Path file) {
        try {
            Matcher matcher = FX_ACTION_PATTERN.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            Set<String> keys = new HashSet<>();
            while (matcher.find()) keys.add(matcher.group(1));
            return keys;
        } catch (IOException e) {
            PhotonLog.warn("Failed to read " + file + " while searching FX usages: " + e.getMessage());
            return Set.of();
        }
    }

    // Replaces only the name inside the quotes (escaped again) and writes the file only if something changed
    private static boolean rewriteKeys(Path file, Map<String, String> renames) {
        try {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            String updated = FX_ACTION_PATTERN.matcher(source).replaceAll(match -> {
                String text = match.group();
                String key = renames.get(match.group(1));
                if (key == null) return Matcher.quoteReplacement(text);
                String literal = key.replace("\\", "\\\\").replace("\"", "\\\"");
                return Matcher.quoteReplacement(text.substring(0, match.start(1) - match.start())
                        + literal + text.substring(match.end(1) - match.start()));
            });
            if (updated.equals(source)) return false;
            Files.writeString(file, updated, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            PhotonLog.warn("Failed to update FX references in " + file + ": " + e.getMessage());
            return false;
        }
    }

    private record Snapshot(List<ModElement> elements, Path sourceDir) {
    }
}