package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

public final class InstanceIds {
    // Stands for "no parent" in a template, and for the instance object itself once the template is placed.
    public static final UUID ROOT = new UUID(0, 0);

    private InstanceIds() {
    }

    // The id of a placed object is the instance id XOR its id in the template: it is the same every time, and different
    // for each instance of the same effect.
    public static UUID xor(UUID a, UUID b) {
        return new UUID(a.getMostSignificantBits() ^ b.getMostSignificantBits(),
                a.getLeastSignificantBits() ^ b.getLeastSignificantBits());
    }

    public static UUID parse(String value) {
        if (value == null || value.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }

    // NBT stores a UUID as four ints.
    public static int[] toInts(UUID id) {
        long most = id.getMostSignificantBits();
        long least = id.getLeastSignificantBits();
        return new int[]{(int) (most >> 32), (int) most, (int) (least >> 32), (int) least};
    }

    public static UUID fromInts(int[] ints) {
        return new UUID((long) ints[0] << 32 | (long) ints[1] & 0xFFFFFFFFL,
                (long) ints[2] << 32 | (long) ints[3] & 0xFFFFFFFFL);
    }

    // Copies a tag replacing the ids of the map, both as int arrays and as strings. With rootArrays, an all-zero array
    // (the root) is replaced too; in the objects it is left as it is.
    public static final class Remapper {
        private final Map<UUID, UUID> ids;
        private final Map<String, String> strings = new HashMap<>();
        private final boolean rootArrays;

        public Remapper(Map<UUID, UUID> ids) {
            this(ids, false);
        }

        public Remapper(Map<UUID, UUID> ids, boolean rootArrays) {
            this.ids = ids;
            this.rootArrays = rootArrays;
            ids.forEach((from, to) -> strings.put(from.toString(), to.toString()));
        }

        public NbtTag apply(NbtTag tag) {
            return switch (tag) {
                case NbtTag.CompoundTag compound -> apply(compound);
                case NbtTag.ListTag list -> {
                    List<NbtTag> copy = new ArrayList<>(list.size());
                    for (NbtTag element : list.items()) {
                        copy.add(apply(element));
                    }
                    yield new NbtTag.ListTag(copy);
                }
                case NbtTag.IntArrayTag(int[] array) when array.length == 4 -> {
                    UUID id = fromInts(array);
                    UUID replacement = !rootArrays && ROOT.equals(id) ? null : ids.get(id);
                    yield replacement == null ? new NbtTag.IntArrayTag(array.clone())
                            : new NbtTag.IntArrayTag(toInts(replacement));
                }
                case NbtTag.StringTag(String string) -> {
                    String replacement = strings.get(string);
                    yield replacement == null ? tag : new NbtTag.StringTag(replacement);
                }
                default -> Nbt.copy(tag);
            };
        }

        public NbtTag.CompoundTag apply(NbtTag.CompoundTag compound) {
            Map<String, NbtTag> copy = new LinkedHashMap<>();
            for (Map.Entry<String, NbtTag> entry : compound.entries().entrySet()) {
                copy.put(entry.getKey(), apply(entry.getValue()));
            }
            return new NbtTag.CompoundTag(copy);
        }

        public UUID map(UUID id) {
            return ids.get(id);
        }
    }
}
