package com.formacraft.server.generation.typology.builder;

/** Local column axes shared by facade openings, framing and porch supports. */
final class HallBayGrid {
    private HallBayGrid() {}

    static int[] bayAxis(int cells, int bays) {
        if (bays < 1 || cells - 1L < 2L * bays) throw new IllegalArgumentException(
                "木构尺寸 " + cells + " 格不足以布置 " + bays + " 个开间，请增大尺寸或减少开间数。");
        int[] axis = new int[bays + 1];
        int span=cells-1;
        // Round each pair once. Independent half-cell ties shift both axes in the same direction.
        for (int i=0;i<=(bays-1)/2;i++) {
            int offset=(int)Math.round((double)span*i/bays);
            axis[i]=offset;
            axis[bays-i]=span-offset;
        }
        // An even cell count has no unique centre block. Keep the previous positive tie.
        if (bays%2==0) axis[bays/2]=cells/2;
        return axis;
    }

    // Keep the gallery's existing bay count, rounding opposing columns as a pair.
    static java.util.Set<Integer> galleryPosts(int start,int end) {
        int span=end-start;
        if(span<=0) return java.util.Set.of(start);
        if(span==1) return java.util.Set.of(start,end);
        int bays=Math.max(1,Math.round(span/4f));
        var posts=new java.util.HashSet<Integer>();
        for(int offset:bayAxis(span+1,bays)) posts.add(start+offset);
        return posts;
    }

    static int[] facadeAxis(int width, int bays, String spans) {
        if (spans.isBlank()) return bayAxis(width,bays);
        String[] parts = spans.replace('，', ',').split(",", -1);
        if (parts.length != bays) throw new IllegalArgumentException("baySpansX 数量应为 " + bays);
        int[] axis = new int[bays+1];
        for (int i=0;i<bays;i++) {
            int span;
            try {
                span = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("baySpansX 第 " + (i+1) + " 间必须为整数", ex);
            }
            if (span<3 || span>=width) throw new IllegalArgumentException("baySpansX 每间至少 3 格且小于面阔");
            axis[i+1] = axis[i]+span;
        }
        if (axis[bays]!=width-1) throw new IllegalArgumentException("baySpansX 总和应为 " + (width-1));
        return axis;
    }
}
