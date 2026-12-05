package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.model.object.TrailConfig;

public record TrailsOnParticle(boolean enable, float ratio, NumberFunction lifetime, boolean dieWithParticles,
                               boolean sizeAffectsWidth, boolean sizeAffectsLifetime,
                               boolean inheritParticleColor, NumberFunction colorOverLifetime,
                               Type trailType, TrailConfig trailConfig, AraTrailConfig araConfig) {
    public enum Type {TRAIL, ARA_TRAIL}
}
