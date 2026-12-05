package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.*;
import net.renan.photonplugin.ui.browser.component.Gfx;
import net.renan.photonplugin.ui.browser.component.MenuTheme;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static net.renan.photonplugin.ui.browser.naming.FileNameRules.hasExtension;

public final class ResourceMenuTexture {
    private static final String PNG_EXTENSION = ".png";

    private ResourceMenuTexture() {
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDirGetter) {
        BrowserPanel browser = new BrowserPanel(targetDirGetter, PNG_EXTENSION,
                file -> hasExtension(file, PNG_EXTENSION) ? TextureThumbnailCache.getThumbnail(file) : null);

        return MenuToolbars.assemblePanel(browser, targetDirGetter,
                ImportAction.buildImportButton(mcreator, browser, targetDirGetter, PNG_EXTENSION),
                CloneAction.buildCloneButtonForBrowser(mcreator, browser, targetDirGetter),
                DeleteAction.buildDeleteButtonForBrowser(mcreator, browser),
                ExportAction.buildExportButtonForBrowser(mcreator, browser),
                RenameAction.buildRenameButtonForBrowser(mcreator, browser),
                MoveAction.buildMoveButtonForBrowser(mcreator, browser, targetDirGetter),
                CreateFolderAction.buildCreateFolderButtonForBrowser(mcreator, browser),
                FilterBar.buildFilterBarForBrowser(browser));
    }

    public static final class TextureThumbnailCache {
        public static final int THUMB_SIZE = 64;
        private static final float THUMB_CORNER = 10f;
        private static final int CHECKER_SIZE = 8;
        private static final Color CHECKER_LIGHT = new Color(0x3A3A3A);
        private static final Color CHECKER_DARK = new Color(0x2E2E2E);
        private static final int MAX_ENTRIES = 1024;
        private static final int LOADER_THREADS = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        private static final long DISK_CACHE_MIN_BYTES = 192L * 1024L;
        private static final long STALE_REQUEST_NANOS = TimeUnit.SECONDS.toNanos(4);
        private static final Path DISK_DIRECTORY = Path.of(System.getProperty("java.io.tmpdir"), "photon-thumbnails");
        private static final Duration DISK_MAX_AGE = Duration.ofDays(30);
        private static final Duration DISK_TOUCH_AFTER = Duration.ofDays(1);
        private static final AtomicBoolean DISK_SWEPT = new AtomicBoolean();
        private static final Map<String, ImageIcon> CACHE = Collections.synchronizedMap(
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, ImageIcon> eldest) {
                        return size() > MAX_ENTRIES;
                    }
                });
        private static final ThreadPoolExecutor LOADER = createLoader();

        private TextureThumbnailCache() {
        }

        private static ThreadPoolExecutor createLoader() {
            var executor = new ThreadPoolExecutor(LOADER_THREADS, LOADER_THREADS, 30L, TimeUnit.SECONDS,
                    new LinkedBlockingDeque<>() {
                        @Override
                        public boolean offer(Runnable task) {
                            return offerFirst(task);
                        }
                    }, Thread.ofPlatform().name("Photon-ThumbnailLoader").daemon().factory());
            executor.allowCoreThreadTimeOut(true);
            return executor;
        }

        public static Icon getThumbnail(File file) {
            if (file == null || !file.isFile()) return null;
            String key = file.getAbsolutePath() + "|" + file.lastModified();
            ImageIcon ready = CACHE.get(key);
            return ready != null ? ready : new LazyThumbnailIcon(key, file);
        }

        static ImageIcon loadAndScale(File file) {
            if (file.length() < DISK_CACHE_MIN_BYTES) return decode(file);
            Path cached = diskFileFor(file);
            BufferedImage persisted = readFromDisk(cached);
            if (persisted != null) return new ImageIcon(persisted);
            ImageIcon icon = decode(file);
            if (icon != null && icon.getImage() instanceof BufferedImage image) writeToDisk(cached, image);
            return icon;
        }

        private static ImageIcon decode(File file) {
            try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
                ImageReader reader = ImageIO.getImageReaders(input).next();
                try {
                    reader.setInput(input, true, true);
                    ImageReadParam param = reader.getDefaultReadParam();
                    int step = Math.max(1, Math.max(reader.getWidth(0), reader.getHeight(0)) / (THUMB_SIZE * 2));
                    param.setSourceSubsampling(step, step, 0, 0);
                    return scaleToThumbnail(reader.read(0, param));
                } finally {
                    reader.dispose();
                }
            } catch (Exception | OutOfMemoryError e) {
                return null;
            }
        }

        private static ImageIcon scaleToThumbnail(BufferedImage src) {
            int w = src.getWidth(), h = src.getHeight();
            boolean landscape = w >= h;
            int newW = landscape ? THUMB_SIZE : Math.max(1, THUMB_SIZE * w / h);
            int newH = landscape ? Math.max(1, THUMB_SIZE * h / w) : THUMB_SIZE;
            int xOff = (THUMB_SIZE - newW) / 2;
            int yOff = (THUMB_SIZE - newH) / 2;

            BufferedImage canvas = new BufferedImage(THUMB_SIZE, THUMB_SIZE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = canvas.createGraphics();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.setColor(Color.BLACK);
                g2.fill(new RoundRectangle2D.Float(xOff, yOff, newW, newH, THUMB_CORNER, THUMB_CORNER));
                g2.setComposite(AlphaComposite.SrcAtop);

                g2.setColor(CHECKER_LIGHT);
                g2.fillRect(xOff, yOff, newW, newH);
                g2.setColor(CHECKER_DARK);
                for (int cy = 0; cy < newH; cy += CHECKER_SIZE) {
                    for (int cx = 0; cx < newW; cx += CHECKER_SIZE) {
                        if ((cx + cy) / CHECKER_SIZE % 2 == 1) {
                            g2.fillRect(xOff + cx, yOff + cy, Math.min(CHECKER_SIZE, newW - cx), Math.min(CHECKER_SIZE, newH - cy));
                        }
                    }
                }

                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g2.drawImage(src, xOff, yOff, newW, newH, null);

                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(MenuTheme.foregroundColor(70));
                g2.setStroke(new BasicStroke(1.4f));
                g2.draw(new RoundRectangle2D.Float(xOff + 0.7f, yOff + 0.7f, newW - 1.4f, newH - 1.4f,
                        THUMB_CORNER - 1f, THUMB_CORNER - 1f));
            } finally {
                g2.dispose();
            }
            return new ImageIcon(canvas);
        }

        private static Path diskFileFor(File source) {
            String key = "v1|" + source.getAbsolutePath() + "|" + source.lastModified() + "|" + source.length();
            try {
                byte[] digest = MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8));
                return DISK_DIRECTORY.resolve(HexFormat.of().formatHex(digest) + ".png");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        private static BufferedImage readFromDisk(Path file) {
            sweepDiskOnce();
            try {
                Instant modified = Files.getLastModifiedTime(file).toInstant();
                BufferedImage image = ImageIO.read(file.toFile());
                if (image != null && modified.isBefore(Instant.now().minus(DISK_TOUCH_AFTER))) {
                    Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
                }
                return image;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }

        private static void writeToDisk(Path target, BufferedImage image) {
            try {
                Files.createDirectories(DISK_DIRECTORY);
                Path temp = Files.createTempFile(DISK_DIRECTORY, "thumb", ".tmp");
                try {
                    if (ImageIO.write(image, "png", temp.toFile())) FileOps.moveReplacing(temp, target);
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }

        private static void sweepDiskOnce() {
            if (!DISK_SWEPT.compareAndSet(false, true)) return;
            Thread.ofPlatform().name("Photon-ThumbnailSweep").daemon().start(() -> {
                Instant limit = Instant.now().minus(DISK_MAX_AGE);
                try (Stream<Path> entries = Files.list(DISK_DIRECTORY)) {
                    entries.forEach(entry -> {
                        try {
                            if (Files.getLastModifiedTime(entry).toInstant().isBefore(limit))
                                Files.deleteIfExists(entry);
                        } catch (IOException ignored) {
                        }
                    });
                } catch (IOException | RuntimeException ignored) {
                }
            });
        }

        private static final class LazyThumbnailIcon implements Icon {
            private final String key;
            private final File file;
            private final AtomicBoolean requested = new AtomicBoolean();
            private volatile ImageIcon loaded;
            private volatile long lastPaintNanos;

            LazyThumbnailIcon(String key, File file) {
                this.key = key;
                this.file = file;
            }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                lastPaintNanos = System.nanoTime();
                ImageIcon ready = loaded;
                if (ready == null) ready = CACHE.get(key);
                if (ready != null) {
                    loaded = ready;
                    ready.paintIcon(c, g, x, y);
                    return;
                }
                Gfx.smooth(g, g2 -> {
                    g2.setColor(MenuTheme.foregroundColor(14));
                    g2.fillRoundRect(x + 2, y + 2, THUMB_SIZE - 4, THUMB_SIZE - 4, 12, 12);
                });
                if (requested.compareAndSet(false, true)) {
                    WeakReference<Component> owner = new WeakReference<>(c);
                    LOADER.execute(() -> {
                        Component target = owner.get();
                        if (target == null || !target.isDisplayable()
                                || System.nanoTime() - lastPaintNanos > STALE_REQUEST_NANOS) {
                            requested.set(false);
                            return;
                        }
                        ImageIcon icon = loadAndScale(file);
                        if (icon != null) {
                            CACHE.put(key, icon);
                            loaded = icon;
                        }
                        SwingUtilities.invokeLater(target::repaint);
                    });
                }
            }

            @Override
            public int getIconWidth() {
                return THUMB_SIZE;
            }

            @Override
            public int getIconHeight() {
                return THUMB_SIZE;
            }
        }
    }
}