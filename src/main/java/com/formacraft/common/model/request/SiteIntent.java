package com.formacraft.common.model.request;

import java.util.regex.Pattern;

/** Bounded Chinese intent rules. Preferences alone never authorize horizontal movement. */
public record SiteIntent(SiteMode mode,boolean waterfront,boolean lightTouch) {
    private static final Pattern MOVE=Pattern.compile("自动选址|智能选址|帮我选址|选择.{0,8}(地块|建造位置|场地)|找(到|个|一块|一处|一个|块|处).{0,14}(地方|位置|地块|空地|平地|场地|用地)");
    private static final Pattern LOCK=Pattern.compile("关闭自动选址|禁用自动选址|取消选址|原地|原位|保持位置|位置不变|不要动|禁止挪动|无需挪动|固定(位置|坐标|标高)|就在这里|只(修|改|调整)|(?:不|别|禁止|无需|取消|避免|保持).{0,8}(移动|选址|找地|平移|换位置|调整位置|改变位置|改动位置|改变坐标|挪动|找一|找个|找块|找处|选择位置)|[？?]|如何|怎么用");
    private static final Pattern ROAD=Pattern.compile("(入口|正门|大门|建筑|正面).{0,5}(朝向|面向|朝|对着)(道路|街道|马路|公路|大街)|临街朝向|自动转向");
    private static final Pattern PATH=Pattern.compile("内部步道|人行步道|用.{0,4}(小路|步道|道路).{0,4}(连接|连通|串联)|(?:生成|铺设|修建|增加|设置).{0,6}(步道|人行道)");
    private static final Pattern SQUARE=Pattern.compile("(庭院|院内|中心|公共|小)广场");
    private static final Pattern SHORE=Pattern.compile("河岸|河边|湖畔|湖边|水边|临水|滨水|靠水|沿河|沿湖");
    private static final Pattern GENTLE=Pattern.compile("少挖|少填|减少挖填|减少填挖|少削坡|保护地形|保留.{0,5}地形|不.{0,5}破坏.{0,5}地形|顺应地形");
    private static final Pattern NEG=Pattern.compile("不要|别|禁止|无需|取消|避免|远离|不用|不想|不需要|不建|不修|不靠|不朝|不临|不设|不转|不铺|不做|不加|不生成|不面向|关闭|禁用");
    private static final Pattern NO_WALK=Pattern.compile("(不要|不用|无需|禁止|不修|不铺|不建|取消|不需要).{0,6}(步道|人行道|小路)");
    private static final Pattern NO_ROTATE=Pattern.compile("(不要|不用|禁止|无需|不允许).{0,5}(旋转|转向|改变朝向)|朝向不变|保持朝向");

    private static boolean positive(String text,Pattern feature) {
        boolean found=false;
        // A terrain preservation clause must not negate a separate river or road preference.
        String scoped=GENTLE.matcher(text).replaceAll("，");
        for(String part:scoped.split("[，,。；;！!、\n]")) {
            if(!feature.matcher(part).find()) continue;
            if(NEG.matcher(part).find()) return false;
            found=true;
        }
        return found;
    }

    public static SiteIntent read(String raw) {
        String s=raw==null ? "" : raw.strip();
        if(s.length()>2048) return new SiteIntent(SiteMode.NORMAL,false,false);
        SiteMode mode=SiteMode.NORMAL;
        if(!s.startsWith("【山地错层】") && MOVE.matcher(s).find() && !LOCK.matcher(s).find()) {
            boolean walk=positive(s,PATH) && !NO_WALK.matcher(s).find();
            if(walk) mode=positive(s,SQUARE)?SiteMode.PLAZA:SiteMode.WALK;
            else mode=positive(s,ROAD) && !NO_ROTATE.matcher(s).find()?SiteMode.STREET:SiteMode.AUTO;
        }
        return new SiteIntent(mode,positive(s,SHORE),GENTLE.matcher(s).find());
    }

    public static SiteIntent from(FormaRequest req) {
        String s=req.getUserMessage();
        return read(s==null || s.isBlank()?req.getRequestText():s);
    }

    /** Prefer a two-cell dry setback at mid-facade. Do not claim visibility through obstacles. */
    public int locationCost(SiteContext.Grid g,int x,int z,int w,int h,int distance) {
        if(!waterfront) return distance;
        int penalty=12;
        for(int[] ray:new int[][]{{x+w/2,z,0,-1},{x+w-1,z+h/2,1,0},{x+w/2,z+h-1,0,1},{x,z+h/2,-1,0}}) {
            for(int k=1;k<=12;k++) {
                int i=ray[1]+k*ray[3],j=ray[0]+k*ray[2];
                if(i<0||j<0||i>=g.surfaceClass().length||j>=g.surfaceClass()[i].length()) break;
                char c=g.surfaceClass()[i].charAt(j);
                if(c=='~') penalty=Math.min(penalty,Math.abs(k-3));
                if(c!='.') break;
            }
        }
        return distance+2*penalty;
    }
}
