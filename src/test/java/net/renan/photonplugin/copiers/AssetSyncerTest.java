package net.renan.photonplugin.copiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AssetSyncerTest {
    @TempDir Path temp;

    @Test
    void startupReconcileCopiesExistingAssetsAndHonorsMappingExclusions() throws Exception {
        Path workspace = Files.createDirectory(temp.resolve("workspace"));
        Path source = Files.createDirectories(workspace.resolve("source/nested"));
        Files.writeString(source.resolve("asset.json"), "payload");
        Files.writeString(source.resolve("THUMBS.DB"), "excluded");
        Path target = workspace.resolve("target");
        var mapping = new CopyFilesToAssetsFolder.Mapping("source", "target", Set.of());

        try (var syncer = new AssetSyncer(workspace.toFile(), mapping)) {
            syncer.start();
            Path copied = target.resolve("nested/asset.json");
            long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
            while (!Files.exists(copied) && System.nanoTime() < deadline)
                TimeUnit.MILLISECONDS.sleep(25);

            assertTrue(Files.exists(copied), "startup scan should mirror files that existed before the watcher started");
            assertEquals("payload", Files.readString(copied));
            assertFalse(Files.exists(target.resolve("nested/THUMBS.DB")), "system junk is always excluded");
        }
    }
}
