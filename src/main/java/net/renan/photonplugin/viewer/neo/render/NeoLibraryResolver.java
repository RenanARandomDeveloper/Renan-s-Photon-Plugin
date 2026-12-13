package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.TextureMaterial;
import net.renan.photonplugin.viewer.common.nbt.NbtReader;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.render.asset.AssetResolver;
import net.renan.photonplugin.viewer.common.render.asset.LibraryResolver;
import net.renan.photonplugin.viewer.neo.parse.MaterialParser;

import java.util.Map;

// Resolves the library references of materials, built-in(name) or file(path). Shader graphs are not interpreted: the
// first texture a graph references stands in for it, with a warning, and built-in materials are mapped to one of
// Photon's textures.
public final class NeoLibraryResolver implements LibraryResolver {
    private static final Map<String, String> BUILTIN_MATERIAL_TEXTURES = Map.of(
            "circle", "photon:textures/particle/circle.png",
            "kila_tail", "photon:textures/particle/kila_tail.png",
            "laser", "photon:textures/particle/laser.png",
            "smoke", "photon:textures/particle/smoke.png",
            "thaumcraft", "photon:textures/particle/thaumcraft.png",
            "ring", "photon:textures/particle/ring.png");
    private final AssetResolver resolver;
    private final PreviewDiagnostics diagnostics;

    public NeoLibraryResolver(AssetResolver resolver, PreviewDiagnostics diagnostics) {
        this.resolver = resolver;
        this.diagnostics = diagnostics;
    }

    public String graphTexture(String graphPathString) {
        AssetResolver.LibraryPath path = resolver.parseLibraryPath(graphPathString);
        if (path == null) {
            diagnostics.warn("FX viewer: shader graph reference \"" + graphPathString
                    + "\" isn't a recognizable resource path — drawing the material flat");
            return null;
        }
        if (path.typeName().equals("built-in")) {
            if (path.value().equals("default_particle")) {
                return MaterialParser.CIRCLE_TEXTURE;
            }
            diagnostics.warn("FX viewer: built-in shader graph \"" + path.value()
                    + "\" is unknown to this viewer — drawing the material flat");
            return null;
        }
        byte[] bytes = resolver.libraryFile(path, graphPathString, "shader graph", "shader graph file");
        if (bytes == null) {
            return null;
        }
        try {
            String texture = MaterialParser.findFirstTextureReference(NbtReader.readCompressed(bytes));
            if (texture == null) {
                diagnostics.warn("FX viewer: shader graph \"" + path.value()
                        + "\" references no texture — the graph's own logic is not interpreted, drawing it flat");
            } else {
                diagnostics.warn("FX viewer: shader graph \"" + path.value() + "\" is not interpreted; showing its first "
                        + "texture (" + texture + ") as a stand-in");
            }
            return texture;
        } catch (Exception e) {
            diagnostics.warn("FX viewer: failed to read shader graph \"" + path.value() + "\": " + e.getMessage());
            return null;
        }
    }

    public IMaterial material(String resourcePathString) {
        AssetResolver.LibraryPath path = resolver.parseLibraryPath(resourcePathString);
        if (path == null) {
            diagnostics.warn("FX viewer: material reference \"" + resourcePathString + "\" isn't a recognizable "
                    + "resource path (expected \"built-in(name)\" or \"file(path)\")");
            return null;
        }
        if (path.typeName().equals("built-in")) {
            String texture = BUILTIN_MATERIAL_TEXTURES.get(path.value());
            if (texture == null) {
                diagnostics.warn("FX viewer: builtin material \"" + path.value() + "\" has no CPU-renderable "
                        + "equivalent in this viewer — falling back to a flat color swatch");
                return null;
            }
            return new TextureMaterial(texture, new float[]{0, 0, 0}, true, 0.1f, false);
        }
        byte[] bytes = resolver.libraryFile(path, resourcePathString, "material", "referenced material resource");
        return bytes == null ? null : parseLibraryMaterial(bytes, resourcePathString);
    }

    private IMaterial parseLibraryMaterial(byte[] bytes, String sourceDescription) {
        try {
            NbtTag.CompoundTag root = NbtReader.readCompressed(bytes);
            if (!"material".equals(root.getString("type", ""))) {
                diagnostics.warn("FX viewer: \"" + sourceDescription + "\" doesn't look like a material resource file");
                return null;
            }
            return MaterialParser.parseMaterial(root.getCompound("data"));
        } catch (Exception e) {
            diagnostics.warn("FX viewer: failed to read material resource \"" + sourceDescription + "\": "
                    + e.getMessage());
            return null;
        }
    }
}
