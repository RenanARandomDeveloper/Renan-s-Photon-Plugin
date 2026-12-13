package net.renan.photonplugin.viewer.ui.load;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.nbt.NbtReader;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.forge.parse.ForgeParser;
import net.renan.photonplugin.viewer.neo.instance.InstanceSources;
import net.renan.photonplugin.viewer.neo.instance.ResourceId;
import net.renan.photonplugin.viewer.neo.parse.FxNbtParser;

import java.io.IOException;

public final class SceneLoader {
    private SceneLoader() {
    }

    public static LoadedScene parse(byte[] bytes, PreviewMode mode, boolean project) throws IOException {
        return parse(bytes, mode, project, InstanceSources.none(), null);
    }

    // The editions do not mix: a Forge file in the NeoForge viewer, or the reverse, is rejected with an error that
    // names both editions. "project" is a project file instead of an exported .fx.
    public static LoadedScene parse(byte[] bytes, PreviewMode mode, boolean project, InstanceSources sources,
                                    ResourceId as) throws IOException {
        NbtTag.CompoundTag root = NbtReader.readCompressed(bytes);
        return switch (mode) {
            case NEOFORGE -> {
                if (ForgeParser.looksLikeForge(root)) {
                    throw mismatch("plugin.photon.resourcemenu.fx.viewer.error.edition_mismatch", PreviewMode.FORGE, mode);
                }
                yield new LoadedScene.Neo(project ? FxNbtParser.parseProject(root, sources)
                        : FxNbtParser.parseScene(root, sources, as));
            }
            case FORGE -> {
                if (FxNbtParser.looksLikeNeo(root)) {
                    throw mismatch("plugin.photon.resourcemenu.fx.viewer.error.edition_mismatch", PreviewMode.NEOFORGE, mode);
                }
                yield new LoadedScene.Forge(project ? ForgeParser.parseProject(root) : ForgeParser.parseFx(root));
            }
        };
    }

    public static LoadedScene neo(byte[] bytes, InstanceSources sources, ResourceId as) throws IOException {
        return new LoadedScene.Neo(FxNbtParser.parseScene(NbtReader.readCompressed(bytes), sources, as));
    }

    public static EditionMismatch fxPackNotSupported(PreviewMode mode) {
        return mismatch("plugin.photon.resourcemenu.fx.viewer.error.fxpack_not_supported", PreviewMode.NEOFORGE, mode);
    }

    private static EditionMismatch mismatch(String key, PreviewMode first, PreviewMode second) {
        return new EditionMismatch(L10N.t(key, first.displayName(), second.displayName()));
    }

    @SuppressWarnings("serial")
    public static final class EditionMismatch extends IOException {
        public EditionMismatch(String message) {
            super(message);
        }
    }
}
