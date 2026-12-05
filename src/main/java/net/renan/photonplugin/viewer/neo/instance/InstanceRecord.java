package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record InstanceRecord(List<Modification> modified, List<UUID> removed, List<Added> added) {
    public static final InstanceRecord EMPTY = new InstanceRecord(List.of(), List.of(), List.of());

    public InstanceRecord(List<Modification> modified, List<UUID> removed, List<Added> added) {
        this.modified = List.copyOf(modified);
        this.removed = List.copyOf(removed);
        this.added = List.copyOf(added);
    }

    public static InstanceRecord read(NbtTag.CompoundTag tag) {
        if (tag == null || tag.entries().isEmpty()) {
            return EMPTY;
        }
        List<Modification> modified = new ArrayList<>();
        for (NbtTag item : compounds(tag, "modified")) {
            NbtTag.CompoundTag entry = (NbtTag.CompoundTag) item;
            UUID target = InstanceIds.parse(entry.getString("target", ""));
            NbtPatch.Change change = NbtPatch.Change.read(entry);
            if (target != null && change != null) {
                modified.add(new Modification(target, change));
            }
        }
        List<UUID> removed = new ArrayList<>();
        if (tag.get("removed") instanceof NbtTag.ListTag(List<NbtTag> items)) {
            for (NbtTag item : items) {
                if (item instanceof NbtTag.StringTag(String value)) {
                    UUID id = InstanceIds.parse(value);
                    if (id != null) {
                        removed.add(id);
                    }
                }
            }
        }
        List<Added> added = new ArrayList<>();
        for (NbtTag item : compounds(tag, "added")) {
            NbtTag.CompoundTag entry = (NbtTag.CompoundTag) item;
            UUID target = InstanceIds.parse(entry.getString("target", ""));
            UUID object = InstanceIds.parse(entry.getString("object", ""));
            if (target != null && object != null) {
                added.add(new Added(target, object));
            }
        }
        return new InstanceRecord(modified, removed, added);
    }

    private static List<NbtTag> compounds(NbtTag.CompoundTag tag, String key) {
        List<NbtTag> out = new ArrayList<>();
        if (tag.get(key) instanceof NbtTag.ListTag list && (list.size() == 0 || list.get(0) instanceof NbtTag.CompoundTag)) {
            for (NbtTag item : list.items()) {
                if (item instanceof NbtTag.CompoundTag) {
                    out.add(item);
                }
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return "InstanceRecord(modified=" + modified.size() + ", removed=" + removed.size() + ", added=" + added.size() + ")";
    }

    public record Modification(UUID target, NbtPatch.Change change) {
    }

    public record Added(UUID target, UUID object) {
    }
}
