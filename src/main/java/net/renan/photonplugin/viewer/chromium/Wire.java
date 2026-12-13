package net.renan.photonplugin.viewer.chromium;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

// A growing little-endian byte buffer: the binary frames and tables sent to the page are built in it.
final class Wire {
    private ByteBuffer buffer;

    Wire() {
        this(1 << 16);
    }

    Wire(int capacity) {
        buffer = ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN);
    }

    static byte[] bytesOf(int[] values, int from, int count) {
        ByteBuffer out = ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN);
        out.asIntBuffer().put(values, from, count);
        return out.array();
    }

    int size() {
        return buffer.position();
    }

    void clear() {
        buffer.clear();
    }

    void putFloat(float value) {
        reserve(4);
        buffer.putFloat(value);
    }

    void putShort(int value) {
        reserve(2);
        buffer.putShort((short) value);
    }

    void putInt(int value) {
        reserve(4);
        buffer.putInt(value);
    }

    void putByte(int value) {
        reserve(1);
        buffer.put((byte) value);
    }

    void putInts(int[] values) {
        reserve(values.length * 4);
        buffer.asIntBuffer().put(values);
        buffer.position(buffer.position() + values.length * 4);
    }

    void putBytes(byte[] values) {
        reserve(values.length);
        buffer.put(values);
    }

    void putAll(Wire other) {
        reserve(other.size());
        buffer.put(other.buffer.array(), 0, other.size());
    }

    // Pads with zeros up to a multiple of 4 bytes, so the typed array views of the next section are aligned.
    void align() {
        while ((buffer.position() & 3) != 0) {
            putByte(0);
        }
    }

    // Bytes written. An exactly sized Wire hands out its own array: call it once, on a Wire that will not be reused.
    byte[] toBytes() {
        return buffer.position() == buffer.capacity() ? buffer.array() : Arrays.copyOf(buffer.array(), buffer.position());
    }

    private void reserve(int more) {
        if (buffer.remaining() < more) {
            int size = Math.max(buffer.capacity() * 2, buffer.position() + more);
            ByteBuffer grown = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
            buffer.flip();
            grown.put(buffer);
            buffer = grown;
        }
    }
}
