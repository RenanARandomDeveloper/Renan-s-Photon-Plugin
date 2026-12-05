package net.renan.photonplugin.copiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AssetManifestTest {
    @TempDir Path temp;

    private CopyFilesToAssetsFolder.Mapping mapping() {
        return new CopyFilesToAssetsFolder.Mapping("source", "target", Set.of());
    }

    @Test
    void persistsOwnershipAndNeverMarksTheTargetRoot() throws Exception {
        Path target = Files.createDirectory(temp.resolve("target"));
        Path nested = Files.createDirectory(target.resolve("nested"));
        Path file = Files.writeString(nested.resolve("asset.json"), "{}");
        var manifest = new AssetManifest(temp, mapping(), target);

        manifest.mark(file);
        assertTrue(manifest.owns(file));
        assertTrue(manifest.owns(nested));
        assertFalse(manifest.owns(target));
        assertEquals(2, manifest.size());
        assertTrue(manifest.save());

        var restored = new AssetManifest(temp, mapping(), target);
        restored.load();
        assertTrue(restored.owns(file));
        assertTrue(restored.owns(nested));
        assertFalse(restored.owns(target));
        assertEquals(2, restored.size());
    }

    @Test
    void loadDropsMissingAndEscapingEntriesAndCleansInterruptedCopyFiles() throws Exception {
        Path target = Files.createDirectory(temp.resolve("target"));
        Path kept = Files.writeString(target.resolve("kept.json"), "{}");
        Path outside = Files.writeString(temp.resolve("outside.json"), "outside");
        var manifest = new AssetManifest(temp, mapping(), target);
        Path metadata = temp.resolve(".photon");
        Files.createDirectories(metadata.resolve("sync-tmp-source__target"));
        Files.writeString(metadata.resolve("sync-tmp-source__target/interrupted.tmp"), "partial");
        Files.writeString(metadata.resolve("sync-manifest-source__target.json"),
                "[\"kept.json\",\"missing.json\",\"../outside.json\",\"../../outside.json\"]");

        manifest.load();

        assertEquals(1, manifest.size());
        assertTrue(manifest.owns(kept));
        assertFalse(manifest.owns(outside));
        assertFalse(Files.exists(metadata.resolve("sync-tmp-source__target/interrupted.tmp")));
        assertTrue(Files.exists(outside), "loading a manifest must not alter files outside the target");
        assertTrue(manifest.save(), "dropped entries should be removed from the persisted manifest");
    }

    @Test
    void malformedManifestFailsClosedWithoutClaimingFiles() throws Exception {
        Path target = Files.createDirectory(temp.resolve("target"));
        Path file = Files.writeString(target.resolve("asset.json"), "content");
        Path metadata = Files.createDirectories(temp.resolve(".photon"));
        Files.writeString(metadata.resolve("sync-manifest-source__target.json"), "not json");
        var manifest = new AssetManifest(temp, mapping(), target);

        manifest.load();

        assertEquals(0, manifest.size());
        assertFalse(manifest.owns(file));
        assertEquals("content", Files.readString(file));
    }

    @Test
    void releaseAndReleaseAllUpdateOwnership() throws Exception {
        Path target = Files.createDirectory(temp.resolve("target"));
        Path nested = Files.createDirectory(target.resolve("nested"));
        Path file = Files.writeString(nested.resolve("asset.json"), "{}");
        var manifest = new AssetManifest(temp, mapping(), target);
        manifest.mark(file);

        manifest.release(file);
        assertFalse(manifest.owns(file));
        assertTrue(manifest.owns(nested));
        manifest.releaseAll();
        assertEquals(0, manifest.size());
        assertTrue(manifest.save());
    }
}
