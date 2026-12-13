package net.renan.photonplugin.generator;

import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import net.renan.photonplugin.io.PhotonLog;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// Completes, on any MCreator version, every loaded generator that has a /<generator>/generator.short.yaml. The short
// file is merged, with MCreator's own rules, into the generator MCreator already loaded (original or from another
// plugin), so the versions before the native generator.yaml merge behave like the newer ones. It also takes off the
// lists the generators of this plugin that this MCreator has no base for. It runs once on the plugin event thread, and
// MCreator waits for it before opening any workspace
public final class GeneratorPatch {
    private static final List<String> YAML_UTILS = List.of("net.mcreator.util.yaml.YamlUtil", "net.mcreator.util.YamlUtil");
    private static final Set<String> LOAD_ONLY = Set.of("import", "java_models");
    private static final String UNIQUE_KEY = "name";
    private static final String POLICY_KEY = "_merge_policy";

    private GeneratorPatch() {
    }

    public static void apply() {
        try {
            Map<String, GeneratorConfiguration> loaded;
            synchronized (Generator.GENERATOR_CACHE) {
                loaded = Map.copyOf(Generator.GENERATOR_CACHE);
            }
            loaded.forEach(GeneratorPatch::patch);

            // A generator that still has no source_root has no base from MCreator, which means this MCreator doesn't know
            // that Minecraft version. It can't generate anything, so it's removed from the workspace dialogs
            Generator.GENERATOR_CACHE.entrySet().removeIf(e -> {
                if (e.getValue().getRaw().get("source_root") != null) return false;
                PhotonLog.info("Generator '%s' has no base in this MCreator and was removed from the lists.", e.getKey());
                return true;
            });
        } catch (RuntimeException | LinkageError e) {
            PhotonLog.error("Failed to apply the Photon generator patches.", e);
        }
    }

    private static void patch(String generator, GeneratorConfiguration config) {
        try (var input = GeneratorPatch.class.getResourceAsStream("/" + generator + "/generator.short.yaml")) {
            if (input == null) return;
            var yaml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            if (!(new Load(settings()).loadFromString(yaml.startsWith("\uFEFF") ? yaml.substring(1) : yaml) instanceof Map<?, ?> patch)) {
                throw new IOException("Empty or invalid generator patch for '" + generator + "'");
            }
            commit(generator, config, patch);
            PhotonLog.info("Photon generator patch applied to '%s'.", generator);
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError e) {
            PhotonLog.error("Failed to apply the Photon generator patch to '%s'.", generator, e);
        }
    }

    // MCreator's own settings (every scalar as String), so the types match the loaded generator exactly. The class is
    // looked up through MCreator's class loader: a miss through the plugin's loader marks the plugin as failed
    private static LoadSettings settings() throws ReflectiveOperationException {
        var loader = Generator.class.getClassLoader();
        for (var name : YAML_UTILS) {
            try {
                return (LoadSettings) Class.forName(name, true, loader).getMethod("getSimpleLoadSettings").invoke(null);
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new ClassNotFoundException(YAML_UTILS.toString());
    }

    // Everything that can fail is computed first and the loaded generator is only touched at the end, so a bad patch
    // never leaves it half applied. Values are replaced, never changed in place, so readers always see a complete list
    // or map
    @SuppressWarnings("unchecked")
    private static void commit(String generator, GeneratorConfiguration config, Map<?, ?> patch) {
        var raw = (Map<Object, Object>) config.getRaw();
        var updates = new LinkedHashMap<Object, Object>();
        patch.forEach((key, value) -> {
            if (key == null || value == null) return;
            if (LOAD_ONLY.contains(key)) {
                PhotonLog.warn("'%s' in the '%s' patch is read only once by MCreator and was ignored.", key, generator);
            } else {
                updates.put(key, merge(raw.get(key), value));
            }
        });

        // MCreator caches these two when it loads the generator, so they are refreshed the way it builds them
        Map<?, ?> formatter = patch.get("import_formatter") instanceof Map<?, ?> f ? f : Map.of();
        var whitelist = formatter.get("duplicates_whitelist") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.<String>of();
        Map<?, ?> priority = formatter.get("priority_imports") instanceof Map<?, ?> m ? m : Map.of();

        raw.putAll(updates);
        var cache = config.getImportFormatterDuplicatesWhitelist();
        whitelist.stream().filter(e -> !cache.contains(e)).forEach(cache::add);
        priority.forEach((k, v) -> config.getImportFormatterPriorityImports().put("." + k, v + "." + k));
    }

    static Object merge(Object base, Object patch) {
        if (base instanceof Map<?, ?> b && patch instanceof Map<?, ?> p) {
            var merged = new LinkedHashMap<Object, Object>(b);
            p.forEach((k, v) -> {
                if (v != null) merged.put(k, merge(merged.get(k), v));
            });
            return merged;
        }
        return base instanceof List<?> b && patch instanceof List<?> p ? mergeList(b, p) : patch;
    }

    // Same policies as MCreator (append, append_start, remove_all, override_all), without duplicating entries
    // that are already there, so applying the patch more than once changes nothing
    private static List<Object> mergeList(List<?> base, List<?> patch) {
        var keyed = !base.isEmpty() && base.getFirst() instanceof Map<?, ?> first && first.containsKey(UNIQUE_KEY);
        var byPolicy = patch.stream().map(Object.class::cast)
                .collect(Collectors.groupingBy(e -> keyed && e instanceof Map<?, ?> m && m.get(POLICY_KEY) instanceof String s ? s : "append"));

        var merged = new ArrayList<Object>(base);
        merged.addAll(fresh(byPolicy.get("append"), merged));
        merged.addAll(0, fresh(byPolicy.get("append_start"), merged));
        var removed = Stream.of("remove_all", "override_all").map(byPolicy::get).filter(Objects::nonNull).flatMap(List::stream)
                .map(e -> e instanceof Map<?, ?> m ? m.get(UNIQUE_KEY) : null).filter(Objects::nonNull).collect(Collectors.toSet());
        merged.removeIf(e -> e instanceof Map<?, ?> m && removed.contains(m.get(UNIQUE_KEY)));
        merged.addAll(byPolicy.getOrDefault("override_all", List.of()));
        return merged;
    }

    private static List<Object> fresh(List<Object> entries, List<Object> existing) {
        return entries == null ? List.of() : entries.stream().filter(e -> !existing.contains(e)).distinct().toList();
    }
}