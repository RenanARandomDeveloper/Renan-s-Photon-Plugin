package net.renan.photonplugin.viewer.common.model;

import net.renan.photonplugin.viewer.common.math.Vec3;

// A Sorting Group object as the renderer sees it for one frame: everything under it is drawn together, ordered against
// its siblings by this layer/order (and by the group's own distance). Compared by identity.
public record SortGroup(int sortingLayer, int orderInLayer, Vec3 position) {
}
