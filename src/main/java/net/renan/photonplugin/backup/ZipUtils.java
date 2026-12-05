package net.renan.photonplugin.backup;

import net.mcreator.ui.init.L10N;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collections;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.*;

final class ZipUtils {
    private static final int BUFFER_SIZE = 64 * 1024;

    private ZipUtils() {
    }

    // Writes to a .tmp next to the target and only renames at the end (atomically), so the destination never shows up as a half-written zip.
    // An orphaned .tmp left by a crash is cleaned up later by BackupOperations.sweepLeftovers when it sits in a backups folder (not for export destinations).
    static void write(File destination, ZipWriter writer) throws IOException {
        Path target = destination.toPath();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, CREATE, TRUNCATE_EXISTING, WRITE);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel), BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_SPEED);
                writer.write(zos);
                zos.finish();
                zos.flush();
                // Get the data onto disk BEFORE the rename: without this, a power loss leaves a truncated .zip with a valid name.
                channel.force(true);
            }
            Files.move(temp, target, ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    // Adds the whole folder under entryPrefix. Directories get their own entries (ending in "/"),
    // so empty folders are preserved too.
    static void appendDirectoryToZip(ZipOutputStream zos, Path baseDir, String entryPrefix) throws IOException {
        Path base = baseDir.toRealPath();
        String prefix = normalizePrefix(entryPrefix);
        byte[] buffer = new byte[BUFFER_SIZE];
        Files.walkFileTree(base, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                String relative = entryName(base.relativize(dir));
                String name = relative.isEmpty() ? prefix : prefix + relative + "/";
                if (!name.isEmpty()) {
                    zos.putNextEntry(new ZipEntry(name));
                    zos.closeEntry();
                }
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile() || Files.isRegularFile(file)) {
                    try (InputStream in = Files.newInputStream(file)) {
                        zos.putNextEntry(new ZipEntry(prefix + entryName(base.relativize(file))));
                        copy(in, zos, buffer);
                        zos.closeEntry();
                    } catch (NoSuchFileException vanished) {
                        // vanished after the walk started: leave it out of the zip
                    }
                }
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                if (exc instanceof NoSuchFileException) return CONTINUE;
                throw exc;
            }
        });
    }

    static void appendZipEntries(ZipOutputStream zos, File sourceZip, String entryPrefix) throws IOException {
        String prefix = normalizePrefix(entryPrefix);
        byte[] buffer = new byte[BUFFER_SIZE];
        try (ZipFile zip = new ZipFile(sourceZip)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                zos.putNextEntry(new ZipEntry(prefix + entry.getName()));
                if (!entry.isDirectory()) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        copy(in, zos, buffer);
                    }
                }
                zos.closeEntry();
            }
        }
    }

    // Extracts only the entries under `folder` into targetDir (minus the prefix) and returns false if the zip has nothing in that folder.
    // Rejects entries that would escape targetDir (zip-slip).
    static boolean extractFolder(File zipFile, String folder, Path targetDir) throws IOException {
        Path root = targetDir.toAbsolutePath().normalize();
        String prefix = normalizePrefix(folder);
        boolean found = false;

        try (ZipFile zip = new ZipFile(zipFile)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                String name = entry.getName();
                if (!name.startsWith(prefix)) continue;
                found = true;
                Path out;
                try {
                    out = root.resolve(name.substring(prefix.length())).normalize();
                } catch (InvalidPathException e) {
                    throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.zip_invalid_name", name), e);
                }
                if (!out.startsWith(root)) {
                    throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.zip_slip", name));
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zip.getInputStream(entry)) {
                    Files.copy(in, out, REPLACE_EXISTING);
                }
            }
        }
        return found;
    }

    private static void copy(InputStream in, ZipOutputStream out, byte[] buffer) throws IOException {
        for (int read; (read = in.read(buffer)) > 0; ) out.write(buffer, 0, read);
    }

    private static String entryName(Path relative) {
        return relative.toString().replace(File.separatorChar, '/');
    }

    private static String normalizePrefix(String entryPrefix) {
        return entryPrefix.isEmpty() || entryPrefix.endsWith("/") ? entryPrefix : entryPrefix + "/";
    }

    @FunctionalInterface
    interface ZipWriter {
        void write(ZipOutputStream zos) throws IOException;
    }
}