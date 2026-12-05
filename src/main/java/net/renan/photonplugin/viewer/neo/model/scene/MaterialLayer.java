package net.renan.photonplugin.viewer.neo.model.scene;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.IMaterial;

public record MaterialLayer(IMaterial material, BlendMode blendMode, boolean depthTest, boolean cull) {
}
