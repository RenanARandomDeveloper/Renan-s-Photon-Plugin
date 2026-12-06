package net.renan.photonplugin.preload;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preferences.PhotonSettings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

final class PreloadClassWriter {
    private static final Pattern EFFECTS = Pattern.compile(
            "(List<String>\\s+EFFECTS\\s*=\\s*List\\.of\\()(.*?)(\\)\\s*;)", Pattern.DOTALL);
    private static final String ENTRY_INDENT = "        ";
    private static final String CLOSE_INDENT = "    ";

    private PreloadClassWriter() {
    }

    static Path target(MCreator mcreator) {
        String packageName = mcreator.getWorkspaceSettings().getModElementsPackage();
        return new File(mcreator.getWorkspaceFolder(), "src/main/java").toPath()
                .resolve(packageName.replace('.', File.separatorChar)).resolve("photon_plugin")
                .resolve("PhotonFxPreload.java");
    }

    static void write(MCreator mcreator, PhotonSettings settings) throws IOException {
        File workspace = mcreator.getWorkspaceFolder();
        Path target = target(mcreator);
        if (!Files.isRegularFile(target)) {
            PhotonLog.info("The FX preload class was not generated yet (%s); the list was not updated.", target);
            return;
        }
        Set<String> ids = settings.preloadEnabled() ? PreloadCatalog.ids(workspace, settings.preloadFiles()) : Set.of();
        String current = Files.readString(target);
        String updated = replaceEffects(current, ids);
        if (updated == null) {
            PhotonLog.warn("The effects list was not found in %s; the list was not updated.", target);
            return;
        }
        if (updated.equals(current)) {
            return;
        }
        Path temp = Files.createTempFile(target.getParent(), "PhotonFxPreload", ".tmp");
        try {
            Files.writeString(temp, updated);
            try {
                Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (IOException e) {
                Files.move(temp, target, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static String replaceEffects(String source, Collection<String> ids) {
        Matcher matcher = EFFECTS.matcher(source);
        if (!matcher.find()) {
            return null;
        }
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        String body = ids.isEmpty() ? "" : newline
                + ids.stream().map(id -> ENTRY_INDENT + "\"" + id + "\"").collect(Collectors.joining("," + newline))
                + newline + CLOSE_INDENT;
        return source.substring(0, matcher.start(2)) + body + source.substring(matcher.end(2));
    }
}