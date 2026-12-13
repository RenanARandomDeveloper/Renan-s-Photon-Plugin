package net.renan.photonplugin.viewer.chromium;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.Placement;
import net.renan.photonplugin.viewer.common.render.Rasterizer;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.common.render.texture.TintCache;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

// GPU rasterizer: it does not draw, it describes the frame to the page's WebGL2 shaders. Order, projected triangles,
// texture placement and tint tables come untouched from Java2DFxRenderer; the page only evaluates per pixel what
// TriRaster evaluates on the CPU:
// - coverage: triangle adjusted like the Java2D clip (Placement.snap), so the GPU pixel-center rule
//   picks the same pixels;
// - sampling: inverse placement in float, relative to the triangle's own corner (keeps precision), nearest
//   or bilinear with the integer weights and rounding of TriRaster;
// - tint: CPU tables sent as they are;
// - blend: TriRaster.Plan factors applied by the GPU blend unit.
//
// Backdrop and overlay are painted with Java2D, as on the CPU, and travel as the runs of pixels that differ from their
// background, inside the frame. The frame is a JSON header followed by binary sections (read in viewer.js).
public final class GpuRasterizer implements Rasterizer {
    private static final int SOLID_TEXTURE = -1;
    private static final int BILINEAR = 1;
    private static final int STRAIGHT = 2;
    private static final int SOLID = 4;
    private static final int MAX_TINTS = 1 << 13;
    private static final int MAX_SIDE = 0xFFFF;
    private static final int BACKGROUND_SAMPLES = 256;

    private final PageChannel channel;
    private final int owner;
    private final TextureStore textures;
    private final Wire data = new Wire();
    private final Wire tintTables = new Wire();
    private final StringBuilder ops = new StringBuilder();
    private final Map<BlendMode, Integer> blends = new LinkedHashMap<>();
    private final Map<Integer, int[]> usedTextures = new LinkedHashMap<>();
    private final Map<TintCache.Tint, Integer> tintWords = new IdentityHashMap<>();
    private final Image backdrop = new Image(BufferedImage.TYPE_INT_RGB);
    private final Image overlay = new Image(BufferedImage.TYPE_INT_ARGB_PRE);
    private int[] backdropBlank = new int[0];
    private int[] overlayBlank = new int[0];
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
    private Graphics2D discard;

    public GpuRasterizer(PageChannel channel) {
        this.channel = channel;
        this.owner = channel.adopt();
        this.textures = channel.textures();
        this.seq = channel.lastSeq();
    }

    private static int dominant(int[] pixels) {
        int stride = Math.max(1, pixels.length / BACKGROUND_SAMPLES);
        int candidate = 0;
        int votes = 0;
        for (int i = 0; i < pixels.length; i += stride) {
            int value = pixels[i];
            if (votes == 0) {
                candidate = value;
                votes = 1;
            } else if (value == candidate) {
                votes++;
            } else {
                votes--;
            }
        }
        return candidate;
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
    public Graphics2D begin(int width, int height) {
        if (width > MAX_SIDE || height > MAX_SIDE) {
            throw new GpuUnsupportedException("a " + width + "x" + height + " viewer is larger than the GPU frame allows");
        }
        this.width = width;
        this.height = height;
        data.clear();
        tintTables.clear();
        ops.setLength(0);
        blends.clear();
        usedTextures.clear();
        tintWords.clear();
        batchCount = 0;
        inPortalMask = false;
        backdrop.reset();
        overlay.reset();
        return backdrop.graphics(width, height);
    }

    @Override
    public void add(SceneLighting.Glow ground) {
        layer("add", ground);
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
    public Graphics2D overlay() {
        if (inPortalMask) {
            // what a portal mask draws through Java2D has no coverage to give: it goes nowhere
            if (discard == null) {
                discard = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
            }
            return discard;
        }
        return overlay.graphics(width, height);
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
        backdrop.finish();
        overlay.finish();
        int background = dominant(backdrop.pixels);
        backdropBlank = blank(backdropBlank, background);
        int backdropAt = data.size();
        int backdropRuns = runs(backdrop.pixels, backdropBlank);
        int overlayAt = data.size();
        int overlayRuns = 0;
        if (overlay.used) {
            overlayBlank = blank(overlayBlank, 0);
            overlayRuns = runs(overlay.pixels, overlayBlank);
        }

        StringBuilder json = new StringBuilder(512).append("{\"seq\":").append(++seq)
                .append(",\"w\":").append(width).append(",\"h\":").append(height)
                .append(",\"bd\":{\"o\":").append(backdropAt).append(",\"n\":").append(backdropRuns)
                .append(",\"c\":").append(background & 0xFFFFFF).append("},\"ov\":");
        if (overlayRuns == 0) {
            json.append("null");
        } else {
            json.append("{\"o\":").append(overlayAt).append(",\"n\":").append(overlayRuns).append('}');
        }
        json.append(",\"tex\":[");
        usedTextures.forEach((id, size) -> json.append(json.charAt(json.length() - 1) == '[' ? "" : ",").append('[')
                .append(id).append(',').append(size[0]).append(',').append(size[1]).append(']'));
        json.append("],\"blends\":[");
        blends.keySet().forEach(blend -> json.append(json.charAt(json.length() - 1) == '[' ? "" : ",")
                .append(Blends.describe(blend)));
        json.append("],\"tints\":").append(tintWords.size()).append(",\"ops\":[").append(ops).append("]}");

        byte[] header = json.toString().getBytes(StandardCharsets.UTF_8);
        Wire frame = new Wire((4 + header.length + 3 & ~3) + tintTables.size() + data.size());
        frame.putInt(header.length);
        frame.putBytes(header);
        frame.align();
        frame.putAll(tintTables);
        frame.putAll(data);
        channel.publish(owner, seq, frame.toBytes());
    }

    private void layer(String mode, SceneLighting.Glow glow) {
        closeBatch();
        ops.append(ops.isEmpty() ? "" : ",").append("{\"k\":\"l\",\"m\":\"").append(mode).append("\",\"gw\":")
                .append(glow.gw()).append(",\"gh\":").append(glow.gh()).append(",\"s\":").append(glow.step())
                .append(",\"o\":").append(data.size()).append('}');
        data.putInts(glow.rgb());
        Stretch.put(data, width, glow.gw(), glow.step());
        Stretch.put(data, height, glow.gh(), glow.step());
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

    // Tint table row in the frame (256 RGBA texels per row) and first kept alpha, packed as row | firstKept << 16.
    private int tintWord(TintCache.Tint tint) {
        Integer known = tintWords.get(tint);
        if (known != null) {
            return known;
        }
        if (tintWords.size() >= MAX_TINTS) {
            throw new GpuUnsupportedException("more than " + MAX_TINTS + " different tints in one frame");
        }
        int firstKept = 256;
        for (int v = 0; v < 256 && firstKept == 256; v++) {
            if (tint.alpha[v] >= 0) {
                firstKept = v;
            }
        }
        for (int v = firstKept; v < 256; v++) {
            if (tint.alpha[v] < 0) {
                throw new GpuUnsupportedException("a tint that drops texels above the first kept one");
            }
        }
        for (int v = 0; v < 256; v++) {
            tintTables.putByte(tint.red == null ? tint.rgb >> 16 : tint.red[v] >> 16);
            tintTables.putByte(tint.green == null ? tint.rgb >> 8 : tint.green[v] >> 8);
            tintTables.putByte(tint.blue == null ? tint.rgb : tint.blue[v]);
            tintTables.putByte(Math.max(tint.alpha[v], 0));
        }
        int word = tintWords.size() | firstKept << 16;
        tintWords.put(tint, word);
        return word;
    }

    private int[] blank(int[] row, int value) {
        if (row.length != width || row.length > 0 && row[0] != value) {
            row = new int[width];
            Arrays.fill(row, value);
        }
        return row;
    }

    private int runs(int[] pixels, int[] blank) {
        int count = 0;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            int x = 0;
            while (x < width) {
                int skip = Arrays.mismatch(pixels, row + x, row + width, blank, 0, width - x);
                if (skip < 0) {
                    break;
                }
                x += skip;
                int start = x;
                int value = pixels[row + x];
                do {
                    x++;
                } while (x < width && pixels[row + x] == value);
                data.putInt(start | y << 16);
                data.putInt(x - start);
                data.putInt(value);
                count++;
            }
        }
        return count;
    }

    // Java2D surface kept between frames. graphics() returns the same Graphics2D during the frame (the renderer asks
    // several times) and starts over on the first request of the next frame.
    private static final class Image {
        private final int type;
        private BufferedImage image;
        private Graphics2D g2;
        private int[] pixels;
        private boolean used;

        Image(int type) {
            this.type = type;
        }

        Graphics2D graphics(int width, int height) {
            if (g2 == null) {
                if (image == null || image.getWidth() != width || image.getHeight() != height) {
                    image = new BufferedImage(width, height, type);
                    pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
                } else if (type == BufferedImage.TYPE_INT_ARGB_PRE) {
                    Arrays.fill(pixels, 0);
                }
                g2 = image.createGraphics();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                used = true;
            }
            return g2;
        }

        void finish() {
            if (g2 != null) {
                g2.dispose();
                g2 = null;
            }
        }

        void reset() {
            finish();
            used = false;
        }
    }
}