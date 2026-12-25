package com.formacraft.server.generation.structure;

/** Extra height above the authored slope, measured inward from either eave. */
final class HallWingSweep {
    private HallWingSweep() {}

    static int[][] sample(int span,int lift) {
        double[] taper = new double[span];
        for (int i=0;i<span;i++) {
            double t = 1.0 - (double)i/span;
            taper[i] = t*t*(3-2*t);
        }
        // Rounding the smooth curve independently can skip a whole course
        // (span 4, lift 3). Keep the authored tip and limit inward loss on both axes.
        int[][] sweep = new int[span][span];
        for (int i=0;i<span;i++) for (int k=0;k<span;k++) {
            int value=(int)Math.round(lift*taper[i]*taper[k]);
            if (i>0) value=Math.max(value,sweep[i-1][k]-1);
            if (k>0) value=Math.max(value,sweep[i][k-1]-1);
            // A hip advances on both axes at once. Axial bounds alone allow a
            // two-course drop on that step (span 3, lift 3, from (1,1) to (2,2)).
            if (i>0 && k>0) value=Math.max(value,sweep[i-1][k-1]-1);
            sweep[i][k]=value;
        }
        return sweep;
    }
}
