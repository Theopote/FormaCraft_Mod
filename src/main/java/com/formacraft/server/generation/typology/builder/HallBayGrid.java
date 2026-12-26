package com.formacraft.server.generation.typology.builder;

/** Local column axes shared by facade openings, framing and porch supports. */
final class HallBayGrid {
    private HallBayGrid() {}

    /** Side posts follow the one or two central roof rows of a courtyard room. */
    static int[] courtyardSidePosts(int depth) {
        int middle=depth/2;
        return depth%2==0 ? new int[]{0,middle-1,middle,depth-1} : new int[]{0,middle,depth-1};
    }

    // Axis distances include both end posts. Keep at least two free cells between the central posts.
    static int[] courtyardFacadeAxes(int width,boolean main,int requested) {
        int bays=requested==0 ? (width<8 ? 1 : main && width>=19 ? 5 : 3) : requested;
        int span=width-1;
        if (bays==1) return new int[]{0,span};
        if (width<(bays==3 ? 8 : 13))
            throw new IllegalArgumentException("面阔 "+width+" 格不足以容纳 "+bays+" 开间与双格门洞");
        if (bays==3) {
            int side=Math.min((span-3)/2,Math.round(span*.30f));
            return new int[]{0,side,span-side,span};
        }
        int inner=Math.min((span-3)/2,Math.round(span*.36f));
        int outer=Math.max(2,Math.round(inner*.45f));
        return new int[]{0,outer,inner,span-inner,span-outer,span};
    }

    // A double door may sit half a block off the bay centre. Leave any
    // unmatched cell as wall at the post, never as a lone sidelight.
    static boolean courtyardInfill(int x,int left,int right,int doorEnd,boolean opening,boolean frame) {
        if(x<=left || x>=right) return false;
        if(!opening) return right-left<5 || (x>left+1 && x<right-1);
        int paired=Math.min(doorEnd-2-left,right-doorEnd-1);
        int offset=x<doorEnd ? doorEnd-1-x : x-doorEnd;
        return offset>(frame?1:0) && offset<=paired;
    }

    // Divide only long runs. Mirror rounded stations so an even centre
    // gets two adjacent bars instead of a single off-centre bar.
    static boolean windowBar(int index,int cells) {
        if(cells<=5 || index<0 || index>=cells) return false;
        int groups=cells/6+1;
        int distance=Math.min(index+1,cells-index);
        for(int i=1;i<=groups/2;i++) {
            // Round inward except at the centre, where both halves must fit.
            int station=(i*(cells+1)+(2*i==groups?0:groups-1))/groups;
            if(distance==station) return true;
        }
        return false;
    }

    static boolean courtyardWindowBar(int x,int left,int right,int doorEnd,boolean opening,boolean frame) {
        if(!opening) {
            int margin=right-left>=5?1:0;
            return windowBar(x-left-1-margin,right-left-1-2*margin);
        }
        int paired=Math.min(doorEnd-2-left,right-doorEnd-1);
        int offset=x<doorEnd ? doorEnd-1-x : x-doorEnd;
        int jamb=frame?1:0;
        return windowBar(offset-1-jamb,paired-jamb);
    }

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
