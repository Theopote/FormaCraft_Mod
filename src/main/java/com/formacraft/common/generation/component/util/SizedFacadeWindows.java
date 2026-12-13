package com.formacraft.common.generation.component.util;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.llm.dto.GlobalConstraints.Facing;
import com.formacraft.common.patch.BlockPatch;
import java.util.*;

/** Explicit window rectangles; style rhythm cannot shrink an authored opening. */
public final class SizedFacadeWindows {
    private SizedFacadeWindows() {}
    public static List<BlockPatch> generate(SemanticComponent semantic,String block,Facing facing,
            boolean wrap,int windowWidth,int windowHeight,int floorHeight,boolean reserveEntrance) {
        var c=semantic.source(); var params=c.params(); var rp=c.relativePosition(); var dims=c.dimensions();
        int width=dims.width(),depth=dims.depth(),height=dims.height();
        if (Boolean.TRUE.equals(params.get("localized_window"))) {
            boolean alongZ = width == 1 && depth > 1;
            int span = alongZ ? depth : width;
            int count = Math.min(windowWidth,span);
            int authoredCount = ComponentParamParsers.intParam(params,0,"window_count");
            var starts = authoredCount > 0
                    ? FacadeLayoutPlan.solve(span,count,authoredCount,-1,false,0,0,true).windowStarts()
                    : List.of((span-count)/2);
            int thickness = Math.max(1,ComponentParamParsers.intParam(params,1,"wall_thickness"));
            String face = String.valueOf(params.get("localized_face"));
            int ix = "EAST".equals(face) ? 1 : "WEST".equals(face) ? -1 : 0;
            int iz = "SOUTH".equals(face) ? 1 : "NORTH".equals(face) ? -1 : 0;
            var out = new ArrayList<BlockPatch>();
            boolean recess = RecessedGlazing.recessEnabled(params);
            for (int start:starts) for (int a=start;a<start+count;a++) for (int y=0;y<Math.min(windowHeight,height);y++) {
                int x=rp.x()+(alongZ ? 0 : a), z=rp.z()+(alongZ ? a : 0);
                RecessedGlazing.emit(out, x, rp.y()+y, z, ix, iz, thickness, block, recess);
            }
            return out;
        }
        String wall=String.valueOf(params.getOrDefault("wall",""));
        String excluded=String.valueOf(params.getOrDefault("excluded_window_axis",""));
        Integer floorHint=null;
        int fc=ComponentParamParsers.intParam(params,0,"floor_count","floorCount");
        // A single tall hall has no intermediate floor limiting its windows.
        if (fc == 1) floorHeight = height;
        if(fc>0) floorHint=fc;
        FacadeScope scope=FacadeScope.parseStrict(params,floorHint);
        var faces=new LinkedHashSet<Facing>();
        if("front".equalsIgnoreCase(wall)) faces.add(facing);
        else if("left_right".equalsIgnoreCase(wall)) {
            boolean x=facing==Facing.EAST || facing==Facing.WEST;
            faces.add(x?Facing.NORTH:Facing.EAST); faces.add(x?Facing.SOUTH:Facing.WEST);
        } else if(wrap) {
            if(scope.isFullMass()) Collections.addAll(faces,Facing.values());
            else for(String name:scope.faceNames()) {
                Facing f=facingFromName(name);
                if(f!=null) faces.add(f);
            }
        } else if(!scope.isFullMass() && !scope.faceNames().isEmpty()) {
            // Authored faces list (e.g. ["EAST"] or ["SOUTH","WEST"]) must seed the set —
            // do not start from slot facing then filter, or non-primary faces become empty.
            for(String name:scope.faceNames()) {
                Facing f=facingFromName(name);
                if(f!=null) faces.add(f);
            }
        } else {
            faces.add(facing);
        }
        if(!scope.isFullMass()) {
            faces.removeIf(f -> !scope.faceNames().contains(f.name()));
        }
        int sill=Math.max(1,ComponentParamParsers.intParam(params,1,"sill_offset","window_sill","sill_height"));
        // Keep authored opening dimensions when only the sill offset exceeds the storey.
        if (windowHeight < floorHeight) sill = Math.min(sill, floorHeight-windowHeight);
        int thickness=Math.max(1,ComponentParamParsers.intParam(params,1,"wall_thickness","wallThickness"));
        boolean explicitCount=hasExplicitCount(params);
        var footprint=ComponentFootprintMask.from(semantic,params,width,depth);
        boolean irregular=!footprint.isFullyRectangular();
        var out=new ArrayList<BlockPatch>();
        for(var face:faces) {
            boolean xFace=face==Facing.EAST || face==Facing.WEST;
            if((xFace && "x".equals(excluded)) || (!xFace && "z".equals(excluded))) continue;
            int span=xFace?depth:width;
            boolean entrance=face==facing && reserveEntrance;
            int reserve=Math.max(1,ComponentParamParsers.intParam(params,3,"exclude_center_width"));
            for(int floor=0;floor<height;floor+=Math.max(1,floorHeight)) {
                int floorNumber=floor/Math.max(1,floorHeight)+1;
                int floorIndex=Math.max(0,floor/Math.max(1,floorHeight));
                if(!floorAllowed(params,floorNumber)) continue;
                if(!scope.covers(face.name(),floorIndex)) continue;
                int perWall=floorCount(params,floorNumber,"window_per_wall","windows_per_wall","windows_per_floor");
                int perSide=floorCount(params,floorNumber,"count_per_side");
                var layout=FacadeLayoutPlan.solve(span,windowWidth,perWall,perSide,entrance,reserve,1,explicitCount);
                var starts=layout.windowStarts();
                int bottom=floor+sill;
                if(bottom+windowHeight>Math.min(height,floor+floorHeight)) continue;
                String ws = params == null ? "" : String.valueOf(params.getOrDefault("window_style",
                        params.getOrDefault("windowStyle", ""))).trim().toLowerCase(Locale.ROOT);
                // Only carve symmetric pointed arch tops when width >= 3 (never asymmetric 1-side cutout on width=2).
                boolean pointedArch = (ws.contains("lancet") || ws.contains("pointed") || ws.contains("gothic")
                        || ws.contains("arch")) && windowHeight >= 4 && windowWidth >= 3;
                for(int start:starts) for(int a=start;a<start+windowWidth;a++) for(int y=bottom;y<bottom+windowHeight;y++) {
                    if (pointedArch) {
                        int dyTop = (bottom + windowHeight - 1) - y;
                        int relA = a - start;
                        // Symmetric pointed / lancet arch crown: narrow the uppermost row(s) equally on both sides.
                        if (dyTop == 0 && (relA == 0 || relA == windowWidth - 1)) continue;
                        if (dyTop == 1 && windowWidth >= 5 && (relA == 0 || relA == windowWidth - 1)) continue;
                    }
                    int x=xFace?(face==Facing.EAST?0:width-1):a;
                    int z=xFace?a:(face==Facing.SOUTH?0:depth-1);
                    int ix=xFace?(face==Facing.EAST?1:-1):0, iz=xFace?0:(face==Facing.SOUTH?1:-1);
                    if(irregular) {
                        int[] cell=footprintCellForFace(footprint,face,a,width,depth);
                        if(cell==null) continue;
                        x=cell[0]; z=cell[1]; ix=cell[2]; iz=cell[3];
                    }
                    RecessedGlazing.emit(out, rp.x()+x, rp.y()+y, rp.z()+z, ix, iz, thickness, block,
                            RecessedGlazing.recessEnabled(params));
                }
            }
        }
        return out;
    }

    /**
     * Map an authored face+axis index onto a real footprint exterior cell.
     * Returns {x,z,inwardX,inwardZ} or null when that bay is outside the footprint.
     */
    private static int[] footprintCellForFace(ComponentFootprintMask footprint,Facing face,int axis,
                                              int width,int depth) {
        int outwardDx=face==Facing.WEST?1:face==Facing.EAST?-1:0;
        int outwardDz=face==Facing.NORTH?1:face==Facing.SOUTH?-1:0;
        boolean xFace=face==Facing.EAST || face==Facing.WEST;
        if(xFace) {
            if(axis<0 || axis>=depth) return null;
            int z=axis;
            int prefer=face==Facing.EAST?0:width-1;
            int step=face==Facing.EAST?1:-1;
            for(int x=prefer;x>=0 && x<width;x+=step) {
                if(!footprint.contains(x,z)) continue;
                int nx=x+outwardDx, nz=z+outwardDz;
                boolean empty=!footprint.contains(nx,nz);
                if(empty) return new int[]{x,z,-outwardDx,-outwardDz};
            }
            return null;
        }
        if(axis<0 || axis>=width) return null;
        int x=axis;
        int prefer=face==Facing.SOUTH?0:depth-1;
        int step=face==Facing.SOUTH?1:-1;
        for(int z=prefer;z>=0 && z<depth;z+=step) {
            if(!footprint.contains(x,z)) continue;
            int nx=x+outwardDx, nz=z+outwardDz;
            boolean empty=!footprint.contains(nx,nz);
            if(empty) return new int[]{x,z,-outwardDx,-outwardDz};
        }
        return null;
    }

    private static Facing facingFromName(String name) {
        if(name==null) return null;
        try { return Facing.valueOf(name.trim().toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException e) { return null; }
    }

    public static boolean hasExplicitCount(Map<String,Object> params) {
        if(requestedCount(params,"window_per_wall","windows_per_wall","windows_per_floor","count_per_side")>=0) return true;
        if(params!=null && params.get("window_counts_by_floor") instanceof Map<?,?> floors)
            for(Object value:floors.values()) if(value instanceof Map<?,?> counts)
                for(String key:List.of("window_per_wall","windows_per_wall","windows_per_floor","count_per_side"))
                    if(validCount(counts.get(key))>=0) return true;
        return false;
    }
    private static int requestedCount(Map<String,Object> params,String... keys) {
        if(params==null) return -1;
        for(String key:keys) if(params.containsKey(key)) {
            int count=validCount(params.get(key));
            if(count>=0) return count;
        }
        return -1;
    }
    private static int validCount(Object value) {
        try {
            double count=Double.parseDouble(String.valueOf(value));
            if(Double.isFinite(count) && count>=0 && count<=Integer.MAX_VALUE && count==Math.rint(count)) return (int)count;
        } catch(NumberFormatException ignored) { }
        return -1;
    }
    private static int floorCount(Map<String,Object> params,int floor,String... keys) {
        if(params.get("window_counts_by_floor") instanceof Map<?,?> floors && floors.get(String.valueOf(floor)) instanceof Map<?,?> counts) {
            for(String key:keys) {
                int count=validCount(counts.get(key));
                if(count>=0) return count;
            }
        }
        return requestedCount(params,keys);
    }
    /** Floors are one-based relative to the aligned host envelope, not world Y. */
    public static boolean floorAllowed(Map<String,Object> params,int floor) {
        if(params==null || !(params.get("window_floors") instanceof List<?> requested)) return true;
        for(Object value:requested) {
            if(value instanceof Number number && number.doubleValue()==floor) return true;
            if(value instanceof String text) try {
                if(Integer.parseInt(text)==floor) return true;
            } catch(NumberFormatException ignored) { }
        }
        return false;
    }
}
