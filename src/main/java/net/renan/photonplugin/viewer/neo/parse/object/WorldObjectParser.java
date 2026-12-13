package net.renan.photonplugin.viewer.neo.parse.object;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.object.ColliderConfig;
import net.renan.photonplugin.viewer.neo.model.object.FogVolumeConfig;
import net.renan.photonplugin.viewer.neo.model.object.ForceFieldConfig;
import net.renan.photonplugin.viewer.neo.model.object.LightConfig;
import net.renan.photonplugin.viewer.neo.parse.NbtValues;
import net.renan.photonplugin.viewer.neo.parse.NumberFunctionParser;

public final class WorldObjectParser {
    private WorldObjectParser() {
    }

    public static ColliderConfig parseCollider(NbtTag.CompoundTag c) {
        ColliderConfig.Shape shape = switch (c.getString("shape", "Plane")) {
            case "Box" -> ColliderConfig.Shape.BOX;
            case "Sphere" -> ColliderConfig.Shape.SPHERE;
            case "Capsule" -> ColliderConfig.Shape.CAPSULE;
            default -> ColliderConfig.Shape.PLANE;
        };
        ColliderConfig.Axis direction = switch (c.getString("direction", "Y")) {
            case "X" -> ColliderConfig.Axis.X;
            case "Z" -> ColliderConfig.Axis.Z;
            default -> ColliderConfig.Axis.Y;
        };
        return new ColliderConfig(shape, NbtValues.parseVec3(c.getList("size"), 1, 1, 1), c.getFloat("radius", 0.5f),
                c.getBoolean("trigger", false), c.getFloat("height", 2f), direction);
    }

    public static LightConfig parseLight(NbtTag.CompoundTag c) {
        LightConfig cfg = new LightConfig();
        cfg.type = "Spot".equals(c.getString("type", "Point")) ? LightConfig.Type.SPOT : LightConfig.Type.POINT;
        cfg.lifetime = Math.max(1, c.getInt("lifetime", 20));
        cfg.looping = c.getBoolean("looping", true);
        cfg.color = NumberFunctionParser.parse(c.get("color"), -1);
        cfg.intensity = NumberFunctionParser.parse(c.get("intensity"), 10);
        cfg.range = NumberFunctionParser.parse(c.get("range"), 10);
        cfg.innerAngle = c.getFloat("innerAngle", 20f);
        cfg.outerAngle = c.getFloat("outerAngle", 35f);
        cfg.sourceRadius = c.getFloat("sourceRadius", 0.15f);
        cfg.castShadows = c.getBoolean("castShadows", true);
        cfg.flicker = c.getFloat("flicker", 0f);
        cfg.flickerSpeed = c.getFloat("flickerSpeed", 8f);
        NbtTag.CompoundTag vol = c.getCompound("volumetric");
        cfg.volumetricEnable = vol.getBoolean("_enable", false);
        cfg.volumetricStrength = NumberFunctionParser.parse(vol.get("strength"), 1);
        return cfg;
    }

    public static FogVolumeConfig parseFogVolume(NbtTag.CompoundTag c) {
        FogVolumeConfig cfg = new FogVolumeConfig();
        cfg.shape = "Sphere".equals(c.getString("shape", "Box")) ? FogVolumeConfig.Shape.SPHERE : FogVolumeConfig.Shape.BOX;
        cfg.lifetime = Math.max(1, c.getInt("lifetime", 100));
        cfg.looping = c.getBoolean("looping", true);
        cfg.density = NumberFunctionParser.parse(c.get("density"), 1);
        cfg.edgeFalloff = c.getFloat("edgeFalloff", 0.3f);
        cfg.color = NumberFunctionParser.parse(c.get("color"), -1);
        cfg.absorption = c.getFloat("absorption", 0.5f);
        cfg.emission = NumberFunctionParser.parse(c.get("emission"), 0xFF000000);
        NbtTag.CompoundTag noise = c.getCompound("noise");
        cfg.noiseEnable = noise.getBoolean("_enable", false);
        cfg.noiseStrength = noise.getFloat("strength", 0.6f);
        cfg.noiseScale = noise.getFloat("scale", 2f);
        cfg.noiseWind = NbtValues.parseVec3(noise.getList("wind"), 0.5f, 0f, 0.2f);
        return cfg;
    }

    public static ForceFieldConfig parseForceField(NbtTag.CompoundTag c) {
        ForceFieldConfig.Shape shape = switch (c.getString("shape", "Sphere")) {
            case "Hemisphere" -> ForceFieldConfig.Shape.HEMISPHERE;
            case "Cylinder" -> ForceFieldConfig.Shape.CYLINDER;
            case "Box" -> ForceFieldConfig.Shape.BOX;
            default -> ForceFieldConfig.Shape.SPHERE;
        };
        return new ForceFieldConfig(shape, c.getFloat("startRange", 0), c.getFloat("endRange", 5),
                NumberFunctionParser.parse(c.get("directionX"), 0), NumberFunctionParser.parse(c.get("directionY"), 0),
                NumberFunctionParser.parse(c.get("directionZ"), 0), NumberFunctionParser.parse(c.get("gravity"), 0),
                c.getFloat("gravityFocus", 0), NumberFunctionParser.parse(c.get("rotationSpeed"), 0),
                c.getFloat("rotationAttraction", 0), c.getFloat("rotationRandomnessX", 0), c.getFloat("rotationRandomnessZ", 0),
                NumberFunctionParser.parse(c.get("drag"), 0), c.getBoolean("multiplyDragByParticleSize", false),
                c.getBoolean("multiplyDragByParticleVelocity", false));
    }
}
