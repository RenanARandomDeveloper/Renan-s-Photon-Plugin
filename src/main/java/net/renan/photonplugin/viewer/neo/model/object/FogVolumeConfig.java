package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

public final class FogVolumeConfig extends CopyableConfig<FogVolumeConfig> implements FxObjectData {
    public Shape shape = Shape.BOX;
    public int lifetime = 100;
    public boolean looping = true;
    public NumberFunction density = NumberFunction.constant(1);
    public float edgeFalloff = 0.3f;
    public NumberFunction color = NumberFunction.constant(-1);
    public float absorption = 0.5f;
    public NumberFunction emission = NumberFunction.constant(0xFF000000);
    public boolean noiseEnable = false;
    public float noiseStrength = 0.6f;
    public float noiseScale = 2f;
    public Vec3 noiseWind = new Vec3(0.5f, 0f, 0.2f);

    public enum Shape {BOX, SPHERE}
}
