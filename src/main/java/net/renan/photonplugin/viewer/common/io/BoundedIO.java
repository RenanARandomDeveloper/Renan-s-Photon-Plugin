package net.renan.photonplugin.viewer.common.io;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class BoundedIO {
    private BoundedIO() {
    }

    public static byte[] readAll(Path file, long maxBytes) throws IOException {
        if (Files.size(file) > maxBytes) {
            throw tooLarge(file.getFileName(), maxBytes);
        }
        try (InputStream in = Files.newInputStream(file)) {
            return readAll(in, maxBytes, file.getFileName());
        }
    }

    public static byte[] readAll(InputStream in, long maxBytes, Object name) throws IOException {
        byte[] data = in.readNBytes((int) Math.min(maxBytes + 1, Integer.MAX_VALUE - 8));
        if (data.length > maxBytes) {
            throw tooLarge(name, maxBytes);
        }
        return data;
    }

    private static IOException tooLarge(Object name, long maxBytes) {
        return new IOException(name + " is larger than the " + (maxBytes >> 20) + " MB the viewer accepts");
    }
}
