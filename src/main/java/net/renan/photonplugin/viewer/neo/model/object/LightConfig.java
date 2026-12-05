package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

public final class LightConfig extends CopyableConfig<LightConfig> implements FxObjectData {
    public Type type = Type.POINT;
    public int lifetime = 20;
    public boolean looping = true;
    public NumberFunction color = NumberFunction.constant(-1);
    public NumberFunction intensity = NumberFunction.constant(10);
    public NumberFunction range = NumberFunction.constant(10);
    public float innerAngle = 20;
    public float outerAngle = 35;
    public float sourceRadius = 0.15f;
    public boolean castShadows = true;
    public float flicker = 0;
    public float flickerSpeed = 8;
    public boolean volumetricEnable = false;
    public NumberFunction volumetricStrength = NumberFunction.constant(1);

    public enum Type {POINT, SPOT}
}
