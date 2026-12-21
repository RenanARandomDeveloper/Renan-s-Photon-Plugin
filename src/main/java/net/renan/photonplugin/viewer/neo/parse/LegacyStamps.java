package net.renan.photonplugin.viewer.neo.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;
import java.util.function.UnaryOperator;

// The behavior stamps of Photon's V5 -> V10 data fixers, applied to the immutable tags of an .fx file. Photon 2.2.12
// changed the defaults of several modules; the fixers write the old mode into every effect saved before, so it keeps
// playing the way it did, while an effect saved by 2.2.12 has no stamp and gets the new default. The runtime reads the
// stamps; this class only writes them. Not ported: the rewrite of timeline track paths (physics.gravity ->
// gravityModifier, radial scaling inside tracks) and of FX instance overrides; the runtime keeps the old paths working.
final class LegacyStamps {
    // Legacy Photon gravity (0.04 blocks/tick² = 16 m/s²) to Unity's 9.81 m/s²
    static final float LEGACY_GRAVITY_TO_UNITY = 16.0f / 9.81f;
    // The radial velocity's unit multiplier is 0.05 (older files are stamped to keep 0.01)
    static final float RADIAL_LEGACY_SCALE = 0.2f;
    private static final Set<String> SEGMENT_LISTS = Set.of("curves", "curves0", "curves1");

    private LegacyStamps() {
    }

    static Animated collectAnimated(NbtTag timeline) {
        Animated animated = new Animated();
        if (timeline instanceof NbtTag.CompoundTag compound) {
            NbtTag.ListTag tracks = compound.getList("tracks");
            for (int i = 0; i < tracks.size(); i++) {
                collectTrack(tracks.get(i), animated);
            }
        }
        return animated;
    }

    private static void collectTrack(NbtTag entry, Animated out) {
        if (!(entry instanceof NbtTag.CompoundTag e) || !(e.get("data") instanceof NbtTag.CompoundTag data)) {
            return;
        }
        NbtTag.ListTag children = data.getList("children");
        for (int i = 0; i < children.size(); i++) {
            collectTrack(children.get(i), out);
        }
        String target = TimelineParser.uuid(data.get("target"));
        if (target == null) {
            return;
        }
        NbtTag.ListTag properties = data.getList("properties");
        for (int i = 0; i < properties.size(); i++) {
            if (!(properties.get(i) instanceof NbtTag.CompoundTag prop) || !"config".equals(prop.getString("type", ""))) {
                continue;
            }
            String path = prop.getString("path", "");
            if (path.startsWith("forceOverLifetime.")) {
                out.force.add(target);
            }
            if (path.startsWith("trails.")) {
                out.trails.add(target);
            }
            switch (path) {
                case "emission.distanceRate" -> out.distanceRate.add(target);
                case "startDelay" -> out.startDelay.add(target);
                case "rotationOverLifetime.enable", "rotationOverLifetime.roll", "rotationOverLifetime.pitch",
                     "rotationOverLifetime.yaw" -> out.rotationOverLifetime.add(target);
                case "rotationBySpeed.enable", "rotationBySpeed.roll", "rotationBySpeed.pitch",
                     "rotationBySpeed.yaw" -> out.rotationBySpeed.add(target);
                case "physics.enable" -> out.physicsEnable.add(target);
                default -> {
                }
            }
        }
    }

    // ---- V5 -> V6 -----------------------------------------------------------------------------------------------

    // forceOverLifetime without a mode, enabled or animated, was the old per-tick "Velocity"; the radial velocity,
    // when enabled, is scaled by 0.2 because its unit multiplier is 5 times bigger. Trails have a config of
    // their own with the same two modules.
    static NbtTag.CompoundTag v5ToV6(NbtTag.CompoundTag config, boolean forceAnimated) {
        NbtTag.CompoundTag result = config;
        if (result.get("forceOverLifetime") instanceof NbtTag.CompoundTag force) {
            if ((forceAnimated || isEnabled(force)) && !force.has("mode")) {
                result = with(result, "forceOverLifetime", with(force, "mode", new NbtTag.StringTag("Velocity")));
            }
        }
        if (result.get("velocityOverLifetime") instanceof NbtTag.CompoundTag vol && isEnabled(vol) && vol.has("radial")) {
            result = with(result, "velocityOverLifetime", with(vol, "radial", scaleNumberFunction(vol.get("radial"), RADIAL_LEGACY_SCALE)));
        }
        if (result.get("trails") instanceof NbtTag.CompoundTag trails && trails.get("config") instanceof NbtTag.CompoundTag nested) {
            result = with(result, "trails", with(trails, "config", v5ToV6(nested, false)));
        }
        return result;
    }

    // ---- V6 -> V7 -----------------------------------------------------------------------------------------------

    static NbtTag.CompoundTag v6ToV7(NbtTag.CompoundTag config, String objectId, Animated animated, boolean particle) {
        NbtTag.CompoundTag result = config;
        boolean animDistance = objectId != null && animated.distanceRate.contains(objectId);
        boolean animDelay = objectId != null && animated.startDelay.contains(objectId);
        boolean animRol = objectId != null && animated.rotationOverLifetime.contains(objectId);
        boolean animRbs = objectId != null && animated.rotationBySpeed.contains(objectId);
        boolean animPhysics = objectId != null && animated.physicsEnable.contains(objectId);

        if (result.get("emission") instanceof NbtTag.CompoundTag emission && !emission.has("distanceMode")) {
            if (animDistance || (emission.has("distanceRate") && hasNonZeroNumberFunction(emission.get("distanceRate")))) {
                result = with(result, "emission", with(emission, "distanceMode", new NbtTag.StringTag("Spacing")));
            }
        }
        if (!result.has("delayMode") && (animDelay || (result.has("startDelay") && hasNonZeroNumberFunction(result.get("startDelay"))))) {
            result = with(result, "delayMode", new NbtTag.StringTag("Particle"));
        }
        if (result.get("rotationOverLifetime") instanceof NbtTag.CompoundTag rol) {
            result = with(result, "rotationOverLifetime", fixRotationModule(rol, animRol));
        }
        if (result.get("rotationBySpeed") instanceof NbtTag.CompoundTag rbs) {
            result = with(result, "rotationBySpeed", fixRotationModule(rbs, animRbs));
        }
        boolean physicsEnabled = animPhysics
                || (result.get("physics") instanceof NbtTag.CompoundTag phys && phys.getBoolean("_enable", false));
        // physics.gravity stays where it is: in Legacy gravity mode the runtime still reads it (0.04 per tick², which is
        // what Photon's gravityModifier = gravity * 16 / 9.81 comes to) so timeline tracks of it keep working
        if (physicsEnabled && !result.has("gravityMode")) {
            result = with(result, "gravityMode", new NbtTag.StringTag("Legacy"));
        }
        if (particle) {
            result = with(result, "noise", fixNoise(result.getCompound("noise")));
        }
        return result;
    }

    private static NbtTag.CompoundTag fixRotationModule(NbtTag.CompoundTag module, boolean animated) {
        if (!module.has("mode") && (animated || module.getBoolean("_enable", false))) {
            return with(module, "mode", new NbtTag.StringTag("AbsoluteAngle"));
        }
        return module;
    }

    // Every particle emitter's noise, even when off, since a track may switch it on: the old Perlin field with the
    // old defaults (position 0.1 per axis, Noise2D, frequency 1, a flat remap curve)
    static NbtTag.CompoundTag fixNoise(NbtTag.CompoundTag noise) {
        if (noise.has("legacy")) {
            return noise;
        }
        NbtTag.CompoundTag result = with(noise, "legacy", new NbtTag.ByteTag((byte) 1));
        if (!result.has("quality")) {
            result = with(result, "quality", new NbtTag.StringTag("Noise2D"));
        }
        if (!result.has("position")) {
            NbtTag.CompoundTag axis = compound("type", new NbtTag.StringTag("constant"),
                    "data", compound("number", new NbtTag.FloatTag(0.1f)));
            result = with(result, "position", new NbtTag.ListTag(List.of(axis, axis, axis)));
        }
        if (!result.has("frequency")) {
            result = with(result, "frequency", new NbtTag.FloatTag(1f));
        }
        NbtTag.CompoundTag remap = result.getCompound("remap");
        if (!remap.has("remapCurve")) {
            result = with(result, "remap", with(remap, "remapCurve", legacyRemapCurve()));
        }
        return result;
    }

    private static NbtTag.CompoundTag legacyRemapCurve() {
        List<NbtTag> segment = new ArrayList<>();
        for (float v : new float[]{0f, 1f, 1f / 3f, 1f, 2f / 3f, 1f, 1f, 1f}) {
            segment.add(new NbtTag.FloatTag(v));
        }
        NbtTag.CompoundTag data = compound("min", new NbtTag.FloatTag(Integer.MIN_VALUE),
                "max", new NbtTag.FloatTag(Integer.MAX_VALUE), "lower", new NbtTag.FloatTag(-1f),
                "upper", new NbtTag.FloatTag(1f), "curves", new NbtTag.ListTag(List.of(new NbtTag.ListTag(segment))),
                "xAxis", new NbtTag.StringTag("base noise"), "yAxis", new NbtTag.StringTag("remap result"));
        return compound("type", new NbtTag.StringTag("curve"), "data", data);
    }

    // ---- V7 -> V8 -----------------------------------------------------------------------------------------------

    static NbtTag.CompoundTag v7ToV8(NbtTag.CompoundTag config, boolean trailsAnimated, boolean trailEmitter) {
        NbtTag.CompoundTag result = config;
        if (result.get("shape") instanceof NbtTag.CompoundTag shape && shape.get("shape") instanceof NbtTag.CompoundTag inner
                && "mesh".equals(inner.getString("type", ""))) {
            NbtTag.CompoundTag data = inner.getCompound("data");
            boolean changed = false;
            if (!data.has("useNormals")) {
                data = with(data, "useNormals", new NbtTag.ByteTag((byte) 0));
                changed = true;
            }
            if (!data.has("useMeshColors")) {
                data = with(data, "useMeshColors", new NbtTag.ByteTag((byte) 0));
                changed = true;
            }
            if (changed) {
                result = with(result, "shape", with(shape, "shape", with(inner, "data", data)));
            }
        }
        if (result.get("subEmitters") instanceof NbtTag.CompoundTag sub && sub.has("emitters")) {
            result = with(result, "subEmitters", with(sub, "emitters", mapSubEmitters(sub.get("emitters"))));
        }
        if (result.get("trails") instanceof NbtTag.CompoundTag trails) {
            NbtTag.CompoundTag fixed = withPerVertex(trails);
            if (!fixed.has("worldSpace") && (trailsAnimated || fixed.getBoolean("_enable", false))) {
                fixed = with(fixed, "worldSpace", new NbtTag.ByteTag((byte) 1));
            }
            result = with(result, "trails", fixed);
        } else if (trailsAnimated) {
            result = with(result, "trails", withPerVertex(compound("worldSpace", new NbtTag.ByteTag((byte) 1))));
        }
        return trailEmitter ? withPerVertex(result) : result;
    }

    private static NbtTag.CompoundTag withPerVertex(NbtTag.CompoundTag trails) {
        return trails.has("lifetimeMode") ? trails : with(trails, "lifetimeMode", new NbtTag.StringTag("PerVertex"));
    }

    private static NbtTag mapSubEmitters(NbtTag container) {
        if (container instanceof NbtTag.ListTag list) {
            return mapList(list, LegacyStamps::fixSubEmitterEntry);
        }
        if (container instanceof NbtTag.CompoundTag wrapper && wrapper.get("payload") instanceof NbtTag.ListTag payload) {
            return with(wrapper, "payload", mapList(payload, LegacyStamps::fixSubEmitterEntry));
        }
        return container;
    }

    private static NbtTag.CompoundTag fixSubEmitterEntry(NbtTag.CompoundTag entry) {
        NbtTag.CompoundTag next = entry;
        if (!next.has("followParent")) {
            next = with(next, "followParent", new NbtTag.ByteTag((byte) 0));
        }
        if (!next.has("inheritMode")) {
            // older Photon's emit() resets the age after it is set, so inheritLifetime has no effect there
            if (next.getBoolean("inheritLifetime", false)) {
                next = with(next, "inheritLifetime", new NbtTag.ByteTag((byte) 0));
            }
            if (next.getBoolean("inheritColor", false) || next.getBoolean("inheritSize", false)
                    || next.getBoolean("inheritRotation", false)) {
                next = with(next, "inheritMode", new NbtTag.StringTag("Emitter"));
            }
            if (next.getBoolean("inheritDuration", false)) {
                next = with(next, "legacyDuration", new NbtTag.ByteTag((byte) 1));
            }
        }
        if (!next.has("emitProbability")) {
            next = with(next, "emitProbability",
                    compound("type", new NbtTag.StringTag("constant"), "data", compound("number", new NbtTag.FloatTag(0f))));
        }
        return next;
    }

    // ---- V8 -> V9 -----------------------------------------------------------------------------------------------

    // Particle emitters only: the old stretched billboard, no particle size cap, and the sheet driving a billboard's UV
    static NbtTag.CompoundTag v8ToV9(NbtTag.CompoundTag config) {
        NbtTag.CompoundTag renderer = config.getCompound("renderer");
        if (!renderer.has("legacyStretch")) {
            renderer = with(renderer, "legacyStretch", new NbtTag.ByteTag((byte) 1));
        }
        if (!renderer.has("maxParticleSize")) {
            renderer = with(renderer, "maxParticleSize", new NbtTag.FloatTag(0f));
        }
        NbtTag.CompoundTag uv = config.getCompound("uvAnimation");
        if (!uv.has("legacyChannels")) {
            uv = with(uv, "legacyChannels", new NbtTag.ByteTag((byte) 1));
        }
        return with(with(config, "renderer", renderer), "uvAnimation", uv);
    }

    // ---- V9 -> V10 ----------------------------------------------------------------------------------------------

    // Every random curve saved before keeps the band between its lower and higher curve
    static NbtTag stampEnvelope(NbtTag node) {
        if (node instanceof NbtTag.CompoundTag compound) {
            Map<String, NbtTag> entries = null;
            for (Map.Entry<String, NbtTag> e : compound.entries().entrySet()) {
                NbtTag fixed = stampEnvelope(e.getValue());
                if (fixed != e.getValue()) {
                    if (entries == null) {
                        entries = new LinkedHashMap<>(compound.entries());
                    }
                    entries.put(e.getKey(), fixed);
                }
            }
            NbtTag.CompoundTag result = entries == null ? compound : new NbtTag.CompoundTag(entries);
            if (result.get("curves0") instanceof NbtTag.ListTag && result.get("curves1") instanceof NbtTag.ListTag
                    && !result.has("envelope")) {
                result = with(result, "envelope", new NbtTag.ByteTag((byte) 1));
            }
            return result;
        }
        if (node instanceof NbtTag.ListTag list) {
            List<NbtTag> items = null;
            for (int i = 0; i < list.size(); i++) {
                NbtTag item = list.get(i);
                // lists of numbers hold no curves; skip them without allocating
                if (!(item instanceof NbtTag.CompoundTag) && !(item instanceof NbtTag.ListTag)) {
                    continue;
                }
                NbtTag fixed = stampEnvelope(item);
                if (fixed != item) {
                    if (items == null) {
                        items = new ArrayList<>(list.items());
                    }
                    items.set(i, fixed);
                }
            }
            return items == null ? list : new NbtTag.ListTag(items);
        }
        return node;
    }

    // ---- legacy bezier segments (LegacyCurves) ------------------------------------------------------------------

    // Segments saved before LDLib2 2.2.48.1 were evaluated ignoring the handles' x (which handles at 1/3 and 2/3
    // reproduce) and a handle on its end point's x was a step whatever its y. The current evaluator honors the handles, so
    // the old segments are rewritten to evaluate as they did. Timeline channels are normalized apart (normalizeChannels)
    static NbtTag normalizeCurves(NbtTag node) {
        if (node instanceof NbtTag.CompoundTag compound) {
            boolean curveData = isCurveData(compound);
            Map<String, NbtTag> entries = null;
            for (Map.Entry<String, NbtTag> e : compound.entries().entrySet()) {
                NbtTag child = e.getValue();
                NbtTag fixed = curveData && SEGMENT_LISTS.contains(e.getKey()) && child instanceof NbtTag.ListTag list
                        ? normalizeSegmentList(list) : normalizeCurves(child);
                if (fixed != child) {
                    if (entries == null) {
                        entries = new LinkedHashMap<>(compound.entries());
                    }
                    entries.put(e.getKey(), fixed);
                }
            }
            return entries == null ? compound : new NbtTag.CompoundTag(entries);
        }
        if (node instanceof NbtTag.ListTag list) {
            List<NbtTag> items = null;
            for (int i = 0; i < list.size(); i++) {
                NbtTag item = list.get(i);
                if (!(item instanceof NbtTag.CompoundTag) && !(item instanceof NbtTag.ListTag)) {
                    continue;
                }
                NbtTag fixed = normalizeCurves(item);
                if (fixed != item) {
                    if (items == null) {
                        items = new ArrayList<>(list.items());
                    }
                    items.set(i, fixed);
                }
            }
            return items == null ? list : new NbtTag.ListTag(items);
        }
        return node;
    }

    private static boolean isCurveData(NbtTag.CompoundTag map) {
        boolean segments = false;
        for (String key : SEGMENT_LISTS) {
            if (map.get(key) instanceof NbtTag.ListTag) {
                segments = true;
                break;
            }
        }
        return segments && (map.has("lower") || map.has("upper") || map.has("min") || map.has("max"));
    }

    static NbtTag.ListTag normalizeSegmentList(NbtTag.ListTag list) {
        List<NbtTag> mapped = null;
        for (int i = 0; i < list.size(); i++) {
            NbtTag segment = list.get(i);
            NbtTag fixed = normalizeSegment(segment);
            if (fixed != segment) {
                if (mapped == null) {
                    mapped = new ArrayList<>(list.items());
                }
                mapped.set(i, fixed);
            }
        }
        return mapped == null ? list : new NbtTag.ListTag(mapped);
    }

    private static NbtTag normalizeSegment(NbtTag segment) {
        if (!(segment instanceof NbtTag.ListTag seg) || seg.size() != 8) {
            return segment;
        }
        float[] v = new float[8];
        for (int i = 0; i < 8; i++) {
            v[i] = switch (seg.get(i)) {
                case NbtTag.FloatTag f -> f.value();
                case NbtTag.DoubleTag d -> (float) d.value();
                case NbtTag.IntTag n -> n.value();
                default -> Float.NaN;
            };
            if (Float.isNaN(v[i])) {
                return segment;
            }
        }
        if (!normalize(v)) {
            return segment;
        }
        List<NbtTag> out = new ArrayList<>(8);
        for (float f : v) {
            out.add(new NbtTag.FloatTag(f));
        }
        return new NbtTag.ListTag(out);
    }

    // In place; true when anything changed
    static boolean normalize(float[] v) {
        float p0x = v[0], p0y = v[1], c0x = v[2], c0y = v[3];
        float c1x = v[4], c1y = v[5], p1x = v[6], p1y = v[7];
        float dx = p1x - p0x;
        if (!(dx > 0f)) {
            return false;
        }
        if (c0x == p0x) {
            // legacy evaluator: c0y > p0y ? p0y : p1y, so an equal y holds the right value
            if (c0y == p0y && (p0y != p1y || c1y != p0y)) {
                v[3] = below(p0y);
                return true;
            }
            return false;
        }
        if (c1x == p1x) {
            // legacy evaluator: c1y > p1y ? p1y : p0y, so an equal y holds the left value
            if (c1y == p1y && (p0y != p1y || c0y != p1y)) {
                v[5] = below(p1y);
                return true;
            }
            return false;
        }
        float newC0x = p0x + dx / 3f;
        float newC1x = p0x + dx * (2f / 3f);
        // a segment too narrow for its x to hold the thirds would turn into a step
        if (!(newC0x > p0x) || !(newC1x < p1x)) {
            return false;
        }
        if (Float.compare(c0x, newC0x) != 0 || Float.compare(c1x, newC1x) != 0) {
            v[2] = newC0x;
            v[4] = newC1x;
            return true;
        }
        return false;
    }

    // The smallest step that stays a normal float, so a GPU flushing denormals still sees two values
    private static float below(float y) {
        return y - Math.max(Math.ulp(y), Float.MIN_NORMAL);
    }

    // Timeline tracks keep their curves in "channels" (lists of segment lists)
    static NbtTag normalizeChannels(NbtTag timeline) {
        if (!(timeline instanceof NbtTag.CompoundTag t)) {
            return timeline;
        }
        return with(t, "tracks", mapTracks(t.getList("tracks")));
    }

    private static NbtTag.ListTag mapTracks(NbtTag.ListTag tracks) {
        return mapList(tracks, entry -> {
            if (!(entry.get("data") instanceof NbtTag.CompoundTag data)) {
                return entry;
            }
            NbtTag.CompoundTag next = data;
            if (next.has("children")) {
                next = with(next, "children", mapTracks(next.getList("children")));
            }
            if (next.has("properties")) {
                next = with(next, "properties", mapList(next.getList("properties"), prop -> {
                    if (!prop.has("channels")) {
                        return prop;
                    }
                    return with(prop, "channels", mapChannels(prop.getList("channels")));
                }));
            }
            return with(entry, "data", next);
        });
    }

    private static NbtTag.ListTag mapChannels(NbtTag.ListTag channels) {
        List<NbtTag> out = new ArrayList<>(channels.size());
        for (int i = 0; i < channels.size(); i++) {
            out.add(channels.get(i) instanceof NbtTag.ListTag list ? normalizeSegmentList(list) : channels.get(i));
        }
        return new NbtTag.ListTag(out);
    }

    private static boolean hasNonZeroNumberFunction(NbtTag nf) {
        if (!(nf instanceof NbtTag.CompoundTag c)) {
            return false;
        }
        if (!c.has("data")) {
            return false;
        }
        NbtTag.CompoundTag data = c.getCompound("data");
        return switch (c.getString("type", "")) {
            case "constant" -> nonZero(data, "number");
            case "random_constant" -> nonZero(data, "a") || nonZero(data, "b");
            case "curve", "random_curve" -> nonZero(data, "lower") || nonZero(data, "upper");
            default -> true;
        };
    }

    // ---- number function helpers --------------------------------------------------------------------------------

    private static boolean nonZero(NbtTag.CompoundTag map, String key) {
        NbtTag value = map.get(key);
        return value != null && map.getDouble(key, 0) != 0.0;
    }

    // Constants and random constants scale their numbers; curves scale their lower/upper bounds like Photon's fixer
    static NbtTag scaleNumberFunction(NbtTag nf, float factor) {
        if (!(nf instanceof NbtTag.CompoundTag c)) {
            return nf;
        }
        NbtTag.CompoundTag data = c.getCompound("data");
        return switch (c.getString("type", "")) {
            case "constant" -> with(c, "data", scaleField(data, "number", factor));
            case "random_constant" -> with(c, "data", scaleField(scaleField(data, "a", factor), "b", factor));
            case "curve", "random_curve" -> {
                NbtTag.CompoundTag d = scaleField(scaleField(data, "lower", factor), "upper", factor);
                if (d.get("lower") != null && d.has("min") && d.getFloat("min", 0f) > d.getFloat("lower", 0f)) {
                    d = with(d, "min", new NbtTag.FloatTag(d.getFloat("lower", 0f)));
                }
                if (d.get("upper") != null && d.has("max") && d.getFloat("max", 0f) < d.getFloat("upper", 0f)) {
                    d = with(d, "max", new NbtTag.FloatTag(d.getFloat("upper", 0f)));
                }
                yield with(c, "data", d);
            }
            default -> c;
        };
    }

    private static NbtTag.CompoundTag scaleField(NbtTag.CompoundTag map, String key, float factor) {
        NbtTag value = map.get(key);
        if (value == null) {
            return map;
        }
        return switch (value) {
            case NbtTag.DoubleTag d -> with(map, key, new NbtTag.DoubleTag(d.value() * factor));
            case NbtTag.FloatTag f -> with(map, key, new NbtTag.FloatTag(f.value() * factor));
            case NbtTag.IntTag i -> with(map, key, new NbtTag.FloatTag(i.value() * factor));
            default -> map;
        };
    }

    static boolean isEnabled(NbtTag.CompoundTag group) {
        return group.getBoolean("_enable", false);
    }

    // ---- tag helpers --------------------------------------------------------------------------------------------

    static NbtTag.ListTag mapList(NbtTag.ListTag list, UnaryOperator<NbtTag.CompoundTag> fixer) {
        List<NbtTag> fixed = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            NbtTag item = list.get(i);
            fixed.add(item instanceof NbtTag.CompoundTag compound ? fixer.apply(compound) : item);
        }
        return new NbtTag.ListTag(fixed);
    }

    static NbtTag.CompoundTag compound(Object... keyValues) {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            entries.put((String) keyValues[i], (NbtTag) keyValues[i + 1]);
        }
        return new NbtTag.CompoundTag(entries);
    }

    static NbtTag.CompoundTag with(NbtTag.CompoundTag source, String key, NbtTag value) {
        Map<String, NbtTag> entries = new LinkedHashMap<>(source.entries());
        entries.put(key, value);
        return new NbtTag.CompoundTag(entries);
    }

    // Ids of the objects a timeline track animates, by the config path that the predicate accepts
    static final class Animated {
        final Set<String> force = new HashSet<>();
        final Set<String> distanceRate = new HashSet<>();
        final Set<String> startDelay = new HashSet<>();
        final Set<String> rotationOverLifetime = new HashSet<>();
        final Set<String> rotationBySpeed = new HashSet<>();
        final Set<String> physicsEnable = new HashSet<>();
        final Set<String> trails = new HashSet<>();
    }
}
