package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.setting.LightOverLifetime;
import net.renan.photonplugin.viewer.neo.model.setting.UvAnimation;

import java.util.List;

public final class BeamConfig extends CopyableConfig<BeamConfig> implements FxObjectData {
    public int duration;
    public boolean looping;
    public Vec3 end;
    public NumberFunction width;
    public NumberFunction color;

    public NumberFunction emitRate;
    public UvAnimation uvAnimation;
    public int startDelay;
    public List<MaterialLayer> materials;
    public BlendMode blendMode;
    public RenderSettings renderSettings = RenderSettings.DEFAULT;
    public LightOverLifetime lights = LightOverLifetime.fullBright();
}
