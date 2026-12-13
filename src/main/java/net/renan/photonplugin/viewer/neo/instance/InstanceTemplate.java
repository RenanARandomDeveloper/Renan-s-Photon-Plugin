package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

// The objects of a placed effect, already baked, with their hierarchy. InstanceIds.ROOT is the parent of the top
// objects.
public final class InstanceTemplate {
    private final ResourceId id;
    private final List<NbtTag.CompoundTag> objects;
    private final NbtTag.CompoundTag timeline;
    private final Set<ResourceId> dependencies;
    private final Map<UUID, NbtTag.CompoundTag> byId = new LinkedHashMap<>();
    private final Map<UUID, UUID> parentOf = new HashMap<>();
    private final Map<UUID, List<UUID>> childrenOf = new HashMap<>();

    public InstanceTemplate(ResourceId id, List<NbtTag.CompoundTag> objects, NbtTag.CompoundTag timeline,
                            Set<ResourceId> dependencies) {
        this.id = id;
        this.objects = List.copyOf(objects);
        this.timeline = timeline;
        this.dependencies = Collections.unmodifiableSet(new LinkedHashSet<>(dependencies));
        for (NbtTag.CompoundTag object : this.objects) {
            UUID objectId = InstanceTags.id(object);
            if (objectId != null && !byId.containsKey(objectId)) {
                byId.put(objectId, object);
            }
        }

        Map<UUID, List<UUID>> listed = new HashMap<>();
        for (Map.Entry<UUID, NbtTag.CompoundTag> entry : byId.entrySet()) {
            UUID parent = InstanceTags.parent(entry.getValue());
            // A parent that is not in the template means the object hangs under the root.
            parentOf.put(entry.getKey(), parent != null && byId.containsKey(parent) ? parent : InstanceIds.ROOT);
            listed.put(entry.getKey(), InstanceTags.children(entry.getValue()));
        }

        // Breaks loops in a broken hierarchy: the object where a walk up comes back to itself is moved under the root.
        for (UUID start : byId.keySet()) {
            Set<UUID> seen = new HashSet<>();
            UUID at = start;
            while (!InstanceIds.ROOT.equals(at) && seen.add(at)) {
                at = parentOf.get(at);
            }
            if (!InstanceIds.ROOT.equals(at)) {
                parentOf.put(at, InstanceIds.ROOT);
            }
        }
        Map<UUID, List<UUID>> unordered = new LinkedHashMap<>();
        for (UUID child : byId.keySet()) {
            unordered.computeIfAbsent(parentOf.get(child), key -> new ArrayList<>()).add(child);
        }
        unordered.forEach((parent, children) -> childrenOf.put(parent,
                List.copyOf(childOrder(children, listed.getOrDefault(parent, List.of())))));
    }

    // Children keep the order saved in the parent's child list; the ones it does not list go last.
    static List<UUID> childOrder(List<UUID> children, List<UUID> saved) {
        List<UUID> sorted = new ArrayList<>(children);
        sorted.sort((a, b) -> Integer.compare(rank(saved, a), rank(saved, b)));
        return sorted;
    }

    private static int rank(List<UUID> saved, UUID child) {
        int index = saved.indexOf(child);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    public ResourceId id() {
        return id;
    }

    public List<NbtTag.CompoundTag> objects() {
        return objects;
    }

    public NbtTag.CompoundTag timeline() {
        return timeline;
    }

    public Set<ResourceId> dependencies() {
        return dependencies;
    }

    public Set<UUID> ids() {
        return byId.keySet();
    }

    public boolean contains(UUID id) {
        return byId.containsKey(id);
    }

    public NbtTag.CompoundTag object(UUID id) {
        return byId.get(id);
    }

    public UUID parent(UUID id) {
        return parentOf.getOrDefault(id, InstanceIds.ROOT);
    }

    public List<UUID> children(UUID id) {
        return childrenOf.getOrDefault(id, List.of());
    }

    // Where each object of the template goes when it is placed by this instance (see InstanceIds.xor); the root goes to
    // the instance itself.
    public Map<UUID, UUID> idMap(UUID instance) {
        Map<UUID, UUID> map = new HashMap<>(byId.size() * 2 + 1);
        map.put(InstanceIds.ROOT, instance);
        for (UUID objectId : byId.keySet()) {
            map.put(objectId, InstanceIds.xor(instance, objectId));
        }
        return map;
    }

    @Override
    public String toString() {
        return "InstanceTemplate(" + id + ", " + objects.size() + " objects)";
    }
}
