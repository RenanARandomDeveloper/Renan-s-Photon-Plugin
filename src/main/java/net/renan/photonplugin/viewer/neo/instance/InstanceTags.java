package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

public final class InstanceTags {
    public static final String OBJECTS = "fxObjects";
    public static final String TIMELINE = "timeline";
    public static final String TYPE = "type";
    public static final String DATA = "data";
    public static final String TRANSFORM = "transform";
    public static final String ID = "id";
    public static final String PARENT = "_parentId";
    public static final String CHILDREN = "_childrenId";
    public static final String NAME = "name";
    public static final String VERSION = "version";

    public static final String INSTANCE_TYPE = "fx_instance";
    public static final String FX = "fx";
    public static final String OVERRIDES = "overrides";

    private InstanceTags() {
    }

    public static List<NbtTag.CompoundTag> objects(NbtTag.CompoundTag fxData) {
        NbtTag tag = fxData.get(OBJECTS);
        NbtTag.ListTag list = tag instanceof NbtTag.ListTag l ? l
                : tag instanceof NbtTag.CompoundTag c && c.get("payload") instanceof NbtTag.ListTag p ? p
                : new NbtTag.ListTag(List.of());
        List<NbtTag.CompoundTag> out = new ArrayList<>(list.size());
        for (NbtTag item : list.items()) {
            if (item instanceof NbtTag.CompoundTag compound) {
                out.add(compound);
            }
        }
        return out;
    }

    public static NbtTag.CompoundTag fxData(Collection<NbtTag.CompoundTag> objects, NbtTag.CompoundTag timeline) {
        NbtTag.CompoundTag tag = Nbt.compound();
        NbtTag.ListTag list = Nbt.list();
        list.items().addAll(objects);
        tag.entries().put(OBJECTS, list);
        if (timeline != null) {
            tag.entries().put(TIMELINE, timeline);
        }
        return tag;
    }

    public static String type(NbtTag.CompoundTag object) {
        return object.getString(TYPE, "");
    }

    public static boolean isInstance(NbtTag.CompoundTag object) {
        return INSTANCE_TYPE.equals(type(object));
    }

    public static NbtTag.CompoundTag data(NbtTag.CompoundTag object) {
        return object.get(DATA) instanceof NbtTag.CompoundTag data ? data : Nbt.compound();
    }

    public static NbtTag.CompoundTag transform(NbtTag.CompoundTag object) {
        return data(object).get(TRANSFORM) instanceof NbtTag.CompoundTag transform ? transform : Nbt.compound();
    }

    public static UUID id(NbtTag.CompoundTag object) {
        return InstanceIds.parse(transform(object).getString(ID, ""));
    }

    public static UUID parent(NbtTag.CompoundTag object) {
        return InstanceIds.parse(transform(object).getString(PARENT, ""));
    }

    public static List<UUID> children(NbtTag.CompoundTag object) {
        NbtTag.CompoundTag transform = transform(object);
        List<UUID> out = new ArrayList<>();
        if (transform.get(CHILDREN) instanceof NbtTag.ListTag(List<NbtTag> items)) {
            for (NbtTag item : items) {
                if (item instanceof NbtTag.StringTag(String value)) {
                    UUID id = InstanceIds.parse(value);
                    if (id != null) {
                        out.add(id);
                    }
                }
            }
        }
        return out;
    }

    public static void setParent(NbtTag.CompoundTag object, UUID parent) {
        transformOf(object).entries().put(PARENT, new NbtTag.StringTag(parent.toString()));
    }

    public static void setChildren(NbtTag.CompoundTag object, Collection<UUID> children) {
        NbtTag.ListTag list = Nbt.list();
        for (UUID child : children) {
            list.items().add(new NbtTag.StringTag(child.toString()));
        }
        transformOf(object).entries().put(CHILDREN, list);
    }

    public static String name(NbtTag.CompoundTag object) {
        return data(object).getString(NAME, "");
    }

    public static ResourceId fx(NbtTag.CompoundTag instance) {
        String value = data(instance).getString(FX, "");
        return value.isEmpty() ? null : ResourceId.tryParse(value);
    }

    public static NbtTag.CompoundTag dataOf(NbtTag.CompoundTag object) {
        if (object.get(DATA) instanceof NbtTag.CompoundTag existing) {
            return existing;
        }
        NbtTag.CompoundTag created = Nbt.compound();
        object.entries().put(DATA, created);
        return created;
    }

    private static NbtTag.CompoundTag transformOf(NbtTag.CompoundTag object) {
        NbtTag.CompoundTag data = dataOf(object);
        if (data.get(TRANSFORM) instanceof NbtTag.CompoundTag existing) {
            return existing;
        }
        NbtTag.CompoundTag created = Nbt.compound();
        data.entries().put(TRANSFORM, created);
        return created;
    }

    static Map<String, NbtTag> entriesCopy(NbtTag.CompoundTag compound) {
        return new LinkedHashMap<>(compound.entries());
    }
}
