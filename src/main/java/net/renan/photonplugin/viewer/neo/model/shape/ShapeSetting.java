package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.shape.EmitterShape.EmissionContext;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

import java.util.Random;

// Photon's ShapeSetting module. enable=false makes every particle spawn at the emitter's origin heading +Y (Unity's
// disabled shape); alignToDirection turns the sprite to its launch direction; randomDirectionAmount blends the launch
// direction toward a random one and sphericalDirectionAmount toward "away from the shape's centre" (both 0..1);
// randomPositionAmount scatters the spawn point inside a ball of that radius. texture is the texture mask: the
// spawn point's coordinate on the shape reads an image that cancels particles and tints the ones that stay.
public record ShapeSetting(EmitterShape shape, NumberFunction3 rotation, NumberFunction3 scale,
                           NumberFunction3 position, boolean enable, boolean alignToDirection,
                           float randomDirectionAmount, float sphericalDirectionAmount, float randomPositionAmount,
                           ShapeTexture texture) {
    public ShapeSetting(EmitterShape shape, NumberFunction3 rotation, NumberFunction3 scale, NumberFunction3 position,
                        boolean enable, boolean alignToDirection, float randomDirectionAmount,
                        float sphericalDirectionAmount, float randomPositionAmount) {
        this(shape, rotation, scale, position, enable, alignToDirection, randomDirectionAmount,
                sphericalDirectionAmount, randomPositionAmount, ShapeTexture.NONE);
    }

    public ShapeSetting(EmitterShape shape, NumberFunction3 rotation, NumberFunction3 scale, NumberFunction3 position) {
        this(shape, rotation, scale, position, true, false, 0f, 0f, 0f, ShapeTexture.NONE);
    }

    private static float clamp01(float v) {
        return Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
    }

    private static Vec3 randomUnitSphere(Random random) {
        double cosTheta = 2.0 * random.nextDouble() - 1.0;
        double sinTheta = Math.sqrt(Math.max(0.0, 1.0 - cosTheta * cosTheta));
        double phi = random.nextDouble() * Math.PI * 2;
        return new Vec3((float) (sinTheta * Math.cos(phi)), (float) cosTheta, (float) (sinTheta * Math.sin(phi)));
    }

    private static void blendDirection(Vec3 dir, float tx, float ty, float tz, float amount) {
        float len = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (!(len > 1e-6f)) {
            return;
        }
        float ux = tx / len, uy = ty / len, uz = tz / len;
        if (dir.lengthSquared() <= 1e-12f) {
            dir.set(ux, uy, uz);
            return;
        }
        float nx = dir.x * (1f - amount) + ux * amount;
        float ny = dir.y * (1f - amount) + uy * amount;
        float nz = dir.z * (1f - amount) + uz * amount;
        float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nLen > 1e-6f) {
            dir.set(nx / nLen, ny / nLen, nz / nLen);
        }
    }

    public ShapeSetting withTransform(NumberFunction3 rotation, NumberFunction3 scale, NumberFunction3 position) {
        return new ShapeSetting(shape, rotation != null ? rotation : this.rotation, scale != null ? scale : this.scale,
                position != null ? position : this.position, enable, alignToDirection, randomDirectionAmount,
                sphericalDirectionAmount, randomPositionAmount, texture);
    }

    public void sample(Random random, EmissionContext context, MemRandom emitterMem, ObjMesh mesh, Vec3 outPos,
                       Vec3 outVel) {
        sample(random, context, emitterMem, mesh, outPos, outVel, new Result());
    }

    public void sample(Random random, EmissionContext context, MemRandom emitterMem, ObjMesh mesh, Vec3 outPos,
                       Vec3 outVel, Result result) {
        sample(random, context, emitterMem, mesh, null, outPos, outVel, result);
    }

    // image: the pixels of the texture mask, or null (no mask, or its file can't be read)
    public void sample(Random random, EmissionContext context, MemRandom emitterMem, ObjMesh mesh, ShapeImage image,
                       Vec3 outPos, Vec3 outVel, Result result) {
        result.reset();
        if (!enable) {
            outPos.set(0, 0, 0);
            // along the axis Photon's cone points, as Unity's disabled shape follows its cone's +Z
            outVel.set(0, 0.05f, 0);
            return;
        }
        Vec3 rot = rotation.get(context.emitterT(), emitterMem.of("shape-rotation"));
        Vec3 scl = scale.get(context.emitterT(), emitterMem.of("shape-scale"));
        Vec3 pos = position.get(context.emitterT(), emitterMem.of("shape-position"));

        ShapeUv uv = image != null && texture.active() ? new ShapeUv(texture.channel()) : null;
        shape.sample(random, scl, context, mesh, outPos, outVel, uv);
        if (uv != null && uv.hasUv) {
            Integer tint = texture.evaluate(image, uv.u, uv.v, uv.wrap);
            if (tint == null) {
                // cancelled before the scatter and direction draws, as in Photon
                result.removed = true;
                return;
            }
            result.tintArgb = tint;
        }

        outPos.rotateYXYDegrees(rot).add(pos);
        outVel.rotateYXYDegrees(rot);

        if (randomPositionAmount > 0f && Float.isFinite(randomPositionAmount)) {
            float radius = (float) (Math.cbrt(random.nextDouble()) * randomPositionAmount);
            Vec3 offset = randomUnitSphere(random).mul(radius);
            outPos.add(offset);
        }

        float randDir = clamp01(randomDirectionAmount);
        float sphDir = clamp01(sphericalDirectionAmount);
        if (randDir > 0f || sphDir > 0f) {
            float speed = outVel.length();
            Vec3 dir = speed > 1e-6f ? new Vec3(outVel).mul(1f / speed) : new Vec3();
            // a shape that gives no speed (Dot) gets unit speed in step with the amount, not all at once
            float outSpeed = speed > 1e-6f ? speed : 0.05f * Math.max(randDir, sphDir);
            if (randDir > 0f) {
                Vec3 unit = randomUnitSphere(random);
                blendDirection(dir, unit.x, unit.y, unit.z, randDir);
            }
            if (sphDir > 0f) {
                blendDirection(dir, outPos.x - pos.x, outPos.y - pos.y, outPos.z - pos.z, sphDir);
            }
            if (dir.lengthSquared() > 1e-12f) {
                outVel.set(dir).mul(outSpeed);
            }
        }

        if (alignToDirection && outVel.lengthSquared() > 1e-12f) {
            result.alignDirection = new Vec3(outVel).normalize();
        }
    }

    public ModelSource meshSourceIfAny() {
        return shape.meshSourceIfAny();
    }

    /**
     * What sampling a particle's spawn adds besides the position and velocity.
     */
    public static final class Result {
        /**
         * Unit launch direction (emitter-local, before start speed) when alignToDirection applies, else null.
         */
        public Vec3 alignDirection;
        /**
         * The texture mask cancelled this particle: it never spawns (and draws nothing more).
         */
        public boolean removed;
        /**
         * ARGB the particle's start colour is multiplied by (the mask's pixel); opaque white leaves it alone.
         */
        public int tintArgb = 0xFFFFFFFF;

        void reset() {
            alignDirection = null;
            removed = false;
            tintArgb = 0xFFFFFFFF;
        }
    }
}
