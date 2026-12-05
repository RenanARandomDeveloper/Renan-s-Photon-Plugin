package net.renan.photonplugin.viewer.common.math;

public final class PerlinNoise {
    private static final int[] PERMUTATION = {151, 160, 137, 91, 90, 15, 131, 13, 201,
            95, 96, 53, 194, 233, 7, 225, 140, 36, 103, 30, 69, 142, 8, 99,
            37, 240, 21, 10, 23, 190, 6, 148, 247, 120, 234, 75, 0, 26,
            197, 62, 94, 252, 219, 203, 117, 35, 11, 32, 57, 177, 33, 88,
            237, 149, 56, 87, 174, 20, 125, 136, 171, 168, 68, 175, 74,
            165, 71, 134, 139, 48, 27, 166, 77, 146, 158, 231, 83, 111,
            229, 122, 60, 211, 133, 230, 220, 105, 92, 41, 55, 46, 245, 40,
            244, 102, 143, 54, 65, 25, 63, 161, 1, 216, 80, 73, 209, 76,
            132, 187, 208, 89, 18, 169, 200, 196, 135, 130, 116, 188, 159,
            86, 164, 100, 109, 198, 173, 186, 3, 64, 52, 217, 226, 250,
            124, 123, 5, 202, 38, 147, 118, 126, 255, 82, 85, 212, 207,
            206, 59, 227, 47, 16, 58, 17, 182, 189, 28, 42, 223, 183, 170,
            213, 119, 248, 152, 2, 44, 154, 163, 70, 221, 153, 101, 155,
            167, 43, 172, 9, 129, 22, 39, 253, 19, 98, 108, 110, 79, 113,
            224, 232, 178, 185, 112, 104, 218, 246, 97, 228, 251, 34, 242,
            193, 238, 210, 144, 12, 191, 179, 162, 241, 81, 51, 145, 235,
            249, 14, 239, 107, 49, 192, 214, 31, 181, 199, 106, 157, 184,
            84, 204, 176, 115, 121, 50, 45, 127, 4, 150, 254, 138, 236,
            205, 93, 222, 114, 67, 29, 24, 72, 243, 141, 128, 195, 78, 66,
            215, 61, 156, 180};
    private static final double DEFAULT_SIZE = 35;
    private static final int[] P = new int[512];
    // Classic gradient +-u +- v (u, v among x, y, z of the corner) in two accesses to operands, which holds {x, -x,
    // x-1, -(x-1), y, ..., z, ...}: row = corner (bit 0: x-1, bit 1: y-1, bit 2: z-1), column = hash & 15. Same
    // operands and the same single sum as the branching version, so the result is bit-for-bit identical, without the
    // branch mispredictions.
    private static final byte[] U_INDEX = new byte[8 * 16];
    private static final byte[] V_INDEX = new byte[8 * 16];

    static {
        for (int i = 0; i < 256; i++) {
            P[256 + i] = P[i] = PERMUTATION[i];
        }
        for (int corner = 0; corner < 8; corner++) {
            int[] axisBase = {2 * (corner & 1), 4 + 2 * (corner >> 1 & 1), 8 + 2 * (corner >> 2 & 1)};
            for (int h = 0; h < 16; h++) {
                int uAxis = h < 8 ? 0 : 1;
                int vAxis = h < 4 ? 1 : h == 12 || h == 14 ? 0 : 2;
                U_INDEX[corner * 16 + h] = (byte) (axisBase[uAxis] + (h & 1));
                V_INDEX[corner * 16 + h] = (byte) (axisBase[vAxis] + (h >> 1 & 1));
            }
        }
    }

    private final double[] operands = new double[12];
    private double seed;

    public PerlinNoise(double seed) {
        this.seed = seed;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }

    // v / 35 scaled by 2^k is exactly equal to v / (35 / 2^k), as long as v / 35 is a normal double (or v is zero).
    private static boolean scalable(double v) {
        return v == 0.0 || Math.abs(v) >= 1e-290;
    }

    public double getSeed() {
        return seed;
    }

    public void setSeed(double seed) {
        this.seed = seed;
    }

    public double noise(double x, double y, double z) {
        return octaves(x, y, z, scalable(x) && scalable(y) && scalable(z));
    }

    public double noise(double x, double y) {
        return octaves(x, y, 0f, scalable(x) && scalable(y));
    }

    public double noise(double x) {
        return octaves(x, 0f, 0f, scalable(x));
    }

    // Sum of the octaves of size 35, 17.5, ... (down to 1), as in the original: each one is smoothNoise(v / size) *
    // size.
    private double octaves(double x, double y, double z, boolean scalable) {
        double value = 0.0;
        double size = DEFAULT_SIZE;
        if (scalable) {
            double qx = x / DEFAULT_SIZE;
            double qy = y / DEFAULT_SIZE;
            double qz = z / DEFAULT_SIZE;
            double scale = 1.0;
            while (size >= 1) {
                value += smoothNoise(qx * scale, qy * scale, qz * scale) * size;
                size /= 2.0;
                scale *= 2.0;
            }
        } else {
            while (size >= 1) {
                value += smoothNoise(x / size, y / size, z / size) * size;
                size /= 2.0;
            }
        }
        return value / DEFAULT_SIZE;
    }

    private double smoothNoise(double x, double y, double z) {
        x += this.seed;
        y += this.seed;
        x += this.seed;
        double floorX = Math.floor(x);
        double floorY = Math.floor(y);
        double floorZ = Math.floor(z);
        int X = (int) floorX & 255;
        int Y = (int) floorY & 255;
        int Z = (int) floorZ & 255;
        x -= floorX;
        y -= floorY;
        z -= floorZ;
        double u = fade(x);
        double v = fade(y);
        double w = fade(z);
        int[] p = P;
        int A = p[X] + Y;
        int AA = p[A] + Z;
        int AB = p[A + 1] + Z;
        int B = p[X + 1] + Y;
        int BA = p[B] + Z;
        int BB = p[B + 1] + Z;
        double[] d = operands;
        double x1 = x - 1;
        double y1 = y - 1;
        double z1 = z - 1;
        d[0] = x;
        d[1] = -x;
        d[2] = x1;
        d[3] = -x1;
        d[4] = y;
        d[5] = -y;
        d[6] = y1;
        d[7] = -y1;
        d[8] = z;
        d[9] = -z;
        d[10] = z1;
        d[11] = -z1;
        int h000 = p[AA] & 15;
        int h100 = p[BA] & 15;
        int h010 = p[AB] & 15;
        int h110 = p[BB] & 15;
        int h001 = p[AA + 1] & 15;
        int h101 = p[BA + 1] & 15;
        int h011 = p[AB + 1] & 15;
        int h111 = p[BB + 1] & 15;
        byte[] ui = U_INDEX;
        byte[] vi = V_INDEX;
        return lerp(w, lerp(v, lerp(u, d[ui[h000]] + d[vi[h000]], d[ui[16 + h100]] + d[vi[16 + h100]]),
                        lerp(u, d[ui[32 + h010]] + d[vi[32 + h010]], d[ui[48 + h110]] + d[vi[48 + h110]])),
                lerp(v, lerp(u, d[ui[64 + h001]] + d[vi[64 + h001]], d[ui[80 + h101]] + d[vi[80 + h101]]),
                        lerp(u, d[ui[96 + h011]] + d[vi[96 + h011]], d[ui[112 + h111]] + d[vi[112 + h111]])));
    }
}
