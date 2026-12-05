package net.renan.photonplugin.viewer.neo.sim.collision;

public final class Contact {
    public static final byte BLOCK = 0;
    public static final byte FLUID = 1;
    public static final byte ENTITY = 2;
    public static final byte COLLIDER = 3;

    public double t;

    public double nx, ny, nz;

    public double px, py, pz;

    public double vx, vy, vz;
    public byte kind;

    public long key;

    public Object payload;

    public boolean trigger;

    public long identity() {
        return key * 4 + kind;
    }
}
