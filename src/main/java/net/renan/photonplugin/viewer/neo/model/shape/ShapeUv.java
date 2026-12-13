package net.renan.photonplugin.viewer.neo.model.shape;

// Where on the shape a sample landed, as a texture coordinate: what Photon's shape texture mask reads (its
// ShapeSampleContext). A shape fills it in only when it is asked for (a null ShapeUv costs nothing and changes no
// random draw), and a shape without a surface (Dot, Function) leaves hasUv false, so a mask doesn't apply to it.
public final class ShapeUv {
    public final int channel;
    public boolean hasUv;
    public float u;
    public float v;
    public boolean wrap;

    public ShapeUv(int channel) {
        this.channel = channel;
    }

    public void set(float u, float v, boolean wrap) {
        this.hasUv = true;
        this.u = u;
        this.v = v;
        this.wrap = wrap;
    }
}
