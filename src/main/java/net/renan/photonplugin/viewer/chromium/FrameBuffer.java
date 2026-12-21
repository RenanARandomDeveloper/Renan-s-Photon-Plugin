package net.renan.photonplugin.viewer.chromium;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicInteger;

// One frame as the page receives it: binary sections, then a JSON header and its length, built in place. It is
// reference-counted (rasterizer, channel and page requests); the last release returns the buffer to its pool.
final class FrameBuffer {
    private final Wire wire = new Wire();
    private final AtomicInteger references = new AtomicInteger();
    private final Pool pool;

    private FrameBuffer(Pool pool) {
        this.pool = pool;
    }

    Wire wire() {
        return wire;
    }

    // Backing array: the frame is its first length() bytes. Read-only for everyone but the writer.
    byte[] array() {
        return wire.array();
    }

    int length() {
        return wire.size();
    }

    // Closes the frame: appends the header and its length. The writer calls it once, last.
    void seal(CharSequence header) {
        wire.putAscii(header);
        wire.putInt(header.length());
    }

    FrameBuffer retain() {
        if (references.getAndIncrement() <= 0) {
            references.decrementAndGet();
            throw new IllegalStateException("retain after the last release");
        }
        return this;
    }

    void release() {
        int left = references.decrementAndGet();
        if (left < 0) {
            references.incrementAndGet();
            throw new IllegalStateException("released more often than retained");
        }
        if (left == 0) {
            pool.recycle(this);
        }
    }

    // Frames in flight are few (one being written, one kept, one or two being served), so a handful of spare buffers
    // is all the reuse there is to gain.
    static final class Pool {
        private static final int SPARE = 3;
        // a frame that was unusually large is not worth keeping allocated
        private static final int KEEP_UP_TO = 32 << 20;

        private final ArrayDeque<FrameBuffer> spare = new ArrayDeque<>();

        // An empty buffer holding one reference, the writer's.
        synchronized FrameBuffer acquire() {
            FrameBuffer buffer = spare.poll();
            if (buffer == null) {
                buffer = new FrameBuffer(this);
            }
            buffer.wire.clear();
            buffer.references.set(1);
            return buffer;
        }

        private synchronized void recycle(FrameBuffer buffer) {
            if (spare.size() < SPARE && buffer.wire.capacity() <= KEEP_UP_TO) {
                spare.push(buffer);
            }
        }
    }
}
