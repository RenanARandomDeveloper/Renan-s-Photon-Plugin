package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;

import java.util.List;

public record ParticleRendererSetting(RenderMode renderMode, FacingMode facingMode, FacingDirection facingDirection,
                                      RenderSettings renderSettings, float velocityScale,
                                      float lengthScale, Vec3 modelPivot, ModelSource modelSource,
                                      List<MaterialLayer> materials, boolean shade,
                                      // Particle rendering; defaults are Photon's field defaults (a v10 file without the key)
                                      Vec3 pivot, float cameraVelocityScale, float maxParticleSize,
                                      boolean freeformStretching, boolean rotateWithStretchDirection,
                                      boolean legacyStretch) {
    public enum RenderMode {NONE, BILLBOARD, HORIZONTAL, VERTICAL, VERTICAL_BILLBOARD, STRETCHED_BILLBOARD, MODEL}

    public enum FacingMode {
        DEFAULT, FACING_CAMERA, WORLD, LOCAL, VELOCITY, ROTATE_Y, LOOKAT_XYZ, LOOKAT_Y, LOOKAT_DIRECTION, DIRECTION_X, DIRECTION_Y, DIRECTION_Z,
        EMITTER_TRANSFORM_XY, EMITTER_TRANSFORM_XZ, EMITTER_TRANSFORM_YZ

    }

    public record FacingDirection(Mode mode, float minSpeedThreshold, Vec3 customDirection) {
        public enum Mode {CUSTOM, DERIVE_FROM_VELOCITY}
    }
}
