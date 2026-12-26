package com.formacraft.server.generation.typology.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Measurements in entrance order. Shared gates belong to the court before them. */
final class CourtyardProportions {
    private final List<String> sections=new ArrayList<>();
    private final List<String> highest=new ArrayList<>();
    private int maxRidge;

    int highestSecondary() { return maxRidge; }

    void begin(int width,int depth,int scale) {
        String ratio=depth>0 ? String.format(Locale.ROOT,"%.2f",(double)width/depth) : "无净深";
        sections.add("第"+(sections.size()+1)+"进 院心宽深比="+ratio+"，布局缩放="+scale+"%");
    }

    void room(String label,boolean principal,boolean facesX,int width,int depth,int ridge) {
        int span=facesX?depth:width;
        int run=facesX?width:depth;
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
                +"；正房相对最高附属建筑的脊高差="+(mainRidge-maxRidge)+"格。";
    }
}
