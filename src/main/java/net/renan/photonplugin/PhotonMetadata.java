package net.renan.photonplugin;

import net.mcreator.plugin.Plugin;
import net.renan.photonplugin.io.PhotonLog;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class PhotonMetadata {
    private static final String UNKNOWN = "unknown";
    private static final String API_YAML_PATH = "/apis/photon_plugin.yaml";
    private static final Pattern COMMENT = Pattern.compile("(?m)(?:#|//).*$");
    private static final Pattern FLAVOR_BLOCK = Pattern.compile("(?ms)^\\uFEFF?([\\w.-]+):(.*?)(?=^[\\w.-]+:|\\z)");
    private static final Pattern PHOTON = coordinate("com\\.lowdragmc\\.photon");
    private static final Pattern LDLIB = coordinate("com\\.lowdragmc\\.ldlib2?");
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private static volatile String pluginVersion = UNKNOWN;

    private PhotonMetadata() {
    }

    public static void init(Plugin plugin) {
        pluginVersion = orUnknown(plugin.getPluginVersion());
    }

    public static String getPluginVersion() {
        return pluginVersion;
    }

    public static ApiVersions getApiVersions(String yamlFlavorKey) {
        var versions = Holder.BY_FLAVOR.getOrDefault(yamlFlavorKey, ApiVersions.NONE);
        if (versions.isIncomplete() && WARNED.add(yamlFlavorKey)) {
            PhotonLog.warn("Missing or incomplete API versions for flavor '%s' in %s: %s",
                    yamlFlavorKey, API_YAML_PATH, versions);
        }
        return versions;
    }

    private static Map<String, ApiVersions> load() {
        try (var input = PhotonMetadata.class.getResourceAsStream(API_YAML_PATH)) {
            if (input == null) throw new FileNotFoundException(API_YAML_PATH);
            var yaml = COMMENT.matcher(new String(input.readAllBytes(), StandardCharsets.UTF_8)).replaceAll("");
            return FLAVOR_BLOCK.matcher(yaml).results().collect(Collectors.toUnmodifiableMap(
                    block -> block.group(1),
                    block -> new ApiVersions(firstVersion(PHOTON, block.group(2)), firstVersion(LDLIB, block.group(2))),
                    (first, last) -> last));
        } catch (IOException | RuntimeException exception) {
            PhotonLog.warn("Could not load %s", API_YAML_PATH, exception);
            return Map.of();
        }
    }

    private static String firstVersion(Pattern coordinate, String block) {
        var matcher = coordinate.matcher(block);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static Pattern coordinate(String groupIdRegex) {
        return Pattern.compile(groupIdRegex + ":[^:'\"\\s]+:([\\w.+-]+)");
    }

    private static String orUnknown(String version) {
        return version == null || version.isBlank() ? UNKNOWN : version.strip();
    }

    private static final class Holder {
        static final Map<String, ApiVersions> BY_FLAVOR = load();
    }

    public record ApiVersions(String photonVersion, String ldLibVersion) {
        private static final ApiVersions NONE = new ApiVersions(null, null);

        public ApiVersions {
            photonVersion = orUnknown(photonVersion);
            ldLibVersion = orUnknown(ldLibVersion);
        }

        public boolean isIncomplete() {
            return UNKNOWN.equals(photonVersion) || UNKNOWN.equals(ldLibVersion);
        }
    }
}