package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.common.render.ground.GroundExtent;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingDirection;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingMode;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.RenderMode;

import java.awt.*;

public record NeoParticleItem(Vec3 position, Vec3 velocity, Vec3 size, Vec3 rotationRad, int color, int blockLight,
                              int skyLight, UvRect uv, IMaterial material, BlendMode blendMode,
                              RenderMode renderMode, FacingMode facingMode,
                              float velocityScale, float lengthScale, FacingDirection facingDirection,
                              Vec3 spaceScale, Quat spaceRotation, boolean cull, RenderSettings renderSettings,
                              float depthKey, Quat outerSpin, Vec3 pivot, float maxParticleSize,
                              boolean freeformStretching, boolean rotateWithStretchDirection,
                              boolean legacyStretch, Quat emitterRotation,
                              float cameraVelocityScale) implements RenderItem {
    // Without Camera Velocity Scale (the stretch ignores the camera's own movement)
    public NeoParticleItem(Vec3 position, Vec3 velocity, Vec3 size, Vec3 rotationRad, int color, int blockLight,
                           int skyLight, UvRect uv, IMaterial material, BlendMode blendMode,
                           RenderMode renderMode, FacingMode facingMode,
                           float velocityScale, float lengthScale, FacingDirection facingDirection,
                           Vec3 spaceScale, Quat spaceRotation, boolean cull, RenderSettings renderSettings,
                           float depthKey, Quat outerSpin, Vec3 pivot, float maxParticleSize,
                           boolean freeformStretching, boolean rotateWithStretchDirection,
                           boolean legacyStretch, Quat emitterRotation) {
        this(position, velocity, size, rotationRad, color, blockLight, skyLight, uv, material, blendMode, renderMode,
                facingMode, velocityScale, lengthScale, facingDirection, spaceScale, spaceRotation, cull,
                renderSettings, depthKey, outerSpin, pivot, maxParticleSize, freeformStretching,
                rotateWithStretchDirection, legacyStretch, emitterRotation, 0f);
    }

    private static Vec3 corner(Vec3 center, Vec3 ax, Vec3 ay, float cx, float cy) {
        return new Vec3(center.x + cx * ax.x + cy * ay.x, center.y + cx * ax.y + cy * ay.y,
                center.z + cx * ax.z + cy * ay.z);
    }

    // Photon: the camera's own movement (blocks/second) times the scale is taken off the velocity the particle
    // stretches along. Zero scale or a still camera leave the velocity as it is.
    Vec3 stretchVelocity(PreviewCamera camera, float perSecond) {
        Vec3 v = new Vec3(velocity).mul(perSecond);
        Vec3 cam = camera.velocity();
        if (cameraVelocityScale != 0f && Float.isFinite(cameraVelocityScale) && cam != null) {
            v.sub(new Vec3(cam).mul(cameraVelocityScale));
        }
        if (!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z)) {
            v.set(0, 0, 0);
        }
        return v;
    }

    @Override
    public String passKind() {
        return "particle";
    }

    @Override
    public void measure(GroundExtent extent) {
        if ((color >>> 24) == 0) {
            return;
        }
        float radius = 0f;
        if (size != null) {
            float sx = Math.abs(size.x);
            float sy = Math.abs(size.y);
            float scale = 1f;
            if (spaceScale != null) {
                scale = Math.max(Math.abs(spaceScale.x), Math.max(Math.abs(spaceScale.y), Math.abs(spaceScale.z)));
            }
            float reachX = sx;
            if (renderMode == RenderMode.STRETCHED_BILLBOARD && velocity != null) {
                if (legacyStretch) {
                    float stretch = Math.max(1f, lengthScale + velocity.length() * velocityScale);
                    reachX = sx * stretch * 2f;
                } else {
                    // Unity stretch: the quad trails the particle by its length (size Y * lengthScale + speed * velocityScale)
                    float length = Math.abs(2f * sy * lengthScale + velocity.length() * 20f * velocityScale);
                    reachX = Math.max(length, 2f * sx);
                }
            }
            radius = (float) Math.sqrt(reachX * reachX + sy * sy) * scale;
        }
        extent.includeAround(position, radius);
    }

    @Override
    public boolean drawsThroughRenderer() {
        return true;
    }

    @Override
    public void draw(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera) {
        NeoParticleItem p = this;
        Vec3 center = new Vec3(p.position());
        float sizeX = p.size().x;
        float sizeY = p.size().y;
        Vec3 spaceScale = p.spaceScale();
        Quat quaternion;
        if (p.renderMode() == RenderMode.STRETCHED_BILLBOARD && !p.legacyStretch()) {
            drawUnityStretch(renderer, width, camera);
            return;
        }
        if (p.renderMode() == RenderMode.STRETCHED_BILLBOARD) {
            // the stretched quad of pre-2.2.12 files, unchanged: size X stretched along the velocity (blocks per tick)
            // (blocks per tick: the camera's blocks per second come down by 20)
            Vec3 vel = new Vec3(p.velocity());
            if (cameraVelocityScale != 0f && Float.isFinite(cameraVelocityScale)) {
                vel.sub(new Vec3(camera.velocity()).mul(cameraVelocityScale / 20f));
                if (!Float.isFinite(vel.x) || !Float.isFinite(vel.y) || !Float.isFinite(vel.z)) {
                    vel.set(0, 0, 0);
                }
            }
            float speed = vel.length();
            Vec3 right = speed > 1e-5f ? new Vec3(vel).mul(1f / speed) : new Vec3(1, 0, 0);
            Vec3 dirToCam = new Vec3(camera.position()).sub(center);
            dirToCam = dirToCam.lengthSquared() > 1e-5f ? dirToCam.normalize() : new Vec3(0, 0, 1);
            Vec3 up = Vec3.cross(dirToCam, right);
            if (up.lengthSquared() < 1e-5f) {
                up = Math.abs(right.y) > 0.99f
                        ? Vec3.cross(new Vec3(0, 0, 1), right).normalize()
                        : Vec3.cross(new Vec3(0, 1, 0), right).normalize();
            } else {
                up.normalize();
            }
            Vec3 forward = Vec3.cross(right, up).normalize();
            quaternion = Quat.fromBasis(right, up, forward);
            float stretch = p.lengthScale() + speed * p.velocityScale();
            float stretchedSizeX = sizeX * stretch;
            float offsetAmount = (stretchedSizeX - sizeX) * spaceScale.x;
            center.sub(new Vec3(right).mul(offsetAmount));
            sizeX = stretchedSizeX;
            // Max Particle Size caps the width (size Y) only
            sizeY *= widthCapRatio(quaternion, 0, 1, 2 * sizeY, center, spaceScale, width, camera);
            center.add(pivotOffset(quaternion, sizeX, sizeY, -1f, spaceScale));
        } else {
            quaternion = NeoFacing.baseOrientation(camera, p);
            if (!p.rotationRad().isZero()) {
                quaternion = quaternion.multiply(Quat.euler(p.rotationRad()));
            }
            if (p.outerSpin() != null && (p.renderMode() == RenderMode.HORIZONTAL || p.renderMode() == RenderMode.VERTICAL)) {
                quaternion = p.outerSpin().multiply(quaternion);
            }
            // Max Particle Size shrinks the whole quad, before the pivot measures it
            float ratio = widthCapRatio(quaternion, 1, 0, 2 * sizeX, center, spaceScale, width, camera);
            sizeX *= ratio;
            sizeY *= ratio;
            center.add(pivotOffset(quaternion, sizeX, sizeY, facesCamera() ? -1f : 1f, spaceScale));
        }
        if (sizeX == 0f || sizeY == 0f) {
            return;
        }
        if (p.cull()) {
            Vec3 normal = quaternion.rotate(new Vec3(0, 0, 1));
            if (sizeX * sizeY < 0f) {
                normal.mul(-1f);
            }
            if (normal.dot(new Vec3(camera.position()).sub(center)) <= 0f) {
                return;
            }
        }

        Vec3 bottomRight = NeoFacing.quadCorner(quaternion, sizeX, -sizeY, spaceScale, center);
        Vec3 topRight = NeoFacing.quadCorner(quaternion, sizeX, sizeY, spaceScale, center);
        Vec3 topLeft = NeoFacing.quadCorner(quaternion, -sizeX, sizeY, spaceScale, center);
        Vec3 bottomLeft = NeoFacing.quadCorner(quaternion, -sizeX, -sizeY, spaceScale, center);
        emit(renderer, topLeft, topRight, bottomRight, bottomLeft, false);
    }

    // Unity's stretched billboard: speed in blocks/second, size Y stretched, the particle at the head, and the
    // texture running from the head backwards. The camera's own movement is taken off the velocity by Camera Velocity Scale.
    private void drawUnityStretch(Java2DFxRenderer renderer, int width, PreviewCamera camera) {
        Vec3 rel = new Vec3(position).sub(camera.position());
        float m00 = 2f * camera.focalLength() / Math.max(1, width);
        Vec3 velocity = stretchVelocity(camera, 20f);
        NeoStretchGeometry.Quad q = NeoStretchGeometry.unity(rel, camera.forward(), camera.up(), m00, velocity,
                2f * size.x, 2f * size.y, spaceScale, rotationRad.z, lengthScale, velocityScale, maxParticleSize,
                freeformStretching, rotateWithStretchDirection, pivot);
        if (q.degenerate()) {
            return;
        }
        Vec3 center = new Vec3(position).add(q.center());
        Vec3 ax = q.axisX();
        Vec3 ay = q.axisY();
        if (cull) {
            Vec3 normal = Vec3.cross(ax, ay);
            if (normal.lengthSquared() > 1e-20f) {
                normal.normalize();
            } else {
                normal.set(0, 0, 1);
            }
            if (normal.dot(new Vec3(camera.position()).sub(center)) <= 0f) {
                return;
            }
        }
        // corner (cx, cy) = centre + cx * X + cy * Y, with the same corner/uv pairing as the ordinary quad
        Vec3 topLeft = corner(center, ax, ay, -1, 1);
        Vec3 topRight = corner(center, ax, ay, 1, 1);
        Vec3 bottomRight = corner(center, ax, ay, 1, -1);
        Vec3 bottomLeft = corner(center, ax, ay, -1, -1);
        emit(renderer, topLeft, topRight, bottomRight, bottomLeft, true);
    }

    private void emit(Java2DFxRenderer renderer, Vec3 topLeft, Vec3 topRight, Vec3 bottomRight, Vec3 bottomLeft,
                      boolean flipU) {
        TintedTexture tinted = renderer.tintedTexture(material(), color(), blockLight(), skyLight(), position());
        UvRect uv = uv();
        float u0 = flipU ? uv.u1() : uv.u0();
        float u1 = flipU ? uv.u0() : uv.u1();
        renderer.drawWorldTriangle(tinted, topLeft, u0, uv.v0(), topRight, u1, uv.v0(), bottomLeft, u0,
                uv.v1(), blendMode());
        renderer.drawWorldTriangle(tinted, topRight, u1, uv.v0(), bottomRight, u1, uv.v1(), bottomLeft,
                u0, uv.v1(), blendMode());
    }

    // min(1, cap / width) for Max Particle Size: a fraction of the viewport width at the particle's depth, with the width
    // measured along the quad's local axis (ax, ay) after the space scale. 0 = no limit (what older files are stamped with).
    private float widthCapRatio(Quat quaternion, float ax, float ay, float size, Vec3 at, Vec3 spaceScale, int width,
                                PreviewCamera camera) {
        float max = maxParticleSize;
        if (!(max > 0f) || !Float.isFinite(max)) {
            return 1f;
        }
        float depth = Math.abs(camera.depthOf(at));
        float viewportWidth = depth * Math.max(1, width) / camera.focalLength();
        float absWidth = Math.abs(size) * quaternion.rotate(new Vec3(ax, ay, 0)).mul(spaceScale).length();
        float cap = viewportWidth * max;
        return absWidth > cap && absWidth > 0f ? cap / absWidth : 1f;
    }

    // Unity's pivot, in sizes: x and y along the quad's own axes, z along its local +Z and measured by the width. A
    // camera-facing quad's +Z points at the eye while Unity's points along the view, so those pass zSign = -1.
    private Vec3 pivotOffset(Quat quaternion, float sizeX, float sizeY, float zSign, Vec3 spaceScale) {
        if (pivot == null || (pivot.x == 0f && pivot.y == 0f && pivot.z == 0f)) {
            return new Vec3();
        }
        return quaternion.rotate(new Vec3(pivot.x * sizeX * 2f, pivot.y * sizeY * 2f, zSign * pivot.z * sizeX * 2f))
                .mul(spaceScale);
    }

    // Whether the quad's local +Z points back at the eye, as every camera-facing alignment's does.
    private boolean facesCamera() {
        if (renderMode == RenderMode.VERTICAL_BILLBOARD) {
            return true;
        }
        if (renderMode != RenderMode.BILLBOARD) {
            return false;
        }
        return switch (facingMode) {
            case DEFAULT, FACING_CAMERA, ROTATE_Y, LOOKAT_XYZ, LOOKAT_Y, LOOKAT_DIRECTION -> true;
            default -> false;
        };
    }
}
