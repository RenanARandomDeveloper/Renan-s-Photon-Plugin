package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.setting.LightOverLifetime;
import net.renan.photonplugin.viewer.neo.model.setting.UvAnimation;

import java.util.List;

public final class TrailConfig extends CopyableConfig<TrailConfig> implements FxObjectData {
    public int duration = 100;
    public boolean looping = true;
    public int startDelay;
    public int time = 20;
    public float minVertexDistance = 0.05f;
    // Longest stretch of path that is drawn behind the head (0 = unlimited) and the share of it, measured back from
    // the head, over which the alpha fades to 0
    public float maxLength;
    public float lengthFade;

    public boolean smoothInterpolation;
    // Window, or the per-vertex lifetime; only a standalone trail reads this one
    public boolean lifetimeWindow = true;

    public UvMode uvMode = UvMode.STRETCH;
    // Off: the texture is cropped across the width on the inside of a tight turn so it stays centered on the path
    public boolean squashTextureInTurns;
    public NumberFunction widthOverTrail = NumberFunction.constant(0.2);
    public NumberFunction colorOverTrail = NumberFunction.constant(-1);

    public UvAnimation uvAnimation;
    public List<MaterialLayer> materials = List.of();
    public BlendMode blendMode;
    public RenderSettings renderSettings = RenderSettings.DEFAULT;
    public LightOverLifetime lights = LightOverLifetime.fullBright();

    public enum UvMode {STRETCH, TILE}
}
