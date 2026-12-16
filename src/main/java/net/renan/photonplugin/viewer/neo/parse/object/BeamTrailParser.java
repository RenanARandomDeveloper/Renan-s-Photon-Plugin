package net.renan.photonplugin.viewer.neo.parse.object;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.model.object.BeamConfig;
import net.renan.photonplugin.viewer.neo.model.object.TrailConfig;
import net.renan.photonplugin.viewer.neo.model.setting.LightOverLifetime;
import net.renan.photonplugin.viewer.neo.model.setting.TrailsOnParticle;
import net.renan.photonplugin.viewer.neo.model.setting.motion.AraTrailPhysics;
import net.renan.photonplugin.viewer.neo.parse.MaterialParser;
import net.renan.photonplugin.viewer.neo.parse.NbtValues;
import net.renan.photonplugin.viewer.neo.parse.NumberFunctionParser;

public final class BeamTrailParser {
    private BeamTrailParser() {
    }

    public static BeamConfig parseBeam(NbtTag.CompoundTag c) {
        BeamConfig cfg = new BeamConfig();
        cfg.duration = c.getInt("duration", 100);
        cfg.looping = c.getBoolean("looping", true);
        cfg.end = NbtValues.parseVec3(c.getList("end"), 0, 0, -3);
        cfg.width = NumberFunctionParser.parse(c.get("width"), 0.2);
        cfg.color = NumberFunctionParser.parse(c.get("color"), -1);
        cfg.emitRate = NumberFunctionParser.parse(c.get("emitRate"), 0);
        cfg.startDelay = c.getInt("startDelay", 0);
        cfg.uvAnimation = RendererParser.parseUvAnimation(c.getCompound("uvAnimation"));
        NbtTag.CompoundTag r = c.getCompound("renderer");
        cfg.materials = MaterialParser.parseMaterials(r);
        cfg.blendMode = cfg.materials.isEmpty() ? BlendMode.standardAlpha() : cfg.materials.get(0).blendMode();
        cfg.renderSettings = RendererParser.parseRenderSettings(r);
        cfg.lights = parseLights(c.getCompound("lights"));
        return cfg;
    }

    // "Fixed Light": light levels over the lifetime. Without it (or off) the object is as bright as the editor world.
    private static LightOverLifetime parseLights(NbtTag.CompoundTag lights) {
        return lights.has("_enable")
                ? new LightOverLifetime(lights.getBoolean("_enable", true),
                NumberFunctionParser.parse(lights.get("skyLight"), 15),
                NumberFunctionParser.parse(lights.get("blockLight"), 15))
                : LightOverLifetime.fullBright();
    }

    public static TrailConfig parseTrail(NbtTag.CompoundTag c) {
        return parseTrail(c, 0.2);
    }

    private static TrailConfig parseTrail(NbtTag.CompoundTag c, double defaultWidth) {
        TrailConfig cfg = new TrailConfig();
        cfg.duration = c.getInt("duration", 100);
        cfg.looping = c.getBoolean("looping", true);
        cfg.startDelay = c.getInt("startDelay", 0);
        cfg.time = c.getInt("time", 20);
        cfg.minVertexDistance = c.getFloat("minVertexDistance", 0.05f);
        cfg.maxLength = Math.max(0f, c.getFloat("maxLength", 0f));
        cfg.lengthFade = Math.clamp(c.getFloat("lengthFade", 0f), 0f, 1f);
        cfg.squashTextureInTurns = c.getBoolean("squashTextureInTurns", false);
        cfg.smoothInterpolation = c.getBoolean("smoothInterpolation", false);
        cfg.lifetimeWindow = !"PerVertex".equals(c.getString("lifetimeMode", "Window"));
        cfg.uvMode = "Tile".equalsIgnoreCase(c.getString("uvMode", "Stretch"))
                ? TrailConfig.UvMode.TILE : TrailConfig.UvMode.STRETCH;
        cfg.widthOverTrail = NumberFunctionParser.parse(c.get("widthOverTrail"), defaultWidth);
        cfg.colorOverTrail = NumberFunctionParser.parse(c.get("colorOverTrail"), -1);
        cfg.uvAnimation = RendererParser.parseUvAnimation(c.getCompound("uvAnimation"));
        NbtTag.CompoundTag r = c.getCompound("renderer");
        cfg.materials = MaterialParser.parseMaterials(r);
        cfg.blendMode = cfg.materials.isEmpty() ? BlendMode.standardAlpha() : cfg.materials.get(0).blendMode();
        cfg.renderSettings = RendererParser.parseRenderSettings(r);
        cfg.lights = parseLights(c.getCompound("lights"));
        return cfg;
    }

    public static AraTrailConfig parseAraTrailEmitter(NbtTag.CompoundTag c) {
        AraTrailConfig cfg = new AraTrailConfig();
        cfg.duration = c.getInt("duration", 100);
        cfg.looping = c.getBoolean("looping", true);
        cfg.space = switch (c.getString("space", "World")) {
            case "Local" -> AraTrailConfig.Space.LOCAL;
            case "Custom" -> AraTrailConfig.Space.CUSTOM;
            default -> AraTrailConfig.Space.WORLD;
        };
        cfg.customSpaceId = c.getString("customSpace", "");
        cfg.alignment = switch (c.getString("alignment", "View")) {
            case "Velocity" -> AraTrailConfig.Alignment.VELOCITY;
            case "Local" -> AraTrailConfig.Alignment.LOCAL;
            default -> AraTrailConfig.Alignment.VIEW;
        };
        cfg.sorting = "NewerOnTop".equals(c.getString("sorting", "OlderOnTop"))
                ? AraTrailConfig.Sorting.NEWER_ON_TOP : AraTrailConfig.Sorting.OLDER_ON_TOP;
        cfg.smoothness = Math.max(1, c.getInt("smoothness", 1));
        cfg.smoothingDistance = c.getFloat("smoothingDistance", 0.05f);
        cfg.squashTextureInTurns = c.getBoolean("squashTextureInTurns", false);
        cfg.maxLength = Math.max(0f, c.getFloat("maxLength", 0f));
        cfg.lengthFade = Math.clamp(c.getFloat("lengthFade", 0f), 0f, 1f);

        cfg.thickness = c.getFloat("thickness", 0.2f);
        cfg.thicknessOverLength = NumberFunctionParser.parse(c.get("thicknessOverLength"), 1);
        cfg.colorOverLength = NumberFunctionParser.parse(c.get("colorOverLength"), -1);
        cfg.thicknessOverTime = NumberFunctionParser.parse(c.get("thicknessOverTime"), 1);
        cfg.thicknessOverSegmentTime = NumberFunctionParser.parse(c.get("thicknessOverSegmentTime"), 1);
        cfg.colorOverTime = NumberFunctionParser.parse(c.get("colorOverTime"), -1);
        cfg.colorOverSegmentTime = NumberFunctionParser.parse(c.get("colorOverSegmentTime"), -1);

        cfg.emit = c.getBoolean("emit", true);
        cfg.initialThickness = c.getFloat("initialThickness", 1);
        cfg.initialColor = c.getInt("initialColor", -1);
        cfg.initialVelocity = NbtValues.parseVec3(c.getList("initialVelocity"), 0, 0, 0);
        cfg.timeInterval = c.getFloat("timeInterval", 0.05f);
        cfg.minDistance = c.getFloat("minDistance", 0.025f);
        cfg.time = c.getFloat("time", 1f);

        NbtTag.CompoundTag ph = c.getCompound("physicsSetting");
        ValueSpace gravitySpace;
        String gravityCustomSpace;
        if (ph.has("gravitySpace")) {
            gravitySpace = ValueSpace.parse(ph.getString("gravitySpace", "World"), ValueSpace.WORLD);
            gravityCustomSpace = ph.getString("gravityCustomSpace", "");
        } else {
            gravitySpace = switch (cfg.space) {
                case LOCAL -> ValueSpace.LOCAL;
                case CUSTOM -> ValueSpace.CUSTOM;
                default -> ValueSpace.WORLD;
            };
            gravityCustomSpace = cfg.space == AraTrailConfig.Space.CUSTOM ? cfg.customSpaceId : "";
        }
        cfg.physics = new AraTrailPhysics(ph.getBoolean("_enable", false), ph.getFloat("warmup", 0),
                NbtValues.parseVec3(ph.getList("gravity"), 0, 0, 0), gravitySpace, gravityCustomSpace, ph.getFloat("inertia", 0),
                ph.getFloat("velocitySmoothing", 0.75f), ph.getFloat("damping", 0.75f));

        cfg.textureMode = switch (c.getString("textureMode", "Stretch")) {
            case "Tile" -> AraTrailConfig.TextureMode.TILE;
            case "WorldTile" -> AraTrailConfig.TextureMode.WORLD_TILE;
            default -> AraTrailConfig.TextureMode.STRETCH;
        };
        cfg.uvFactor = c.getFloat("uvFactor", 1);
        cfg.uvWidthFactor = c.getFloat("uvWidthFactor", 1);
        cfg.tileAnchor = c.getFloat("tileAnchor", 1);

        NbtTag.CompoundTag r = c.getCompound("renderer");
        cfg.materials = MaterialParser.parseMaterials(r);
        cfg.renderSettings = RendererParser.parseRenderSettings(r);
        return cfg;
    }

    static TrailsOnParticle parseTrailsOnParticle(NbtTag.CompoundTag trailsTag) {
        boolean enable = trailsTag.getBoolean("_enable", false);

        TrailsOnParticle.Type type = "ARA_TRAIL".equals(trailsTag.getString("trailType", "TRAIL"))
                ? TrailsOnParticle.Type.ARA_TRAIL : TrailsOnParticle.Type.TRAIL;
        return new TrailsOnParticle(enable,
                trailsTag.getFloat("ratio", 1f),
                NumberFunctionParser.parse(trailsTag.get("lifetime"), 1),
                trailsTag.getBoolean("dieWithParticles", false),
                trailsTag.getBoolean("sizeAffectsWidth", true),
                trailsTag.getBoolean("sizeAffectsLifetime", false),
                trailsTag.getBoolean("inheritParticleColor", true),
                NumberFunctionParser.parse(trailsTag.get("colorOverLifetime"), -1),
                type,
                parseTrail(trailsTag.getCompound("config"), 0.5),
                parseAraTrailEmitter(trailsTag.getCompound("araConfig")),
                "Ribbon".equals(trailsTag.getString("mode", "Particles"))
                        ? TrailsOnParticle.Mode.RIBBON : TrailsOnParticle.Mode.PARTICLES,
                !"PerVertex".equals(trailsTag.getString("lifetimeMode", "Window")),
                trailsTag.getBoolean("worldSpace", false),
                Math.max(1, trailsTag.getInt("ribbonCount", 1)),
                trailsTag.getBoolean("attachRibbonsToTransform", false));
    }
}
