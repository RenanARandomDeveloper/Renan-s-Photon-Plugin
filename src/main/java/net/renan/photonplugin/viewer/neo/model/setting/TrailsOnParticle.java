package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.model.object.TrailConfig;

// mode: Particles gives every particle its own trail; Ribbon joins the live particles into strips, ribbonCount
// of them, oldest first (attachRibbonsToTransform also ties each strip to the emitter). lifetimeWindow is the Window
// lifetime mode (false = the per-vertex mode that older files are stamped with); worldSpace keeps a trail where it was
// drawn, otherwise it follows a Local / Custom simulation space with the particle.
public record TrailsOnParticle(boolean enable, float ratio, NumberFunction lifetime, boolean dieWithParticles,
                               boolean sizeAffectsWidth, boolean sizeAffectsLifetime,
                               boolean inheritParticleColor, NumberFunction colorOverLifetime,
                               Type trailType, TrailConfig trailConfig, AraTrailConfig araConfig,
                               Mode mode, boolean lifetimeWindow, boolean worldSpace, int ribbonCount,
                               boolean attachRibbonsToTransform) {
    public TrailsOnParticle(boolean enable, float ratio, NumberFunction lifetime, boolean dieWithParticles,
                            boolean sizeAffectsWidth, boolean sizeAffectsLifetime, boolean inheritParticleColor,
                            NumberFunction colorOverLifetime, Type trailType, TrailConfig trailConfig,
                            AraTrailConfig araConfig) {
        // what an older file plays as
        this(enable, ratio, lifetime, dieWithParticles, sizeAffectsWidth, sizeAffectsLifetime, inheritParticleColor,
                colorOverLifetime, trailType, trailConfig, araConfig, Mode.PARTICLES, false, true, 1, false);
    }

    public boolean isRibbon() {
        return trailType == Type.TRAIL && mode == Mode.RIBBON;
    }

    public enum Type {TRAIL, ARA_TRAIL}

    public enum Mode {PARTICLES, RIBBON}
}
