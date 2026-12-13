package net.renan.photonplugin.viewer.neo.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

// Brings the data of an .fx file saved with an older format version up to the current one before it's parsed. Every
// object config (and the config of its trails) gets the changes of all the versions after the one the file was saved
// with. The tags are never edited in place: with() and without() build modified copies.
public final class FxDataFixer {
    // The newest format version. Version 4 only adds the optional timeline, and the version 5 change
    // (modelLocation became a model source) is read directly by ModelSourceParser, so neither needs a fix in this class.
    // Versions 6 to 10 are the behaviour stamps of LegacyStamps: an effect saved by an older Photon gets the old mode of
    // every module whose default changed, an effect saved by 2.2.12 keeps the new defaults
    public static final int CURRENT_VERSION = 10;

    // Version 2 moved the single "material" of a config into its renderer, as a list of materials
    private static final int RENDERER_MATERIALS_VERSION = 2;
    // Version 3 stores the uvAnimation tiles as an int array [a, b] instead of a compound with "a" and "b"
    private static final int UV_TILES_VERSION = 3;
    private static final int BEHAVIOUR_V6 = 6;
    private static final int PHASE1_V7 = 7;
    private static final int PHASE2_V8 = 8;
    private static final int PHASE3_V9 = 9;
    // Version 10: a random curve blends from its curve A to its curve B; older ones keep the band between them
    private static final int RANDOM_CURVE_ENVELOPE_VERSION = 10;

    private FxDataFixer() {
    }

    // Returns the root itself when the version is already current or there are no objects
    public static NbtTag.CompoundTag fix(NbtTag.CompoundTag fxRoot, int fromVersion) {
        if (fromVersion >= CURRENT_VERSION) {
            return fxRoot;
        }
        NbtTag.CompoundTag fxData = fxRoot.getCompound("fxData");
        NbtTag fxObjects = fxData.get("fxObjects");
        if (fxObjects == null) {
            return fxRoot;
        }
        LegacyStamps.Animated animated = LegacyStamps.collectAnimated(fxData.get("timeline"));
        NbtTag fixedObjects = mapObjects(fxObjects, object -> fixObject(object, fromVersion, animated));
        NbtTag.CompoundTag fixedData = with(fxData, "fxObjects", fixedObjects);
        if (fromVersion < BEHAVIOUR_V6) {
            // the bezier handles of older curves, and of the timeline channels, to what the old evaluator did
            if (LegacyStamps.normalizeCurves(fixedData) instanceof NbtTag.CompoundTag normalized) {
                fixedData = normalized;
            }
            if (fixedData.get("timeline") != null) {
                fixedData = with(fixedData, "timeline", LegacyStamps.normalizeChannels(fixedData.get("timeline")));
            }
        }
        if (fromVersion < RANDOM_CURVE_ENVELOPE_VERSION && LegacyStamps.stampEnvelope(fixedData) instanceof NbtTag.CompoundTag stamped) {
            fixedData = stamped;
        }
        return with(fxRoot, "fxData", fixedData);
    }

    // fxObjects is either a plain list or a wrapper compound holding the list under "payload"
    private static NbtTag mapObjects(NbtTag container, UnaryOperator<NbtTag.CompoundTag> fixer) {
        if (container instanceof NbtTag.ListTag list) {
            return mapList(list, fixer);
        }
        if (container instanceof NbtTag.CompoundTag wrapper && wrapper.get("payload") instanceof NbtTag.ListTag payload) {
            return with(wrapper, "payload", mapList(payload, fixer));
        }
        return container;
    }

    private static NbtTag.ListTag mapList(NbtTag.ListTag list, UnaryOperator<NbtTag.CompoundTag> fixer) {
        List<NbtTag> fixed = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            NbtTag item = list.get(i);
            fixed.add(item instanceof NbtTag.CompoundTag compound ? fixer.apply(compound) : item);
        }
        return new NbtTag.ListTag(fixed);
    }

    // Objects without data.config are left as they are
    private static NbtTag.CompoundTag fixObject(NbtTag.CompoundTag object, int version, LegacyStamps.Animated animated) {
        if (!(object.get("data") instanceof NbtTag.CompoundTag data) || !(data.get("config") instanceof NbtTag.CompoundTag config)) {
            return object;
        }
        String type = object.getString("type", "");
        boolean particle = "particle_emitter".equals(type);
        String id = TimelineParser.uuid(data.getCompound("transform").get("id"));
        NbtTag.CompoundTag fixed = config;
        if (version < RENDERER_MATERIALS_VERSION) {
            fixed = moveMaterialIntoRenderer(fixed);
        }
        if (version < UV_TILES_VERSION) {
            fixed = fixUvTiles(fixed);
        }
        if (version < BEHAVIOUR_V6) {
            fixed = LegacyStamps.v5ToV6(fixed, id != null && animated.force.contains(id));
        }
        if (version < PHASE1_V7) {
            fixed = LegacyStamps.v6ToV7(fixed, id, animated, particle);
        }
        if (version < PHASE2_V8) {
            fixed = LegacyStamps.v7ToV8(fixed, id != null && animated.trails.contains(id), "trail_emitter".equals(type));
        }
        if (version < PHASE3_V9 && particle) {
            fixed = LegacyStamps.v8ToV9(fixed);
        }
        return with(object, "data", with(data, "config", fixed));
    }

    // Also applied to the config of the trails, which have their own material
    private static NbtTag.CompoundTag moveMaterialIntoRenderer(NbtTag.CompoundTag config) {
        NbtTag.CompoundTag result = config;
        NbtTag material = result.get("material");
        if (material != null) {
            result = with(without(result, "material"), "renderer",
                    with(result.getCompound("renderer"), "materials", singleMaterial(material)));
        }
        if (result.get("trails") instanceof NbtTag.CompoundTag trails
                && trails.get("config") instanceof NbtTag.CompoundTag trailConfig
                && trailConfig.get("material") != null) {
            NbtTag trailMaterial = trailConfig.get("material");
            NbtTag.CompoundTag fixedTrail = with(without(trailConfig, "material"), "renderer",
                    with(trailConfig.getCompound("renderer"), "materials", singleMaterial(trailMaterial)));
            result = with(result, "trails", with(trails, "config", fixedTrail));
        }
        return result;
    }

    // Missing values default to 1. A trail config can have its own uv animation, so it's fixed the same way
    private static NbtTag.CompoundTag fixUvTiles(NbtTag.CompoundTag config) {
        NbtTag.CompoundTag result = config;
        if (result.get("uvAnimation") instanceof NbtTag.CompoundTag uv && uv.get("tiles") instanceof NbtTag.CompoundTag tiles) {
            int[] grid = {tiles.getInt("a", 1), tiles.getInt("b", 1)};
            result = with(result, "uvAnimation", with(uv, "tiles", new NbtTag.IntArrayTag(grid)));
        }
        if (result.get("trails") instanceof NbtTag.CompoundTag trails && trails.get("config") instanceof NbtTag.CompoundTag trailConfig) {
            result = with(result, "trails", with(trails, "config", fixUvTiles(trailConfig)));
        }
        return result;
    }

    // Same shape as the other lists of the format: a wrapper with a uid and the elements under "payload"
    private static NbtTag.CompoundTag singleMaterial(NbtTag material) {
        Map<String, NbtTag> wrapper = new LinkedHashMap<>();
        wrapper.put("uid", new NbtTag.IntTag(1));
        wrapper.put("payload", new NbtTag.ListTag(List.of(material)));
        return new NbtTag.CompoundTag(wrapper);
    }

    private static NbtTag.CompoundTag with(NbtTag.CompoundTag source, String key, NbtTag value) {
        Map<String, NbtTag> entries = new LinkedHashMap<>(source.entries());
        entries.put(key, value);
        return new NbtTag.CompoundTag(entries);
    }

    private static NbtTag.CompoundTag without(NbtTag.CompoundTag source, String key) {
        Map<String, NbtTag> entries = new LinkedHashMap<>(source.entries());
        entries.remove(key);
        return new NbtTag.CompoundTag(entries);
    }
}