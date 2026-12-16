package com.formacraft.server.terrain;

import com.formacraft.common.model.constraint.ProtectedZone;
import com.formacraft.common.network.SiteMapPayload;
import com.formacraft.server.build.BuildConstraints;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.formacraft.common.network.SiteMapPayload.*;
import static org.junit.jupiter.api.Assertions.*;

class SiteMapTest {
    private static SiteSurvey sample(int radius) {
        var survey=new SiteSurvey(-10,64,-12,"demo",new SiteSurvey.Bounds(
                -10-radius,-12-radius,-10+radius,-12+radius));
        while(!survey.done()) survey.advance((x,z)->x==-10 && z==-12 ? null :
                new SiteSurvey.Column(x< -10 ? 61 : 65, z==-11 ? 'R' : '.',null,null,null));
        return survey;
    }

    @Test void northUpFlagsAndActualExtent() {
        var site=sample(2).finish(List.of(new int[]{-2,0,-2,-2,0,-2}));
        var p=new BlockPos(-9,64,-12);
        var constraints=new BuildConstraints(new BlockPos(-12,0,-14),new BlockPos(-9,100,-10),null,
                List.of(new ProtectedZone(p,p)));
        var builder=new SiteMapBuilder(site,constraints);
        builder.cell(new BlockPos(-11,65,-12),BODY|CUT);
        builder.cell(new BlockPos(-11,63,-12),FILL);
        builder.cell(new BlockPos(-13,63,-12),REPLACE);
        var map=builder.finish("W");
        assertEquals(-12,map.x());
        assertEquals(-14,map.z());
        assertEquals(61,map.low());
        assertEquals(65,map.high());
        assertTrue(map.clipped());
        assertEquals(EXISTING,map.data()[2]&EXISTING);
        assertEquals('?',map.data()[12*3]);
        assertEquals('X',map.data()[14*3]);
        assertEquals('R',map.data()[15*3]);
        assertEquals(ZONE,map.data()[13*3+2]&ZONE);
        assertEquals(CUT|FILL|BODY,map.data()[11*3+2]&7);
        assertEquals(STEEP,map.data()[2*3+2]&STEEP);
    }

    @Test void aggregatedCellsRetainHazardsAndRejectOversizedPackets() {
        var builder=new SiteMapBuilder(sample(160).finish(List.of()),null);
        builder.cell(new BlockPos(150,63,148),WET|REPLACE);
        var map=builder.finish("E");
        assertTrue(map.width()<=48 && map.depth()<=48);
        assertEquals(192,map.data()[map.data().length-1]&192);
        assertFalse(map.clipped());
        assertThrows(IllegalArgumentException.class,()->new SiteMapPayload(0,0,49,1,1,0,0,99,"",false,new byte[147]));
        assertThrows(IllegalArgumentException.class,()->new SiteMapPayload(0,0,2,2,1,0,0,99,"",false,new byte[3]));
    }

    @Test void payloadRoundTrip() {
        var map=new SiteMapBuilder(sample(16).finish(List.of()),null).finish("S");
        var buf=new PacketByteBuf(Unpooled.buffer());
        try {
            CODEC.encode(buf,map);
            assertTrue(buf.readableBytes()<7000);
            var result=CODEC.decode(buf);
            assertArrayEquals(map.data(),result.data());
            assertEquals(map.coverage(),result.coverage());
            assertEquals(map.access(),result.access());
            assertEquals(0,buf.readableBytes());
        } finally { buf.release(); }
    }
}
