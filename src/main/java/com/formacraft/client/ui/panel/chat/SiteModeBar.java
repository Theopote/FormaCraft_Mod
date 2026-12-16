package com.formacraft.client.ui.panel.chat;

import com.formacraft.client.ui.panel.ChatPanel;
import com.formacraft.client.tool.WorkPlaneTool;
import com.formacraft.common.model.request.SiteMode;
import net.minecraft.client.gui.DrawContext;

final class SiteModeBar {
    private static final SiteMode[] MODES=SiteMode.values();
    private static final String[] HINTS={"默认 · 保留原位置","选址 · 比较地形与挖填","临街 · 单栋选址和转向",
            "步道 · 建筑群选址和连通","广场 · 步道加 3×3 广场"};
    static final int HEIGHT=16;

    static int height(int width,int free) { return width>=120 && free>=42 ? HEIGHT : 0; }

    private static int hit(ChatPanel.ChatLayout layout,double x,double y) {
        if(layout.inputY()-layout.chatBottom()<HEIGHT || y<layout.inputY()-HEIGHT || y>=layout.inputY()
                || x<layout.innerX() || x>=layout.innerX()+layout.innerW()) return -1;
        return (int)((x-layout.innerX())*MODES.length/layout.innerW());
    }

    static boolean click(ChatPanel host,ChatPanel.ChatLayout layout,double x,double y) {
        int index=hit(layout,x,y);
        if(index<0) return false;
        if(!WorkPlaneTool.INSTANCE.state().fixed() && SiteMode.parse(host.inputBox.getText())==SiteMode.NORMAL)
        {
            host.siteMode=MODES[index];
            host.siteModeChosen=true;
        }
        return true;
    }

    static SiteMode resolve(ChatPanel host,String text) {
        if(host.siteModeChosen) return host.siteMode;
        if(!text.equals(host.siteModeDraft)) {
            host.suggestedMode=com.formacraft.client.ai.prompt.PromptModeResolver.fromUserText(text)
                    ==com.formacraft.client.ai.prompt.PromptMode.BUILD
                    ? com.formacraft.common.model.request.SiteIntent.read(text).mode() : SiteMode.NORMAL;
            host.siteModeDraft=text;
        }
        return host.suggestedMode;
    }

    static void draw(ChatPanel host,DrawContext ctx,ChatPanel.ChatLayout layout,double mx,double my) {
        if(layout.inputY()-layout.chatBottom()<HEIGHT) {
            host.siteModeChosen=false;
            host.siteMode=SiteMode.NORMAL;
            return;
        }
        int x=layout.innerX(),y=layout.inputY()-HEIGHT,w=layout.innerW();
        int hover=hit(layout,mx,my);
        var font=host.client.textRenderer;
        if(WorkPlaneTool.INSTANCE.state().fixed()) {
            host.siteModeChosen=false;
            host.siteMode=SiteMode.NORMAL;
            ctx.drawTextWithShadow(font,"固定标高 · 选址关闭",x+2,y+3,0xffceb58a);
            return;
        }
        var typed=SiteMode.parse(host.inputBox.getText());
        var active=typed==SiteMode.NORMAL ? resolve(host,host.inputBox.getText()) : typed;
        for(int i=0;i<MODES.length;i++) {
            int left=x+i*w/MODES.length,right=x+(i+1)*w/MODES.length;
            var mode=MODES[i];
            ctx.fill(left,y,right-1,y+14,active==mode?0xff226e63:hover==i?0xff425768:0xff273440);
            ctx.drawTextWithShadow(font,mode.label,(left+right-font.getWidth(mode.label))/2,y+3,0xffeffafa);
        }
        if(hover>=0) {
            String hint=typed==SiteMode.NORMAL ? HINTS[hover] : "手写前缀优先";
            ctx.fill(x,y-14,x+w,y,0xff18242e);
            ctx.drawTextWithShadow(font,font.trimToWidth(hint,w-4),x+2,y-12,0xff9fe9dc);
        }
    }
}
