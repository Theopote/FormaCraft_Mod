package com.formacraft.server.generation.typology.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Measurements in entrance order. Shared gates belong to the court before them. */
final class CourtyardProportions {
    private final List<String> sections=new ArrayList<>();
    private final List<String> highest=new ArrayList<>();
    private final List<String> review=new ArrayList<>();
    private final List<String> transitions=new ArrayList<>();
    private int previousWidth,previousDepth;
    private int maxRidge;

    int highestSecondary() { return maxRidge; }

    private static String delta(int change) {
        return change==0?"不变":(change>0?"+":"")+change+"格";
    }

    void begin(int width,int depth,int scale) {
        String ratio=depth>0 ? String.format(Locale.ROOT,"%.2f",(double)width/depth) : "无净深";
        int previous=sections.size();
        if(previous>0) transitions.add(String.format(Locale.ROOT,"第%d→%d进 净宽%s，净深%s",
                previous,previous+1,delta(width-previousWidth),delta(depth-previousDepth)));
        previousWidth=width;
        previousDepth=depth;
        sections.add("第"+(sections.size()+1)+"进 院心宽深比="+ratio+"，布局缩放="+scale+"%");
    }

    void opening(int width,int depth,double sideHeight,double axialHeight,boolean gallery) {
        String edge=gallery?"廊檐":"房檐";
        if(width<sideHeight) review.add("第"+sections.size()+"进净宽"+width+"格，小于两侧"+edge+"平均高度"+sideHeight+"格");
        if(depth<axialHeight) review.add("第"+sections.size()+"进净深"+depth+"格，小于前后"+edge+"平均高度"+axialHeight+"格");
    }

    void room(String label,boolean principal,boolean facesX,int width,int depth,int ridge,int eave,int plinth) {
        int span=facesX?depth:width;
        int run=facesX?width:depth;
        int rise=ridge-eave;
        // Enclosure uses the courtyard datum. Roof proportions use the room floor.
        int body=eave-plinth;
        if(rise>=body && 2*rise>run)
            review.add("第"+sections.size()+"进"+label+"举高"+rise+"格，屋身高"+body+"格，台基高"+plinth+"格，进深"+run+"格，请核对屋顶比例");
        int i=sections.size()-1;
        sections.set(i,sections.get(i)+"，"+label+span+"×"+run+"/"+ridge);
        if(principal || ridge<maxRidge) return;
        if(ridge>maxRidge) highest.clear();
        maxRidge=ridge;
        highest.add("第"+(i+1)+"进·"+label);
    }

    String summary(int mainRidge) {
        return " 各房面阔×进深/脊高（格）："+String.join("；",sections)
                +"；最高附属建筑="+String.join("、",highest)
                +"；正房相对最高附属建筑的脊高差="+(mainRidge-maxRidge)+"格。"
                +(transitions.isEmpty()?"":" 院心变化："+String.join("；",transitions)+"。")
                +(review.isEmpty()?"":" 比例复核建议："+String.join("；",review)+"。");
    }
}
