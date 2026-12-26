package com.formacraft.server.generation.typology.builder;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HallRoofCoverageTest {
    @Test void distinguishesMissingColumnsVerticalSplitsAndEdgeOnlyContact() {
        var roof=new HallRoofCoverage(3,3,0,false,0);
        for(int x=0;x<3;x++) for(int z=0;z<3;z++) roof.write(x,0,z,true);
        roof.write(1,0,1,false);
        assertEquals(new HallRoofCoverage.Result(1,0,0),roof.inspect());
        roof.write(1,1,1,true);
        assertEquals(new HallRoofCoverage.Result(0,0,4),roof.inspect());
        roof.write(1,0,1,true);
        roof.write(1,3,1,true);
        assertEquals(new HallRoofCoverage.Result(0,1,0),roof.inspect());
        roof.write(1,2,1,true);
        assertEquals("",roof.inspect().warning("单檐"));
    }

    @Test void excludesSkirtOpeningAndRespectsFlushGablesAndFullHeightRisers() {
        for(int e=0;e<=3;e++) for(int inset:new int[]{0,2,3,4})
            for(boolean flush:new boolean[]{true,false}) {
                int side=flush?0:e;
                var roof=new HallRoofCoverage(25,15,e,flush,inset);
                for(int x=-side;x<25+side;x++) for(int z=-e;z<15+e;z++) {
                    if(inset>0 && x>=inset && x<25-inset && z>=inset && z<15-inset) continue;
                    for(int y=0;y<=18;y++) roof.write(x,y,z,true);
                }
                assertEquals(new HallRoofCoverage.Result(0,0,0),roof.inspect());
                roof.write(-side,9,-e,false);
                assertEquals(1,roof.inspect().splits());
            }
    }
}
