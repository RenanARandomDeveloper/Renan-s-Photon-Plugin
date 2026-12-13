package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

public record VelocityOverLifetime(boolean enable, NumberFunction3 linear, OrbitalMode orbitalMode,
                                   NumberFunction3 orbital, NumberFunction3 offset, NumberFunction radial,
                                   NumberFunction speedModifier, ValueSpace space, String customSpaceId) {
    // A particle on the rotation axis has a zero radius vector: the axis term contributes nothing there
    private static void linearAxis(Vec3 addition, Vec3 toPoint, float axisSpeed, Vec3 axis, double stepSec, float dt) {
        if (axisSpeed == 0) {
            return;
        }
        Vec3 radiusVec = new Vec3(toPoint).sub(new Vec3(toPoint).project(axis));
        float r = radiusVec.length();
        if (r <= 1e-5f) {
            return;
        }
        if (dt > 1e-6f) {
            Vec3 rotated = new Vec3(radiusVec).rotateAroundAxis(axis, (float) (axisSpeed * stepSec / r)).sub(radiusVec);
            addition.add(rotated.mul(1f / dt));
        } else {
            addition.add(Vec3.cross(axis, radiusVec).mul(axisSpeed * 0.05f / r));
        }
    }

    private static void fixedAxis(Vec3 addition, Vec3 toPoint, float axisSpeed, Vec3 axis) {
        if (axisSpeed == 0) {
            return;
        }
        Vec3 tangential = Vec3.cross(new Vec3(toPoint).mul(-1), axis);
        if (tangential.lengthSquared() > 1e-8f) {
            addition.add(tangential.normalize().mul(axisSpeed * 0.05f));
        }
    }

    public Vec3 getVelocityAddition(double t, MemRandom mem, Vec3 emitterRelativePos) {
        return getVelocityAddition(t, mem, emitterRelativePos, 1f);
    }

    // dt is the length of the step in ticks: Photon turns the orbital rotation of the step into a velocity
    // (chord / dt), so a particle stays on its circle whatever the simulation speed
    public Vec3 getVelocityAddition(double t, MemRandom mem, Vec3 emitterRelativePos, float dt) {
        Vec3 addition = linear.get(t, mem.of("vol-linear")).mul(0.05f);
        Vec3 orbitalVec = orbital.get(t, mem.of("vol-orbital"));
        Vec3 center = offset.get(t, mem.of("vol-offset"));
        float radialVal = (float) radial.get(t, mem.of("vol-radial"));
        boolean hasOrbital = !orbitalVec.isZero();

        if (hasOrbital || radialVal != 0) {
            Vec3 toPoint = new Vec3(emitterRelativePos).sub(center);
            if (hasOrbital) {
                double stepSec = 0.05 * dt;
                switch (orbitalMode) {
                    case ANGULAR_VELOCITY -> {
                        if (dt > 1e-6f) {
                            // chord of the Z -> X -> Y rotation over dt, divided by dt
                            Vec3 rotated = new Vec3(toPoint);
                            if (orbitalVec.z != 0) {
                                rotated.rotateZ((float) (orbitalVec.z * stepSec));
                            }
                            if (orbitalVec.x != 0) {
                                rotated.rotateX((float) (orbitalVec.x * stepSec));
                            }
                            if (orbitalVec.y != 0) {
                                rotated.rotateY((float) (orbitalVec.y * stepSec));
                            }
                            addition.add((rotated.x - toPoint.x) / dt, (rotated.y - toPoint.y) / dt,
                                    (rotated.z - toPoint.z) / dt);
                        } else {
                            // dt == 0 (simulation speed 0): instantaneous omega x r
                            addition.add(new Vec3(orbitalVec).cross(toPoint).mul(0.05f));
                        }
                    }
                    case LINEAR_VELOCITY -> {
                        linearAxis(addition, toPoint, orbitalVec.x, new Vec3(1, 0, 0), stepSec, dt);
                        linearAxis(addition, toPoint, orbitalVec.y, new Vec3(0, 1, 0), stepSec, dt);
                        linearAxis(addition, toPoint, orbitalVec.z, new Vec3(0, 0, 1), stepSec, dt);
                    }
                    case FIXED_VELOCITY -> {
                        fixedAxis(addition, toPoint, orbitalVec.x, new Vec3(1, 0, 0));
                        fixedAxis(addition, toPoint, orbitalVec.y, new Vec3(0, 1, 0));
                        fixedAxis(addition, toPoint, orbitalVec.z, new Vec3(0, 0, 1));
                    }
                }
            }
            if (radialVal != 0) {
                // from the orbital center, with the unit multiplier 
                Vec3 radialDir = new Vec3(toPoint);
                if (radialDir.lengthSquared() > 1e-8f) {
                    addition.add(radialDir.normalize().mul(radialVal * 0.05f));
                }
            }
        }
        return addition;
    }

    public float getVelocityMultiplier(double t, MemRandom mem) {
        return (float) speedModifier.get(t, mem.of("vol-speedModifier"));
    }

    public enum OrbitalMode {ANGULAR_VELOCITY, LINEAR_VELOCITY, FIXED_VELOCITY}
}
