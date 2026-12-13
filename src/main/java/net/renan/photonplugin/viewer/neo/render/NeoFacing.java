package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingDirection;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingMode;

// The orientation of a particle quad for each facing mode of Photon's renderer (camera facing, velocity, look-at,
// direction, emitter transform). The quad lies in the XY plane, and the rotation turns it.
final class NeoFacing {
    private NeoFacing() {
    }

    static Vec3 quadCorner(Quat quaternion, float x, float y, Vec3 spaceScale, Vec3 center) {
        Vec3 v = quaternion.rotate(new Vec3(x, y, 0f));
        return v.mul(spaceScale).add(center);
    }

    static Quat cameraRotation(PreviewCamera camera) {
        Vec3 right = new Vec3(camera.right()).normalize();
        Vec3 up = new Vec3(camera.up()).normalize();
        Vec3 back = Vec3.cross(right, up).normalize();
        return Quat.fromBasis(right, up, back);
    }

    static Quat facingQuat(PreviewCamera camera, Vec3 particlePos, Vec3 velocity,
                           FacingMode mode,
                           FacingDirection facingDirection, Quat spaceRotation) {
        final float minThreshold = 0.0001f;
        Vec3 cameraPos = camera.position();
        switch (mode) {
            case FACING_CAMERA:
                return lookAtWithUp(particlePos, cameraPos, camera.up());
            case WORLD:
                return Quat.identity();
            case VELOCITY:
                return velocityFacing(velocity);
            case ROTATE_Y:
                return Quat.rotationY(camera.yawRadians());
            case LOOKAT_XYZ:
                return lookAtXYZ(particlePos, cameraPos);
            case LOOKAT_Y: {
                float dx = cameraPos.x - particlePos.x;
                float dz = cameraPos.z - particlePos.z;
                if (dx * dx + dz * dz < minThreshold) {
                    return Quat.identity();
                }
                return Quat.rotationY((float) Math.atan2(dx, dz));
            }
            case LOOKAT_DIRECTION: {
                Vec3 toCamera = new Vec3(cameraPos).sub(particlePos);
                if (toCamera.lengthSquared() < minThreshold) {
                    return Quat.identity();
                }
                Vec3 dir = normalizeDirection(resolveDirection(facingDirection, velocity, spaceRotation), false);
                if (dir.lengthSquared() < minThreshold) {
                    return lookAtXYZ(particlePos, cameraPos);
                }
                Quat axisRotation = Quat.rotationTo(new Vec3(1, 0, 0), dir);
                Vec3 inAxisSpace = axisRotation.conjugate().rotate(new Vec3(cameraPos).sub(particlePos));
                float xRotation = (float) Math.atan2(-inAxisSpace.y, inAxisSpace.z);
                return axisRotation.multiply(Quat.rotationX(xRotation));
            }
            case DIRECTION_X: {
                Vec3 dir = normalizeDirection(resolveDirection(facingDirection, velocity, spaceRotation), true);
                if (dir.lengthSquared() < minThreshold) {
                    return Quat.identity();
                }
                float y = (float) Math.atan2(dir.x, dir.z);
                float z = (float) Math.atan2(dir.y, Math.sqrt(dir.x * dir.x + dir.z * dir.z));
                return Quat.rotationYXZ(y - (float) Math.PI / 2, 0, z);
            }
            case DIRECTION_Y: {
                Vec3 dir = normalizeDirection(resolveDirection(facingDirection, velocity, spaceRotation), true);
                if (dir.lengthSquared() < minThreshold) {
                    return Quat.identity();
                }
                float y = (float) Math.atan2(dir.x, dir.z);
                float x = (float) Math.atan2(dir.y, Math.sqrt(dir.x * dir.x + dir.z * dir.z));
                return Quat.rotationYXZ(y - (float) Math.PI, x - (float) Math.PI / 2, 0);
            }
            case DIRECTION_Z: {
                Vec3 dir = normalizeDirection(resolveDirection(facingDirection, velocity, spaceRotation), true);
                if (dir.lengthSquared() < minThreshold) {
                    return Quat.identity();
                }
                float y = (float) Math.atan2(dir.x, dir.z);
                float x = (float) Math.atan2(dir.y, Math.sqrt(dir.x * dir.x + dir.z * dir.z));
                return Quat.rotationYXZ(y, -x, 0);
            }
            case EMITTER_TRANSFORM_XZ:
                return spaceRotation.copy().multiply(Quat.rotationX(-(float) Math.PI / 2));
            case EMITTER_TRANSFORM_YZ:
                return spaceRotation.copy().multiply(Quat.rotationY((float) Math.PI / 2));
            case EMITTER_TRANSFORM_XY:
                return spaceRotation.copy();
            case DEFAULT:
            default:
                return cameraRotation(camera);
        }
    }

    static Quat lookAtXYZ(Vec3 particlePos, Vec3 cameraPos) {
        Vec3 toCamera = new Vec3(cameraPos).sub(particlePos);
        if (toCamera.lengthSquared() < 0.0001f) {
            return Quat.identity();
        }

        Vec3 z = toCamera.normalize();
        Vec3 x = Vec3.cross(new Vec3(0, 1, 0), z);
        if (x.lengthSquared() < 1e-12f) {
            x.set(1, 0, 0);
        }
        x.normalize();
        Vec3 y = Vec3.cross(z, x).normalize();
        return Quat.fromBasis(x, y, z);
    }

    // Photon's FACING_CAMERA: look at the eye from the particle, rolled to the camera's up (world up / X when parallel).
    static Quat lookAtWithUp(Vec3 particlePos, Vec3 cameraPos, Vec3 cameraUp) {
        Vec3 z = new Vec3(cameraPos).sub(particlePos);
        if (z.lengthSquared() < 0.0001f) {
            return Quat.identity();
        }
        Vec3 up = cameraUp.lengthSquared() >= 0.0001f ? new Vec3(cameraUp).normalize() : new Vec3(0, 1, 0);
        z.normalize();
        if (Math.abs(z.dot(up)) > 0.999f) {
            up = Math.abs(z.y) < 0.9f ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        }
        Vec3 x = Vec3.cross(up, z).normalize();
        Vec3 y = Vec3.cross(z, x).normalize();
        return Quat.fromBasis(x, y, z);
    }

    // Photon's VELOCITY facing: yaw/pitch of the real velocity, no roll; identity at rest.
    static Quat velocityFacing(Vec3 velocity) {
        float lengthSq = velocity.lengthSquared();
        if (!(lengthSq >= 1e-12f) || !Float.isFinite(lengthSq)) {
            return Quat.identity();
        }
        float inv = (float) (1 / Math.sqrt(lengthSq));
        float x = velocity.x * inv;
        float y = velocity.y * inv;
        float z = velocity.z * inv;
        float horizontal = (float) Math.sqrt(x * x + z * z);
        float yaw = horizontal > 1e-6f ? (float) Math.atan2(x, z) : 0f;
        float pitch = (float) Math.atan2(y, horizontal);
        return Quat.rotationYXZ(yaw, -pitch, 0);
    }

    static Vec3 resolveDirection(FacingDirection fd, Vec3 velocity, Quat spaceRotation) {
        if (fd == null || fd.mode() == FacingDirection.Mode.DERIVE_FROM_VELOCITY) {
            float threshold = fd != null ? fd.minSpeedThreshold() : 0.01f;
            if (velocity.lengthSquared() > threshold * threshold) {
                return new Vec3(velocity);
            }
            return new Vec3(0, 0, 0);
        }
        return spaceRotation.rotate(new Vec3(fd.customDirection()));
    }

    // Only the DIRECTION_* modes apply the vertical adjustment: a direction straight up or down has no yaw, so it is
    // nudged to give the rotation a defined value.
    static Vec3 normalizeDirection(Vec3 direction, boolean applyDirectionModeVerticalHack) {
        Vec3 dir = new Vec3(direction);
        if (dir.lengthSquared() < 0.0001f) {
            return new Vec3(0, 0, 0);
        }
        dir.normalize();
        if (applyDirectionModeVerticalHack) {
            if (dir.x == 0 && dir.z == 0 && dir.y > 0) {
                dir.y = -1;
            } else if (dir.x == 0 && dir.z == 0 && dir.y < 0) {
                dir.y = 1;
                dir.z = -0.00001f;
            }
        }
        return dir;
    }

    // The orientation before the particle's own rotation: fixed for horizontal and vertical quads, and by the facing
    // mode for billboards (LOCAL uses the emitter's rotation).
    static Quat baseOrientation(PreviewCamera camera, NeoParticleItem p) {
        return switch (p.renderMode()) {
            case HORIZONTAL -> Quat.rotationX((float) Math.toRadians(-90));
            case VERTICAL -> Quat.identity();

            case VERTICAL_BILLBOARD -> Quat.rotationY(camera.yawRadians());
            case BILLBOARD -> p.facingMode() == FacingMode.LOCAL && p.emitterRotation() != null
                    ? p.emitterRotation().copy()
                    : facingQuat(camera, p.position(), p.velocity(), p.facingMode(), p.facingDirection(), p.spaceRotation());
            default -> Quat.identity();
        };
    }
}
