package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;

public sealed interface FxObjectData
        permits ParticleEmitterConfig, BeamConfig, ForceFieldConfig, TrailConfig, AraTrailConfig, LightConfig,
        FogVolumeConfig, ColliderConfig, FxObjectData.Instance, FxObjectData.SortingGroup, FxObjectData.CameraAnchor,
        FxObjectData.Unknown {

    record Instance(String fx, Timeline timeline) implements FxObjectData {
    }

    // Draws everything under it as one block, ordered against its siblings by this layer and order
    record SortingGroup(int sortingLayer, int orderInLayer) implements FxObjectData {
    }

    // Moves its node to the camera each frame so its children follow the view
    record CameraAnchor(boolean followPosition, boolean followRotation, Vec3 positionOffset, Vec3 rotationOffset)
            implements FxObjectData {
    }

    record Unknown(String type) implements FxObjectData {
    }
}
