package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.texture.TintCache;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.*;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// CPU rasterizer and the reference the others are measured against. Backdrop, glow, fog and gizmos go through Java2D on
// its own TYPE_INT_RGB frame; each textured triangle goes into a TriRaster.Job queue and is rasterized straight into
// the frame's pixels (in horizontal bands, on several threads when the frame is heavy) before any other drawing on top.
// At the end the frame is copied to the caller's Graphics2D.
public final class SoftRasterizer implements Rasterizer {
    // Queued area from which it is worth splitting the frame across threads (adjustable; 0 = whenever possible).
    private static final int PARALLEL_MIN_AREA = Integer.getInteger("photonplugin.preview.raster.parallelMinArea", 150_000);
    private static final int BAND_ROWS = 16;
    private static final int MAX_QUEUED_JOBS = 1 << 14;
    private static final int MAX_RASTER_WORKERS = 7;
    private static final String RASTER_WORKERS_PROPERTY = "photonplugin.preview.raster.workers";
    private static final Composite ADD = new FastComposite(FastComposite.Mode.ADD);
    private static final Composite MULTIPLY = new FastComposite(FastComposite.Mode.MULTIPLY);
    private static final Composite SOFT_ADD = new FastComposite(FastComposite.Mode.SOFT_ADD);
    // Portal coverage: the most alpha any mask fragment draws, kept by max-blending the alpha as gray into a cleared frame
    private static final BlendMode COVERAGE = new BlendMode(true, BlendMode.Factor.ONE, BlendMode.Factor.ONE,
            BlendMode.Factor.ONE, BlendMode.Factor.ONE, BlendMode.Equation.MAX);
    private static final int PORTAL_SLOTS = 9;
    private static ThreadPoolExecutor rasterPool;

    private final Map<BlendMode, TriRaster.Plan> plans = new HashMap<>();
    private final TriRaster.Clip clip = new TriRaster.Clip();
    private final List<TriRaster.Job> jobs = new ArrayList<>();
    private final int rasterWorkers = defaultRasterWorkers();
    private final byte[][] portalPlanes = new byte[PORTAL_SLOTS][];
    private final boolean[] portalOpened = new boolean[PORTAL_SLOTS];
    private long jobArea;
    private BufferedImage frame;
    private int[] pixels;
    private Graphics2D g2;
    private Pen pen;
    private float[] clipped;
    private int width;
    private int height;
    private TriRaster.Plan coveragePlan;
    private Portal portal = Portal.NONE;
    private int portalId;
    private float portalCutoff;
    private boolean portalInside;
    private int[] portalBackup;

    private static int defaultRasterWorkers() {
        int configured = Integer.getInteger(RASTER_WORKERS_PROPERTY, -1);
        return configured >= 0 ? Math.min(configured, MAX_RASTER_WORKERS)
                : Math.max(0, Math.min(MAX_RASTER_WORKERS, Runtime.getRuntime().availableProcessors() - 1));
    }

    private static synchronized ThreadPoolExecutor rasterPool() {
        if (rasterPool == null) {
            rasterPool = new ThreadPoolExecutor(MAX_RASTER_WORKERS, MAX_RASTER_WORKERS, 20, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(), Thread.ofPlatform().daemon().name("fx-viewer-raster-", 0).factory());
            rasterPool.allowCoreThreadTimeOut(true);
        }
        return rasterPool;
    }

    private static int slot(int id) {
        return Math.max(0, Math.min(PORTAL_SLOTS - 1, id));
    }

    @Override
    public void begin(int width, int height, int background) {
        abandon();
        if (frame == null || frame.getWidth() != width || frame.getHeight() != height) {
            frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            pixels = ((DataBufferInt) frame.getRaster().getDataBuffer()).getData();
        }
        this.width = width;
        this.height = height;
        g2 = frame.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(new Color(background));
        g2.fillRect(0, 0, width, height);
        pen = new Java2DPen(g2);
    }

    @Override
    public Pen backdropPen() {
        return pen;
    }

    @Override
    public void add(SceneLighting.Glow ground) {
        flush();
        stretch(ground, ADD);
    }

    @Override
    public void triangle(TintedTexture texture, float[] outline, AffineTransform placement, BlendMode blend) {
        if (outline != clipped) {
            clip.of(outline, width, height);
            clipped = outline;
        }
        if (clip.n == 0) {
            return;
        }
        TriRaster.Plan plan;
        TintCache.Tint tint;
        if (portal == Portal.MASK) {
            if (coveragePlan == null) {
                coveragePlan = new TriRaster.Plan(COVERAGE, true);
            }
            plan = coveragePlan;
            tint = texture.tint().coverage();
        } else {
            plan = blend.isStandardAlpha() ? null : plans.computeIfAbsent(blend, TriRaster.Plan::new);
            tint = texture.tint();
        }
        TriRaster.Job job = TriRaster.tile(clip, placement, tint, texture.width(), texture.height(),
                texture.blurred(), plan);
        if (job != null) {
            jobs.add(job);
            jobArea += job.area;
            if (jobs.size() >= MAX_QUEUED_JOBS) {
                flush();
            }
        }
    }

    @Override
    public void haze(SceneLighting.Haze haze) {
        flush();
        if (haze.transmittance() != null) {
            stretch(haze.transmittance(), MULTIPLY);
        }
        if (haze.scatter() != null) {
            stretch(haze.scatter(), SOFT_ADD);
        }
    }

    @Override
    public Pen overlayPen() {
        if (portal == Portal.MASK) {
            // whatever a mask draws through Java2D has no coverage to give: it goes nowhere
            return Pen.NONE;
        }
        flush();
        return pen;
    }

    @Override
    public boolean drawsPortals() {
        return true;
    }

    @Override
    public void beginPortalMask(int id, float cutoff) {
        endOpenPortal();
        flush();
        portalBackup = backup();
        Arrays.fill(pixels, 0);
        portal = Portal.MASK;
        portalId = slot(id);
        portalCutoff = cutoff;
    }

    @Override
    public void endPortalMask() {
        if (portal != Portal.MASK) {
            return;
        }
        flush();
        byte[] plane = plane(portalId);
        for (int i = 0; i < plane.length; i++) {
            // the coverage is the 8-bit alpha, compared as GL reads it back
            if ((pixels[i] & 0xFF) / 255f > portalCutoff) {
                plane[i] = 1;
            }
        }
        System.arraycopy(portalBackup, 0, pixels, 0, pixels.length);
        portal = Portal.NONE;
    }

    @Override
    public void beginPortalContent(int id, boolean inside) {
        endOpenPortal();
        flush();
        portalBackup = backup();
        portal = Portal.CONTENT;
        portalId = slot(id);
        portalInside = inside;
    }

    @Override
    public void endPortalContent() {
        if (portal != Portal.CONTENT) {
            return;
        }
        flush();
        byte[] plane = portalOpened[portalId] ? portalPlanes[portalId] : null;
        // what the content drew stays only where the portal is (inside) or is not (outside) open
        for (int i = 0; i < pixels.length; i++) {
            boolean open = plane != null && plane[i] != 0;
            if (open != portalInside) {
                pixels[i] = portalBackup[i];
            }
        }
        portal = Portal.NONE;
    }

    private void endOpenPortal() {
        if (portal == Portal.MASK) {
            endPortalMask();
        } else if (portal == Portal.CONTENT) {
            endPortalContent();
        }
    }

    // A copy of the frame as it is, reusing the last buffer
    private int[] backup() {
        int[] copy = portalBackup != null && portalBackup.length == pixels.length ? portalBackup
                : new int[pixels.length];
        System.arraycopy(pixels, 0, copy, 0, pixels.length);
        return copy;
    }

    // The plane of a portal id for this frame: cleared the first time a mask of it is read, kept until the next frame
    private byte[] plane(int id) {
        byte[] plane = portalPlanes[id];
        if (plane == null || plane.length != pixels.length) {
            plane = portalPlanes[id] = new byte[pixels.length];
            portalOpened[id] = false;
        }
        if (!portalOpened[id]) {
            Arrays.fill(plane, (byte) 0);
            portalOpened[id] = true;
        }
        return plane;
    }

    @Override
    public void present(Graphics2D out) {
        flush();
        g2.dispose();
        g2 = null;
        pen = null;
        out.drawImage(frame, 0, 0, null);
    }

    private void abandon() {
        portal = Portal.NONE;
        Arrays.fill(portalOpened, false);
        jobs.clear();
        jobArea = 0;
        clipped = null;
        if (g2 != null) {
            g2.dispose();
            g2 = null;
            pen = null;
        }
    }

    private void stretch(SceneLighting.Glow glow, Composite composite) {
        BufferedImage img = new BufferedImage(glow.gw(), glow.gh(), BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, glow.gw(), glow.gh(), glow.rgb(), 0, glow.gw());
        Composite oldComposite = g2.getComposite();
        Object oldInterp = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        try {
            g2.setComposite(composite);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, 0, 0, glow.gw() * glow.step(), glow.gh() * glow.step(), null);
        } finally {
            g2.setComposite(oldComposite);
            if (oldInterp != null) {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
            }
        }
    }

    private void flush() {
        if (jobs.isEmpty()) {
            return;
        }
        try {
            int bands = (height + BAND_ROWS - 1) / BAND_ROWS;
            int extra = Math.min(rasterWorkers, bands - 1);
            if (extra <= 0 || jobArea < PARALLEL_MIN_AREA) {
                int[] row = new int[width];
                for (TriRaster.Job job : jobs) {
                    job.render(pixels, width, 0, height, row);
                }
            } else {
                rasterInBands(bands, extra);
            }
        } finally {
            jobs.clear();
            jobArea = 0;
        }
    }

    // The bands are independent (a pixel only depends on the jobs that cover it, in queue order): threads take the next
    // free band and the result is identical to the serial one.
    private void rasterInBands(int bands, int extra) {
        int[] first = new int[bands + 1];
        for (TriRaster.Job job : jobs) {
            for (int b = job.minY() / BAND_ROWS, last = (job.maxY() - 1) / BAND_ROWS; b <= last; b++) {
                first[b + 1]++;
            }
        }
        for (int b = 0; b < bands; b++) {
            first[b + 1] += first[b];
        }
        int[] order = new int[first[bands]];
        int[] fill = Arrays.copyOf(first, bands);
        for (int i = 0; i < jobs.size(); i++) {
            TriRaster.Job job = jobs.get(i);
            for (int b = job.minY() / BAND_ROWS, last = (job.maxY() - 1) / BAND_ROWS; b <= last; b++) {
                order[fill[b]++] = i;
            }
        }
        AtomicInteger next = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(bands);
        int[] frameRows = pixels;
        int w = width, h = height;
        Runnable work = () -> {
            int[] row = new int[w];
            for (int b; (b = next.getAndIncrement()) < bands; ) {
                try {
                    int ya = b * BAND_ROWS, yz = Math.min(h, ya + BAND_ROWS);
                    for (int k = first[b]; k < first[b + 1]; k++) {
                        jobs.get(order[k]).render(frameRows, w, ya, yz, row);
                    }
                } catch (Throwable error) {
                    failure.compareAndSet(null, error);
                } finally {
                    done.countDown();
                }
            }
        };
        try {
            for (int i = 0; i < extra; i++) {
                rasterPool().execute(work);
            }
        } catch (RuntimeException | OutOfMemoryError noWorker) {
            // the calling thread takes over every band no worker picks up
        }
        work.run();
        boolean interrupted = false;
        while (done.getCount() > 0) {
            try {
                done.await();
            } catch (InterruptedException stopRequested) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Throwable error = failure.get();
        if (error instanceof RuntimeException runtime) {
            throw runtime;
        } else if (error instanceof Error fatal) {
            throw fatal;
        } else if (error != null) {
            throw new IllegalStateException(error);
        }
    }

    // Stencil portals: while a mask or a content pass draws, `portalBackup` holds the frame as it was before it
    private enum Portal {NONE, MASK, CONTENT}
}
