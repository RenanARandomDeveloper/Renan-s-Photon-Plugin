package net.renan.photonplugin.preload;

import net.mcreator.generator.GeneratorFlavor;
import net.mcreator.ui.MCreator;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class PreloadCatalog {
    public static final String FX_EXTENSION = ".fx";
    public static final String PACK_EXTENSION = ".fxpack";

    private static final String NAMESPACE = "photon";
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Map<String, List<String>> DIRS = Map.of(
            FX_EXTENSION, List.of("src/main/resources/assets/photon/fx", "run/ldlib2/assets/photon/fx"),
            PACK_EXTENSION, List.of("src/main/resources/assets/photon/fxpacks", "run/photon/fxpacks"));

    private PreloadCatalog() {
    }

    public static boolean supported(MCreator mcreator) {
        var generator = mcreator.getGenerator();
        return generator != null && generator.getGeneratorConfiguration().getGeneratorFlavor() == GeneratorFlavor.NEOFORGE;
    }

    public static String extensionOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(PACK_EXTENSION) ? PACK_EXTENSION : lower.endsWith(FX_EXTENSION) ? FX_EXTENSION : null;
    }

    // Files the user can add; an FX whose name can't form a valid resource id is left out
    public static List<File> available(File workspace, String extension) {
        Map<String, File> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        dirs(workspace, extension).stream().map(File::listFiles).filter(Objects::nonNull).flatMap(Arrays::stream)
                .filter(file -> file.isFile() && extension.equals(extensionOf(file.getName()))
                        && (!FX_EXTENSION.equals(extension) || ID.matcher(fxId(file.getName())).matches()))
                .forEach(file -> byName.putIfAbsent(file.getName(), file));
        return List.copyOf(byName.values());
    }

    public static List<String> retainPresent(File workspace, List<String> names) {
        return names.stream().filter(name -> extensionOf(name) != null && present(workspace, name)).toList();
    }

    public static Set<String> ids(File workspace, List<String> names) {
        Set<String> ids = new LinkedHashSet<>();
        for (String name : names) {
            String extension = extensionOf(name);
            if (FX_EXTENSION.equals(extension)) {
                addId(ids, fxId(name));
            } else if (PACK_EXTENSION.equals(extension)) {
                packIds(workspace, name).forEach(id -> addId(ids, id));
            }
        }
        return ids;
    }

    private static String fxId(String fileName) {
        return NAMESPACE + ":" + fileName.substring(0, fileName.length() - FX_EXTENSION.length());
    }

    private static boolean present(File workspace, String name) {
        List<File> dirs = dirs(workspace, extensionOf(name));
        return dirs.stream().noneMatch(File::isDirectory) || dirs.stream().anyMatch(dir -> new File(dir, name).isFile());
    }

    private static List<File> dirs(File workspace, String extension) {
        return DIRS.get(extension).stream().map(relative -> new File(workspace, relative)).toList();
    }

    private static void addId(Set<String> ids, String id) {
        if (ID.matcher(id).matches()) {
            ids.add(id);
        } else {
            PhotonLog.warn("Skipping '%s' in the FX preload: it is not a valid resource id.", id);
        }
    }

    private static List<String> packIds(File workspace, String name) {
        File pack = dirs(workspace, PACK_EXTENSION).stream().map(dir -> new File(dir, name)).filter(File::isFile)
                .findFirst().orElse(null);
        if (pack == null) {
            return List.of();
        }
        try (ZipFile zip = new ZipFile(pack)) {
            return zip.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName)
                    .flatMap(entry -> Stream.ofNullable(entryId(entry))).sorted().toList();
        } catch (IOException | RuntimeException e) {
            PhotonLog.warn("Could not read the FX Pack %s for the preload; it was skipped.", pack, e);
            return List.of();
        }
    }

    private static String entryId(String entry) {
        if (!entry.startsWith("assets/") || !entry.endsWith(FX_EXTENSION)) {
            return null;
        }
        String inner = entry.substring("assets/".length(), entry.length() - FX_EXTENSION.length());
        int fx = inner.indexOf("/fx/");
        return fx <= 0 ? null : inner.substring(0, fx) + ":" + inner.substring(fx + "/fx/".length());
    }
}
