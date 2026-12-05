package net.renan.photonplugin.viewer.common.render.asset;

import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// Installs the plugin's bundled default effect assets (default particle textures, primitive meshes) into the workspace's
// .photon folder, so the preview can read them as plain files. It's only done again when the bundle changes.
public final class DefaultAssetInstaller {
    public static final String INSTALLED_FOLDER_NAME = ".photon";

    // Holds the CRC32 of the bundle that was installed. When it matches the current bundle, nothing is extracted
    private static final String MARKER_FILE_NAME = ".bundle-checksum";

    private DefaultAssetInstaller() {
    }

    // Returns the install folder, or null if the bundle couldn't be read or extracted. The marker is written only after
    // a complete extraction, so a failed one is tried again next time
    public static File ensureInstalled(File workspaceFolder, PreviewDiagnostics diagnostics) {
        if (workspaceFolder == null) {
            return null;
        }
        byte[] bundleBytes = AssetResolver.readBundleBytes(diagnostics);
        if (bundleBytes == null) {
            return null;
        }
        File target = new File(workspaceFolder, INSTALLED_FOLDER_NAME);
        File marker = new File(target, MARKER_FILE_NAME);
        String expected = Long.toHexString(checksum(bundleBytes));
        if (expected.equals(readMarker(marker))) {
            return target;
        }
        if (!extract(bundleBytes, target, diagnostics)) {
            return null;
        }
        writeMarker(marker, expected, diagnostics);
        return target;
    }

    // Existing files are overwritten, and files that are no longer in the bundle aren't deleted. Entries that would end
    // up outside the install folder are skipped
    private static boolean extract(byte[] bundleBytes, File targetDir, PreviewDiagnostics diagnostics) {
        Path targetRoot = targetDir.toPath().normalize();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bundleBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                File outFile = new File(targetDir, entry.getName());
                Path outPath = outFile.toPath().normalize();
                if (!outPath.startsWith(targetRoot)) {
                    diagnostics.warn("FX viewer: skipped a default-asset entry outside the install folder: \""
                            + entry.getName() + "\"");
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    diagnostics.warn("FX viewer: couldn't create " + parent + " while installing default assets");
                    return false;
                }
                try (OutputStream out = new FileOutputStream(outFile)) {
                    zip.transferTo(out);
                }
            }
            return true;
        } catch (IOException e) {
            diagnostics.warn("FX viewer: failed to install default assets into " + targetDir
                    + " (" + e.getMessage() + ")");
            return false;
        }
    }

    private static long checksum(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return crc.getValue();
    }

    private static String readMarker(File marker) {
        try {
            return Files.readString(marker.toPath(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeMarker(File marker, String value, PreviewDiagnostics diagnostics) {
        try {
            Files.writeString(marker.toPath(), value, StandardCharsets.UTF_8);
        } catch (IOException e) {
            diagnostics.warn("FX viewer: installed default assets but failed to write the version marker ("
                    + e.getMessage() + ")");
        }
    }
}