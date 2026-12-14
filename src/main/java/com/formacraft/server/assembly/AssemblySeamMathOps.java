package com.formacraft.server.assembly;

import java.util.function.IntFunction;

/**
 * Seam/math primitives extracted from MetaAssemblyEngine.
 */
public final class AssemblySeamMathOps {
    private AssemblySeamMathOps() {}

    public static long packXYZ(int x, int y, int z) {
        // D2-13: Use all 64 bits (22 + 20 + 22) without wasted gap bits:
        // x,z in [-2_097_152, 2_097_151], y in [-524_288, 524_287].
        long xx = x & 0x3FFFFFL; // 22 bits
        long yy = y & 0xFFFFFL;  // 20 bits
        long zz = z & 0x3FFFFFL; // 22 bits
        return (xx << 42) | (yy << 22) | zz;
    }

    public static long packUV(int u, int v) {
        return (((long) u) << 32) ^ (v & 0xffffffffL);
    }

    public static long dist2(int[] a, int[] b) {
        long dx = (long) a[0] - b[0];
        long dy = (long) a[1] - b[1];
        long dz = (long) a[2] - b[2];
        return dx * dx + dy * dy + dz * dz;
    }

    public static String edgeSignature(int n, boolean reverse, IntFunction<int[]> edgePointAtIndex) {
        StringBuilder sb = new StringBuilder(n * 12);
        if (!reverse) {
            for (int i = 0; i < n; i++) {
                int[] p = edgePointAtIndex.apply(i);
                sb.append(packXYZ(p[0], p[1], p[2])).append(';');
            }
        } else {
            for (int i = n - 1; i >= 0; i--) {
                int[] p = edgePointAtIndex.apply(i);
                sb.append(packXYZ(p[0], p[1], p[2])).append(';');
            }
        }
        return sb.toString();
    }
}

