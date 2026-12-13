package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.TextureMaterial;
import net.renan.photonplugin.viewer.common.model.UnsupportedMaterial;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.*;
import net.renan.photonplugin.viewer.forge.render.ForgeTextures;

import java.util.List;
import java.util.Locale;

final class ForgeRenderParser {
    private ForgeRenderParser() {
    }

    private static String normalizeRef(String ref) {
        if (ref == null || ref.isBlank()) {
            return "";
        }
        return ref.indexOf(':') >= 0 ? ref : "minecraft:" + ref;
    }

    static IMaterial circleMaterial(float radius, float discard, ForgeScene scene) {
        String ref = ForgeTextures.circleRef(radius);
        scene.generatedTextures.add(ref);
        return new TextureMaterial(ref, new float[]{0, 0, 0}, true, discard, 0);
    }

    private static IMaterial glowMaterial(float discard, ForgeScene scene) {
        scene.generatedTextures.add(ForgeTextures.GLOW);
        return new TextureMaterial(ForgeTextures.GLOW, new float[]{0, 0, 0}, true, discard, 0);
    }

    // Photon's default glow texture is a file of the game that is not available here, so a generated soft glow takes
    // its place.
    static IMaterial textureMaterial(String ref, float discard, ForgeScene scene) {
        String normalized = normalizeRef(ref);
        if (normalized.isEmpty() || normalized.equals("minecraft:textures/particle/glow.png")) {
            if (normalized.isEmpty() || normalized.contains("glow")) {
                String note = "TextureMaterial 'minecraft:textures/particle/glow.png' (Photon's default) is a vanilla file; "
                        + "a soft radial glow stands in for it";
                if (!scene.notes.contains(note)) {
                    scene.notes.add(note);
                }
            }
            return glowMaterial(discard, scene);
        }
        return new TextureMaterial(normalized, new float[]{0, 0, 0}, true, discard, 0);
    }

    // The material type is saved as a class name; only its simple name counts. A circle shader (or none) becomes a
    // generated circle texture with the Radius uniform. Other shaders cannot run here: their first sampler texture is
    // drawn instead, or a flat tinted quad when there is none.
    private static IMaterial readMaterial(CompoundTag wrapper, ForgeScene scene, IMaterial fallback) {
        String type = ForgeNbt.string(wrapper, "_type", "");
        int dot = type.lastIndexOf('.');
        String simple = (dot >= 0 ? type.substring(dot + 1) : type).toLowerCase(Locale.ROOT);
        switch (simple) {
            case "texturematerial" -> {
                return textureMaterial(ForgeNbt.string(wrapper, "texture", "textures/particle/glow.png"),
                        ForgeNbt.real(wrapper, "discardThreshold", 0), scene);
            }
            case "customshadermaterial" -> {
                String shader = ForgeNbt.string(wrapper, "shader", "");
                CompoundTag uniform = wrapper.getCompound("uniform");
                if (shader.isEmpty() || shader.equals("photon:circle") || shader.equals("circle")) {
                    float radius = 0.3f;
                    List<Float> r = ForgeNbt.floats(uniform.getCompound("uniforms").get("Radius"));
                    if (!r.isEmpty()) {
                        radius = r.get(0);
                    } else if (!uniform.has("uniforms") && !shader.isEmpty()) {
                        radius = 0.3f;
                    }
                    return circleMaterial(radius <= 0 ? 0.3f : radius, 0.01f, scene);
                }
                CompoundTag samplers = uniform.getCompound("samplers");
                for (var entry : samplers.entries().entrySet()) {
                    if (entry.getValue() instanceof NbtTag.StringTag(String value) && !value.isBlank()) {
                        scene.notes.add("custom shader '" + shader + "' cannot run here; its sampler texture '" + value
                                + "' is drawn as a plain textured particle instead");
                        return new TextureMaterial(normalizeRef(value), new float[]{0, 0, 0}, true, 0.01f, 0);
                    }
                }
                scene.notes.add("custom shader '" + shader + "' cannot run here; a flat tinted quad stands in for it");
                return new UnsupportedMaterial("custom_shader", null, null);
            }
            case "blocktexturesheetmaterial" -> {
                scene.notes.add("BlockTextureSheetMaterial needs the game's block atlas; a flat tinted quad stands in for it");
                return new UnsupportedMaterial("block_atlas", null, null);
            }
            default -> {
                return fallback;
            }
        }
    }

    private static BlendMode.Factor factor(CompoundTag c, String key, BlendMode.Factor fallback) {
        String s = ForgeNbt.string(c, key, null);
        if (s == null) {
            return fallback;
        }
        try {
            return BlendMode.Factor.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    // blendFunc is saved by name: anything with REVERSE is reverse subtract, a name starting with SUB is subtract, and
    // an unknown name is add.
    private static BlendMode.Equation equation(CompoundTag c, BlendMode.Equation fallback) {
        String s = ForgeNbt.string(c, "blendFunc", null);
        if (s == null) {
            return fallback;
        }
        String u = s.trim().toUpperCase(Locale.ROOT);
        if (u.contains("REVERSE")) {
            return BlendMode.Equation.REVERSE_SUBTRACT;
        }
        if (u.startsWith("SUB")) {
            return BlendMode.Equation.SUBTRACT;
        }
        return switch (u) {
            case "MIN" -> BlendMode.Equation.MIN;
            case "MAX" -> BlendMode.Equation.MAX;
            default -> BlendMode.Equation.ADD;
        };
    }

    // An empty blendMode compound keeps the base blend mode.
    private static BlendMode readBlend(CompoundTag c, BlendMode base) {
        if (c.entries().isEmpty()) {
            return base;
        }
        return new BlendMode(ForgeNbt.bool(c, "enableBlend", base.enableBlend()),
                factor(c, "srcColorFactor", base.srcColorFactor()),
                factor(c, "dstColorFactor", base.dstColorFactor()),
                factor(c, "srcAlphaFactor", base.srcAlphaFactor()),
                factor(c, "dstAlphaFactor", base.dstAlphaFactor()),
                equation(c, base.blendFunc()));
    }

    static void readMaterialSetting(CompoundTag c, MaterialCfg out, ForgeScene scene) {
        out.blendMode = readBlend(c.getCompound("blendMode"), out.blendMode);
        out.cull = ForgeNbt.bool(c, "cull", out.cull);
        out.depthTest = ForgeNbt.bool(c, "depthTest", out.depthTest);
        out.depthMask = ForgeNbt.bool(c, "depthMask", out.depthMask);
        if (c.has("material")) {
            CompoundTag wrapper = c.getCompound("material");
            String type = ForgeNbt.string(wrapper, "_type", "");
            IMaterial parsed = readMaterial(wrapper, scene, null);
            out.material = parsed != null ? parsed : textureMaterial("textures/particle/glow.png", 0.01f, scene);
            if (parsed == null && !type.isEmpty()) {
                scene.notes.add("unknown material type '" + type + "'; default texture used");
            }
        }
    }

    static void readRenderer(CompoundTag c, RendererCfg out) {
        out.layer = ForgeNbt.enumValue(c, "layer", Layer.class, out.layer);
        out.bloomEffect = ForgeNbt.bool(c, "bloomEffect", out.bloomEffect);
        out.bloomColor = (int) ForgeNbt.number(c.get("bloomColor"), out.bloomColor);
        if (out instanceof ParticleRendererCfg p) {
            p.renderMode = ForgeNbt.enumValue(c, "renderMode", RenderMode.class, p.renderMode);
            p.shade = ForgeNbt.bool(c, "shade", p.shade);
            p.useBlockUV = ForgeNbt.bool(c, "useBlockUV", p.useBlockUV);
            String model = firstString(c.getCompound("model"));
            if (model != null) {
                p.modelLocation = model;
            }
        }
    }

    // The model reference can be nested in compounds, so the first string found is used.
    private static String firstString(NbtTag tag) {
        if (tag instanceof NbtTag.StringTag(String value)) {
            return value;
        }
        if (tag instanceof CompoundTag(java.util.Map<String, NbtTag> entries)) {
            for (NbtTag child : entries.values()) {
                String found = firstString(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static void readLight(CompoundTag c, LightCfg out) {
        ForgeFields.toggle(c, out);
        out.skyLight = ForgeFields.fn(c, "skyLight", out.skyLight);
        out.blockLight = ForgeFields.fn(c, "blockLight", out.blockLight);
    }

    static void readUvAnimation(CompoundTag c, UvAnimationCfg out) {
        ForgeFields.toggle(c, out);
        ForgeFields.range(c, "tiles", out.tiles);
        out.animation = ForgeNbt.enumValue(c, "animation", UvAnimationMode.class, out.animation);
        out.frameOverTime = ForgeFields.fn(c, "frameOverTime", out.frameOverTime);
        out.startFrame = ForgeFields.fn(c, "startFrame", out.startFrame);
        out.cycle = ForgeNbt.real(c, "cycle", out.cycle);
    }
}
