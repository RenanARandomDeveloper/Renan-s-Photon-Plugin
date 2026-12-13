package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.common.render.ground.GroundExtent;
import net.renan.photonplugin.viewer.neo.model.object.ColliderConfig;

import java.awt.*;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.List;

public record NeoColliderGizmoItem(Mat4 localToWorld, ColliderConfig.Shape shape, Vec3 size, float radius,
                                   float height, ColliderConfig.Axis direction,
                                   boolean trigger, float depthKey) implements RenderItem {
    private static final int RING_SEGMENTS = 24;
    private static final int SOLID = 0x57e389;
    private static final int TRIGGER = 0x4fe8ff;
    private static final int[][] BOX_EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    private static Vec3 ring(Vec3 center, float r, int axis, double angle) {
        float c = r * (float) Math.cos(angle);
        float s = r * (float) Math.sin(angle);
        return switch (axis) {
            case 0 -> new Vec3(center.x, center.y + s, center.z + c);
            case 1 -> new Vec3(center.x + c, center.y, center.z + s);
            default -> new Vec3(center.x + c, center.y + s, center.z);
        };
    }

    private static Vec3 around(Vec3 c, Vec3 p, Vec3 q, float r, double angle) {
        return around(c, p, q, r, angle, 1);
    }

    private static Vec3 around(Vec3 c, Vec3 p, Vec3 q, float r, double angle, int qSign) {
        float cos = r * (float) Math.cos(angle), sin = r * (float) Math.sin(angle) * qSign;
        return new Vec3(c).add(new Vec3(p).mul(cos)).add(new Vec3(q).mul(sin));
    }

    @Override
    public RenderSettings renderSettings() {
        return RenderSettings.DEFAULT;
    }

    @Override
    public String passKind() {
        return "gizmo";
    }

    @Override
    public boolean overlay() {
        return true;
    }

    @Override
    public void measure(GroundExtent extent) {
        extent.include(localToWorld.transformPosition(new Vec3()));
        if (shape == ColliderConfig.Shape.BOX || shape == ColliderConfig.Shape.CAPSULE) {
            for (Vec3[] line : lines()) {
                extent.include(line[0]);
            }
        }
    }

    @Override
    public void draw(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera) {
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.8f));
        g2.setColor(new Color(trigger ? TRIGGER : SOLID));
        g2.setStroke(new BasicStroke(1.4f));
        for (Vec3[] line : lines()) {
            PreviewCamera.Projected a = camera.project(line[0], width, height);
            PreviewCamera.Projected b = camera.project(line[1], width, height);
            if (a != null && b != null) {
                g2.draw(new Line2D.Float(a.x(), a.y(), b.x(), b.y()));
            }
        }
        g2.setComposite(AlphaComposite.SrcOver);
    }

    private Vec3[][] lines() {
        return switch (shape) {
            case PLANE -> planeLines();
            case BOX -> boxLines();
            case SPHERE -> sphereLines();
            case CAPSULE -> capsuleLines();
        };
    }

    // The capsule the collision uses: round around its axis under a non-uniform scale (radius from the larger of the
    // other two axes), length from the axis' own scale, `height` counting both caps
    private Vec3[][] capsuleLines() {
        Vec3 center = localToWorld.transformPosition(new Vec3());
        Vec3 x = localToWorld.transformDirection(new Vec3(1, 0, 0));
        Vec3 y = localToWorld.transformDirection(new Vec3(0, 1, 0));
        Vec3 z = localToWorld.transformDirection(new Vec3(0, 0, 1));
        Vec3 axisVec = switch (direction) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
        float perpScale = switch (direction) {
            case X -> Math.max(y.length(), z.length());
            case Y -> Math.max(x.length(), z.length());
            case Z -> Math.max(x.length(), y.length());
        };
        float r = radius * perpScale;
        float half = Math.max(0f, height * 0.5f * axisVec.length() - r);
        if (!(r > 0) || axisVec.length() < 1e-9f) {
            return new Vec3[0][];
        }
        Vec3 a = new Vec3(axisVec).mul(1f / axisVec.length());
        Vec3 helper = Math.abs(a.y) < 0.9f ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 u = new Vec3(a).cross(helper);
        u.mul(1f / u.length());
        Vec3 v = new Vec3(a).cross(u);
        List<Vec3[]> lines = new ArrayList<>();
        for (int end = -1; end <= 1; end += 2) {
            Vec3 tip = new Vec3(center).add(new Vec3(a).mul(half * end));
            for (int i = 0; i < RING_SEGMENTS; i++) {
                double t0 = Math.PI * 2 * i / RING_SEGMENTS, t1 = Math.PI * 2 * (i + 1) / RING_SEGMENTS;
                lines.add(new Vec3[]{around(tip, u, v, r, t0), around(tip, u, v, r, t1)});
            }
            // the cap: a half circle in each of the two planes through the axis
            for (Vec3 side : new Vec3[]{u, v}) {
                for (int i = 0; i < RING_SEGMENTS / 2; i++) {
                    double t0 = Math.PI * i / (RING_SEGMENTS / 2), t1 = Math.PI * (i + 1) / (RING_SEGMENTS / 2);
                    lines.add(new Vec3[]{around(tip, side, a, r, t0, end), around(tip, side, a, r, t1, end)});
                }
            }
        }
        for (Vec3 side : new Vec3[]{u, v}) {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 off = new Vec3(side).mul(r * sign);
                lines.add(new Vec3[]{new Vec3(center).add(new Vec3(a).mul(-half)).add(off),
                        new Vec3(center).add(new Vec3(a).mul(half)).add(off)});
            }
        }
        return lines.toArray(new Vec3[0][]);
    }

    private Vec3[][] planeLines() {
        Vec3[][] lines = new Vec3[13][];
        int n = 0;
        for (int i = -2; i <= 2; i++) {
            float offset = i * 0.5f;
            lines[n++] = world(new Vec3(-1, 0, offset), new Vec3(1, 0, offset));
            lines[n++] = world(new Vec3(offset, 0, -1), new Vec3(offset, 0, 1));
        }
        lines[n++] = world(new Vec3(), new Vec3(0, 0.75f, 0));
        lines[n++] = world(new Vec3(0, 0.75f, 0), new Vec3(0.12f, 0.6f, 0));
        lines[n] = world(new Vec3(0, 0.75f, 0), new Vec3(-0.12f, 0.6f, 0));
        return lines;
    }

    private Vec3[][] boxLines() {
        float x = size.x / 2, y = size.y / 2, z = size.z / 2;
        Vec3[] c = {new Vec3(-x, -y, -z), new Vec3(x, -y, -z), new Vec3(x, -y, z), new Vec3(-x, -y, z),
                new Vec3(-x, y, -z), new Vec3(x, y, -z), new Vec3(x, y, z), new Vec3(-x, y, z)};
        Vec3[][] lines = new Vec3[BOX_EDGES.length][];
        for (int i = 0; i < BOX_EDGES.length; i++) {
            lines[i] = world(c[BOX_EDGES[i][0]], c[BOX_EDGES[i][1]]);
        }
        return lines;
    }

    private Vec3[][] sphereLines() {
        Vec3 center = localToWorld.transformPosition(new Vec3());
        float scale = Math.max(localToWorld.transformDirection(new Vec3(1, 0, 0)).length(),
                Math.max(localToWorld.transformDirection(new Vec3(0, 1, 0)).length(),
                        localToWorld.transformDirection(new Vec3(0, 0, 1)).length()));
        float r = radius * scale;
        Vec3[][] lines = new Vec3[3 * RING_SEGMENTS][];
        int n = 0;
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 0; i < RING_SEGMENTS; i++) {
                lines[n++] = new Vec3[]{ring(center, r, axis, Math.PI * 2 * i / RING_SEGMENTS),
                        ring(center, r, axis, Math.PI * 2 * (i + 1) / RING_SEGMENTS)};
            }
        }
        return lines;
    }

    private Vec3[] world(Vec3 a, Vec3 b) {
        return new Vec3[]{localToWorld.transformPosition(a), localToWorld.transformPosition(b)};
    }
}
