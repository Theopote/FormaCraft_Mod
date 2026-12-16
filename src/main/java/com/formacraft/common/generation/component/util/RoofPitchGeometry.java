package com.formacraft.common.generation.component.util;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Shared sampled-surface contract: roof_height counts occupied elevation levels;
 * eave-to-ridge delta is height-1. Pitch is the secant of a specified face, not
 * a stair model's collision shape or a tangent of a curved profile. */
public final class RoofPitchGeometry {
    private RoofPitchGeometry() {}
    public static final int TECHNICAL_MAX_RISE = 8;
    public record SlopeRuns(int expandedWidth,int expandedDepth,boolean ridgeAlongDepth,List<Double> faceRuns) {
        public SlopeRuns { faceRuns=List.copyOf(faceRuns); }
        public double primaryRun() { return faceRuns.getFirst(); }
    }
    public static int expandedSpan(int span,int overhang) {
        long value=(long)span+2L*overhang;
        if(span<1||overhang<0||value<1||value>Integer.MAX_VALUE)
            throw RoofGeometryContract.invalid("dimensions","expanded span overflows or is not positive");
        return (int)value;
    }
    /** GEOMETRY: shared sample distances, also used directly by the surface emitters. */
    public static int halfRun(int expandedSpan) { return Math.max(1,(expandedSpan-1)/2); }
    public static int fullRun(int expandedSpan) { return Math.max(1,expandedSpan-1); }
    public static int xieshanEndRun(int expandedAlongSpan) { return Math.max(1,expandedAlongSpan/4); }
    public static boolean shedAcrossWidth(int width,int depth,Map<String,Object> p) {
        String dir=p==null?null:ComponentParamParsers.stringOrNull(p,"shed_rise_direction");
        return dir==null?width<=depth:dir.equals("east")||dir.equals("west");
    }
    /** The emitter uses these exact integer sample runs, including overhang. */
    public static SlopeRuns slopeRuns(RoofTypeKind type,int width,int depth,Map<String,Object> p) {
        int overhang=(int)p.getOrDefault("overhang",0);
        int w=expandedSpan(width,overhang),d=expandedSpan(depth,overhang);
        boolean along=RoofGeometryContract.ridgeAlongDepth(p,width,depth);
        double rx=halfRun(w),rz=halfRun(d);
        List<Double> runs=switch(type) {
            case GABLE,DOUBLE_GABLE,XUANSHAN -> List.of(along?rx:rz);
            case XIESHAN -> List.of(along?rx:rz,(double)xieshanEndRun(along?d:w));
            case HIP -> List.of(Math.min(rx,rz));
            case SHED -> {
                yield List.of((double)fullRun(shedAcrossWidth(w,d,p)?w:d));
            }
            case PYRAMID -> List.of(rx,rz);
            default -> throw RoofGeometryContract.unsupported("roof_pitch_degrees",RoofGeometryContract.ParameterSupport.NOT_APPLICABLE,
                    "no shared secant pitch for this intrinsic surface");
        };
        if(runs.stream().anyMatch(v->v<=0))throw RoofGeometryContract.invalid("dimensions","roof has no positive surface run");
        return new SlopeRuns(w,d,along,runs);
    }
    public static int resolveRise(int width,int depth,int dimensionHeight,Map<String,Object> raw) {
        var p=RoofGeometryContract.parameters(raw);
        var parsed=RoofTypeCatalog.parseExplicit(ComponentParamParsers.stringOrNull(p,"roof_type","roofType"));
        if (p.containsKey("roof_pitch_degrees") && p.containsKey("roof_type") && parsed.isEmpty()) {
            throw RoofGeometryContract.invalid("roof_type","cannot apply pitch to an omitted or unknown roof: "+p.get("roof_type"));
        }
        var type=parsed.orElse(RoofTypeKind.GABLE);
        return resolveRise(type,width,depth,dimensionHeight,p);
    }
    public static int resolveRise(RoofTypeKind type,int width,int depth,int dimensionHeight,Map<String,Object> raw) {
        var p=RoofGeometryContract.parameters(raw);
        RoofGeometryContract.validateParameters(type,p,width,depth);
        Integer height=p.containsKey("roof_height")?(Integer)p.get("roof_height"):null;
        boolean authoredPitch=RoofGeometryContract.authored(p,"roof_pitch_degrees");
        boolean authoredHeight=RoofGeometryContract.authored(p,"roof_height");
        if(authoredPitch&&!authoredHeight)height=null;
        if(p.containsKey("roof_pitch_degrees") && (!authoredHeight || authoredPitch)) {
            var runs=slopeRuns(type,width,depth,p);
            if(type==RoofTypeKind.PYRAMID && !runs.faceRuns().getFirst().equals(runs.faceRuns().getLast()))
                throw RoofGeometryContract.unsupported("roof_pitch_degrees",RoofGeometryContract.ParameterSupport.CONDITIONAL,
                        "a single pitch cannot specify unequal polygon face runs");
            double delta=runs.primaryRun()*Math.tan(Math.toRadians((Double)p.get("roof_pitch_degrees")));
            if(!Double.isFinite(delta)||delta<0.5||delta>Integer.MAX_VALUE-1.5)
                throw RoofGeometryContract.invalid("roof_pitch_degrees","cannot represent requested sampled rise");
            int expected=(int)Math.round(delta)+1;
            if(height!=null&&Math.abs((long)height-expected)>1)
                throw RoofGeometryContract.conflict("roof_height","roof_height="+height+" conflicts with roof_pitch_degrees; expected occupied height="+expected+", run="+runs.primaryRun());
            int resolved=height==null?expected:height;
            // A numerical pitch is not executable if there are no interior samples.
            RoofGeometryContract.validateDimensions(type,p,width,depth,resolved);
            return resolved;
        }
        if(height!=null)return height;
        if(dimensionHeight>0)return dimensionHeight;
        int span=Math.max(2,Math.min(width,depth));
        return Math.max(2,Math.min(TECHNICAL_MAX_RISE,span/3));
    }
    public static Optional<String> validateRoofGeometryParams(int width,int depth,Map<String,Object> p) {
        try {resolveRise(width,depth,0,p);return Optional.empty();}
        catch(IllegalArgumentException e){return Optional.of(e.getMessage());}
    }
    public static Optional<String> validateConsistency(int width,int depth,Map<String,Object> p) {
        return validateRoofGeometryParams(width,depth,p);
    }
    public static boolean hasExplicitRiseIntent(Map<String,Object> p) {
        var normalized=RoofGeometryContract.parameters(p);
        return normalized.containsKey("roof_height")||normalized.containsKey("roof_pitch_degrees");
    }
}
