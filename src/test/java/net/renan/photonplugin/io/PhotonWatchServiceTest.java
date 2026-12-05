package net.renan.photonplugin.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static net.renan.photonplugin.io.PhotonWatchService.ChangeKind;

class PhotonWatchServiceTest {
    @TempDir Path temp;

    @Test
    void reportsChangesRecursivelyAndIgnoresExcludedPaths() throws Exception {
        Path root = Files.createDirectory(temp.resolve("root"));
        BlockingQueue<Change> changes = new LinkedBlockingQueue<>();
        try (var watcher = new PhotonWatchService()) {
            watcher.start(List.of(root), path -> path.getFileName() != null && path.getFileName().toString().equals("ignored"),
                    (dir, changed, kind) -> changes.offer(new Change(dir, changed, kind)));
            assertTrue(watcher.isRunning());
            awaitReady(root, changes);

            Path nested = Files.createDirectory(root.resolve("nested"));
            Path file = nested.resolve("created.txt");
            Files.writeString(file, "hello");
            Change create = await(changes, c -> c.path.equals(file) && c.kind == ChangeKind.CREATE);
            assertEquals(nested, create.directory);

            Path ignored = root.resolve("ignored");
            Files.writeString(ignored, "skip");
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);
            Change event;
            while (System.nanoTime() < deadline) {
                event = changes.poll(25, TimeUnit.MILLISECONDS);
                if (event != null) assertNotEquals(ignored, event.path, "excluded entries must not be reported");
            }
            watcher.stop();
            assertFalse(watcher.isRunning());
        }
    }

    @Test
    void waitsForMissingRootAndReportsExistingContentsWhenItAppears() throws Exception {
        Path root = temp.resolve("not-yet").resolve("root");
        Path armSignalRoot = Files.createDirectory(temp.resolve("arm-signal"));
        BlockingQueue<Change> changes = new LinkedBlockingQueue<>();
        CountDownLatch signalRootReached = new CountDownLatch(1);
        CountDownLatch allowInitialArm = new CountDownLatch(1);
        try (var watcher = new PhotonWatchService()) {
            watcher.start(List.of(root, armSignalRoot), path -> {
                if (path.equals(armSignalRoot)) {
                    signalRootReached.countDown();
                    try {
                        if (!allowInitialArm.await(5, TimeUnit.SECONDS)) return true;
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return true;
                    }
                }
                return false;
            }, (dir, changed, kind) -> changes.offer(new Change(dir, changed, kind)));
            Path existing;
            try {
                assertTrue(signalRootReached.await(5, TimeUnit.SECONDS), "watcher should arm the pending root's ancestor first");
                Files.createDirectories(root);
                existing = Files.writeString(root.resolve("already-here.txt"), "content");
            } finally {
                allowInitialArm.countDown();
            }
            Change reported = await(changes, c -> c.path.equals(existing) && c.kind == ChangeKind.CREATE);
            assertNotNull(reported, "root scan did not report the file; received: " + changes);
        }
    }

    @Test
    void normalizesAndDeduplicatesRootsAndKeepsRunningAfterListenerFailure() throws Exception {
        Path root = Files.createDirectory(temp.resolve("root"));
        BlockingQueue<Change> changes = new LinkedBlockingQueue<>();
        Logger photonLogger = (Logger) LogManager.getLogger("Photon");
        AtomicBoolean listenerFailureReported = new AtomicBoolean();
        CountDownLatch listenerFailure = new CountDownLatch(1);
        Level previousLevel = photonLogger.getLevel();
        photonLogger.setLevel(Level.OFF); // The listener exception is expected in this test; keep its stack trace out of the build output.
        try {
            try (var watcher = new PhotonWatchService()) {
                watcher.start(List.of(root, root.resolve("."), root), null, (dir, changed, kind) -> {
                    if (changed.getFileName().toString().equals("throws.txt") && listenerFailureReported.compareAndSet(false, true)) {
                        listenerFailure.countDown();
                        throw new IllegalStateException("listener fault");
                    }
                    changes.offer(new Change(dir, changed, kind));
                });
                awaitReady(root, changes);
                Files.writeString(root.resolve("throws.txt"), "first");
                assertTrue(listenerFailure.await(5, TimeUnit.SECONDS), "the test listener should throw once");
                Path next = Files.writeString(root.resolve("next.txt"), "second");
                assertNotNull(await(changes, c -> c.path.equals(next)));
                assertTrue(watcher.isRunning());
            }
        } finally {
            photonLogger.setLevel(previousLevel);
        }
    }

    @Test
    void stopIsIdempotentAndEmptyRootsDoNotStartAWorker() throws Exception {
        try (var watcher = new PhotonWatchService()) {
            watcher.start(List.of(), null, (dir, changed, kind) -> fail("no roots should be watched"));
            assertFalse(watcher.isRunning());
            watcher.stop();
            watcher.stop();
            watcher.start(List.of(temp.resolve("missing")), null, (dir, changed, kind) -> { });
            assertTrue(watcher.isRunning());
            watcher.close();
            watcher.close();
            assertFalse(watcher.isRunning());
        }
    }

    private static void awaitReady(Path root, BlockingQueue<Change> queue) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        int attempt = 0;
        while (System.nanoTime() < deadline) {
            Path marker = root.resolve("ready-" + attempt++ + ".txt");
            Files.writeString(marker, "ready");
            long retryAt = Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(75));
            while (System.nanoTime() < retryAt) {
                Change change = queue.poll(10, TimeUnit.MILLISECONDS);
                if (change != null && change.path.equals(marker)) return;
            }
        }
        throw new AssertionError("Watcher did not report readiness marker under " + root);
    }
    private static Change await(BlockingQueue<Change> queue, java.util.function.Predicate<Change> predicate) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            Change change = queue.poll(100, TimeUnit.MILLISECONDS);
            if (change != null && predicate.test(change)) return change;
        }
        return null;
    }


    private record Change(Path directory, Path path, ChangeKind kind) { }
}