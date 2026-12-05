package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.*;
import net.renan.photonplugin.viewer.forge.expr.FNum;

final class ForgeBeamTrailParser {
    private static final String LASER = "photon:textures/particle/laser.png";

    private ForgeBeamTrailParser() {
    }

    static void readTrails(CompoundTag c, TrailsCfg out, ForgeScene scene) {
        out.config.material.material = ForgeRenderParser.circleMaterial(0.3f, 0.01f, scene);
        ForgeFields.toggle(c, out);
        out.ratio = ForgeNbt.real(c, "ratio", out.ratio);
        out.lifetime = ForgeFields.fn(c, "lifetime", out.lifetime);
        out.dieWithParticles = ForgeNbt.bool(c, "dieWithParticles", out.dieWithParticles);
        out.sizeAffectsWidth = ForgeNbt.bool(c, "sizeAffectsWidth", out.sizeAffectsWidth);
        out.sizeAffectsLifetime = ForgeNbt.bool(c, "sizeAffectsLifetime", out.sizeAffectsLifetime);
        out.inheritParticleColor = ForgeNbt.bool(c, "inheritParticleColor", out.inheritParticleColor);
        out.colorOverLifetime = ForgeFields.fn(c, "colorOverLifetime", out.colorOverLifetime);
        readTrailConfig(c.getCompound("config"), out.config, scene);
        if (c.has("material")) {
            ForgeRenderParser.readMaterialSetting(c.getCompound("material"), out.config.material, scene);
            out.config.colorOverTrail = ForgeFields.fn(c, "colorOverTrail", out.config.colorOverTrail);
            out.config.widthOverTrail = ForgeFields.fn(c, "widthOverTrail", out.config.widthOverTrail);
            out.config.uvMode = ForgeNbt.enumValue(c, "uvMode", UvMode.class, out.config.uvMode);
            out.config.minVertexDistance = ForgeNbt.real(c, "minimumVertexDistance", 0);
        }
    }

    static void readTrailConfig(CompoundTag c, TrailCfg out, ForgeScene scene) {
        out.duration = ForgeNbt.integer(c, "duration", out.duration);
        out.looping = ForgeNbt.bool(c, "looping", out.looping);
        out.startDelay = ForgeNbt.integer(c, "startDelay", out.startDelay);
        out.time = ForgeNbt.integer(c, "time", out.time);
        out.minVertexDistance = ForgeNbt.real(c, "minVertexDistance", out.minVertexDistance);
        out.smoothInterpolation = ForgeNbt.bool(c, "smoothInterpolation", out.smoothInterpolation);
        out.uvMode = ForgeNbt.enumValue(c, "uvMode", UvMode.class, out.uvMode);
        out.widthOverTrail = ForgeFields.fn(c, "widthOverTrail", out.widthOverTrail);
        out.colorOverTrail = ForgeFields.fn(c, "colorOverTrail", out.colorOverTrail);
        if (!c.has("smoothInterpolation") && !c.entries().isEmpty()
                && out.widthOverTrail instanceof FNum.Const(double value)) {
            out.widthOverTrail = FNum.constant((float) value / 10);
        }
        ForgeRenderParser.readMaterialSetting(c.getCompound("material"), out.material, scene);
        ForgeRenderParser.readRenderer(c.getCompound("renderer"), out.renderer);
        ForgeRenderParser.readLight(c.getCompound("lights"), out.lights);
        ForgeRenderParser.readUvAnimation(c.getCompound("uvAnimation"), out.uvAnimation);
    }

    static BeamCfg readBeam(CompoundTag c, ForgeScene scene) {
        BeamCfg b = new BeamCfg();
        b.material.material = ForgeRenderParser.textureMaterial(LASER, 0.01f, scene);
        b.duration = ForgeNbt.integer(c, "duration", b.duration);
        b.looping = ForgeNbt.bool(c, "looping", b.looping);
        b.startDelay = ForgeNbt.integer(c, "startDelay", b.startDelay);
        if (c.has("end")) {
            float[] e = ForgeNbt.vec3(c.get("end"), 3, 0, 0);
            b.end.set(e[0], e[1], e[2]);
        }
        b.width = ForgeFields.fn(c, "width", b.width);
        b.emitRate = ForgeFields.fn(c, "emitRate", b.emitRate);
        b.color = ForgeFields.fn(c, "color", b.color);
        ForgeRenderParser.readMaterialSetting(c.getCompound("material"), b.material, scene);
        ForgeRenderParser.readRenderer(c.getCompound("renderer"), b.renderer);
        ForgeRenderParser.readUvAnimation(c.getCompound("uvAnimation"), b.uvAnimation);
        ForgeRenderParser.readLight(c.getCompound("lights"), b.lights);
        return b;
    }
}
