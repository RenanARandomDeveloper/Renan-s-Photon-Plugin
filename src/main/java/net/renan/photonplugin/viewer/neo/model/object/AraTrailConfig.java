package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.setting.motion.AraTrailPhysics;

import java.util.List;

public final class AraTrailConfig extends CopyableConfig<AraTrailConfig> implements FxObjectData {
    public int duration = 100;
    public boolean looping = true;
    public Space space = Space.WORLD;
    public String customSpaceId = "";
    public Alignment alignment = Alignment.VIEW;
    public Sorting sorting = Sorting.OLDER_ON_TOP;
    public int smoothness = 1;
    public float smoothingDistance = 0.05f;
    // Off: the texture is cropped across the width on the inside of a tight turn so it stays centered on the path
    public boolean squashTextureInTurns;
    // Longest stretch of path that is drawn behind the head (0 = unlimited) and the share of it, measured back from
    // the head, over which the alpha fades to 0
    public float maxLength;
    public float lengthFade;
    public float thickness = 0.2f;
    public NumberFunction thicknessOverLength = NumberFunction.constant(1f);
    public NumberFunction colorOverLength = NumberFunction.constant(-1);
    public NumberFunction thicknessOverTime = NumberFunction.constant(1f);
    public NumberFunction thicknessOverSegmentTime = NumberFunction.constant(1f);
    public NumberFunction colorOverTime = NumberFunction.constant(-1);
    public NumberFunction colorOverSegmentTime = NumberFunction.constant(-1);
    public boolean emit = true;
    public float initialThickness = 1;
    public int initialColor = -1;
    public Vec3 initialVelocity = new Vec3(0, 0, 0);
    public float timeInterval = 0.05f;
    public float minDistance = 0.025f;
    public float time = 1f;
    public AraTrailPhysics physics = AraTrailPhysics.DEFAULT;
    public TextureMode textureMode = TextureMode.STRETCH;
    public float uvFactor = 1;
    public float uvWidthFactor = 1;
    public float tileAnchor = 1;
    public List<MaterialLayer> materials = List.of();
    public RenderSettings renderSettings = RenderSettings.DEFAULT;

    public enum Space {WORLD, LOCAL, CUSTOM}

    public enum Alignment {VIEW, VELOCITY, LOCAL}

    public enum Sorting {OLDER_ON_TOP, NEWER_ON_TOP}

    public enum TextureMode {STRETCH, TILE, WORLD_TILE}
}
