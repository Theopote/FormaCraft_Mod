package com.formacraft.server.terrain;

import com.formacraft.common.model.request.SiteContext;
import java.util.*;

/** Server-thread survey state. A null column means unknown, never sea level. */
final class SiteSurvey {
    static final int MAX_COLUMNS = 16_384;
    record Column(int y, char kind, Integer bed, Integer top, String biome) {}
    interface Reader { Column read(int x, int z); }
    record Bounds(int x0, int z0, int x1, int z1) {
        boolean contains(int x, int z) { return x >= x0 && x <= x1 && z >= z0 && z <= z1; }
        Bounds expand(int n) { return new Bounds(x0-n,z0-n,x1+n,z1+n); }
        boolean near(int x, int z, int radius) {
            return x0 >= (long)x-radius && x1 <= (long)x+radius
                    && z0 >= (long)z-radius && z1 <= (long)z+radius;
        }
    }

    private final int x, y, z;
    private final String dimension;
    private final Layer inner, outer;
    private final Map<String,Integer> biomes = new TreeMap<>();
    private final List<String> warnings = new ArrayList<>();
    private long hash = 0xcbf29ce484222325L;

    SiteSurvey(int x, int y, int z, String dimension, Bounds area) {
        this.x=x; this.y=y; this.z=z; this.dimension=dimension;
        if (area == null) {
            area = new Bounds(x-16,z-16,x+15,z+15);
            warnings.add("DEFAULT_32");
        }
        if (!area.near(x,z,160)) throw new IllegalArgumentException("survey range");
        int step = 1;
        while ((1+(area.x1-area.x0)/step)*(1+(area.z1-area.z0)/step) > MAX_COLUMNS) step++;
        if (step > 1) warnings.add("INNER_DOWNSAMPLED");
        inner = new Layer(area,step);
        outer = new Layer(area.expand(16),4);
    }

    private final class Layer {
        final Bounds area;
        final int step, cols, rows;
        final Integer[][] heights;
        final char[][] classes;
        final Map<Integer,Integer> beds = new TreeMap<>(), tops = new TreeMap<>();
        int next, known, sampled;
        Layer(Bounds area, int step) {
            this.area=area; this.step=step;
            cols=1+(area.x1-area.x0)/step; rows=1+(area.z1-area.z0)/step;
            heights=new Integer[rows][cols]; classes=new char[rows][cols];
            for (char[] row : classes) Arrays.fill(row, '?');
        }
        boolean done() { return next == cols*rows; }
        void advance(Reader reader) {
            int index=next++, row=index/cols, col=index%cols;
            int wx=area.x0+col*step, wz=area.z0+row*step;
            if (this == outer && inner.area.contains(wx,wz)) {
                classes[row][col]='-';
                return;
            }
            sampled++;
            Column c=reader.read(wx,wz);
            if (c == null) return;
            known++;
            heights[row][col]=c.y-y;
            classes[row][col]=c.kind;
            if (c.bed!=null) beds.put(index,c.bed-y);
            if (c.top!=null) tops.put(index,c.top-y);
            if (this == inner) {
                hash=(hash ^ index)*1099511628211L;
                hash=(hash ^ c.y)*1099511628211L;
                hash=(hash ^ c.kind)*1099511628211L;
                // A changed riverbed or roof can invalidate a plan without moving the surface.
                hash=(hash ^ (c.bed==null ? Integer.MIN_VALUE : c.bed))*1099511628211L;
                hash=(hash ^ (c.top==null ? Integer.MIN_VALUE : c.top))*1099511628211L;
                if (c.biome!=null) biomes.merge(c.biome,1,Integer::sum);
            }
        }
        SiteContext.Grid grid() {
            return new SiteContext.Grid(area.x0-x, area.z0-z, area.x1-x, area.z1-z, step,
                    known/(double)Math.max(1,sampled), heights,
                    Arrays.stream(classes).map(String::new).toArray(String[]::new),beds,tops);
        }
    }
    boolean done() { return outer.done(); }
    void advance(Reader reader) { (inner.done() ? outer : inner).advance(reader); }
    SiteContext finish(List<int[]> structures) {
        if (!inner.done()) throw new IllegalStateException("incomplete inner survey");
        if (inner.known < inner.sampled) warnings.add("UNKNOWN_INNER");
        if (inner.known*5 < inner.sampled*4) warnings.add("LOW_COVERAGE");
        if (!outer.done()) warnings.add("OUTER_TIMEOUT");
        if (outer.known < outer.sampled) warnings.add("UNKNOWN_OUTER");
        if (structures.size()>12) warnings.add("STRUCTURES_TRUNCATED");
        return new SiteContext(1,new int[]{x,y,z},dimension,inner.grid(),outer.done()?outer.grid():null,
                biomes,structures.stream().limit(12).toList(),Long.toUnsignedString(hash,16),List.copyOf(warnings));
    }
    boolean innerDone() { return inner.done(); }
}
