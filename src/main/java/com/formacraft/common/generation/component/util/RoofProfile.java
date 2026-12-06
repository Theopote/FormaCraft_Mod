package com.formacraft.common.generation.component.util;

import java.util.*;

/** Immutable mathematical executor derived from canonical params, never a roof plan. */
public final class RoofProfile {
    public static final int MAX_KNOTS = 64;
    public static final double MAX_EXPONENT = 32.0;
    public static final RoofProfile LINEAR = new RoofProfile(1.0, List.of());
    public record Knot(double progress,double normalizedHeight) {}
    private final double exponent;
    private final List<Knot> knots;
    private RoofProfile(double exponent,List<Knot> knots) {this.exponent=exponent;this.knots=List.copyOf(knots);}
    public List<Knot> knots(){return knots;}
    public static double number(Object raw,String path) {
        if(!(raw instanceof Number n)||!Double.isFinite(n.doubleValue()))
            throw RoofGeometryContract.invalid(path,"must be a finite JSON number");
        return n.doubleValue();
    }
    public static List<List<Double>> canonicalKnots(Object value) {
        if(!(value instanceof List<?> raw)||raw.size()<2||raw.size()>MAX_KNOTS)
            throw RoofGeometryContract.invalid("roof_profile_knots","must contain 2..64 pairs");
        var result=new ArrayList<List<Double>>();
        for(int i=0;i<raw.size();i++) {
            if(!(raw.get(i) instanceof List<?> pair)||pair.size()!=2)
                throw RoofGeometryContract.invalid("roof_profile_knots["+i+"]","must be a pair");
            result.add(List.of(number(pair.get(0),"roof_profile_knots["+i+"][0]"),number(pair.get(1),"roof_profile_knots["+i+"][1]")));
        }
        return List.copyOf(result);
    }
    /** Input is already alias-normalized by RoofGeometryContract. Null means legacy profile. */
    public static RoofProfile parse(Map<String,Object> p) {
        String mode=String.valueOf(p.getOrDefault("roof_slope_profile",""));
        boolean hasExponent=p.containsKey("roof_profile_exponent"),hasKnots=p.containsKey("roof_profile_knots");
        if(hasExponent&&!mode.equals("power"))throw RoofGeometryContract.conflict("roof_profile_exponent","requires roof_slope_profile=power");
        if(hasKnots&&!mode.equals("piecewise_linear"))throw RoofGeometryContract.conflict("roof_profile_knots","requires roof_slope_profile=piecewise_linear");
        if(mode.equals("power")) {
            double exponent=number(p.get("roof_profile_exponent"),"roof_profile_exponent");
            if(exponent<=0||exponent>MAX_EXPONENT)throw RoofGeometryContract.invalid("roof_profile_exponent","must be in (0,32]");
            return new RoofProfile(exponent,List.of());
        }
        if(!mode.equals("piecewise_linear"))return switch(mode) {
            case "linear"->new RoofProfile(1,List.of());case "curved"->new RoofProfile(1.7,List.of());
            case "thai"->new RoofProfile(2.1,List.of());case "gothic"->new RoofProfile(.72,List.of());default->null;
        };
        if(!(p.get("roof_profile_knots") instanceof List<?> raw)||raw.size()<2||raw.size()>MAX_KNOTS)
            throw RoofGeometryContract.invalid("roof_profile_knots","must contain 2..64 [progress, normalizedHeight] pairs");
        var points=new ArrayList<Knot>();
        for(int i=0;i<raw.size();i++) {
            String path="roof_profile_knots["+i+"]";
            if(!(raw.get(i) instanceof List<?> pair)||pair.size()!=2)throw RoofGeometryContract.invalid(path,"must be a pair");
            double t=number(pair.get(0),path+"[0]"),h=number(pair.get(1),path+"[1]");
            if(t<0||t>1||h<0||h>1)throw RoofGeometryContract.invalid(path,"coordinates must be in [0,1]");
            if(!points.isEmpty()&&(t<=points.getLast().progress()||h<points.getLast().normalizedHeight()))
                throw RoofGeometryContract.invalid(path,"progress must strictly increase and height must not decrease");
            points.add(new Knot(t,h));
        }
        if(points.getFirst().progress()!=0||points.getFirst().normalizedHeight()!=0
                ||points.getLast().progress()!=1||points.getLast().normalizedHeight()!=1)
            throw RoofGeometryContract.invalid("roof_profile_knots","endpoints must be exactly (0,0) and (1,1); no repair/smoothing");
        return new RoofProfile(1,points);
    }
    public double evaluate(double t) {
        if(!Double.isFinite(t)||t<0||t>1)throw RoofGeometryContract.invalid("roof_slope_profile","sample progress must be finite and in [0,1]");
        if(t==0||t==1)return t;
        if(knots.isEmpty())return exponent==1?t:Math.pow(t,exponent);
        for(int i=1;i<knots.size();i++) {
            var b=knots.get(i);if(t>b.progress())continue;var a=knots.get(i-1);
            return a.normalizedHeight()+(b.normalizedHeight()-a.normalizedHeight())*(t-a.progress())/(b.progress()-a.progress());
        }
        throw new IllegalStateException("validated profile has no terminal segment");
    }
    /** Same Math.round rule as historical skins, with explicit finite/range checks. */
    public static int quantize(double sampledHeight) {
        if(!Double.isFinite(sampledHeight)||sampledHeight<0||sampledHeight>Integer.MAX_VALUE-0.5)
            throw RoofGeometryContract.invalid("roof_slope_profile","sampled height is outside the integer envelope");
        return (int)Math.round(sampledHeight);
    }
}
