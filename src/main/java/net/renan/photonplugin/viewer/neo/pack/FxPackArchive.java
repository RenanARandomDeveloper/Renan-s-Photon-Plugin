package net.renan.photonplugin.viewer.neo.pack;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.render.asset.AssetSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

// An fxpack is a zip with the effects at assets/<namespace>/fx/<path>.fx; an effect's id is namespace:path. The whole
// pack is read into memory, up to the limits below, so a huge or broken pack fails fast.
public final class FxPackArchive implements AssetSource {
    public static final String EXTENSION = ".fxpack";
    public static final String ASSETS_PREFIX = "assets/";

    private static final Pattern FX_ENTRY = Pattern.compile("^assets/([^/]+)/fx/(.+)\\.fx$");
    private static final long MAX_TOTAL_BYTES = 256L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 20_000;
    private final Map<String, byte[]> entries;
    private final List<Effect> effects;

    private FxPackArchive(Map<String, byte[]> entries) {
        this.entries = entries;
        this.effects = discoverEffects(entries.keySet());
    }

    public static boolean isFxPack(File file) {
        return file != null && file.getName().toLowerCase(Locale.ROOT).endsWith(EXTENSION);
    }

    public static FxPackArchive read(File file) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        try (FileSystem zip = FileSystems.newFileSystem(file.toPath())) {
            Path assets = zip.getPath("assets");
            if (Files.isDirectory(assets)) {
                long budget = MAX_TOTAL_BYTES;
                try (Stream<Path> walk = Files.walk(assets)) {
                    for (Path path : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                        try (InputStream in = Files.newInputStream(path)) {
                            byte[] data = in.readNBytes((int) Math.min(budget + 1, Integer.MAX_VALUE - 8));
                            budget -= data.length;
                            if (budget < 0 || entries.size() >= MAX_ENTRIES) {
                                throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.pack_too_large", file.getName()));
                            }
                            entries.put(entryKey(path), data);
                        }
                    }
                }
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        } catch (ProviderNotFoundException | UnsupportedOperationException e) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.pack_invalid", file.getName(), EXTENSION), e);
        }
        return new FxPackArchive(entries);
    }

    private static List<Effect> discoverEffects(Collection<String> entryPaths) {
        return entryPaths.stream()
                .map(FX_ENTRY::matcher)
                .filter(Matcher::matches)
                .map(m -> new Effect(m.group(1), m.group(2), m.group(0)))
                .sorted(Comparator.comparing(Effect::id))
                .toList();
    }

    private static String entryKey(Path path) {
        String key = path.toString().replace('\\', '/');
        while (key.startsWith("/")) {
            key = key.substring(1);
        }
        return key;
    }

    public List<Effect> effects() {
        return effects;
    }

    @Override
    public byte[] entry(String path) {
        return entries.get(path);
    }

    public byte[] effectBytes(Effect effect) {
        return entries.get(effect.entryPath());
    }

    public record Effect(String namespace, String name, String entryPath) {
        public String id() {
            return namespace + ":" + name;
        }

        @Override
        public String toString() {
            return id();
        }
    }
}
