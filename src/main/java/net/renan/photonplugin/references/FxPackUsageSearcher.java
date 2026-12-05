package net.renan.photonplugin.references;

import net.mcreator.ui.MCreator;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class FxPackUsageSearcher {

    public static final String FXPACK_EXTENSION = ".fxpack";

    private static final Pattern FXPACK_FX_ENTRY = Pattern.compile("^assets/([^/]+)/fx/(.+)\\.fx$");

    private FxPackUsageSearcher() {
    }

    public static List<PackUsages> search(MCreator mcreator, List<File> fxPackFiles) {
        List<PackUsages> packs = new ArrayList<>();
        for (File file : fxPackFiles) packs.add(PackUsages.of(file));

        Map<String, List<PackUsages>> packsByFxName = new HashMap<>();
        for (PackUsages pack : packs) {
            for (String fxName : pack.fxNames())
                packsByFxName.computeIfAbsent(fxName, k -> new ArrayList<>()).add(pack);
        }
        if (packsByFxName.isEmpty()) return packs;

        SourceScanner.scan(mcreator, (owner, referencedKeys) -> {
            for (String key : referencedKeys) {
                for (PackUsages pack : packsByFxName.getOrDefault(key, List.of())) {
                    if (!pack.usedBy().contains(owner)) pack.usedBy().add(owner);
                }
            }
        });
        return packs;
    }

    private static Set<String> readFxNames(File fxPackFile) {
        Set<String> names = new LinkedHashSet<>();
        if (fxPackFile == null || !fxPackFile.isFile()) return names;
        try (ZipFile zip = new ZipFile(fxPackFile)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                Matcher matcher = FXPACK_FX_ENTRY.matcher(entry.getName().replace('\\', '/'));
                if (matcher.matches()) names.add(matcher.group(1) + ":" + matcher.group(2));
            }
        } catch (IOException e) {
            PhotonLog.warn("Failed to read FX Pack '" + fxPackFile.getName() + "' while searching usages: " + e.getMessage());
        }
        return names;
    }

    private static String displayName(File fxPackFile) {
        String fileName = fxPackFile.getName();
        return fileName.endsWith(FXPACK_EXTENSION)
                ? fileName.substring(0, fileName.length() - FXPACK_EXTENSION.length())
                : fileName;
    }

    public record PackUsages(String packName, Set<String> fxNames, List<ModElement> usedBy) {

        static PackUsages of(File fxPackFile) {
            return new PackUsages(displayName(fxPackFile), readFxNames(fxPackFile), new ArrayList<>());
        }
    }
}
