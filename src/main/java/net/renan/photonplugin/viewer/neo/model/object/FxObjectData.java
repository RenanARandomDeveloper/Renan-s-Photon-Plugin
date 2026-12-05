package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;

public sealed interface FxObjectData
        permits ParticleEmitterConfig, BeamConfig, ForceFieldConfig, TrailConfig, AraTrailConfig, LightConfig,
        FogVolumeConfig, ColliderConfig, FxObjectData.Instance, FxObjectData.Unknown {

    record Instance(String fx, Timeline timeline) implements FxObjectData {
    }

    record Unknown(String type) implements FxObjectData {
    }
}
