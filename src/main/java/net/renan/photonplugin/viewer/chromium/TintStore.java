package net.renan.photonplugin.viewer.chromium;

import net.renan.photonplugin.viewer.common.render.texture.TintCache;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;

// Numbers the tint tables (256 RGBA texels) so each is sent to the page only once. A tint has a slot (row of the
// page's tint texture) and an id that changes when the slot is reused. Slots of collected tints are reused, oldest
// first; when all are taken, the least recently named ones not used by the current frame are reassigned.
final class TintStore {
    static final int SLOTS = 1 << 13;
    static final int ROW_BYTES = 256 * 4;
    // slots freed together when none is left, so a frame of many new tints does not search for each one
    private static final int STEAL_BATCH = 512;

    static {
        if (TintCache.MAX_ENTRIES >= SLOTS) {
            throw new ExceptionInInitializerError("TintCache.MAX_ENTRIES must stay below the tint slots of the page");
        }
    }

    private final Map<TintCache.Tint, Entry> known = new WeakHashMap<>();
    private final Entry[] bySlot = new Entry[SLOTS];
    private final ReferenceQueue<TintCache.Tint> collected = new ReferenceQueue<>();
    private final ArrayDeque<Integer> free = new ArrayDeque<>();
    private int nextSlot;
    private long nextId = 1;
    private long frame;

    private static int firstKept(TintCache.Tint tint) {
        int first = 256;
        for (int v = 0; v < 256 && first == 256; v++) {
            if (tint.alpha[v] >= 0) {
                first = v;
            }
        }
        for (int v = first; v < 256; v++) {
            if (tint.alpha[v] < 0) {
                throw new GpuUnsupportedException("a tint that drops texels above the first kept one");
            }
        }
        return first;
    }

    // RGBA bytes per source value; a dropped texel keeps alpha 0.
    private static byte[] tableOf(TintCache.Tint tint) {
        byte[] table = new byte[ROW_BYTES];
        for (int v = 0; v < 256; v++) {
            table[v * 4] = (byte) (tint.red == null ? tint.rgb >> 16 : tint.red[v] >> 16);
            table[v * 4 + 1] = (byte) (tint.green == null ? tint.rgb >> 8 : tint.green[v] >> 8);
            table[v * 4 + 2] = (byte) (tint.blue == null ? tint.rgb : tint.blue[v]);
            table[v * 4 + 3] = (byte) Math.max(tint.alpha[v], 0);
        }
        return table;
    }

    // Marks the start of a frame: the tints named from now on are the ones it needs.
    synchronized void beginFrame() {
        frame++;
    }

    // The tint's slot, id and first kept alpha, assigned on first use. Throws GpuUnsupportedException for a tint the
    // page cannot reproduce or when every slot belongs to a live tint.
    synchronized Entry entry(TintCache.Tint tint) {
        Entry entry = known.get(tint);
        if (entry != null) {
            entry.usedIn = frame;
            return entry;
        }
        int firstKept = firstKept(tint);
        reclaim();
        if (free.isEmpty() && nextSlot >= SLOTS) {
            steal();
        }
        int slot;
        if (!free.isEmpty()) {
            slot = free.poll();
        } else if (nextSlot < SLOTS) {
            slot = nextSlot++;
        } else {
            throw new GpuUnsupportedException("more than " + SLOTS + " different tints in one frame");
        }
        entry = new Entry(slot, nextId++, firstKept, tableOf(tint), tint, collected);
        entry.usedIn = frame;
        known.put(tint, entry);
        bySlot[slot] = entry;
        return entry;
    }

    // The rows of the given (slot, id) pairs, 1 KB each in that order, or null if any slot has since passed to another
    // tint (the page then drops the frame that asked and takes the next).
    synchronized byte[] rows(long[] slotAndId) {
        byte[] out = new byte[slotAndId.length / 2 * ROW_BYTES];
        for (int i = 0; i < slotAndId.length; i += 2) {
            long slot = slotAndId[i];
            Entry entry = slot >= 0 && slot < SLOTS ? bySlot[(int) slot] : null;
            if (entry == null || entry.id != slotAndId[i + 1]) {
                return null;
            }
            System.arraycopy(entry.table, 0, out, i / 2 * ROW_BYTES, ROW_BYTES);
        }
        return out;
    }

    // Frees the slots of the tints the current frame has not named, the least recently named first. The tint objects
    // stay with their caches: one used again simply takes a new slot, and the page a new row.
    private void steal() {
        List<Entry> idle = new ArrayList<>();
        for (Entry entry : bySlot) {
            if (entry != null && entry.usedIn < frame) {
                idle.add(entry);
            }
        }
        idle.sort(Comparator.comparingLong(entry -> entry.usedIn));
        for (Entry entry : idle.subList(0, Math.min(STEAL_BATCH, idle.size()))) {
            TintCache.Tint tint = entry.get();
            if (tint != null) {
                known.remove(tint);
            }
            bySlot[entry.slot] = null;
            free.add(entry.slot);
        }
    }

    // Frees the slots of tints that have been collected.
    private void reclaim() {
        for (var gone = collected.poll(); gone != null; gone = collected.poll()) {
            Entry entry = (Entry) gone;
            if (bySlot[entry.slot] == entry) {
                bySlot[entry.slot] = null;
                free.add(entry.slot);
            }
        }
    }

    // What a triangle carries to name its tint: slot | firstKept << 16.
    static final class Entry extends WeakReference<TintCache.Tint> {
        final int slot;
        final long id;
        final int firstKept;
        private final byte[] table;
        // the last frame that named this tint
        long usedIn;

        private Entry(int slot, long id, int firstKept, byte[] table, TintCache.Tint tint,
                      ReferenceQueue<TintCache.Tint> queue) {
            super(tint, queue);
            this.slot = slot;
            this.id = id;
            this.firstKept = firstKept;
            this.table = table;
        }

        int word() {
            return slot | firstKept << 16;
        }
    }
}
