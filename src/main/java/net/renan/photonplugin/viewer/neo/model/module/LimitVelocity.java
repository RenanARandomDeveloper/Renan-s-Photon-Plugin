package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;

import java.util.function.UnaryOperator;

// Port of Photon's LimitVelocitySetting: a speed clamp (scalar, or per axis in a space) and aerodynamic drag.
// Limits are in blocks/second, `dampen` is the share of the excess removed per 1/30 s.
public record LimitVelocity(boolean enable, boolean separateAxes, NumberFunction limit, NumberFunction3 limitAxes,
                            ValueSpace space, String customSpaceId, float dampen, NumberFunction drag,
                            boolean multiplyDragBySize, boolean multiplyDragByVelocity) {
    public static final LimitVelocity DISABLED = new LimitVelocity(false, false, NumberFunction.constant(1),
            NumberFunction3.constant(1, 1, 1), ValueSpace.LOCAL, "", 1f, NumberFunction.constant(0), true, true);
    private static final double DAMPEN_STEPS_PER_SECOND = 30.0;
    private static final double CIRCLE_AREA_FACTOR = Math.PI / 4.0;

    // Pure step math in blocks/second and seconds; mutates storedSec in place. toLimit/fromLimit rotate simulation space
    // into the limit's space and back (null = the same space).
    public static Vec3 applyLimit(Vec3 storedSec, Vec3 animatedSec, boolean separateAxes, float scalarLimit,
                                  float limitX, float limitY, float limitZ, float dampen, float drag,
                                  boolean dragByVelocity, boolean dragBySize, float sizeX, float sizeY, float sizeZ,
                                  float deltaSeconds, UnaryOperator<Vec3> toLimit, UnaryOperator<Vec3> fromLimit) {
        if (!(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds) || !finite(storedSec) || !finite(animatedSec)) {
            return storedSec;
        }
        double damping = Float.isFinite(dampen) ? Math.max(0f, Math.min(1f, dampen)) : 0.0;
        double dragPerSec = Float.isFinite(drag) ? Math.max(drag, 0f) : 0.0;
        if (damping == 0.0 && dragPerSec == 0.0) {
            return storedSec;
        }
        float initialX = storedSec.x;
        float initialY = storedSec.y;
        float initialZ = storedSec.z;
        boolean rotate = separateAxes && toLimit != null && fromLimit != null;
        storedSec.add(animatedSec);
        if (rotate) {
            storedSec.set(toLimit.apply(new Vec3(storedSec)));
        }
        float beforeX = storedSec.x;
        float beforeY = storedSec.y;
        float beforeZ = storedSec.z;
        if (damping != 0.0) {
            double retained = Math.pow(1.0 - damping, deltaSeconds * DAMPEN_STEPS_PER_SECOND);
            if (separateAxes) {
                storedSec.set(limitAxis(storedSec.x, limitX, retained), limitAxis(storedSec.y, limitY, retained),
                        limitAxis(storedSec.z, limitZ, retained));
            } else {
                double speed = speed(storedSec);
                double limited = limitMagnitude(speed, scalarLimit, retained);
                if (limited < speed && speed > 0.0) {
                    storedSec.mul((float) (limited / speed));
                }
            }
        }
        if (dragPerSec != 0.0) {
            double speed = speed(storedSec);
            if (speed > 0.0) {
                double dragStep = dragPerSec * deltaSeconds;
                if (dragByVelocity) {
                    dragStep *= speed * speed;
                }
                if (dragBySize) {
                    dragStep *= crossSection(sizeX, sizeY, sizeZ);
                }
                storedSec.mul((float) (Math.max(0.0, speed - dragStep) / speed));
            }
        }
        if (storedSec.x == beforeX && storedSec.y == beforeY && storedSec.z == beforeZ) {
            // untouched: give back exactly what came in, without the round trip through the limit's space
            return storedSec.set(initialX, initialY, initialZ);
        }
        if (rotate) {
            storedSec.set(fromLimit.apply(new Vec3(storedSec)));
        }
        return storedSec.sub(animatedSec);
    }

    private static boolean finite(Vec3 v) {
        return Float.isFinite(v.x) && Float.isFinite(v.y) && Float.isFinite(v.z);
    }

    private static double speed(Vec3 v) {
        double x = v.x;
        double y = v.y;
        double z = v.z;
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static float limitAxis(float component, float limit, double retained) {
        return (float) Math.copySign(limitMagnitude(Math.abs(component), limit, retained), component);
    }

    private static double limitMagnitude(double speed, float limit, double retained) {
        double cap = Float.isFinite(limit) ? Math.max(0.0, limit) : 0.0;
        if (!(speed > cap)) {
            return speed;
        }
        return cap + (speed - cap) * retained;
    }

    private static double crossSection(float x, float y, float z) {
        double diameter = Math.max(0.0, Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))));
        return Double.isFinite(diameter) ? CIRCLE_AREA_FACTOR * diameter * diameter : 0.0;
    }
}
