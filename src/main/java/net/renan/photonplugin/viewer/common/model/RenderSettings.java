package net.renan.photonplugin.viewer.common.model;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.List;

// How an emitter's items are ordered. The last four fields are Photon's sorting: a sorting layer above the order
// in layer, sort-by-distance (the emitter draws as one block placed by its own distance, nudged by the fudge) and the
// Sorting Groups above it. groups, emitterPos and owner describe the object the items belong to and are filled in per
// frame by the item gatherer; the defaults draw in arrival order exactly as before. portal is the stencil portal of
// Photon (null: the emitter takes no part in one).
public record RenderSettings(Layer layer, int orderInLayer, VertexSorting vertexSorting, int sortingLayer,
                             boolean sortByDistance, float sortingFudge, List<SortGroup> groups, Vec3 emitterPos,
                             Object owner, Portal portal) {
    public static final RenderSettings DEFAULT = new RenderSettings(Layer.TRANSLUCENT, 0, VertexSorting.NONE);

    public RenderSettings(Layer layer, int orderInLayer, VertexSorting vertexSorting) {
        this(layer, orderInLayer, vertexSorting, 0, false, 0f, List.of(), null, null, null);
    }

    public RenderSettings(Layer layer, int orderInLayer, VertexSorting vertexSorting, int sortingLayer,
                          boolean sortByDistance, float sortingFudge, List<SortGroup> groups, Vec3 emitterPos,
                          Object owner) {
        this(layer, orderInLayer, vertexSorting, sortingLayer, sortByDistance, sortingFudge, groups, emitterPos, owner,
                null);
    }

    // a portal's masks and contents meet in the translucent queue, whatever layer they say
    public boolean translucent() {
        return layer == Layer.TRANSLUCENT || portal != null;
    }

    public RenderSettings withOrderInLayer(int order) {
        return new RenderSettings(layer, order, vertexSorting, sortingLayer, sortByDistance, sortingFudge, groups,
                emitterPos, owner, portal);
    }

    public RenderSettings withContext(List<SortGroup> groups, Vec3 emitterPos, Object owner) {
        return new RenderSettings(layer, orderInLayer, vertexSorting, sortingLayer, sortByDistance, sortingFudge,
                groups, emitterPos, owner, portal);
    }

    public enum Layer {OPAQUE, TRANSLUCENT}

    // How the items of one block are ordered (see Photon's ParticleSorter): by distance or depth to the camera, or by age
    public enum VertexSorting {
        NONE, DISTANCE, DISTANCE_REVERSE, DEPTH, DEPTH_REVERSE, OLDEST_IN_FRONT, YOUNGEST_IN_FRONT;

        public static VertexSorting parse(String name) {
            if (name != null) {
                for (VertexSorting mode : values()) {
                    if (mode.name().equalsIgnoreCase(name)) {
                        return mode;
                    }
                }
            }
            return NONE;
        }
    }

    // What an emitter does in a stencil portal (Photon's PortalRole): a mask marks where the portal of its group is seen
    // (HIDDEN_MASK without drawing itself), contents draw only inside it or only outside it. The group is any string;
    // a mask opens the portal where the alpha it draws is above the cutoff.
    public record Portal(Role role, String group, float cutoff) {
        public String groupName() {
            return group == null || group.isBlank() ? "default" : group;
        }

        public enum Role {
            MASK, HIDDEN_MASK, INSIDE, OUTSIDE;

            public static Role parse(String name) {
                if (name != null) {
                    for (Role role : values()) {
                        if (role.name().equalsIgnoreCase(name)) {
                            return role;
                        }
                    }
                }
                return MASK;
            }

            public boolean isMask() {
                return this == MASK || this == HIDDEN_MASK;
            }
        }
    }
}
