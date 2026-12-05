package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.ArrayList;
import java.util.List;

public final class NbtPatch {
    public static final String SIZE = "size";

    private NbtPatch() {
    }

    // Applies the changes to a copy of onto (the original is not changed) and also returns those that could not be
    // applied.
    public static Result apply(NbtTag.CompoundTag onto, List<Change> changes, boolean lenient) {
        NbtTag.CompoundTag result = Nbt.copy(onto);
        List<Change> unused = new ArrayList<>();
        for (Change change : changes) {
            if (!applyOne(result, change, lenient)) {
                unused.add(change);
            }
        }
        return new Result(result, unused);
    }

    public static Result apply(NbtTag.CompoundTag onto, List<Change> changes) {
        return apply(onto, changes, false);
    }

    // Applies a change following the path from root; returns false if the path does not exist or the change does not
    // fit the target. With lenient, it creates compounds missing in the middle of the path (except when the next
    // segment is a list index). The root receives a copy of the value.
    private static boolean applyOne(NbtTag.CompoundTag root, Change change, boolean lenient) {
        List<String> path = change.path();
        if (path.isEmpty()) {
            return false;
        }
        NbtTag at = root;
        for (int i = 0; i < path.size() - 1; i++) {
            NbtTag next = child(at, path.get(i));
            if (next == null && lenient && at instanceof NbtTag.CompoundTag(
                    java.util.Map<String, NbtTag> entries
            ) && index(path.get(i + 1)) < 0) {
                NbtTag.CompoundTag created = Nbt.compound();
                entries.put(path.get(i), created);
                next = created;
            }
            if (next == null) {
                return false;
            }
            at = next;
        }
        String last = path.get(path.size() - 1);
        if (at instanceof NbtTag.CompoundTag compound) {
            if (change.remove()) {
                if (!compound.has(last)) {
                    return false;
                }
                compound.entries().remove(last);
                return true;
            }
            compound.entries().put(last, Nbt.copy(change.value()));
            return true;
        }
        if (at instanceof NbtTag.ListTag list && !change.remove()) {
            return applyToList(list, last, change.value());
        }
        return false;
    }

    private static boolean applyToList(NbtTag.ListTag list, String segment, NbtTag value) {
        if (SIZE.equals(segment)) {
            if (!Nbt.isNumeric(value)) {
                return false;
            }
            int size = Math.max(0, Nbt.asInt(value));

            while (list.size() > size) {
                list.items().remove(list.size() - 1);
            }
            return true;
        }
        int index = index(segment);
        if (index < 0 || index > list.size()) {
            return false;
        }
        NbtTag copy = Nbt.copy(value);

        int held = Nbt.elementType(list);
        if (held != 0 && Nbt.typeId(copy) != held) {
            return false;
        }
        if (index == list.size()) {
            list.items().add(copy);
        } else {
            list.items().set(index, copy);
        }
        return true;
    }

    private static NbtTag child(NbtTag parent, String segment) {
        if (parent instanceof NbtTag.CompoundTag compound) {
            return compound.get(segment);
        }
        if (parent instanceof NbtTag.ListTag list) {
            int index = index(segment);
            return index >= 0 && index < list.size() ? list.get(index) : null;
        }
        return null;
    }

    static int index(String segment) {
        if (segment.isEmpty() || segment.length() > 9) {
            return -1;
        }
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        return Integer.parseInt(segment);
    }

    public static NbtTag get(NbtTag.CompoundTag data, List<String> path) {
        NbtTag at = data;
        for (int i = 0; i < path.size() && at != null; i++) {
            at = child(at, path.get(i));
        }
        return at;
    }

    public record Change(List<String> path, NbtTag value, boolean remove) {
        public Change {
            path = List.copyOf(path);
        }

        public static Change set(List<String> path, NbtTag value) {
            return new Change(path, value, false);
        }

        public static Change remove(List<String> path) {
            return new Change(path, null, true);
        }

        public static Change read(NbtTag.CompoundTag tag) {
            if (!(tag.get("path") instanceof NbtTag.ListTag segments) || segments.size() == 0) {
                return null;
            }
            List<String> path = new ArrayList<>(segments.size());
            for (NbtTag segment : segments.items()) {
                if (!(segment instanceof NbtTag.StringTag(String value))) {
                    return null;
                }
                path.add(value);
            }
            if (truthy(tag.get("remove"))) {
                return remove(path);
            }
            NbtTag value = tag.get("value");
            return value == null ? null : set(path, Nbt.copy(value));
        }

        private static boolean truthy(NbtTag tag) {
            return tag != null && Nbt.isNumeric(tag) && (byte) (Nbt.asInt(tag) & 0xFF) != 0;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Change(
                    List<String> path1, NbtTag value1, boolean remove1
            ) && remove == remove1 && path.equals(path1)
                    && (value == null ? value1 == null : Nbt.deepEquals(value, value1));
        }

        @Override
        public int hashCode() {
            return 31 * path.hashCode() + (remove ? 1 : 0);
        }
    }

    public record Result(NbtTag.CompoundTag tag, List<Change> unused) {
    }
}
