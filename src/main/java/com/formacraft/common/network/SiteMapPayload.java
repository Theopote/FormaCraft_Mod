package com.formacraft.common.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Bounded north-up raster. Each cell stores surface, normalized elevation and overlay bits. */
public record SiteMapPayload(int x,int z,int width,int depth,int scale,int low,int high,
                             int coverage,String access,boolean clipped,byte[] data) implements CustomPayload {
    public static final int LIMIT=48, BODY=1, CUT=2, FILL=4, ZONE=8, EXISTING=16, STEEP=32, WET=64, REPLACE=128;
    public static final Id<SiteMapPayload> ID=new Id<>(Identifier.of("formacraft","site_preview"));
    public static final PacketCodec<PacketByteBuf,SiteMapPayload> CODEC=PacketCodec.of((p,b)->{
        b.writeInt(p.x); b.writeInt(p.z); b.writeByte(p.width); b.writeByte(p.depth); b.writeShort(p.scale);
        b.writeInt(p.low); b.writeInt(p.high); b.writeByte(p.coverage); b.writeString(p.access,8);
        b.writeBoolean(p.clipped); b.writeByteArray(p.data);
    },b->new SiteMapPayload(b.readInt(),b.readInt(),b.readUnsignedByte(),b.readUnsignedByte(),
            b.readUnsignedShort(),b.readInt(),b.readInt(),b.readUnsignedByte(),b.readString(8),
            b.readBoolean(),b.readByteArray(3*LIMIT*LIMIT)));

    public SiteMapPayload {
        if(width<1 || depth<1 || width>LIMIT || depth>LIMIT || scale<1 || scale>512
                || coverage<0 || coverage>100 || data.length!=width*depth*3 || low>high)
            throw new IllegalArgumentException("Invalid site preview");
    }

    @Override public Id<SiteMapPayload> getId() { return ID; }
}
