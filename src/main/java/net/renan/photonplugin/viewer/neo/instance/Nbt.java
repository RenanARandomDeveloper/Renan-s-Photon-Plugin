package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

public final class Nbt {
    public static final int TAG_BYTE = 1;
    public static final int TAG_SHORT = 2;
    public static final int TAG_INT = 3;
    public static final int TAG_LONG = 4;
    public static final int TAG_FLOAT = 5;
    public static final int TAG_DOUBLE = 6;
    public static final int TAG_BYTE_ARRAY = 7;
    public static final int TAG_STRING = 8;
    public static final int TAG_LIST = 9;
    public static final int TAG_COMPOUND = 10;
    public static final int TAG_INT_ARRAY = 11;
    public static final int TAG_LONG_ARRAY = 12;

    private Nbt() {
    }

    public static NbtTag.CompoundTag compound() {
        return new NbtTag.CompoundTag(new LinkedHashMap<>());
    }

    public static NbtTag.ListTag list() {
        return new NbtTag.ListTag(new ArrayList<>());
    }

    public static NbtTag copy(NbtTag tag) {
        return switch (tag) {
            case NbtTag.CompoundTag compound -> copy(compound);
            case NbtTag.ListTag list -> copy(list);
            case NbtTag.ByteArrayTag(byte[] value) -> new NbtTag.ByteArrayTag(value.clone());
            case NbtTag.IntArrayTag(int[] value) -> new NbtTag.IntArrayTag(value.clone());
            case NbtTag.LongArrayTag(long[] value) -> new NbtTag.LongArrayTag(value.clone());
            default -> tag;
        };
    }

    public static NbtTag.CompoundTag copy(NbtTag.CompoundTag compound) {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (Map.Entry<String, NbtTag> entry : compound.entries().entrySet()) {
            entries.put(entry.getKey(), copy(entry.getValue()));
        }
        return new NbtTag.CompoundTag(entries);
    }

    public static NbtTag.ListTag copy(NbtTag.ListTag list) {
        List<NbtTag> items = new ArrayList<>(list.size());
        for (NbtTag item : list.items()) {
            items.add(copy(item));
        }
        return new NbtTag.ListTag(items);
    }

    public static boolean deepEquals(NbtTag a, NbtTag b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null || a.getClass() != b.getClass()) {
            return false;
        }
        return switch (a) {
            case NbtTag.CompoundTag ca -> {
                NbtTag.CompoundTag cb = (NbtTag.CompoundTag) b;
                if (ca.entries().size() != cb.entries().size()) {
                    yield false;
                }
                for (Map.Entry<String, NbtTag> entry : ca.entries().entrySet()) {
                    NbtTag other = cb.entries().get(entry.getKey());
                    if (other == null || !deepEquals(entry.getValue(), other)) {
                        yield false;
                    }
                }
                yield true;
            }
            case NbtTag.ListTag la -> {
                NbtTag.ListTag lb = (NbtTag.ListTag) b;
                if (la.size() != lb.size()) {
                    yield false;
                }
                for (int i = 0; i < la.size(); i++) {
                    if (!deepEquals(la.get(i), lb.get(i))) {
                        yield false;
                    }
                }
                yield true;
            }
            case NbtTag.ByteArrayTag(byte[] va) -> Arrays.equals(va, ((NbtTag.ByteArrayTag) b).value());
            case NbtTag.IntArrayTag(int[] va) -> Arrays.equals(va, ((NbtTag.IntArrayTag) b).value());
            case NbtTag.LongArrayTag(long[] va) -> Arrays.equals(va, ((NbtTag.LongArrayTag) b).value());
            default -> a.equals(b);
        };
    }

    public static int typeId(NbtTag tag) {
        return switch (tag) {
            case NbtTag.ByteTag ignored -> TAG_BYTE;
            case NbtTag.ShortTag ignored -> TAG_SHORT;
            case NbtTag.IntTag ignored -> TAG_INT;
            case NbtTag.LongTag ignored -> TAG_LONG;
            case NbtTag.FloatTag ignored -> TAG_FLOAT;
            case NbtTag.DoubleTag ignored -> TAG_DOUBLE;
            case NbtTag.ByteArrayTag ignored -> TAG_BYTE_ARRAY;
            case NbtTag.StringTag ignored -> TAG_STRING;
            case NbtTag.ListTag ignored -> TAG_LIST;
            case NbtTag.CompoundTag ignored -> TAG_COMPOUND;
            case NbtTag.IntArrayTag ignored -> TAG_INT_ARRAY;
            case NbtTag.LongArrayTag ignored -> TAG_LONG_ARRAY;
        };
    }

    public static int elementType(NbtTag.ListTag list) {
        return list.size() == 0 ? 0 : typeId(list.get(0));
    }

    public static boolean isNumeric(NbtTag tag) {
        return switch (tag) {
            case NbtTag.ByteTag ignored -> true;
            case NbtTag.ShortTag ignored -> true;
            case NbtTag.IntTag ignored -> true;
            case NbtTag.LongTag ignored -> true;
            case NbtTag.FloatTag ignored -> true;
            case NbtTag.DoubleTag ignored -> true;
            default -> false;
        };
    }

    public static int asInt(NbtTag tag) {
        return switch (tag) {
            case NbtTag.ByteTag t -> t.value();
            case NbtTag.ShortTag t -> t.value();
            case NbtTag.IntTag t -> t.value();
            case NbtTag.LongTag t -> (int) t.value();
            case NbtTag.FloatTag t -> (int) Math.floor(t.value());
            case NbtTag.DoubleTag t -> (int) Math.floor(t.value());
            default -> 0;
        };
    }

    public static String string(NbtTag.CompoundTag compound, String key) {
        return compound.getString(key, "");
    }

    public static NbtTag.StringTag string(String value) {
        return new NbtTag.StringTag(value);
    }

}
