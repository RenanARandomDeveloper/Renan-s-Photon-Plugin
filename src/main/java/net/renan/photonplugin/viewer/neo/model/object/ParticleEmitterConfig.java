package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.neo.model.module.*;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.setting.*;
import net.renan.photonplugin.viewer.neo.model.setting.motion.ExternalForces;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Noise;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Physics;
import net.renan.photonplugin.viewer.neo.model.shape.ShapeSetting;

public final class ParticleEmitterConfig extends CopyableConfig<ParticleEmitterConfig> implements FxObjectData {
    public int duration;
    public boolean looping;
    public int prewarm;
    public SimulationSpace simulationSpace = SimulationSpace.LOCAL;
    public String customSpaceId = "";
    public int maxParticles;
    public LifetimeMode lifetimeMode = LifetimeMode.ONCE;
    public NumberFunction startDelay;
    public NumberFunction startLifetime;
    public NumberFunction startSpeed;
    public NumberFunction3 startSize;
    public NumberFunction3 startRotation;
    public NumberFunction startColor;
    public ShapeSetting shape;
    public EmissionSetting emission;
    public ParticleRendererSetting renderer;
    public ColorOverLifetime colorOverLifetime;
    public SizeOverLifetime sizeOverLifetime;
    public RotationOverLifetime rotationOverLifetime;
    public ColorBySpeed colorBySpeed;
    public SizeBySpeed sizeBySpeed;
    public RotationBySpeed rotationBySpeed;
    public VelocityOverLifetime velocityOverLifetime;
    public LightOverLifetime lights;
    public LightEmission lightEmission = LightEmission.DISABLED;
    public UvAnimation uvAnimation;
    public InheritVelocity inheritVelocity;
    public Physics physics;
    public ForceOverLifetime forceOverLifetime;
    public ExternalForces externalForces;
    public Noise noise;
    public LifetimeByEmitterSpeed lifetimeByEmitterSpeed;
    public TrailsOnParticle trails;
    public SubEmittersSetting subEmitters = SubEmittersSetting.DISABLED;

    public enum SimulationSpace {LOCAL, WORLD, CUSTOM}

    // How a particle's lifetime becomes its normalized age: ONCE runs 0 to 1 and dies; LOOP restarts every lifetime and
    // PING_PONG goes 0 to 1 and back; the cyclic ones only die when the emitter winds down.
    public enum LifetimeMode {
        ONCE, LOOP, PING_PONG;

        public boolean cyclic() {
            return this != ONCE;
        }
    }
}
