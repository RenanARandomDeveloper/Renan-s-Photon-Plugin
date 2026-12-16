package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.*;
import net.renan.photonplugin.viewer.common.render.ground.GroundForecast;
import net.renan.photonplugin.viewer.common.render.ground.GroundSampler;
import net.renan.photonplugin.viewer.common.render.texture.TextureCache;
import net.renan.photonplugin.viewer.common.render.texture.TintCache;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Decides what the frame shows (pass order, near-plane clipping, projection, texture placement, tint, ground grid and
// lighting) and hands the result to a Rasterizer, which turns it into pixels on the CPU or the GPU. Which rasterizer is
// used does not change what is drawn.
public final class Java2DFxRenderer {
    private static final Color BACKGROUND = new Color(0x2b2f36);
    private static final Color GRID_LINE = new Color(0x3d434d);
    private static final float MAX_REASONABLE_SCREEN_EXTENT = 20_000f;
    private static final float[] GROUND_CELL_SIZES = {1f, 2f, 5f, 10f, 20f, 50f, 100f, 200f, 500f, 1000f};
    private static final int GROUND_MAX_CELLS = 16;
    private static final float GROUND_MIN_HALF = 3f;
    private static final float GROUND_MAX_HALF = 10_000f;
    private static final float GROUND_MARGIN = 1.08f;
    // As many portals as the groups that have a mask; past this the extra groups open nothing (Photon allows 255 stencil
    // ids, the rasterizers keep a mark plane per portal)
    private static final int MAX_PORTALS = 8;
    private final TextureCache textures;
    private final TintCache tints = new TintCache();
    private final PreviewDiagnostics diagnostics;
    private final Rasterizer rasterizer;
    private final GroundSampler groundSampler = new GroundSampler();
    private int width;
    private int height;
    private PreviewCamera camera;
    private SceneLighting lighting;
    private GroundForecast groundForecast = GroundForecast.NONE;
    private float groundHintReach;
    private float groundSeenReach;
    private float groundHalf = GROUND_MIN_HALF;
    private float groundStep = GROUND_CELL_SIZES[0];

    public Java2DFxRenderer(TextureCache textures, PreviewDiagnostics diagnostics) {
        this(textures, diagnostics, new SoftRasterizer());
    }

    public Java2DFxRenderer(TextureCache textures, PreviewDiagnostics diagnostics, Rasterizer rasterizer) {
        this.textures = textures;
        this.diagnostics = diagnostics;
        this.rasterizer = rasterizer;
    }

    private static PassKey passKeyOf(RenderItem item) {
        RenderSettings rs = item.renderSettings();
        return new PassKey(rs.translucent(), rs.orderInLayer(), rs.vertexSorting(), item.passKind(), item.material(),
                item.blendMode());
    }

    private static boolean isReasonableExtent(PreviewCamera.Projected p0, PreviewCamera.Projected p1, PreviewCamera.Projected p2) {
        float minX = Math.min(p0.x(), Math.min(p1.x(), p2.x()));
        float maxX = Math.max(p0.x(), Math.max(p1.x(), p2.x()));
        float minY = Math.min(p0.y(), Math.min(p1.y(), p2.y()));
        float maxY = Math.max(p0.y(), Math.max(p1.y(), p2.y()));
        return (maxX - minX) < MAX_REASONABLE_SCREEN_EXTENT && (maxY - minY) < MAX_REASONABLE_SCREEN_EXTENT;
    }

    private static float vanillaLightCurve(int level) {
        float f = Math.max(0, Math.min(15, level)) / 15f;
        return f / (4f - 3f * f);
    }

    private static int compareDepthDescending(RenderItem a, RenderItem b) {
        return Float.compare(b.depthKey(), a.depthKey());
    }

    private static boolean isOffscreen(PreviewCamera.Projected p0, PreviewCamera.Projected p1, PreviewCamera.Projected p2,
                                       int width, int height) {
        return Math.max(p0.x(), Math.max(p1.x(), p2.x())) < -1f || Math.min(p0.x(), Math.min(p1.x(), p2.x())) > width + 1f
                || Math.max(p0.y(), Math.max(p1.y(), p2.y())) < -1f || Math.min(p0.y(), Math.min(p1.y(), p2.y())) > height + 1f;
    }

    private static RenderSettings.Portal portalOf(RenderItem item) {
        RenderSettings settings = item.renderSettings();
        return settings == null ? null : settings.portal();
    }

    private void drawGroundLine(Graphics2D g2, Vec3 a, Vec3 b, Vec3 eye, Vec3 forward) {
        float da = new Vec3(a).sub(eye).dot(forward);
        float db = new Vec3(b).sub(eye).dot(forward);
        float near = PreviewCamera.NEAR_PLANE * 2f;
        if (da < near && db < near) {
            return;
        }
        Vec3 from = a;
        Vec3 to = b;
        if (da < near) {
            float t = (near - da) / (db - da);
            from = new Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
        } else if (db < near) {
            float t = (near - da) / (db - da);
            to = new Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
        }
        PreviewCamera.Projected p1 = camera.project(from, width, height);
        PreviewCamera.Projected p2 = camera.project(to, width, height);
        if (p1 != null && p2 != null) {
            g2.drawLine(Math.round(p1.x()), Math.round(p1.y()), Math.round(p2.x()), Math.round(p2.y()));
        }
    }

    public void setLighting(SceneLighting lighting) {
        this.lighting = lighting != null && !lighting.isEmpty() ? lighting : null;
    }

    public void renderItems(Graphics2D out, int width, int height, List<RenderItem> raw, PreviewCamera camera) {
        this.width = width;
        this.height = height;
        this.camera = camera;
        try {
            renderFrame(rasterizer.begin(width, height), raw);
            rasterizer.present(out);
        } finally {
            lighting = null;
            this.camera = null;
        }
    }

    // Order of a frame: backdrop, ground grid and light glow on the ground; normal items by pass; haze on top; and last
    // the gizmos (overlay items), from farthest to nearest.
    // A frame is drawn in this order: ground and its light glow, the effect (portals first), haze, and the gizmos on
    // top.
    private void renderFrame(Graphics2D backdrop, List<RenderItem> raw) {
        backdrop.setColor(BACKGROUND);
        backdrop.fillRect(0, 0, width, height);
        adaptGround(raw);
        drawGroundGrid(backdrop);
        if (lighting != null && lighting.hasLights()) {
            SceneLighting.Glow ground = lighting.ground(width, height, camera, BACKGROUND.getRGB());
            if (ground != null) {
                rasterizer.add(ground);
            }
        }

        List<RenderItem> gizmos = new ArrayList<>();
        List<RenderItem> drawable = new ArrayList<>();
        for (RenderItem item : raw) {
            if (item.overlay()) {
                gizmos.add(item);
            } else {
                drawable.add(item);
            }
        }

        List<RenderItem> ordered = orderForRendering(drawable);
        boolean portals = rasterizer.drawsPortals() && ordered.stream().anyMatch(item -> portalOf(item) != null);
        if (portals) {
            drawPortals(ordered);
        }
        for (RenderItem item : ordered) {
            RenderSettings.Portal portal = portalOf(item);
            if (portals && portal != null && portal.role() != RenderSettings.Portal.Role.MASK) {
                continue; // drawn by drawPortals (a hidden mask never draws itself)
            }
            drawItem(item);
        }

        if (lighting != null) {
            SceneLighting.Haze haze = lighting.haze(width, height, camera);
            if (haze != null) {
                rasterizer.haze(haze);
            }
        }

        gizmos.sort(Java2DFxRenderer::compareDepthDescending);
        for (RenderItem gizmo : gizmos) {
            gizmo.draw(this, rasterizer.overlay(), width, height, camera);
        }
    }

    private void drawItem(RenderItem item) {
        switch (item) {
            case RenderItem.RibbonSegmentItem r -> drawRibbonSegment(r);
            case RenderItem.MeshTriangleItem t -> drawMeshTriangle(t);
            case RenderItem.QuadItem q -> drawQuad(q);
            default -> item.draw(this, item.drawsThroughRenderer() ? null : rasterizer.overlay(), width, height,
                    camera);
        }
    }

    // Photon's renderPortals, before the frame's other items: each group's masks open its portal where the alpha they
    // draw is above their cutoff; then the contents that show around the portals (outside), then the ones that show
    // through them (inside). A MASK draws again with the other items, over what it opened.
    private void drawPortals(List<RenderItem> ordered) {
        Map<String, Integer> ids = new LinkedHashMap<>();
        List<List<RenderItem>> batches = new ArrayList<>();
        List<RenderSettings.Portal> batchPortals = new ArrayList<>();
        for (RenderItem item : ordered) {
            RenderSettings.Portal portal = portalOf(item);
            if (portal == null || !portal.role().isMask()) {
                continue;
            }
            int batch = -1;
            for (int i = 0; i < batches.size(); i++) {
                RenderSettings.Portal first = batchPortals.get(i);
                if (first.groupName().equals(portal.groupName()) && first.cutoff() == portal.cutoff()) {
                    batch = i;
                    break;
                }
            }
            if (batch < 0) {
                batches.add(new ArrayList<>());
                batchPortals.add(portal);
                batch = batches.size() - 1;
            }
            batches.get(batch).add(item);
        }
        for (int i = 0; i < batches.size(); i++) {
            RenderSettings.Portal first = batchPortals.get(i);
            Integer id = ids.get(first.groupName());
            if (id == null) {
                if (ids.size() >= MAX_PORTALS) {
                    continue;
                }
                ids.put(first.groupName(), id = ids.size() + 1);
            }
            rasterizer.beginPortalMask(id, Math.max(0f, first.cutoff()));
            try {
                for (RenderItem item : batches.get(i)) {
                    drawItem(item);
                }
            } finally {
                rasterizer.endPortalMask();
            }
        }
        drawPortalContents(ordered, ids, RenderSettings.Portal.Role.OUTSIDE);
        drawPortalContents(ordered, ids, RenderSettings.Portal.Role.INSIDE);
    }

    // The contents of one role, in order; a run of the same group draws inside one begin/end
    private void drawPortalContents(List<RenderItem> ordered, Map<String, Integer> ids,
                                    RenderSettings.Portal.Role role) {
        boolean inside = role == RenderSettings.Portal.Role.INSIDE;
        String open = null;
        for (RenderItem item : ordered) {
            RenderSettings.Portal portal = portalOf(item);
            if (portal == null || portal.role() != role) {
                continue;
            }
            Integer id = ids.get(portal.groupName());
            if (id == null && inside) {
                continue; // no portal of its group opened: nothing of it shows through
            }
            if (id == null) {
                if (open != null) {
                    rasterizer.endPortalContent();
                    open = null;
                }
                drawItem(item); // all of it is outside
                continue;
            }
            if (!portal.groupName().equals(open)) {
                if (open != null) {
                    rasterizer.endPortalContent();
                }
                rasterizer.beginPortalContent(id, inside);
                open = portal.groupName();
            }
            drawItem(item);
        }
        if (open != null) {
            rasterizer.endPortalContent();
        }
    }

    // Groups the items into draw buckets and orders them: see RenderOrder
    private List<RenderItem> orderForRendering(List<RenderItem> items) {
        return RenderOrder.order(items, camera == null ? null : camera.position());
    }

    private void drawMeshTriangle(RenderItem.MeshTriangleItem t) {
        Vec3 centroid = new Vec3(t.a()).add(t.b()).add(t.c()).mul(1f / 3f);
        TintedTexture tinted = tintedTexture(t.material(), t.color(), t.blockLight(), t.skyLight(), centroid);
        drawWorldTriangle(tinted, t.a(), t.ua(), t.va(), t.b(), t.ub(), t.vb(), t.c(), t.uc(), t.vc(), t.blendMode());
    }

    private void drawQuad(RenderItem.QuadItem q) {
        if (q.cull()) {
            Vec3 normal = Vec3.cross(new Vec3(q.v1()).sub(q.v0()), new Vec3(q.v2()).sub(q.v0()));
            if (normal.dot(new Vec3(camera.position()).sub(q.v0())) <= 0f) {
                return;
            }
        }
        Vec3 quadCenter = new Vec3(q.v0()).add(q.v1()).add(q.v2()).add(q.v3()).mul(0.25f);
        TintedTexture tinted = tintedTexture(q.material(), q.color(), q.blockLight(), q.skyLight(), quadCenter);
        UvRect uv = q.uv();

        drawWorldTriangle(tinted, q.v2(), uv.u0(), uv.v0(), q.v1(), uv.u1(), uv.v0(), q.v3(), uv.u0(), uv.v1(),
                q.blendMode());
        drawWorldTriangle(tinted, q.v1(), uv.u1(), uv.v0(), q.v0(), uv.u1(), uv.v1(), q.v3(), uv.u0(), uv.v1(),
                q.blendMode());
    }

    private void drawRibbonSegment(RenderItem.RibbonSegmentItem r) {
        Vec3 nA;
        Vec3 nB;
        if (r.bitangentA() != null && r.bitangentB() != null) {
            nA = new Vec3(r.bitangentA());
            nB = new Vec3(r.bitangentB());
            if (nA.lengthSquared() < 1e-10f || nB.lengthSquared() < 1e-10f) {
                return;
            }
            nA.normalize();
            nB.normalize();
        } else {
            Vec3 toCameraA = new Vec3(camera.position()).sub(r.a());
            Vec3 axis = new Vec3(r.b()).sub(r.a());
            Vec3 n = Vec3.cross(toCameraA, axis);
            if (n.lengthSquared() < 1e-10f) {
                return;
            }
            n.normalize();
            nA = n;
            nB = n;
        }

        RenderItem.RibbonCut cut = r.cut();
        float plusA = cut != null ? cut.plusA() : 1f;
        float minusA = cut != null ? cut.minusA() : 1f;
        float plusB = cut != null ? cut.plusB() : 1f;
        float minusB = cut != null ? cut.minusB() : 1f;
        Vec3 a0 = new Vec3(r.a()).add(new Vec3(nA).mul(r.widthA() * 0.5f * plusA));
        Vec3 a1 = new Vec3(r.a()).add(new Vec3(nA).mul(-r.widthA() * 0.5f * minusA));
        Vec3 b0 = new Vec3(r.b()).add(new Vec3(nB).mul(r.widthB() * 0.5f * plusB));
        Vec3 b1 = new Vec3(r.b()).add(new Vec3(nB).mul(-r.widthB() * 0.5f * minusB));

        TintedTexture tinted = tintedTexture(r.material(), r.colorA(), r.blockLight(), r.skyLight(),
                new Vec3(r.a()).add(r.b()).mul(0.5f));
        UvRect uv = r.uv();
        float uStart = uv.u0();
        float uEnd = uv.u1();
        if (Math.abs(uEnd - uStart) < 1e-6f) {
            uEnd = uStart + 1e-3f;
        }
        // a side that only reaches part of the way shows only that part of the texture across the ribbon
        float vMid = (uv.v0() + uv.v1()) * 0.5f;
        boolean crop = cut != null && cut.cropV();
        float va0 = crop ? vMid + (uv.v0() - vMid) * plusA : uv.v0();
        float va1 = crop ? vMid + (uv.v1() - vMid) * minusA : uv.v1();
        float vb0 = crop ? vMid + (uv.v0() - vMid) * plusB : uv.v0();
        float vb1 = crop ? vMid + (uv.v1() - vMid) * minusB : uv.v1();
        drawWorldTriangle(tinted, a0, uStart, va0, a1, uStart, va1, b0, uEnd, vb0, r.blendMode());
        drawWorldTriangle(tinted, a1, uStart, va1, b1, uEnd, vb1, b0, uEnd, vb0, r.blendMode());
    }

    public void drawWorldTriangle(TintedTexture img, Vec3 wa, float ua, float va, Vec3 wb, float ub, float vb,
                                  Vec3 wc, float uc, float vc, BlendMode blendMode) {
        if (camera.depthOf(wa) >= PreviewCamera.NEAR_PLANE && camera.depthOf(wb) >= PreviewCamera.NEAR_PLANE
                && camera.depthOf(wc) >= PreviewCamera.NEAR_PLANE) {
            drawProjected(img, wa, ua, va, wb, ub, vb, wc, uc, vc, blendMode);
            return;
        }
        List<ClipVertex> polygon = clipTriangleNearPlane(
                new ClipVertex(wa, ua, va), new ClipVertex(wb, ub, vb), new ClipVertex(wc, uc, vc));
        for (int i = 1; i + 1 < polygon.size(); i++) {
            ClipVertex a = polygon.get(0);
            ClipVertex b = polygon.get(i);
            ClipVertex c = polygon.get(i + 1);
            drawProjected(img, a.pos(), a.u(), a.v(), b.pos(), b.u(), b.v(), c.pos(), c.u(), c.v(), blendMode);
        }
    }

    private void drawProjected(TintedTexture img, Vec3 a, float ua, float va, Vec3 b, float ub, float vb, Vec3 c,
                               float uc, float vc, BlendMode blendMode) {
        PreviewCamera.Projected pa = camera.project(a, width, height);
        PreviewCamera.Projected pb = camera.project(b, width, height);
        PreviewCamera.Projected pc = camera.project(c, width, height);
        if (pa == null || pb == null || pc == null || isOffscreen(pa, pb, pc, width, height)) {
            return;
        }
        drawTexturedTriangle(img, ua, va, ub, vb, uc, vc, pa, pb, pc, blendMode);
    }

    // Clips the triangle at the camera's near plane (Sutherland-Hodgman): keeps the vertices in front and creates the
    // intersection one when crossing the plane. Returns 0, 3 or 4 vertices; u and v are interpolated along.
    private List<ClipVertex> clipTriangleNearPlane(ClipVertex a, ClipVertex b, ClipVertex c) {
        ClipVertex[] triangle = {a, b, c};
        List<ClipVertex> output = new ArrayList<>(4);
        for (int i = 0; i < triangle.length; i++) {
            ClipVertex current = triangle[i];
            ClipVertex previous = triangle[(i + triangle.length - 1) % triangle.length];
            float currentDepth = camera.depthOf(current.pos());
            float previousDepth = camera.depthOf(previous.pos());
            boolean currentInFront = currentDepth >= PreviewCamera.NEAR_PLANE;
            boolean previousInFront = previousDepth >= PreviewCamera.NEAR_PLANE;
            if (currentInFront != previousInFront) {
                float t = (PreviewCamera.NEAR_PLANE - previousDepth) / (currentDepth - previousDepth);
                output.add(lerpVertex(previous, current, t));
            }
            if (currentInFront) {
                output.add(current);
            }
        }
        return output;
    }

    private ClipVertex lerpVertex(ClipVertex a, ClipVertex b, float t) {
        Vec3 pos = new Vec3(a.pos()).lerp(b.pos(), t);
        return new ClipVertex(pos, a.u() + (b.u() - a.u()) * t, a.v() + (b.v() - a.v()) * t);
    }

    private void drawTexturedTriangle(TintedTexture texture, float u0, float v0, float u1, float v1,
                                      float u2, float v2, PreviewCamera.Projected p0, PreviewCamera.Projected p1,
                                      PreviewCamera.Projected p2, BlendMode blendMode) {
        float iw = texture.width();
        float ih = texture.height();
        float sx0 = u0 * iw, sy0 = v0 * ih;
        float sx1 = u1 * iw, sy1 = v1 * ih;
        float sx2 = u2 * iw, sy2 = v2 * ih;

        float dx1 = sx1 - sx0, dy1 = sy1 - sy0;
        float dx2 = sx2 - sx0, dy2 = sy2 - sy0;
        float det = dx1 * dy2 - dy1 * dx2;
        if (Math.abs(det) < 1e-6f) {
            return;
        }

        float destDx1 = p1.x() - p0.x(), destDy1 = p1.y() - p0.y();
        float destDx2 = p2.x() - p0.x(), destDy2 = p2.y() - p0.y();
        float a = (destDx1 * dy2 - destDx2 * dy1) / det;
        float b = (dx1 * destDx2 - dx2 * destDx1) / det;
        float c = (destDy1 * dy2 - destDy2 * dy1) / det;
        float d = (dx1 * destDy2 - dx2 * destDy1) / det;
        float tx = p0.x() - (a * sx0 + b * sy0);
        float ty = p0.y() - (c * sx0 + d * sy0);

        if (!(Float.isFinite(a) && Float.isFinite(b) && Float.isFinite(c) && Float.isFinite(d) && Float.isFinite(tx)
                && Float.isFinite(ty)) || !isReasonableExtent(p0, p1, p2)) {
            return;
        }

        int tileU0 = (int) Math.floor(Math.min(u0, Math.min(u1, u2)));
        int tileU1 = (int) Math.ceil(Math.max(u0, Math.max(u1, u2))) - 1;
        int tileV0 = (int) Math.floor(Math.min(v0, Math.min(v1, v2)));
        int tileV1 = (int) Math.ceil(Math.max(v0, Math.max(v1, v2))) - 1;
        if ((double) ((long) tileU1 - tileU0 + 1) * ((long) tileV1 - tileV0 + 1) > 64) {
            tileU0 = tileU1 = tileV0 = tileV1 = 0;
        }
        float[] outline = {p0.x(), p0.y(), p1.x(), p1.y(), p2.x(), p2.y()};
        AffineTransform placement = new AffineTransform(a, c, b, d, tx, ty);
        for (int tv = tileV0; tv <= Math.max(tileV0, tileV1); tv++) {
            for (int tu = tileU0; tu <= Math.max(tileU0, tileU1); tu++) {
                AffineTransform at = new AffineTransform(placement);
                at.translate(tu * iw, tv * ih);
                rasterizer.triangle(texture, outline, at, blendMode);
            }
        }
    }

    public TintedTexture tintedTexture(IMaterial material, int particleColor, int blockLight, int skyLight) {
        return tintedTexture(material, particleColor, blockLight, skyLight, null);
    }

    public TintedTexture tintedTexture(IMaterial material, int particleColor, int blockLight, int skyLight,
                                       Vec3 worldPos) {
        TextureMaterial tex = textures.resolveTexture(material);
        if (tex == null) {
            return TintedTexture.swatch(tints, particleColor);
        }
        BufferedImage base = textures.get(tex.texture());
        boolean blurred = textures.isBlurred(tex.texture());
        particleColor = tex.particleColor(particleColor);
        float brightness = Math.max(vanillaLightCurve(blockLight), vanillaLightCurve(skyLight));
        float[] lit = null;
        if (tex.lit() && worldPos != null && lighting != null && lighting.hasLights()) {
            lit = new float[3];
            lighting.litParticleBoost(worldPos, tex.litParticles(), lit);
            for (int i = 0; i < 3; i++) {
                lit[i] = Math.min(8f, Math.round(lit[i] * TintCache.LIT_STEPS) / TintCache.LIT_STEPS);
            }
            if (lit[0] <= 0f && lit[1] <= 0f && lit[2] <= 0f) {
                lit = null;
            }
        }
        return TintedTexture.textured(tints, base, tex, particleColor, brightness, lit, blurred);
    }

    public void setGroundForecast(GroundForecast forecast) {
        if (forecast == groundForecast) {
            return;
        }
        float reach = Float.isFinite(forecast.reach()) ? Math.max(0f, forecast.reach()) : 0f;
        if (reach < groundHintReach) {
            groundSeenReach = 0f;
        }
        groundForecast = forecast;
        groundHintReach = reach;
    }

    // Sizes the ground grid to fit the effect: uses the largest reach seen so far (or the predicted one) with a margin,
    // between the minimum and maximum limits, and picks the smallest cell from the list that keeps the number of cells
    // within the maximum.
    private void adaptGround(List<RenderItem> items) {
        groundSeenReach = Math.max(groundSeenReach, groundSampler.measure(items));
        float needed = Math.min(GROUND_MAX_HALF, Math.max(GROUND_MIN_HALF, Math.max(groundHintReach, groundSeenReach) * GROUND_MARGIN));
        float step = GROUND_CELL_SIZES[GROUND_CELL_SIZES.length - 1];
        for (float candidate : GROUND_CELL_SIZES) {
            if (Math.ceil(needed / candidate - 1e-4) <= GROUND_MAX_CELLS) {
                step = candidate;
                break;
            }
        }
        groundStep = step;
        groundHalf = (float) Math.ceil(needed / step - 1e-4) * step;
    }

    private void drawGroundGrid(Graphics2D g2) {
        g2.setColor(GRID_LINE);
        g2.setStroke(new BasicStroke(1f));
        float half = groundHalf;
        float step = groundStep;
        Vec3 eye = camera.position();
        Vec3 forward = camera.forward();
        int cells = Math.round(half / step);
        for (int i = -cells; i <= cells; i++) {
            float at = i * step;
            drawGroundLine(g2, new Vec3(at, 0, -half), new Vec3(at, 0, half), eye, forward);
            drawGroundLine(g2, new Vec3(-half, 0, at), new Vec3(half, 0, at), eye, forward);
        }
    }

    private record PassKey(boolean translucent, int orderInLayer, RenderSettings.VertexSorting sorting, String kind,
                           IMaterial material, BlendMode blendMode) {
    }

    private record ClipVertex(Vec3 pos, float u, float v) {
    }
}
