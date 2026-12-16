package com.formacraft.server.terrain;

import com.formacraft.common.model.request.SiteContext;
import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.network.SiteMapPayload;
import net.minecraft.util.math.BlockPos;
import java.util.List;
import com.formacraft.server.build.BuildConstraints;
import static com.formacraft.common.network.SiteMapPayload.*;

/** Built while the existing impact pass inspects the final plan. No additional world reads. */
public final class SiteMapBuilder {
    private final int x,z,width,depth,scale,high,low,coverage,maxX,maxZ;
    private final byte[] data;
    private boolean clipped;

    public SiteMapBuilder(SiteContext site,BuildConstraints limits) {
        List<ProtectedZone> zones=limits==null ? null : limits.protectedZones;
        var g=site.inner();
        int ox=site.origin()[0],oz=site.origin()[2];
        x=ox+g.minX(); z=oz+g.minZ();
        maxX=ox+g.maxX(); maxZ=oz+g.maxZ();
        int span=Math.max(maxX-x,maxZ-z)+1;
        scale=g.step()*Math.ceilDiv(span,LIMIT*g.step());
        width=(maxX-x)/scale+1; depth=(maxZ-z)/scale+1;
        coverage=(int)Math.floor(g.coverage()*100);
        data=new byte[width*depth*3];
        int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
        for(var row:g.groundRelY()) for(var y:row) if(y!=null) {
            min=Math.min(min,y); max=Math.max(max,y);
        }
        if(min>max) min=max=0;
        low=min+site.origin()[1]; high=max+site.origin()[1];
        String priority=".XTR#~L!?";
        for(int r=0;r<g.surfaceClass().length;r++) for(int c=0;c<g.surfaceClass()[r].length();c++) {
            int i=index(x+c*g.step(),z+r*g.step());
            char kind=g.surfaceClass()[r].charAt(c);
            Integer y=g.groundRelY()[r][c];
            if(kind=='.' && limits!=null && !limits.allow(new BlockPos(x+c*g.step(),site.origin()[1]+y,z+r*g.step())))
                kind='X';
            if(priority.indexOf(kind)>priority.indexOf(data[i])) {
                data[i]=(byte)kind;
                data[i+1]=(byte)(y==null || min==max ? 128 : 255L*(y-min)/(max-min));
            }
            if(kind=='.' && (steep(g,r,c,r-1,c) || steep(g,r,c,r,c-1))) data[i+2]|=STEEP;
        }
        for(var b:site.structures()) mark(ox+b[0],oz+b[2],ox+b[3],oz+b[5],EXISTING);
        if(zones!=null) for(var zone:zones) if(zone!=null && zone.min()!=null && zone.max()!=null) {
            var b=zone.normalized();
            mark(b.min().getX(),b.min().getZ(),b.max().getX(),b.max().getZ(),ZONE);
        }
    }

    private static boolean steep(SiteContext.Grid g,int r,int c,int a,int b) {
        return a>=0 && b>=0 && g.surfaceClass()[a].charAt(b)=='.'
                && Math.abs(g.groundRelY()[r][c]-g.groundRelY()[a][b])>=g.step();
    }

    private int index(int wx,int wz) { return 3*((wz-z)/scale*width+(wx-x)/scale); }

    private void mark(int a,int b,int u,int v,int flag) {
        if(u<x || v<z || a>maxX || b>maxZ) return;
        for(int r=(Math.max(z,b)-z)/scale;r<=(Math.min(v,maxZ)-z)/scale;r++)
            for(int c=(Math.max(x,a)-x)/scale;c<=(Math.min(u,maxX)-x)/scale;c++)
                data[3 * (r * width + c) + 2] = (byte) (data[3 * (r * width + c) + 2] | flag);
    }

    void walkway(BlockPos p) {
        if(p.getX()<x || p.getX()>maxX || p.getZ()<z || p.getZ()>maxZ) return;
        int i=index(p.getX(),p.getZ());
        if(data[i]=='.') data[i]='P';
    }

    void cell(BlockPos p,int flags) {
        if(p.getX()<x || p.getX()>maxX || p.getZ()<z || p.getZ()>maxZ) { clipped=true; return; }
        data[index(p.getX(), p.getZ()) + 2] = (byte) (data[index(p.getX(), p.getZ()) + 2] | flags);
    }

    public SiteMapPayload finish(String access) {
        return new SiteMapPayload(x,z,width,depth,scale,low,high,coverage,access,clipped,data.clone());
    }
}
