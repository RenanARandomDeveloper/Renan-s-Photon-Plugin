package net.renan.photonplugin.viewer.common.nbt;

import net.mcreator.ui.init.L10N;

import java.io.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

// Reads NBT data, gzip-compressed or not, into NbtTag objects. The data can come from any file the user has, so it's
// limited: the decompressed size, the number of tags, the nesting depth and the declared length of arrays and lists.
// Going past a limit fails with an IOException instead of exhausting memory.
public final class NbtReader {
    private static final int TAG_END = 0;
    private static final int TAG_BYTE = 1;
    private static final int TAG_SHORT = 2;
    private static final int TAG_INT = 3;
    private static final int TAG_LONG = 4;
    private static final int TAG_FLOAT = 5;
    private static final int TAG_DOUBLE = 6;
    private static final int TAG_BYTE_ARRAY = 7;
    private static final int TAG_STRING = 8;
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_INT_ARRAY = 11;
    private static final int TAG_LONG_ARRAY = 12;

    // A small gzip file can expand to a huge size, so reading stops with an error after this many bytes
    private static final long MAX_DECOMPRESSED_BYTES = 64L << 20;
    private static final int MAX_TAGS = 2_000_000;
    private static final int MAX_DEPTH = 512;

    private final DataInputStream in;
    private final Limited limited;
    private int tags;

    private NbtReader(Limited limited) {
        this.limited = limited;
        this.in = new DataInputStream(limited);
    }

    // Gzip is detected by its magic bytes. The root tag has to be a compound
    public static NbtTag.CompoundTag readCompressed(byte[] fileBytes) throws IOException {
        InputStream raw = new ByteArrayInputStream(fileBytes);
        InputStream source = looksGzipped(fileBytes) ? new GZIPInputStream(raw) : raw;
        NbtReader reader = new NbtReader(new Limited(source, MAX_DECOMPRESSED_BYTES));
        try (DataInputStream in = reader.in) {
            int typeId = in.readUnsignedByte();
            if (typeId != TAG_COMPOUND) {
                throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_root", typeId));
            }
            in.readUTF();
            return reader.readCompoundBody(0);
        }
    }

    private static boolean looksGzipped(byte[] bytes) {
        return bytes.length >= 2 && (bytes[0] & 0xFF) == 0x1f && (bytes[1] & 0xFF) == 0x8b;
    }

    private NbtTag readTag(int typeId, int depth) throws IOException {
        if (++tags > MAX_TAGS || depth > MAX_DEPTH) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_too_complex", MAX_TAGS, MAX_DEPTH));
        }
        return switch (typeId) {
            case TAG_BYTE -> new NbtTag.ByteTag(in.readByte());
            case TAG_SHORT -> new NbtTag.ShortTag(in.readShort());
            case TAG_INT -> new NbtTag.IntTag(in.readInt());
            case TAG_LONG -> new NbtTag.LongTag(in.readLong());
            case TAG_FLOAT -> new NbtTag.FloatTag(in.readFloat());
            case TAG_DOUBLE -> new NbtTag.DoubleTag(in.readDouble());
            case TAG_BYTE_ARRAY -> {
                byte[] data = new byte[arrayLength(Byte.BYTES)];
                in.readFully(data);
                yield new NbtTag.ByteArrayTag(data);
            }
            case TAG_STRING -> new NbtTag.StringTag(in.readUTF());
            case TAG_LIST -> readListBody(depth + 1);
            case TAG_COMPOUND -> readCompoundBody(depth + 1);
            case TAG_INT_ARRAY -> {
                int[] data = new int[arrayLength(Integer.BYTES)];
                for (int i = 0; i < data.length; i++) {
                    data[i] = in.readInt();
                }
                yield new NbtTag.IntArrayTag(data);
            }
            case TAG_LONG_ARRAY -> {
                long[] data = new long[arrayLength(Long.BYTES)];
                for (int i = 0; i < data.length; i++) {
                    data[i] = in.readLong();
                }
                yield new NbtTag.LongArrayTag(data);
            }
            default -> throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_tag", typeId));
        };
    }

    // A declared length can't be bigger than what's left to read, so a tiny file can't ask for a huge array. A negative
    // length counts as 0
    private int arrayLength(int elementBytes) throws IOException {
        int length = Math.max(0, in.readInt());
        if ((long) length * elementBytes > limited.left) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_array_too_big", length));
        }
        return length;
    }

    private NbtTag.CompoundTag readCompoundBody(int depth) throws IOException {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        while (true) {
            int typeId = in.readUnsignedByte();
            if (typeId == TAG_END) {
                break;
            }
            String name = in.readUTF();
            entries.put(name, readTag(typeId, depth));
        }
        return new NbtTag.CompoundTag(entries);
    }

    // The count gets the same check as the arrays. A list of TAG_END has no items whatever its count says, and the
    // initial capacity is capped so a big declared count doesn't allocate that much up front
    private NbtTag.ListTag readListBody(int depth) throws IOException {
        int elementTypeId = in.readUnsignedByte();
        int count = in.readInt();
        if (count > limited.left) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_list_too_big", count));
        }
        List<NbtTag> items = new ArrayList<>(Math.clamp(count, 0, 256));
        if (elementTypeId != TAG_END) {
            for (int i = 0; i < count; i++) {
                items.add(readTag(elementTypeId, depth));
            }
        }
        return new NbtTag.ListTag(items);
    }

    // Counts the bytes read and fails past the limit. What is left is also what the declared lengths are checked against
    private static final class Limited extends FilterInputStream {
        long left;

        Limited(InputStream in, long limit) {
            super(in);
            this.left = limit;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                spend(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) {
                spend(n);
            }
            return n;
        }

        private void spend(long n) throws IOException {
            if ((left -= n) < 0) {
                throw new IOException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.nbt_too_large", MAX_DECOMPRESSED_BYTES >> 20));
            }
        }
    }
}