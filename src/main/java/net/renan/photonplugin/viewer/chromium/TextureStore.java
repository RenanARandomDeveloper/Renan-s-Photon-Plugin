package net.renan.photonplugin.viewer.chromium;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

// Numbers each texture the page needs to draw and delivers the texels when it asks. The arrays belong to the texture
// caches; nothing here keeps them alive (weak references).
final class TextureStore {
    private static final int PRUNE_EVERY = 256;

    private final Map<int[], Entry> known = new WeakHashMap<>();
    private final Map<Integer, WeakReference<int[]>> byId = new HashMap<>();
    private int nextId = 1;

    private static boolean isUniform(int[] texels) {
        for (int i = 1; i < texels.length; i++) {
            if (texels[i] != texels[0]) {
                return false;
            }
        }
        return true;
    }

    synchronized Entry entry(int[] texels) {
        Entry known = this.known.get(texels);
        if (known == null) {
            boolean uniform = isUniform(texels);
            known = new Entry(uniform ? 0 : nextId++, uniform, texels.length == 0 ? 0 : texels[0]);
            this.known.put(texels, known);
            if (!uniform) {
                byId.put(known.id(), new WeakReference<>(texels));
                if (known.id() % PRUNE_EVERY == 0) {
                    byId.values().removeIf(reference -> reference.get() == null);
                }
            }
        }
        return known;
    }

    // Texels of texture id as B, G, R, A bytes (little-endian ARGB), or null if it was already collected.
    synchronized byte[] bytes(int id) {
        WeakReference<int[]> reference = byId.get(id);
        int[] texels = reference == null ? null : reference.get();
        return texels == null ? null : Wire.bytesOf(texels, 0, texels.length);
    }

    // A texture of identical texels needs no upload: the color travels in each triangle. id is the number the page
    // knows (0 if uniform).
    record Entry(int id, boolean uniform, int argb) {
    }
}
