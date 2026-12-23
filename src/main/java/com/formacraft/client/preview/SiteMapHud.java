package com.formacraft.client.preview;

import com.formacraft.common.network.SiteMapPayload;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import static com.formacraft.common.network.SiteMapPayload.*;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** North-up, read-only preview linked to one outline revision. */
@SuppressWarnings("deprecation")
public final class SiteMapHud {
    private static final String[] TITLES={"场地","高程","挖填","关闭"};
    private static final String[][] LABELS={
            {"建筑","登记","保护","水体","铺装","树冠","熔岩","未知","人工?","候选","受限","玩家"},
            {"低","中","高","陡坡","未知"},
            {"清除","填筑","挖填","换铺","涉液","未知"}};
    private static final int[][] COLORS={
            {0xfff6e4af,0xffb69adf,0xffe65569,0xff449ddd,0xffadb6c2,0xff267354,0xffff702e,0xff414856,0xff876b62,0xff49665a,0xff635765,0xffffffff},
            {0xff24587a,0xff64aa84,0xfff5d694,0xffec8554,0xff414856},
            {0xffef8858,0xff50cdb6,0xffebc65b,0xffb0a6d8,0xff449ddd,0xff414856}};
    private static int layer;
    private static SiteMapPayload map;
    private static long outlineRevision;
    private static Object world;

    public static void clear() { map=null; outlineRevision=-1; world=null; }

    public static void show(SiteMapPayload data) {
        clear();
        if(!OutlinePreviewState.isActive()) return;
        map=data;
        outlineRevision=OutlinePreviewState.revision();
        world=MinecraftClient.getInstance().world;
    }

    public static void register() {
        HudRenderCallback.EVENT.register((ctx,tick)->draw(ctx));
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->clear());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,registry)->{
            var command=literal("forma_site").executes(ctx->select((layer+1)%4));
            String[] names={"site","height","works","off"};
            for(int i=0;i<names.length;i++) {
                int mode=i;
                command.then(literal(names[i]).executes(ctx->select(mode)));
            }
            dispatcher.register(command);
        });
    }

    private static int select(int value) {
        layer=value;
        var player=MinecraftClient.getInstance().player;
        if(player!=null) player.sendMessage(net.minecraft.text.Text.literal("场地图 · "+TITLES[value]
                +(map==null && value!=3 ? "（等待建筑预览）" : "")),true);
        return 1;
    }

    private static int color(int i) {
        var palette=COLORS[layer];
        int code=map.data()[i], y=map.data()[i+1]&255, flags=map.data()[i+2]&255;
        if(layer==0) {
            if((flags&ZONE)!=0 || code=='!') return palette[2];
            if((flags&EXISTING)!=0) return palette[1];
            if(code=='?') return palette[7];
            if(code=='P') return 0xffffab45;
            if((flags&BODY)!=0) return palette[0];
            return switch(code) {
                case '~' -> palette[3]; case 'R' -> palette[4]; case 'T' -> palette[5];
                case 'L' -> palette[6]; case '#' -> palette[8]; case '.' -> palette[9]; case 'X' -> palette[10];
                default -> palette[7];
            };
        }
        if(layer==1) {
            if(code=='?' || code==0) return palette[4];
            if((flags&STEEP)!=0) return palette[3];
            return palette[y/86];
        }
        if((flags&(CUT|FILL))==(CUT|FILL)) return palette[2];
        if((flags&CUT)!=0) return palette[0];
        if((flags&FILL)!=0) return palette[1];
        if((flags&REPLACE)!=0) return palette[3];
        if((flags&WET)!=0) return palette[4];
        return code=='?' ? palette[5] : (flags&BODY)!=0 ? 0xff576670 : 0xff28383f;
    }

    private static void draw(DrawContext ctx) {
        var client=MinecraftClient.getInstance();
        if(map==null) return;
        if(world!=client.world || outlineRevision!=OutlinePreviewState.revision()) { clear(); return; }
        if(layer==3 || client.player==null || client.currentScreen!=null || client.options.hudHidden) return;
        int sw=ctx.getScaledWindowWidth(),sh=ctx.getScaledWindowHeight();
        int side=Math.min(120,Math.min(sw/3,sh-138));
        if(side<48 || sw<300) return;
        int unit=Math.min(8,side/Math.max(map.width(),map.depth()));
        int w=Math.max(136,side+12),x=sw-w-6,y=6;
        int left=x+(w-unit*map.width())/2,top=y+28;
        int bottom=top+unit*map.depth()+5;
        var font=client.textRenderer;
        ctx.fill(x,y,x+w,bottom+70,0xe5111c26);
        ctx.fill(x,y,x+w,y+2,0xff59c7b5);
        ctx.drawTextWithShadow(font,TITLES[layer]+"  ↑北  "+map.scale()+"格/点",x+5,y+5,0xffeaf4f5);
        ctx.drawTextWithShadow(font,"Y "+map.low()+"~"+map.high()+"   覆盖 "+map.coverage()+"%",x+5,y+16,0xffadbfcc);
        for(int r=0;r<map.depth();r++) {
            for(int c=0;c<map.width();) {
                int start=c,col=color(3*(r*map.width()+c++));
                while(c<map.width() && color(3*(r*map.width()+c))==col) c++;
                ctx.fill(left+start*unit,top+r*unit,left+c*unit,top+(r+1)*unit,col);
            }
        }
        var pos=client.player.getBlockPos();
        int col=Math.floorDiv(pos.getX()-map.x(),map.scale());
        int row=Math.floorDiv(pos.getZ()-map.z(),map.scale());
        if(col>=0 && row>=0 && col<map.width() && row<map.depth()) {
            int px=left+col*unit+unit/2,pz=top+row*unit+unit/2;
            ctx.fill(px-2,pz-2,px+3,pz+3,0xff121820);
            ctx.fill(px-1,pz-1,px+2,pz+2,0xffffffff);
        }
        for(int i=0;i<LABELS[layer].length;i++) {
            int a=x+5+i%3*43,b=bottom+i/3*11;
            ctx.fill(a,b+1,a+6,b+7,COLORS[layer][i]);
            ctx.drawTextWithShadow(font,LABELS[layer][i],a+8,b,0xffd5e3e9);
        }
        if(layer==0 && "分栋".equals(map.access())) {
            ctx.drawTextWithShadow(font,"橙色 · 内部步道"+(map.clipped()?"  部分图外":""),x+5,bottom+45,0xffffab45);
        } else ctx.drawTextWithShadow(font,"入口 "+map.access()+(map.clipped()?"  部分图外":""),x+5,bottom+45,0xffffd49b);
        ctx.drawTextWithShadow(font,"/forma_site 切换",x+5,bottom+57,0xff7ce2ca);
    }
}
