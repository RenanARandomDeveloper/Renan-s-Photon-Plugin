package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.ParticleCfg;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.SubEvent;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.support.FCollision;
import net.renan.photonplugin.viewer.forge.support.FShapes;
import net.renan.photonplugin.viewer.forge.support.FUtil;

import java.util.Random;

public final class FTile extends FParticle {
    private static final double MAXIMUM_COLLISION_VELOCITY_SQUARED = 100.0 * 100.0;

    public final FParticleEmitter emitter;
    public final ParticleCfg config;
    public float sizeX = 1, sizeY = 1, sizeZ = 1;
    public float sizeXo = 1, sizeYo = 1, sizeZo = 1;
    public float r = 1, g = 1, b = 1, a = 1;
    public float ro = 1, go = 1, bo = 1, ao = 1;
    public int light = FUtil.FULL_BRIGHT;
    public boolean collided;
    float localX, localY, localZ;
    float localXo, localYo, localZo;
    float rotationX, rotationY, rotationZ;
    float rotationXo, rotationYo, rotationZo;
    float velocityX, velocityY, velocityZ;
    Vec3 initialSize;
    Vec3 initialRotation;
    float[] initialColor;
    private boolean firstCollision;
    private Mat4 initialTransform;
    private Mat4 initialTransformInverse;
    private Vec3 initialScale;

    public FTile(FParticleEmitter emitter, ParticleCfg config, Random random) {
        super(random);
        this.emitter = emitter;
        this.config = config;
        setup();
    }

    // Guards curve evaluation: NaN becomes 0 and the value is clamped to +-1e6.
    static float safe(float t) {
        if (Float.isNaN(t)) {
            return 0;
        }
        return Math.max(-1e6f, Math.min(1e6f, t));
    }

    // Rolls and fixes everything the particle has at birth (delay, life, initial shape/velocity, size, rotation in
    // radians and color), in the order the rolls consume the Random; that order defines the result for a given seed.
    private void setup() {
        initialTransform = emitter.transform.localToWorld();
        initialTransformInverse = emitter.transform.worldToLocal();
        initialScale = emitter.transform.scale();
        float emitterT = emitter.t;

        delay = (int) config.startDelay.get(emitterT, random::nextFloat);
        int startLifetime = (int) config.startLifetime.get(emitterT, random::nextFloat);
        if (config.lifetimeByEmitterSpeed.enable) {
            lifetime = lifetimeByEmitterSpeed(startLifetime);
        } else {
            lifetime = startLifetime;
        }

        FShapes.setup(this, emitter);
        if (config.inheritVelocity.enable && config.inheritVelocity.mode == ForgeConfig.InheritMode.INITIAL) {
            addInternalVelocity(spaceTransformInverse().transformDirection(emitter.velocity));
        }
        float speed = (float) config.startSpeed.get(emitterT, random::nextFloat);
        velocityX *= speed;
        velocityY *= speed;
        velocityZ *= speed;
        initialSize = config.startSize.get(emitterT, FUtil.once(random));
        initialRotation = config.startRotation.get(emitterT, FUtil.once(random)).mul(FUtil.TWO_PI / 360);
        int color = (int) config.startColor.get(emitterT, random::nextFloat);
        initialColor = new float[]{FUtil.red(color), FUtil.green(color), FUtil.blue(color), FUtil.alpha(color)};
        setSize(initialSize);
        setRotation(initialRotation);
        setColor(initialColor);
        update();
        updateOrigin();

        if (config.trails.enable) {
            FTrail.setup(emitter, this);
        }
    }

    private int lifetimeByEmitterSpeed(int initialLifetime) {
        ForgeConfig.LifetimeByEmitterSpeedCfg c = config.lifetimeByEmitterSpeed;
        float value = emitter.velocity.length() * 20;
        float t = (value - c.speedRange.a) / (c.speedRange.b - c.speedRange.a);
        return (int) ((float) c.multiplier.get(safe(t), () -> getMemRandom(c)) * initialLifetime);
    }

    public void setLocalPos(Vec3 pos, boolean origin) {
        localX = pos.x;
        localY = pos.y;
        localZ = pos.z;
        if (origin) {
            localXo = pos.x;
            localYo = pos.y;
            localZo = pos.z;
        }
    }

    public void addInternalVelocity(Vec3 v) {
        velocityX += v.x;
        velocityY += v.y;
        velocityZ += v.z;
    }

    void setRotation(Vec3 rotation) {
        rotationX = rotation.x;
        rotationY = rotation.y;
        rotationZ = rotation.z;
    }

    void setSize(Vec3 size) {
        sizeX = size.x;
        sizeY = size.y;
        sizeZ = size.z;
    }

    void setColor(float[] c) {
        r = c[0];
        g = c[1];
        b = c[2];
        a = c[3];
    }

    public float getT(float partialTicks) {
        if (lifetime == 0) {
            return t;
        }
        return t + partialTicks / lifetime;
    }

    public Mat4 spaceTransform() {
        return config.simulationSpace == ForgeConfig.Space.Local ? emitter.transform.localToWorld() : initialTransform;
    }

    public Mat4 spaceTransformInverse() {
        return config.simulationSpace == ForgeConfig.Space.Local ? emitter.transform.worldToLocal() : initialTransformInverse;
    }

    public Vec3 spaceScale() {
        return config.simulationSpace == ForgeConfig.Space.Local ? emitter.transform.scale() : initialScale;
    }

    public Vec3 getRealRotation(float partial) {
        return new Vec3(FUtil.lerp(partial, rotationXo, rotationX), FUtil.lerp(partial, rotationYo, rotationY),
                FUtil.lerp(partial, rotationZo, rotationZ));
    }

    public Vec3 getRealSize(float partial) {
        return new Vec3(FUtil.lerp(partial, sizeXo, sizeX), FUtil.lerp(partial, sizeYo, sizeY),
                FUtil.lerp(partial, sizeZo, sizeZ));
    }

    public Vec3 getLocalPos(float partial) {
        if (removed) {
            return new Vec3(localX, localY, localZ);
        }
        Vec3 pos = new Vec3(FUtil.lerp(partial, localXo, localX), FUtil.lerp(partial, localYo, localY),
                FUtil.lerp(partial, localZo, localZ));
        if (config.noise.enable) {
            pos.add(FTileModules.noisePosition(this, partial));
        }
        return pos;
    }

    public Vec3 getWorldPos(float partial) {
        return spaceTransform().transformPosition(getLocalPos(partial));
    }

    public float[] getRealColor(float partial) {
        float[] e = emitter.rgba();
        return new float[]{e[0] * FUtil.lerp(partial, ro, r), e[1] * FUtil.lerp(partial, go, g),
                e[2] * FUtil.lerp(partial, bo, b), e[3] * FUtil.lerp(partial, ao, a)};
    }

    public UvRect getRealUVs(float partial) {
        return config.uvAnimation.enable ? uvCell(config.uvAnimation, getT(partial)) : UvRect.FULL;
    }

    public int getRealLight(float partial) {
        if (config.renderer.bloomEffect) {
            return FUtil.FULL_BRIGHT;
        }
        if (config.lights.enable) {
            float t = getT(partial);
            int sky = (int) config.lights.skyLight.get(t, () -> getMemRandom("sky-light"));
            int block = (int) config.lights.blockLight.get(t, () -> getMemRandom("block-light"));
            return sky << 20 | block << 4;
        }
        return light;
    }

    @Override
    // One particle tick: during the delay it only counts it down; then it stores the previous state (to interpolate in
    // the frame), fires the sub-emitter events (birth, death, tick) and advances the phase t = age/life.
    public void tick() {
        if (delay > 0) {
            delay--;
            return;
        }
        updateOrigin();

        if (age == 0 && config.subEmitters.enable) {
            FTileSubEmitters.trigger(this, SubEvent.Birth);
        }

        if (age++ >= lifetime && lifetime > 0) {
            removed = true;
            if (config.subEmitters.enable) {
                FTileSubEmitters.trigger(this, SubEvent.Death);
            }
        }

        update();

        if (config.subEmitters.enable) {
            FTileSubEmitters.trigger(this, SubEvent.Tick);
        }

        if (lifetime > 0) {
            t = 1.0f * age / lifetime;
        }
    }

    private void updateOrigin() {
        localXo = localX;
        localYo = localY;
        localZo = localZ;
        rotationXo = rotationX;
        rotationYo = rotationY;
        rotationZo = rotationZ;
        sizeXo = sizeX;
        sizeYo = sizeY;
        sizeZo = sizeZ;
        ro = r;
        go = g;
        bo = b;
        ao = a;
    }

    private void update() {
        updatePositionAndInternalVelocity();
        FTileModules.updateColor(this);
        FTileModules.updateSize(this);
        FTileModules.updateRotation(this);
        FTileModules.updateLight(this);
    }

    // Moves the particle by its real velocity. With collision on and a velocity below the limit, the particle's box is
    // tested against the world and the displacement is reduced. Without physics it only moves. While the particle hasn't
    // collided yet, a displacement that came out smaller than requested (ratio > 1.001) on X, Y or Z counts as a hit on
    // that axis, only the first one in that order, and goes to the bounce. Then the configured gravity times 0.04 is
    // added to the velocity, the friction multiplies it, and after a collision (with a friction other than 1) it's
    // multiplied by 0.7 on top.
    private void updatePositionAndInternalVelocity() {
        Vec3 velocity = getRealVelocity();
        float moveX = velocity.x;
        float moveY = velocity.y;
        float moveZ = velocity.z;

        FCollision world = emitter.sim.collision();
        if (config.physics.enable && config.physics.hasCollision && world != null
                && (moveX != 0.0 || moveY != 0.0 || moveZ != 0.0)
                && moveX * moveX + moveY * moveY + moveZ * moveZ < MAXIMUM_COLLISION_VELOCITY_SQUARED) {
            Vec3 center = getWorldPos(0);
            FCollision.Box box = new FCollision.Box(center.x - sizeX / 2.0, center.y - sizeY / 2.0, center.z - sizeZ / 2.0,
                    center.x + sizeX / 2.0, center.y + sizeY / 2.0, center.z + sizeZ / 2.0);
            Vec3 moved = world.collide(new Vec3(moveX, moveY, moveZ), box);
            moveX = moved.x;
            moveY = moved.y;
            moveZ = moved.z;
        }

        if (moveX != 0.0 || moveY != 0.0 || moveZ != 0.0) {
            Vec3 moveLocal = spaceTransformInverse().transformDirection(new Vec3(moveX, moveY, moveZ));
            localX += moveLocal.x;
            localY += moveLocal.y;
            localZ += moveLocal.z;
        }

        if (!config.physics.enable) {
            return;
        }
        if (config.physics.hasCollision && !collided) {
            float bounceChance = (float) config.physics.bounceChance.get(t, () -> getMemRandom("bounceChance"));
            float bounceRate = (float) config.physics.bounceRate.get(t, () -> getMemRandom("bounceRate"));
            float bounceSpreadRate = (float) config.physics.bounceSpreadRate.get(t, () -> getMemRandom("bounceSpreadRate"));
            if (Math.abs(velocity.x) / Math.abs(moveX) > 1.001) {
                updateCollisionBounce(bounceChance, velocity, bounceRate, bounceSpreadRate, 0);
            } else if (Math.abs(velocity.y) / Math.abs(moveY) > 1.001) {
                updateCollisionBounce(bounceChance, velocity, bounceRate, bounceSpreadRate, 1);
            } else if (Math.abs(velocity.z) / Math.abs(moveZ) > 1.001) {
                updateCollisionBounce(bounceChance, velocity, bounceRate, bounceSpreadRate, 2);
            }
        }

        float gravity = (float) config.physics.gravity.get(t, () -> getMemRandom("gravity"));
        if (gravity != 0) {
            addInternalVelocity(spaceTransformInverse().transformDirection(new Vec3(0, -gravity * 0.04f, 0)));
        }

        float friction = (float) config.physics.friction.get(t, () -> getMemRandom("friction"));
        velocityX *= friction;
        velocityY *= friction;
        velocityZ *= friction;

        if (collided && friction != 1.0) {
            velocityX *= 0.7F;
            velocityY *= 0.7F;
            velocityZ *= 0.7F;
        }
    }

    // Reacts to a hit on the given axis: with chance < 1 it may just mark the particle as collided (without bouncing);
    // otherwise it flips the velocity on that axis multiplied by bounceRate and spreads the other axes with Gaussian
    // noise. It also removes the particle, if configured, and fires the collision sub-emitter events.
    private void updateCollisionBounce(float bounceChance, Vec3 velocity, float bounceRate, float bounceSpreadRate, int axis) {
        if (bounceChance < 1 && bounceChance < random.nextFloat()) {
            collided = true;
        } else {
            float nx = axis == 0 ? -velocity.x * bounceRate
                    : (velocity.x + (bounceSpreadRate > 0 ? (float) (bounceSpreadRate * random.nextGaussian()) : 0));
            float ny = axis == 1 ? -velocity.y * bounceRate
                    : (velocity.y + (bounceSpreadRate > 0 ? (float) (bounceSpreadRate * random.nextGaussian()) : 0));
            float nz = axis == 2 ? -velocity.z * bounceRate
                    : (velocity.z + (bounceSpreadRate > 0 ? (float) (bounceSpreadRate * random.nextGaussian()) : 0));
            setInternalVelocity(spaceTransformInverse().transformDirection(new Vec3(nx, ny, nz)));
        }
        if (config.physics.enable && config.physics.removedWhenCollided) {
            removed = true;
            if (config.subEmitters.enable) {
                FTileSubEmitters.trigger(this, SubEvent.Death);
            }
        }
        if (config.subEmitters.enable) {
            FTileSubEmitters.trigger(this, SubEvent.Collision);
            if (!firstCollision) {
                firstCollision = true;
                FTileSubEmitters.trigger(this, SubEvent.FirstCollision);
            }
        }
    }

    public Vec3 getInternalVelocity() {
        return FTileVelocity.getInternalVelocity(this);
    }

    public void setInternalVelocity(Vec3 v) {
        velocityX = v.x;
        velocityY = v.y;
        velocityZ = v.z;
    }

    public Vec3 getRealVelocity() {
        return FTileVelocity.getRealVelocity(this);
    }

    @Override
    public Object renderKey() {
        return config;
    }

    @Override
    public void gather(FCtx ctx) {
        FTileRender.gather(this, ctx);
    }
}