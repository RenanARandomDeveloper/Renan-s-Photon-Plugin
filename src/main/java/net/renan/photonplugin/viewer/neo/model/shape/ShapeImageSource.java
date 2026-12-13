package net.renan.photonplugin.viewer.neo.model.shape;

// Where the simulation gets the pixels of a shape texture mask. The mesh resolver handed to the simulation may also
// implement this (the viewer's MeshCache does); a resolver that doesn't leaves the masks off, as when the file is
// missing.
public interface ShapeImageSource {
    // null when the image can't be read
    ShapeImage shapeImage(String reference);
}
