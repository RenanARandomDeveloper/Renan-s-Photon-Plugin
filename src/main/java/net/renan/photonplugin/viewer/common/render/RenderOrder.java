package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.model.SortGroup;

import java.util.*;

// The draw order of a frame's items, as Photon orders its draw buckets (RenderPassPipeline.compareBuckets).
// Items with the same pass settings (and the same Sorting Groups, and the same emitter when it sorts by distance) form
// a bucket; opaque buckets come before translucent ones and each kind is ordered by a tree walk: two buckets compare by
// the two ancestors just below the deepest Sorting Group they share (a group or the bucket itself). Siblings order by
// sorting layer, then order in layer, then unsorted before sorted (sort-by-distance buckets and every group), the
// sorted ones farthest first, and last by when they first appeared. Without Sorting Groups, sorting layers or
// sort-by-distance, that is exactly the earlier order (order in layer, then first appearance). Inside a bucket the items
// follow their depth key (farthest key first) when the pass sorts its vertices, otherwise they keep their arrival order.
public final class RenderOrder {
    private RenderOrder() {
    }

    public static List<RenderItem> order(List<RenderItem> items, Vec3 eye) {
        Map<Key, Bucket> buckets = new LinkedHashMap<>();
        for (RenderItem item : items) {
            RenderSettings rs = item.renderSettings();
            Key key = new Key(rs.translucent(), rs.sortingLayer(), rs.orderInLayer(), rs.vertexSorting(),
                    rs.sortByDistance(), rs.sortingFudge(), rs.groups(), rs.sortByDistance() ? rs.owner() : null,
                    item.passKind(), item.material(), item.blendMode());
            Bucket bucket = buckets.get(key);
            if (bucket == null) {
                bucket = new Bucket(key, buckets.size(), rs.emitterPos());
                buckets.put(key, bucket);
            }
            bucket.items.add(item);
        }
        Map<SortGroup, Integer> groupRank = new IdentityHashMap<>();
        for (Bucket bucket : buckets.values()) {
            for (SortGroup group : bucket.key.groups) {
                groupRank.merge(group, bucket.submission, Math::min);
            }
        }
        List<Bucket> ordered = new ArrayList<>(buckets.values());
        Frame frame = new Frame(eye, groupRank);
        try {
            ordered.sort((a, b) -> a.key.translucent != b.key.translucent ? (a.key.translucent ? 1 : -1)
                    : compare(a, b, frame));
        } catch (IllegalArgumentException inconsistent) {
            // an order that is not transitive (NaN positions): fall back to the plain pass order
            ordered.sort(Comparator.comparing((Bucket b) -> b.key.translucent ? 1 : 0)
                    .thenComparingInt(b -> b.key.sortingLayer).thenComparingInt(b -> b.key.orderInLayer)
                    .thenComparingInt(b -> b.submission));
        }
        List<RenderItem> result = new ArrayList<>(items.size());
        for (Bucket bucket : ordered) {
            if (bucket.key.sorting != RenderSettings.VertexSorting.NONE) {
                bucket.items.sort((a, b) -> Float.compare(b.depthKey(), a.depthKey()));
            }
            result.addAll(bucket.items);
        }
        return result;
    }

    static int compare(Bucket a, Bucket b, Frame frame) {
        if (a == b) {
            return 0;
        }
        List<SortGroup> ga = a.key.groups;
        List<SortGroup> gb = b.key.groups;
        int common = Math.min(ga.size(), gb.size());
        int depth = 0;
        while (depth < common && ga.get(depth) == gb.get(depth)) {
            depth++;
        }
        SortGroup groupA = depth < ga.size() ? ga.get(depth) : null;
        SortGroup groupB = depth < gb.size() ? gb.get(depth) : null;

        int cmp = Integer.compare(groupA != null ? groupA.sortingLayer() : a.key.sortingLayer,
                groupB != null ? groupB.sortingLayer() : b.key.sortingLayer);
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(groupA != null ? groupA.orderInLayer() : a.key.orderInLayer,
                groupB != null ? groupB.orderInLayer() : b.key.orderInLayer);
        if (cmp != 0) {
            return cmp;
        }
        boolean sortedA = groupA != null || a.key.sortByDistance;
        boolean sortedB = groupB != null || b.key.sortByDistance;
        if (sortedA != sortedB) {
            return sortedA ? 1 : -1;
        }
        if (sortedA) {
            cmp = Float.compare(distance(b, groupB, frame), distance(a, groupA, frame));
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(rank(a, groupA, frame), rank(b, groupB, frame));
    }

    private static float distance(Bucket bucket, SortGroup group, Frame frame) {
        if (group != null) {
            return frame.distance(group.position());
        }
        float fudge = bucket.key.fudge;
        return frame.distance(bucket.position) + (Float.isFinite(fudge) ? fudge : 0f);
    }

    private static int rank(Bucket bucket, SortGroup group, Frame frame) {
        return group != null ? frame.groupRank.getOrDefault(group, Integer.MAX_VALUE) : bucket.submission;
    }

    record Key(boolean translucent, int sortingLayer, int orderInLayer, RenderSettings.VertexSorting sorting,
               boolean sortByDistance, float fudge, List<SortGroup> groups, Object owner, String kind,
               IMaterial material, BlendMode blend) {
    }

    static final class Bucket {
        final Key key;
        final int submission;
        final Vec3 position;
        final List<RenderItem> items = new ArrayList<>();

        Bucket(Key key, int submission, Vec3 position) {
            this.key = key;
            this.submission = submission;
            this.position = position;
        }
    }

    record Frame(Vec3 eye, Map<SortGroup, Integer> groupRank) {
        float distance(Vec3 position) {
            if (eye == null || position == null) {
                return 0f;
            }
            float d = new Vec3(position).sub(eye).length();
            return Float.isFinite(d) ? d : 0f;
        }
    }
}
