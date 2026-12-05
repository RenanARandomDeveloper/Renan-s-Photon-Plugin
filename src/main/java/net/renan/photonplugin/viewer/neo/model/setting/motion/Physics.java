package net.renan.photonplugin.viewer.neo.model.setting.motion;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

public record Physics(boolean enable, boolean hasCollision, boolean removedWhenCollided, NumberFunction friction,
                      NumberFunction collidedFriction, NumberFunction gravity, NumberFunction bounceChance,
                      NumberFunction bounceRate, NumberFunction bounceSpreadRate, CollisionSetting collision) {

    public Physics(boolean enable, NumberFunction friction, NumberFunction gravity) {
        this(enable, true, false, friction, NumberFunction.constant(0.7f), gravity, NumberFunction.constant(1),
                NumberFunction.constant(1), NumberFunction.constant(0), CollisionSetting.DEFAULT);
    }

    public float getFriction(double t, MemRandom mem) {
        return (float) friction.get(t, mem.of("friction"));
    }

    public float getCollidedFriction(double t, MemRandom mem) {
        return (float) collidedFriction.get(t, mem.of("collidedFriction"));
    }

    public float getGravity(double t, MemRandom mem) {
        return (float) gravity.get(t, mem.of("gravity"));
    }

    public float getBounceChance(double t, MemRandom mem) {
        return (float) bounceChance.get(t, mem.of("bounceChance"));
    }

    public float getBounceRate(double t, MemRandom mem) {
        return (float) bounceRate.get(t, mem.of("bounceRate"));
    }

    public float getBounceSpreadRate(double t, MemRandom mem) {
        return (float) bounceSpreadRate.get(t, mem.of("bounceSpreadRate"));
    }

    public float getDampen(double t, MemRandom mem) {
        return (float) collision.response().dampen().get(t, mem.of("collision_dampen"));
    }

    public float getLifetimeLoss(double t, MemRandom mem) {
        return (float) collision.response().lifetimeLoss().get(t, mem.of("collision_lifetime_loss"));
    }
}
