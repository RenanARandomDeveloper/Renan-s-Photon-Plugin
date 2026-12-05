package net.renan.photonplugin.copiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AssetMirrorTest {
    @TempDir Path temp;

    private AssetMirror mirror(Path source, Path target, Set<String> excluded) {
        var mapping = new CopyFilesToAssetsFolder.Mapping("source", "target", excluded);
        var manifest = new AssetManifest(temp, mapping, target);
        manifest.load();
        return new AssetMirror(source, target, mapping::excludes, manifest, () -> false);
    }

    @Test
    void copiesSourceAssetsSkipsExcludedNamesAndPreservesUnmanagedTargetFiles() throws Exception {
        Path source = Files.createDirectories(temp.resolve("source/pack"));
        Files.writeString(source.resolve("managed.json"), "source");
        Files.writeString(source.resolve("IGNORE"), "excluded");
        Path target = Files.createDirectories(temp.resolve("target"));
        Path userFile = Files.writeString(target.resolve("keep.txt"), "user data");
        AssetMirror mirror = mirror(source.getParent(), target, Set.of("ignore"));

        assertTrue(mirror.reconcile(List.of(source.getParent())));

        assertEquals("source", Files.readString(target.resolve("pack/managed.json")));
        assertFalse(Files.exists(target.resolve("pack/IGNORE")));
        assertEquals("user data", Files.readString(userFile));
        assertEquals(1, mirror.changes());
    }

    @Test
    void removesOnlyManagedFilesAndLeavesUnmanagedContentsInOwnedDirectories() throws Exception {
        Path source = Files.createDirectories(temp.resolve("source/pack"));
        Path sourceFile = Files.writeString(source.resolve("managed.json"), "source");
        Path target = temp.resolve("target");
        AssetMirror mirror = mirror(source.getParent(), target, Set.of());
        assertTrue(mirror.reconcile(List.of(source.getParent())));
        Path targetManaged = target.resolve("pack/managed.json");
        Path userFile = Files.writeString(target.resolve("pack/manual.txt"), "keep");

        Files.delete(sourceFile);
        assertTrue(mirror.reconcile(List.of(source.getParent())));

        assertFalse(Files.exists(targetManaged));
        assertEquals("keep", Files.readString(userFile));
        assertTrue(Files.isDirectory(userFile.getParent()));
        assertEquals(1, mirror.changes());
    }

    @Test
    void releasesOwnershipWhenSourceRootDisappearsWithoutDeletingTarget() throws Exception {
        Path source = Files.createDirectories(temp.resolve("source"));
        Files.writeString(source.resolve("asset.json"), "source");
        Path target = temp.resolve("target");
        AssetMirror mirror = mirror(source, target, Set.of());
        assertTrue(mirror.reconcile(List.of(source)));
        Path mirrored = target.resolve("asset.json");
        assertTrue(Files.exists(mirrored));

        Files.delete(source.resolve("asset.json"));
        Files.delete(source);
        mirror.releaseIfSourceLost(false);

        assertEquals("source", Files.readString(mirrored));
        assertTrue(mirror.reconcile(List.of(source)));
        assertEquals("source", Files.readString(mirrored), "a missing source root must not erase the previous mirror");
    }
}
