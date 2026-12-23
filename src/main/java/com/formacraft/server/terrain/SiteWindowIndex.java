package com.formacraft.server.terrain;

import java.util.TreeMap;

/** Local to a single search. Only query rectangles already known to be unblocked. */
final class SiteWindowIndex {
    static final int MAX_LEVELS = 16;
    private final int stride;
    private final TreeMap<Integer,int[]> levels = new TreeMap<>();
    private final int[] west, north;

    static SiteWindowIndex create(Integer[][] heights) {
        int rows=heights.length, cols=heights[0].length;
        if ((long)rows*cols > SiteSurvey.MAX_COLUMNS) return null;
        var index=new SiteWindowIndex(cols,rows);
        for (int z=0;z<rows;z++) for (int x=0;x<cols;x++) {
            Integer y=heights[z][x];
            if (y==null) continue;
            int i=(z+1)*index.stride+x+1;
            var layer=index.levels.get(y);
            if (layer==null) {
                if (index.levels.size()==MAX_LEVELS) return null;
                layer=new int[index.west.length];
                index.levels.put(y,layer);
            }
            layer[i]=1;
            if (x>0 && heights[z][x-1]!=null && Math.abs(y-heights[z][x-1])>=2) index.west[i]=2;
            if (z>0 && heights[z-1][x]!=null && Math.abs(y-heights[z-1][x])>=2) index.north[i]=2;
        }
        for (var layer:index.levels.values()) index.prefix(layer);
        index.prefix(index.west);
        index.prefix(index.north);
        return index;
    }

    private SiteWindowIndex(int cols,int rows) {
        stride=cols+1;
        west=new int[stride*(rows+1)];
        north=new int[west.length];
    }

    private void prefix(int[] values) {
        for (int row=stride;row<values.length;row+=stride)
            for (int i=row+1;i<row+stride;i++)
                values[i]+=values[i-1]+values[i-stride]-values[i-stride-1];
    }

    private int count(int[] values,int x,int z,int w,int h) {
        int start=z*stride+x, end=start+h*stride;
        return values[end+w]-values[end]-values[start+w]+values[start];
    }

    FoundationProfile profile(int x,int z,int w,int h,int offset) {
        var profile=new FoundationProfile();
        for (var level:levels.entrySet())
            profile.addDry(offset+level.getKey(),count(level.getValue(),x,z,w,h));
        return profile;
    }

    int breaks(int x,int z,int w,int h) {
        // Exclude the two incoming edges at the window boundary.
        return count(west,x+1,z,w-1,h)+count(north,x,z+1,w,h-1);
    }
}
