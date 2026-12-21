package net.renan.photonplugin.viewer.chromium;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.*;
import net.renan.photonplugin.viewer.common.render.texture.TintCache;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

// GPU rasterizer: it describes the frame to the page's WebGL2 shaders instead of drawing it. Order, projected
// triangles, texture placement and tint tables come from Java2DFxRenderer; the page evaluates per pixel what
// TriRaster does on the CPU (coverage, sampling, tint and blend).
//
// The ground grid and gizmos are vector commands (VectorPen). Ground glow, fog and volumetric light are also
// evaluated by the page, unless -Dphotonplugin.preview.lighting=cpu or the page cannot; then they are sent as
// layers.
//
// The frame is binary sections followed by a JSON header (FrameBuffer; read in viewer-frame-protocol.js).
public final class GpuRasterizer implements Rasterizer {
    // cpu keeps the lighting on the CPU, anything else (the default) lets a page that can evaluate it do so
    static final String LIGHTING_PROPERTY = "photonplugin.preview.lighting";
    private static final int SOLID_TEXTURE = -1;
    private static final int BILINEAR = 1;
    private static final int STRAIGHT = 2;
    private static final int SOLID = 4;
    private static final int MAX_SIDE = 0xFFFF;
    // floats in the lighting block, see describe
    private static final int LIGHTING_BLOCK_FLOATS = 24;

    private final PageChannel channel;
    private final int owner;
    private final TextureStore textures;
    private final TintStore tints;
    private final StringBuilder ops = new StringBuilder();
    private final StringBuilder header = new StringBuilder(1024);
    private final Map<BlendMode, Integer> blends = new LinkedHashMap<>();
    private final Map<Integer, int[]> usedTextures = new LinkedHashMap<>();
    private final Map<TintCache.Tint, TintStore.Entry> tintsUsed = new IdentityHashMap<>();
    private final VectorPen backdrop = new VectorPen();
    private final VectorPen overlay = new VectorPen();
    private final boolean lightingOnGpu = !"cpu".equalsIgnoreCase(System.getProperty(LIGHTING_PROPERTY, "gpu"));
    private int background;
    private FrameBuffer building;
    private Wire data;
    private long seq;
    private int width;
    private int height;
    private int[] lastSource;
    private TextureStore.Entry lastEntry;
    private int batchTexture;
    private int batchWidth;
    private int batchHeight;
    private int batchBlend;
    private int batchStart;
    private int batchCount;
    private boolean inPortalMask;
    // where the frame's lighting description is (-1: not written yet) and how many lights and fogs it has
    private int lightingAt;
    private int lightCount;
    private int fogCount;

    public GpuRasterizer(PageChannel channel) {
        this.channel = channel;
        this.owner = channel.adopt();
        this.textures = channel.textures();
        this.tints = channel.tints();
        this.seq = channel.lastSeq();
    }

    // A vector section of the frame: where its instances start and how many there are, or null if there are none.
    private static void vectors(StringBuilder json, int at, int count) {
        if (count == 0) {
            json.append("null");
        } else {
            json.append("{\"o\":").append(at).append(",\"n\":").append(count).append('}');
        }
    }

    @Override
    public boolean showsItself() {
        return true;
    }

    @Override
    public boolean wantsFrame() {
        return channel.wantsFrame();
    }

    @Override
    public void begin(int width, int height, int background) {
        if (width > MAX_SIDE || height > MAX_SIDE) {
            throw new GpuUnsupportedException("a " + width + "x" + height + " viewer is larger than the GPU frame allows");
        }
        this.width = width;
        this.height = height;
        this.background = background;
        if (building != null) { // the previous frame was abandoned half way
            building.release();
        }
        building = channel.newFrame();
        tints.beginFrame();
        data = building.wire();
        ops.setLength(0);
        blends.clear();
        usedTextures.clear();
        tintsUsed.clear();
        batchCount = 0;
        inPortalMask = false;
        backdrop.clear();
        overlay.clear();
        lightingAt = -1;
    }

    @Override
    public Pen backdropPen() {
        return backdrop;
    }

    @Override
    public void add(SceneLighting.Glow ground) {
        layer("add", ground);
    }

    // The lighting is evaluated by the page when the page says it can and the property does not ask for the CPU.
    private boolean lightingOnPage() {
        return lightingOnGpu && channel.pageDraws(PageChannel.FEATURE_LIGHTING);
    }

    @Override
    public boolean lightGround(SceneLighting lighting, PreviewCamera camera) {
        if (!lightingOnPage()) {
            return false;
        }
        if (lighting.hasLights() && camera.position().y > 0.001f) { // below the ground SceneLighting gives no glow
            cells("add", "ground", lighting, camera, SceneLighting.groundStep(width, height));
        }
        return true;
    }

    @Override
    public boolean lightHaze(SceneLighting lighting, PreviewCamera camera) {
        if (!lightingOnPage()) {
            return false;
        }
        if (lighting.hasHaze()) {
            int step = SceneLighting.hazeStep(width, height);
            if (lighting.hasFogs()) { // without fog the transmittance is 1 everywhere
                cells("multiply", "haze", lighting, camera, step);
            }
            cells("screen", "haze", lighting, camera, step);
        }
        return true;
    }

    @Override
    public void haze(SceneLighting.Haze haze) {
        if (haze.transmittance() != null) {
            layer("multiply", haze.transmittance());
        }
        if (haze.scatter() != null) {
            layer("screen", haze.scatter());
        }
    }

    @Override
    public Pen overlayPen() {
        // what a portal mask draws has no coverage to give: it goes nowhere
        return inPortalMask ? Pen.NONE : overlay;
    }

    // Stencil portals travel as ops between the batches: the page draws the mask batches into a coverage target, opens
    // the portal where it is above the cutoff, and draws the content batches only where it is (inside) or is not
    // (outside) open. A page that cannot do it leaves the masks undrawn and the contents unrestricted.
    @Override
    public boolean drawsPortals() {
        return true;
    }

    @Override
    public void beginPortalMask(int id, float cutoff) {
        portalOp("mask", id, Float.isFinite(cutoff) ? cutoff : 0.5f);
        inPortalMask = true;
    }

    @Override
    public void endPortalMask() {
        inPortalMask = false;
        portalOp("end", 0, 0f);
    }

    @Override
    public void beginPortalContent(int id, boolean inside) {
        portalOp(inside ? "in" : "out", id, 0f);
    }

    @Override
    public void endPortalContent() {
        portalOp("end", 0, 0f);
    }

    private void portalOp(String action, int id, float cutoff) {
        closeBatch();
        ops.append(ops.isEmpty() ? "" : ",").append("{\"k\":\"p\",\"a\":\"").append(action).append("\",\"id\":")
                .append(id).append(",\"c\":").append(cutoff).append('}');
    }

    @Override
    public void triangle(TintedTexture texture, float[] outline, AffineTransform placement, BlendMode blend) {
        float x0 = Placement.snap(outline[0]), y0 = Placement.snap(outline[1]);
        float x1 = Placement.snap(outline[2]), y1 = Placement.snap(outline[3]);
        float x2 = Placement.snap(outline[4]), y2 = Placement.snap(outline[5]);
        float minX = Math.min(x0, Math.min(x1, x2)), maxX = Math.max(x0, Math.max(x1, x2));
        float minY = Math.min(y0, Math.min(y1, y2)), maxY = Math.max(y0, Math.max(y1, y2));
        if (maxX <= 0 || minX >= width || maxY <= 0 || minY >= height) {
            return;
        }
        int tw = texture.width();
        int th = texture.height();
        boolean standard = blend.isStandardAlpha();
        // source position relative to a pixel of the triangle: keeps the precise float
        int ox = Math.clamp((long) Math.floor(minX), 0, width - 1);
        int oy = Math.clamp((long) Math.floor(minY), 0, height - 1);
        int flags = 0;
        double s0x, s0y, m00, m01, m10, m11;
        int[] blit = Placement.blitOffset(placement, tw, th, texture.blurred());
        if (blit != null) {
            // 1:1 blit hands straight texels to the blend; sampled placement hands premultiplied ones
            s0x = ox - blit[0] + 0.5;
            s0y = oy - blit[1] + 0.5;
            m00 = m11 = 1;
            m01 = m10 = 0;
            flags |= standard ? 0 : STRAIGHT;
        } else {
            AffineTransform inverse;
            try {
                inverse = placement.createInverse();
            } catch (NoninvertibleTransformException degenerate) {
                return;
            }
            m00 = inverse.getScaleX();
            m01 = inverse.getShearX();
            m10 = inverse.getShearY();
            m11 = inverse.getScaleY();
            s0x = m00 * (ox + 0.5) + m01 * (oy + 0.5) + inverse.getTranslateX();
            s0y = m10 * (ox + 0.5) + m11 * (oy + 0.5) + inverse.getTranslateY();
            flags |= texture.blurred() ? BILINEAR : 0;
        }
        if (!Double.isFinite(s0x + s0y + m00 + m01 + m10 + m11)) {
            return;
        }
        TintCache.Tint tint = texture.tint();
        if (tint.src != lastSource) { // consecutive triangles almost always share the texture
            lastSource = tint.src;
            lastEntry = textures.entry(tint.src);
        }
        TextureStore.Entry entry = lastEntry;
        int textureId = entry.uniform() ? SOLID_TEXTURE : entry.id();
        int tinted;
        if (entry.uniform()) {
            tinted = tint.texel(0);
            flags |= SOLID;
        } else {
            tinted = tintWord(tint);
            usedTextures.putIfAbsent(textureId, new int[]{tw, th});
        }
        int blendIndex = standard ? -1 : blends.computeIfAbsent(blend, b -> blends.size());
        if (batchCount > 0 && (batchTexture != textureId || batchWidth != tw || batchHeight != th
                || batchBlend != blendIndex)) {
            closeBatch();
        }
        if (batchCount == 0) {
            batchTexture = textureId;
            batchWidth = tw;
            batchHeight = th;
            batchBlend = blendIndex;
            batchStart = data.size();
        }
        batchCount++;
        data.putFloat(x0);
        data.putFloat(y0);
        data.putFloat(x1);
        data.putFloat(y1);
        data.putFloat(x2);
        data.putFloat(y2);
        data.putFloat(ox);
        data.putFloat(oy);
        data.putFloat((float) s0x);
        data.putFloat((float) s0y);
        data.putFloat((float) m00);
        data.putFloat((float) m01);
        data.putFloat((float) m10);
        data.putFloat((float) m11);
        data.putInt(tinted);
        data.putInt(flags);
    }

    @Override
    public void present(Graphics2D out) {
        closeBatch();
        int backdropAt = data.size();
        data.putAll(backdrop.wire());
        int overlayAt = data.size();
        data.putAll(overlay.wire());

        StringBuilder json = header;
        json.setLength(0);
        json.append("{\"seq\":").append(++seq)
                .append(",\"w\":").append(width).append(",\"h\":").append(height)
                .append(",\"bg\":").append(background & 0xFFFFFF);
        vectors(json.append(",\"vb\":"), backdropAt, backdrop.count());
        vectors(json.append(",\"vo\":"), overlayAt, overlay.count());
        json.append(",\"lt\":");
        if (lightingAt < 0) {
            json.append("null");
        } else {
            json.append("{\"o\":").append(lightingAt).append(",\"nl\":").append(lightCount).append(",\"nf\":")
                    .append(fogCount).append('}');
        }
        json.append(",\"tex\":[");
        usedTextures.forEach((id, size) -> json.append(json.charAt(json.length() - 1) == '[' ? "" : ",").append('[')
                .append(id).append(',').append(size[0]).append(',').append(size[1]).append(']'));
        json.append("],\"blends\":[");
        blends.keySet().forEach(blend -> json.append(json.charAt(json.length() - 1) == '[' ? "" : ",")
                .append(Blends.describe(blend)));
        json.append("],\"tints\":[");
        tintsUsed.values().forEach(tint -> json.append(json.charAt(json.length() - 1) == '[' ? "" : ",").append('[')
                .append(tint.slot).append(',').append(tint.id).append(']'));
        json.append("],\"ops\":[").append(ops).append("]}");

        building.seal(json);
        channel.publish(owner, seq, building);
        building.release();
        building = null;
        data = null;
    }

    // A layer computed here: its cells (BGRA), then the weights that stretch it over the frame.
    private void layer(String mode, SceneLighting.Glow glow) {
        closeBatch();
        ops.append(ops.isEmpty() ? "" : ",").append("{\"k\":\"l\",\"m\":\"").append(mode).append("\",\"gw\":")
                .append(glow.gw()).append(",\"gh\":").append(glow.gh()).append(",\"s\":").append(glow.step())
                .append(",\"o\":").append(data.size()).append(",\"a\":")
                .append(data.size() + glow.rgb().length * 4).append('}');
        data.putInts(glow.rgb());
        Stretch.put(data, width, glow.gw(), glow.step());
        Stretch.put(data, height, glow.gh(), glow.step());
    }

    // A layer the page computes (src: ground or haze) on a grid of step-pixel cells: only the weights that stretch it
    // travel with the frame, after the lighting description.
    private void cells(String mode, String src, SceneLighting lighting, PreviewCamera camera, int step) {
        closeBatch();
        describe(lighting, camera);
        int gw = (width + step - 1) / step;
        int gh = (height + step - 1) / step;
        ops.append(ops.isEmpty() ? "" : ",").append("{\"k\":\"l\",\"m\":\"").append(mode).append("\",\"src\":\"")
                .append(src).append("\",\"gw\":").append(gw).append(",\"gh\":").append(gh).append(",\"s\":")
                .append(step).append(",\"a\":").append(data.size()).append('}');
        Stretch.put(data, width, gw, step);
        Stretch.put(data, height, gh, step);
    }

    // What the page needs to evaluate the lighting, once per frame, as floats (little endian, 4-byte aligned):
    //   block: camera position, forward, right, up (12), focal length, then the constants of SceneLighting
    //          (ground albedo, fog scale, volume scale, forward scattering, fog steps, volume pieces), padded to 24;
    //   lights, 16 each: position, range | color, volumetric | axis, spot (1 or 0) | cos outer, cos inner, 0, 0;
    //   fogs, 36 each, nearest the camera first: center, bound radius | the three rows of the world to local matrix
    //          (3 x, y, z, translation) | size, sphere (1 or 0) | drift, noise scale | density, edge falloff,
    //          absorption, noise | color, 0 | emission, 0.
    private void describe(SceneLighting lighting, PreviewCamera camera) {
        if (lightingAt >= 0) {
            return;
        }
        if (data.size() % 4 != 0) {
            throw new IllegalStateException("the frame is not aligned");
        }
        lightingAt = data.size();
        Vec3 position = camera.position();
        for (Vec3 v : new Vec3[]{position, camera.forward(), camera.right(), camera.up()}) {
            data.putFloat(v.x);
            data.putFloat(v.y);
            data.putFloat(v.z);
        }
        data.putFloat(camera.focalLength());
        data.putFloat(SceneLighting.GROUND_ALBEDO);
        data.putFloat(SceneLighting.FOG_SCALE);
        data.putFloat(SceneLighting.VOLUME_SCALE);
        data.putFloat(SceneLighting.FORWARD_SCATTERING);
        data.putFloat(SceneLighting.FOG_STEPS);
        data.putFloat(SceneLighting.VOLUME_PIECES);
        for (int i = 19; i < LIGHTING_BLOCK_FLOATS; i++) {
            data.putFloat(0f);
        }
        lightCount = lighting.lights().size();
        for (SceneLighting.Light light : lighting.lights()) {
            putFloats(light.position.x, light.position.y, light.position.z, light.range);
            putFloats(light.r, light.g, light.b, light.volumetric);
            putFloats(light.axis.x, light.axis.y, light.axis.z, light.spot ? 1f : 0f);
            putFloats(light.cosOuter, light.cosInner, 0f, 0f);
        }
        var fogs = lighting.fogsNear(position);
        fogCount = fogs.size();
        for (SceneLighting.Fog fog : fogs) {
            float[] m = fog.worldToLocal.m;
            putFloats(fog.center.x, fog.center.y, fog.center.z, fog.boundRadius);
            putFloats(m[0], m[4], m[8], m[12]);
            putFloats(m[1], m[5], m[9], m[13]);
            putFloats(m[2], m[6], m[10], m[14]);
            putFloats(fog.size.x, fog.size.y, fog.size.z, fog.sphere ? 1f : 0f);
            putFloats(fog.drift.x, fog.drift.y, fog.drift.z, fog.noiseScale);
            putFloats(fog.density, fog.edgeFalloff, fog.absorption, fog.noise);
            putFloats(fog.color[0], fog.color[1], fog.color[2], 0f);
            putFloats(fog.emission[0], fog.emission[1], fog.emission[2], 0f);
        }
    }

    private void putFloats(float a, float b, float c, float d) {
        data.putFloat(a);
        data.putFloat(b);
        data.putFloat(c);
        data.putFloat(d);
    }

    private void closeBatch() {
        if (batchCount == 0) {
            return;
        }
        ops.append(ops.isEmpty() ? "" : ",").append("{\"k\":\"b\",\"t\":").append(batchTexture).append(",\"w\":")
                .append(batchWidth).append(",\"h\":").append(batchHeight).append(",\"bl\":").append(batchBlend)
                .append(",\"n\":").append(batchCount).append(",\"o\":").append(batchStart).append('}');
        batchCount = 0;
    }

    // The tint's slot in the page's tint texture and first kept alpha, packed as slot | firstKept << 16. The table itself
    // goes to the page once (TintStore), not with every frame.
    private int tintWord(TintCache.Tint tint) {
        TintStore.Entry entry = tintsUsed.get(tint);
        if (entry == null) {
            entry = tints.entry(tint);
            tintsUsed.put(tint, entry);
        }
        return entry.word();
    }
}
