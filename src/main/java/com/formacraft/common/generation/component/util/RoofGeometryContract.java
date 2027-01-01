package com.formacraft.common.generation.component.util;

import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.CapabilityGap;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Unified roof geometry execution contract (Phase 02.4.1 Task D).
 * Extends existing ROOF component params / {@link RoofTypeKind} — no parallel RoofSpec authority.
 * <p>
 * Provenance priority: HARD_CONSTRAINT → USER_EXPLICIT → AI_PLANNED → GEOMETRY_EXECUTION → STYLE_DEFAULT.
 */
public final class RoofGeometryContract {
    private RoofGeometryContract() {}

    /** Basic foundation types validated in 02.4.1 (not all {@link RoofTypeKind} values). */
    public static final Set<RoofTypeKind> FOUNDATION_TYPES = Set.of(
            RoofTypeKind.FLAT,
            RoofTypeKind.SHED,
            RoofTypeKind.GABLE,
            RoofTypeKind.HIP,
            RoofTypeKind.PYRAMID,
            RoofTypeKind.GAMBREL,
            RoofTypeKind.MANSARD
    );

    public record Resolved(
            RoofTypeKind type,
            String hostId,
            String roofRegionId,
            int baseElevationY,
            boolean ridgeAlongDepth,
            int rise,
            int eaveOverhang,
            int thickness,
            String roofMaterial,
            String ridgeMaterial,
            String eaveMaterial,
            Set<Long> openingMask,
            String supportInterface
    ) {}

    /**
     * Resolve execution params from an existing ROOF component without inventing style overrides
     * for explicit roof_type / dimensions.
     */
    public static Optional<Resolved> resolve(Component roof, RoofExposedSurface.Region region) {
        if (roof == null || roof.params() == null) return Optional.empty();
        Map<String, Object> params = effectiveParameters(roof.params(), roof.features());
        Optional<RoofTypeKind> typed = RoofTypeCatalog.parseExplicit(
                ComponentParamParsers.stringOrNull(params, "roof_type", "roofType"));
        if (typed.isEmpty()) return Optional.empty();
        RoofTypeKind kind = typed.get();
        String host = ComponentParamParsers.stringOrNull(params, "host_id", "hostId");
        if (host == null || host.isBlank()) {
            host = region == null ? "" : region.hostId();
        }
        // Explicit roof_base_y wins; else seat on host top solid (FlatRoof attachment plane).
        Integer explicitBase = ComponentParamParsers.intOrNull(params, "roof_base_y", "roofBaseY", "base_y");
        int baseY;
        if (explicitBase != null) {
            baseY = explicitBase;
        } else if (region != null) {
            baseY = region.attachBaseY();
        } else {
            baseY = 0;
        }
        int width = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().width());
        int depth = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().depth());
        int dimH = roof.dimensions() == null ? 1 : Math.max(1, roof.dimensions().height());
        int rise;
            rise = kind == RoofTypeKind.FLAT ? Math.max(1, ComponentParamParsers.intParam(
                    params, 1, "roof_thickness", "thickness", "roof_height"))
                    : RoofPitchGeometry.resolveRise(width, depth, dimH, params);
        boolean alongDepth = resolveRidgeAlongDepth(params, width, depth);
        int overhang = Math.max(0, ComponentParamParsers.intParam(
                params, 0, "eave_overhang", "overhang", "eaveOverhang"));
        int thickness = Math.max(1, ComponentParamParsers.intParam(
                params, 1, "roof_thickness", "thickness"));
        String roofMat = ComponentParamParsers.stringOrNull(params, "roof_block", "roof", "material");
        String ridgeMat = ComponentParamParsers.stringOrNull(params, "ridge_block", "ridge_material");
        String eaveMat = ComponentParamParsers.stringOrNull(params, "eave_block", "eave_material");
        // Opening authority lives in RoofHostBinding.omitRoofCells — do not re-copy innerHoles
        // here (COVERED_ATRIUM / setback holes would be re-omitted after being allowed).
        Set<Long> openings = Set.of();
        String support = ComponentParamParsers.stringOrNull(params, "support_interface", "support");
        String regionId = ComponentParamParsers.stringOrNull(params, "roof_region_id", "region_id");
        if (regionId == null || regionId.isBlank()) {
            regionId = region != null && !region.regionId().isEmpty()
                    ? region.regionId()
                    : host + "#y" + (region == null ? baseY : region.elevationY());
        }
        return Optional.of(new Resolved(
                kind, host, regionId, baseY, alongDepth, rise, overhang, thickness,
                roofMat == null ? "" : roofMat,
                ridgeMat == null ? "" : ridgeMat,
                eaveMat == null ? "" : eaveMat,
                openings,
                support == null ? "" : support
        ));
    }

    /** Presence is not author intent when the existing value is a technical default. */
    public static boolean hasAuthoredThickness(Map<String,Object> params) {
        params = canonicalThicknessParams(params);
        if (!params.containsKey("roof_thickness")) return false;
        Object sources=params.get("design_sources");
        Object raw=sources instanceof Map<?,?> m ? m.get("roof_thickness") : null;
        return com.formacraft.common.generation.design.DesignParamSource.parse(raw == null ? null : raw.toString())
                != com.formacraft.common.generation.design.DesignParamSource.TECHNICAL_DEFAULT;
    }

    /** FORMAT_REPAIR: keep the value and provenance of the selected spelling.
     * An authored alias beats a technical canonical default; authored canonical wins ties. */
    public static Map<String,Object> canonicalThicknessParams(Map<String,Object> params) {
        Map<String,Object> result = new java.util.HashMap<>();
        if (params == null) return result;
        result.putAll(params);
        Map<String,Object> sources = new java.util.HashMap<>();
        if (params.get("design_sources") instanceof Map<?,?> raw)
            raw.forEach((k,v) -> sources.put(String.valueOf(k),v));
        boolean canonicalDefault = "TECHNICAL_DEFAULT".equalsIgnoreCase(String.valueOf(sources.get("roof_thickness")));
        boolean aliasDefault = "TECHNICAL_DEFAULT".equalsIgnoreCase(String.valueOf(sources.get("thickness")));
        if (params.containsKey("thickness") && (!params.containsKey("roof_thickness") || (canonicalDefault && !aliasDefault))) {
            result.put("roof_thickness",params.get("thickness"));
            if (sources.containsKey("thickness")) sources.put("roof_thickness",sources.get("thickness"));
            else sources.remove("roof_thickness");
            result.put("design_sources",sources);
        }
        return result;
    }

    /** Parameter execution capability, not a catalog of buildings. */
    public enum ParameterSupport { SUPPORTED, CONDITIONAL, NOT_APPLICABLE, UNSUPPORTED }
    public static final List<String> DESIGN_PARAMETERS = List.of("roof_height","roof_pitch_degrees","ridge_axis",
            "overhang","roof_thickness","roof_slope_profile","double_eave","eave_tiers","roof_curve","corner_lift",
            "roof_profile_exponent","roof_profile_knots","corner_lift_extent","corner_lift_exponent",
            "roof_voxel_resolution","roof_seam_fill","roof_ridge_components","roof_topology_components");

    public static final class ParameterFault extends IllegalArgumentException {
        private final String parameter;
        private final ParameterSupport support;
        private final String code;
        ParameterFault(String code,String parameter,ParameterSupport support,String reason) {
            super(code+": "+parameter+": "+reason);this.code=code;this.parameter=parameter;this.support=support;
        }
        public CapabilityGap gap() {
            return new CapabilityGap(code,getMessage(),parameter.equals("dimensions")?"components[].dimensions":"components[].params."+parameter,
                    List.of("Preserve the design and repair the invalid/conflicting parameter or request a supported operation"),
                    Map.of("parameter",parameter,"parameter_support",support.name()));
        }
        public CapabilityGap gap(Component roof) {
            var base=gap();Map<String,Object> details=new java.util.LinkedHashMap<>(base.details());
            var raw=roof.params()==null?Map.<String,Object>of():roof.params();
            details.put("component_id",raw.getOrDefault("component_id",""));
            details.put("host_id",raw.getOrDefault("host_id",raw.getOrDefault("hostId","")));
            details.put("original_parameters",java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(raw)));
            details.put("design_sources",raw.getOrDefault("design_sources",Map.of()));
            details.put("dimensions",roof.dimensions());
            details.put("repair_policy",base.code().contains("UNSUPPORTED")?"CAPABILITY_BOUNDARY":"PRESERVE_USER_REQUIREMENTS_AND_REPLAN");
            return new CapabilityGap(base.code(),base.message(),base.path(),base.suggestions(),java.util.Collections.unmodifiableMap(details));
        }
    }
    static ParameterFault invalid(String key,String reason) {
        return new ParameterFault("E_ROOF_GEOMETRY_INVALID",key,ParameterSupport.UNSUPPORTED,reason);
    }
    static ParameterFault conflict(String key,String reason) {
        return new ParameterFault("E_ROOF_GEOMETRY_CONFLICT",key,ParameterSupport.UNSUPPORTED,reason);
    }
    public static ParameterFault unsupported(String key,ParameterSupport support,String reason) {
        return new ParameterFault("E_ROOF_PARAMETER_UNSUPPORTED",key,support,reason);
    }
    public static ParameterFault thicknessUnsupported(String reason) {
        return new ParameterFault("E_ROOF_THICKNESS_UNSUPPORTED","roof_thickness",ParameterSupport.CONDITIONAL,reason);
    }
    private static int priority(Map<String,Object> p,String key) {
        Object raw=p.get("design_sources");Object value=raw instanceof Map<?,?> m?m.get(key):null;
        String source=String.valueOf(value).toUpperCase(Locale.ROOT);
        return switch(source) { case "USER_EXPLICIT"->4; case "TECHNICAL_DEFAULT"->0; case "DERIVED_GEOMETRY","COMPILER_INFERRED"->1; default->3; };
    }
    public static boolean authored(Map<String,Object> p,String key) { return p!=null&&p.containsKey(key)&&priority(p,key)>=3; }
    public static int integer(Object raw,String key) {
        if(raw==null)throw invalid(key,"explicit null is not absence");
        try { return new java.math.BigDecimal(raw.toString().trim()).intValueExact(); }
        catch(NumberFormatException|ArithmeticException e){throw invalid(key,"must be a finite integral int value");}
    }
    private static double number(Object raw,String key) {
        if(raw==null)throw invalid(key,"explicit null is not absence");
        try { double d=Double.parseDouble(raw.toString().trim());if(Double.isFinite(d))return d; }
        catch(NumberFormatException ignored) { }
        throw invalid(key,"must be finite and numeric");
    }
    private static Object normalizeValue(String key,Object raw) {
        if(raw==null)throw invalid(key,"explicit null is not absence");
        if(List.of("roof_height","overhang","roof_thickness","eave_tiers").contains(key))return integer(raw,key);
        if(key.equals("roof_pitch_degrees"))return number(raw,key);
        if(key.equals("roof_profile_exponent")||key.equals("corner_lift")||key.equals("corner_lift_extent")||key.equals("corner_lift_exponent"))return RoofProfile.number(raw,key);
        if(key.equals("roof_profile_knots"))return RoofProfile.canonicalKnots(raw);
        if(key.equals("roof_ridge_components")||key.equals("roof_topology_components"))return raw;
        String v=raw.toString().trim().toLowerCase(Locale.ROOT);
        if(key.equals("double_eave")||key.equals("roof_seam_fill")) {
            if(v.equals("true"))return true;if(v.equals("false"))return false;
            throw invalid(key,"must be true or false");
        }
        if(key.equals("roof_voxel_resolution"))return switch(v) {
            case "integer","full"->"integer";
            case "half_block","half","slab"->"half_block";
            default->throw invalid(key,"must be 'integer' or 'half_block'");
        };
        if(key.equals("ridge_axis"))return switch(v) {
            case "x","east_west","east-west","ew","width"->"x";
            case "z","north_south","north-south","ns","depth"->"z";
            case "long","long_side"->"long";case "short","short_side"->"short";
            default->throw invalid(key,"unknown ridge axis: "+v);
        };
        if(key.equals("shed_rise_direction"))return switch(v) {
            case "east","e","东"->"east";case "west","w","西"->"west";
            case "north","n","北"->"north";case "south","s","南"->"south";
            default->throw invalid(key,"unknown direction: "+v);
        };
        if(key.equals("roof_slope_profile"))return switch(v) {
            case "linear","none","japanese","日式","hui","徽"->"linear";
            case "curved","chinese","中式"->"curved";case "thai","泰式"->"thai";case "gothic","哥特"->"gothic";
            case "power","piecewise_linear" -> v;
            default->throw invalid(key,"unknown slope profile: "+v);
        };
        return key.equals("roof_type")?v:raw;
    }
    private static boolean equivalent(String key,Object a,Object b) {
        if(java.util.Objects.equals(a,b))return true;
        if(!key.equals("roof_type"))return false;
        return RoofTypeCatalog.parameterIdentity(String.valueOf(a)).equals(RoofTypeCatalog.parameterIdentity(String.valueOf(b)));
    }
    private static void group(Map<String,Object> p,String key,String... aliases) {
        String selected=null;Object value=null;int rank=-1;
        var keys=new java.util.LinkedHashSet<String>();keys.add(key);keys.addAll(List.of(aliases));
        int highest=keys.stream().filter(p::containsKey).mapToInt(name->priority(p,name)).max().orElse(-1);
        for(String name:keys)if(p.containsKey(name)&&priority(p,name)==highest) {
            Object candidate=normalizeValue(key,p.get(name));int r=highest;
            if(r>rank){selected=name;value=candidate;rank=r;}
            else if(r==rank&&!equivalent(key,value,candidate))throw conflict(key,"conflicting aliases "+selected+" / "+name);
        }
        if(selected==null)return;
        Object rawSources=p.get("design_sources");Map<String,Object> sources=new java.util.HashMap<>();
        if(rawSources instanceof Map<?,?> m)m.forEach((k,v)->sources.put(String.valueOf(k),v));
        Object source=sources.get(selected);if(source==null)sources.remove(key);else sources.put(key,source);
        p.put(key,value);p.put("design_sources",sources);
        for(String name:keys)if(!name.equals(key))p.remove(name);
    }
    /** FORMAT_REPAIR on a copy: one alias/number/enum contract for validators and emitters. */
    public static Map<String,Object> parameters(Map<String,Object> raw) {
        Map<String,Object> p=new java.util.HashMap<>();if(raw!=null)p.putAll(raw);
        // FORMAT_REPAIR: historical boolean overhang is an enable/disable flag,
        // not a measured distance. true keeps the missing-distance legacy path;
        // false is an explicit zero and must survive style hints.
        for(String key:ComponentParamParsers.keysFor("overhang","eave_overhang","eaveOverhang"))
            if(p.get(key) instanceof Boolean enabled) {if(enabled)p.remove(key);else p.put(key,0);}
        group(p,"roof_type","roofType");
        group(p,"roof_height",ComponentParamParsers.keysFor("roof_height","roofHeight","roofHeightBlocks","rise"));
        group(p,"roof_pitch_degrees",ComponentParamParsers.keysFor("roof_pitch_degrees","pitch_degrees"));
        group(p,"overhang",ComponentParamParsers.keysFor("overhang","eave_overhang","eaveOverhang"));
        group(p,"roof_thickness","thickness");
        group(p,"ridge_axis","ridgeAxis","ridge_direction","ridge_dir","gable_axis");
        group(p,"roof_slope_profile","roofSlopeProfile");
        group(p,"roof_profile_exponent","roofProfileExponent");
        group(p,"roof_profile_knots","roofProfileKnots");
        group(p,"double_eave","doubleEave","double_eaved","double_eave_roof");
        group(p,"eave_tiers","eaveTiers");
        group(p,"shed_rise_direction","shed_direction","rise_direction","shed_rise");
        group(p,"roof_curve","roofCurve");
        group(p,"corner_lift","cornerLift");
        group(p,"corner_lift_extent","cornerLiftExtent");
        group(p,"corner_lift_exponent","cornerLiftExponent");
        group(p,"roof_voxel_resolution","roofVoxelResolution");
        group(p,"roof_seam_fill","roofSeamFill");
        group(p,"roof_ridge_components","roofRidgeComponents");
        group(p,"roof_topology_components","roofTopologyComponents");
        for(String key:List.of("roof_height","roof_thickness"))if(p.containsKey(key)&&(int)p.get(key)<1)throw invalid(key,"must be >= 1");
        if(p.containsKey("overhang")&&(int)p.get("overhang")<0)throw invalid("overhang","must be >= 0");
        if(p.containsKey("overhang") && 2L*(int)p.get("overhang")+1>Math.sqrt(RoofSurfaceQuery.MAX_MASK_CELLS))
            throw invalid("overhang","cannot fit even one core cell within the surface budget");
        if(p.containsKey("roof_height") && (int)p.get("roof_height")>RoofSurfaceQuery.MAX_EXPAND_WORK)
            throw invalid("roof_height","exceeds roof work budget");

        if(p.containsKey("roof_pitch_degrees")) {double v=(double)p.get("roof_pitch_degrees");if(v<=0||v>=89)throw invalid("roof_pitch_degrees","must be in (0,89)");}
        if(p.containsKey("eave_tiers")) {
            int tiers=(int)p.get("eave_tiers");if(tiers!=1&&tiers!=2)throw invalid("eave_tiers","only 1 or 2 are executable");
            if(p.containsKey("double_eave")&&(boolean)p.get("double_eave")!=(tiers==2)) {
                int boolRank=priority(p,"double_eave"),tierRank=priority(p,"eave_tiers");
                if(boolRank==tierRank||Math.min(boolRank,tierRank)>=3)throw conflict("eave_tiers","conflicts with double_eave");
                discard(p,boolRank>tierRank?"eave_tiers":"double_eave");
            }
        }
        // A technical/derived companion cannot constrain an authored height or pitch.
        if(authored(p,"roof_height")&&p.containsKey("roof_pitch_degrees")&&!authored(p,"roof_pitch_degrees"))discard(p,"roof_pitch_degrees");
        if(authored(p,"roof_pitch_degrees")&&p.containsKey("roof_height")&&!authored(p,"roof_height"))discard(p,"roof_height");
        // Coupled profile mode & control fields: a higher-authority mode discards stale technical/inferred companions,
        // never deleting USER_EXPLICIT or same-component authored conflicts.
        if(p.containsKey("roof_slope_profile")) {
            String mode=String.valueOf(p.get("roof_slope_profile"));
            int modeRank=priority(p,"roof_slope_profile");
            if(p.containsKey("roof_profile_exponent")&&!mode.equals("power")&&modeRank>priority(p,"roof_profile_exponent")&&priority(p,"roof_profile_exponent")<3)
                discard(p,"roof_profile_exponent");
            if(p.containsKey("roof_profile_knots")&&!mode.equals("piecewise_linear")&&modeRank>priority(p,"roof_profile_knots")&&priority(p,"roof_profile_knots")<3)
                discard(p,"roof_profile_knots");
        }
        RoofProfile.parse(p);
        RoofCornerLift.parse(p);
        return p;
    }
    private static void discard(Map<String,Object> p,String key) {
        p.remove(key);
        if(p.get("design_sources") instanceof Map<?,?> raw) {
            Map<String,Object> sources=new java.util.HashMap<>();raw.forEach((k,v)->sources.put(String.valueOf(k),v));
            sources.remove(key);p.put("design_sources",sources);
        }
    }
    /** NONBINDING_HINT compatibility: exact historical markers only, never prose parsing.
     * Resolve before validation/pitch/thickness/emit; structured decisions always win. */
    public static Map<String,Object> effectiveParameters(Map<String,Object> raw,List<String> features) {
        var p=parameters(raw);
        if(!p.containsKey("double_eave")&&!p.containsKey("eave_tiers")&&features!=null
                &&features.stream().filter(java.util.Objects::nonNull).map(s->s.trim().toLowerCase(Locale.ROOT))
                .anyMatch(s->Set.of("double_eave","double-eave","重檐","多层屋檐","叠檐").contains(s))) {
            com.formacraft.common.generation.design.DesignProvenance.putWithSource(null,p,"eave_tiers",2,
                    com.formacraft.common.generation.design.DesignParamSource.COMPILER_INFERRED);
        }
        return p;
    }
    /** Authored roof fields replace inherited aliases as one group; retain each source. */
    public static Map<String,Object> mergeParameters(Map<String,Object> inherited,Map<String,Object> authored) {
        var base=parameters(inherited);var overlay=parameters(authored);
        Map<String,Object> sources=new java.util.HashMap<>();
        if(base.get("design_sources") instanceof Map<?,?> m)m.forEach((k,v)->sources.put(String.valueOf(k),v));
        var keys=new java.util.ArrayList<>(DESIGN_PARAMETERS);keys.add("roof_type");keys.add("shed_rise_direction");
        boolean overlayReplacedProfile=false;
        for(var entry:overlay.entrySet()) {
            String key=entry.getKey();if(key.equals("design_sources"))continue;
            // Same-rank local fields specialize a host default. A lower-rank local
            // technical value may not replace an inherited explicit decision.
            if(keys.contains(key)&&base.containsKey(key)&&priority(base,key)>priority(overlay,key))continue;
            if(key.equals("roof_slope_profile"))overlayReplacedProfile=true;
            base.put(key,entry.getValue());
            if(overlay.get("design_sources") instanceof Map<?,?> m&&m.containsKey(key))sources.put(key,m.get(key));
            else sources.remove(key);
        }
        // Coupled profile mode switch: local roof mode change retires incompatible inherited
        // non-USER_EXPLICIT companion controls when the local roof did not re-author them.
        if(overlayReplacedProfile) {
            String mode=String.valueOf(base.get("roof_slope_profile"));
            int modeRank=priority(overlay,"roof_slope_profile");
            if(!overlay.containsKey("roof_profile_exponent")&&base.containsKey("roof_profile_exponent")&&!mode.equals("power")
                    &&priority(base,"roof_profile_exponent")<4&&modeRank>=priority(base,"roof_profile_exponent")) {
                base.remove("roof_profile_exponent");sources.remove("roof_profile_exponent");
            }
            if(!overlay.containsKey("roof_profile_knots")&&base.containsKey("roof_profile_knots")&&!mode.equals("piecewise_linear")
                    &&priority(base,"roof_profile_knots")<4&&modeRank>=priority(base,"roof_profile_knots")) {
                base.remove("roof_profile_knots");sources.remove("roof_profile_knots");
            }
        }
        base.put("design_sources",sources);return parameters(base);
    }
    public static boolean ridgeAlongDepth(Map<String,Object> raw,int width,int depth) {
        var p=parameters(raw);
        // GEOMETRY: dedicated face directions define the existing native surface
        // when there is no authored ridge. Derived/default metadata must agree.
        if(!authored(p,"ridge_axis")) {
            var kind=RoofTypeCatalog.parseExplicit(ComponentParamParsers.stringOrNull(p,"roof_type")).orElse(null);
            if(kind==RoofTypeKind.SALTBOX && p.containsKey("saltbox_long_slope")) {
                String dir=String.valueOf(p.get("saltbox_long_slope")).trim().toLowerCase(Locale.ROOT);
                if(!List.of("east","west","north","south").contains(dir))throw invalid("saltbox_long_slope","must be a cardinal direction");
                return dir.equals("east")||dir.equals("west");
            }
            if(kind==RoofTypeKind.SAWTOOTH) {
                String glazing=ComponentParamParsers.stringOrNull(p,"sawtooth_glazing_facing");
                if(glazing!=null)return glazing.equalsIgnoreCase("east")||glazing.equalsIgnoreCase("west");
                String axis=ComponentParamParsers.stringOrNull(p,"sawtooth_axis");
                return axis!=null&&axis.equalsIgnoreCase("x");
            }
        }
        return switch(String.valueOf(p.getOrDefault("ridge_axis","long"))) {
            case "x"->false;case "z"->true;case "short"->depth<width;default->depth>=width;
        };
    }
    public static boolean doubleEave(Map<String,Object> p) {
        return Boolean.TRUE.equals(p.get("double_eave"))||Integer.valueOf(2).equals(p.get("eave_tiers"));
    }
    public static ParameterSupport parameterSupport(RoofTypeKind type,String key) {
        return switch(key) {
            case "roof_height"->type==RoofTypeKind.FLAT?ParameterSupport.CONDITIONAL:ParameterSupport.SUPPORTED;
            case "overhang"->ParameterSupport.SUPPORTED;
            case "roof_pitch_degrees"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,SHED,XIESHAN->ParameterSupport.CONDITIONAL;
                case PYRAMID->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.NOT_APPLICABLE;
            };
            case "ridge_axis"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,XIESHAN,JUANPENG,JUANPENG_YINGSHAN,JUANPENG_XUANSHAN,SALTBOX,BUTTERFLY,CROSS_GABLE,BELLCAST,SAWTOOTH->ParameterSupport.SUPPORTED;
                case HIP->ParameterSupport.CONDITIONAL;default->ParameterSupport.NOT_APPLICABLE;
            };
            case "roof_thickness"->switch(type) {case GABLE,HIP,FLAT->ParameterSupport.CONDITIONAL;default->ParameterSupport.UNSUPPORTED;};
            case "roof_profile_exponent","roof_profile_knots"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,XIESHAN,PYRAMID,CROSS_GABLE->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.NOT_APPLICABLE;
            };
            case "roof_slope_profile"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,XIESHAN,PYRAMID,CROSS_GABLE->ParameterSupport.SUPPORTED;
                default->ParameterSupport.CONDITIONAL;
            };
            case "corner_lift","corner_lift_extent","corner_lift_exponent"->switch(type) {
                case HIP,PYRAMID->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.UNSUPPORTED;
            };
            case "roof_voxel_resolution"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,PYRAMID->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.UNSUPPORTED;
            };
            case "roof_seam_fill"->switch(type) {
                case GABLE,HIP->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.UNSUPPORTED;
            };
            case "roof_ridge_components","roof_topology_components"->switch(type) {
                case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,PYRAMID,XIESHAN,CROSS_GABLE->ParameterSupport.CONDITIONAL;
                default->ParameterSupport.UNSUPPORTED;
            };
            case "double_eave","eave_tiers"->ParameterSupport.CONDITIONAL;
            default->ParameterSupport.UNSUPPORTED;
        };
    }
    public static void validateParameters(RoofTypeKind type,Map<String,Object> p,int width,int depth) {
        if(width<1||depth<1)throw invalid("dimensions","must be positive");
        if(p.containsKey("roof_type")&&p.get("roof_type")==null)throw invalid("roof_type","explicit null is not absence");
        if(authored(p,"roof_curve"))throw unsupported("roof_curve",ParameterSupport.UNSUPPORTED,"no component executor for this parameter");
        RoofCornerLift cornerLift=RoofCornerLift.parse(p);
        if(cornerLift.isActive()) {
            if(doubleEave(p)||(type!=RoofTypeKind.HIP&&type!=RoofTypeKind.PYRAMID))
                throw unsupported("corner_lift",parameterSupport(type,"corner_lift"),
                        "corner_lift is currently supported only on single-layer rectangular HIP and PYRAMID roofs; type="+type);
        }
        if("half_block".equals(p.get("roof_voxel_resolution"))) {
            boolean ok=!doubleEave(p)&&(type==RoofTypeKind.GABLE||type==RoofTypeKind.DOUBLE_GABLE
                    ||type==RoofTypeKind.XUANSHAN||type==RoofTypeKind.HIP||type==RoofTypeKind.PYRAMID);
            if(!ok)throw unsupported("roof_voxel_resolution",parameterSupport(type,"roof_voxel_resolution"),
                    "half_block resolution is supported only on single-layer GABLE/HIP/PYRAMID roofs; type="+type);
        }
        if(authored(p,"roof_slope_profile")&&!p.get("roof_slope_profile").equals("linear")) {
            boolean nativeProfile=switch(type){case GABLE,DOUBLE_GABLE,XUANSHAN,HIP,XIESHAN,PYRAMID,CROSS_GABLE->true;default->false;};
            if(!nativeProfile)
                throw unsupported("roof_slope_profile",ParameterSupport.NOT_APPLICABLE,"specialty surface keeps its intrinsic profile; only identity additional profile is executable");
        }
        if(authored(p,"ridge_axis")) {
            var status=parameterSupport(type,"ridge_axis");
            if(status==ParameterSupport.NOT_APPLICABLE)throw unsupported("ridge_axis",status,"type "+type+" has no directional ridge; component="+p.get("component_id"));
            if(type==RoofTypeKind.SALTBOX && p.containsKey("saltbox_long_slope")) {
                String dir=String.valueOf(p.get("saltbox_long_slope")).trim().toLowerCase(Locale.ROOT);
                if(!List.of("east","west","north","south").contains(dir))
                    throw invalid("saltbox_long_slope","must be a cardinal direction");
                if(ridgeAlongDepth(p,width,depth)!=(dir.equals("east")||dir.equals("west")))
                    throw conflict("ridge_axis","conflicts with saltbox_long_slope");
            }
            if(type==RoofTypeKind.SAWTOOTH) {
                boolean acrossX=ridgeAlongDepth(p,width,depth);
                String axis=ComponentParamParsers.stringOrNull(p,"sawtooth_axis");
                String glazing=ComponentParamParsers.stringOrNull(p,"sawtooth_glazing_facing");
                if(axis!=null && acrossX!=axis.equalsIgnoreCase("x")
                        || glazing!=null && acrossX!=(glazing.equalsIgnoreCase("east")||glazing.equalsIgnoreCase("west")))
                    throw conflict("ridge_axis","conflicts with sawtooth face direction");
            }
            if(type==RoofTypeKind.HIP&&ridgeAlongDepth(p,width,depth)!=(depth>=width)&&width!=depth)
                throw unsupported("ridge_axis",status,"anisotropic HIP ridge rotation is not implemented");
        }
        if(doubleEave(p)&&type!=RoofTypeKind.GABLE&&type!=RoofTypeKind.DOUBLE_GABLE&&type!=RoofTypeKind.XUANSHAN&&type!=RoofTypeKind.XIESHAN&&type!=RoofTypeKind.HIP)
            throw invalid("double_eave","unsupported for authored roof type "+type);
        if(hasAuthoredThickness(p)) {
            if(doubleEave(p)||(type!=RoofTypeKind.GABLE&&type!=RoofTypeKind.HIP&&type!=RoofTypeKind.FLAT)
                    ||type==RoofTypeKind.FLAT&&!Integer.valueOf(1).equals(p.get("roof_thickness")))
                throw new ParameterFault("E_ROOF_THICKNESS_UNSUPPORTED","roof_thickness",ParameterSupport.UNSUPPORTED,
                        "explicit shell requires single-layer GABLE/HIP or one-cell FLAT");
            if((int)p.get("roof_thickness")>64)throw invalid("roof_thickness","must be in 1..64");
        }
        if(authored(p,"roof_pitch_degrees")) {
            if(parameterSupport(type,"roof_pitch_degrees")==ParameterSupport.NOT_APPLICABLE||doubleEave(p))
                throw unsupported("roof_pitch_degrees",ParameterSupport.UNSUPPORTED,"no single pitch contract for specialty or derived multilayer surface");
        }
    }
    /** GEOMETRY capability, after host binding and mask/shape/pattern resolution.
     * Parameter spelling/presence does not describe the actual sampled surface. */
    public static void validateSurfaceParameters(RoofTypeKind type,Map<String,Object> p,ComponentFootprintMask footprint) {
        if(authored(p,"roof_pitch_degrees")&&(long)footprint.footprint().width()*footprint.footprint().depth()>RoofSurfaceQuery.MAX_MASK_CELLS)
            throw invalid("dimensions","resolved pitch surface exceeds mask budget");
        if(authored(p,"roof_pitch_degrees")&&(!footprint.isFullyRectangular()
                ||type==RoofTypeKind.PYRAMID&&footprint.footprint().shape()==ResolvedFootprint.FootprintShape.HEXAGON))
            throw unsupported("roof_pitch_degrees",ParameterSupport.CONDITIONAL,
                    "resolved nonrectangular roof needs bound per-face runs; outline="+classifyFromFootprint(footprint.footprint()));
        RoofCornerLift cornerLift=RoofCornerLift.parse(p);
        if(cornerLift.isActive()) {
            int hang=p.containsKey("overhang")?(int)p.get("overhang"):0;
            int w=RoofPitchGeometry.expandedSpan(footprint.footprint().width(),hang);
            int d=RoofPitchGeometry.expandedSpan(footprint.footprint().depth(),hang);
            if((long)w*d>RoofSurfaceQuery.MAX_MASK_CELLS)
                throw invalid("dimensions","resolved corner_lift surface exceeds mask budget");
            RoofSurfaceCorners corners=RoofSurfaceCorners.classify(footprint,w,d,hang);
            if(!corners.isSimpleRectangle()
                    ||(type==RoofTypeKind.PYRAMID&&footprint.footprint().shape()==ResolvedFootprint.FootprintShape.HEXAGON))
                throw unsupported("corner_lift",ParameterSupport.CONDITIONAL,
                        "corner_lift requires a simple rectangular roof domain without inner concave corners; convex="
                                +corners.convexCorners().size()+", concave="+corners.concaveCorners().size()
                                +", outline="+classifyFromFootprint(footprint.footprint()));
        }
        if("half_block".equals(p.get("roof_voxel_resolution"))
                &&(type==RoofTypeKind.HIP||type==RoofTypeKind.PYRAMID)) {
            int hang=p.containsKey("overhang")?(int)p.get("overhang"):0;
            int w=RoofPitchGeometry.expandedSpan(footprint.footprint().width(),hang);
            int d=RoofPitchGeometry.expandedSpan(footprint.footprint().depth(),hang);
            RoofSurfaceCorners corners=RoofSurfaceCorners.classify(footprint,w,d,hang);
            if(!corners.isSimpleRectangle()
                    ||(type==RoofTypeKind.PYRAMID&&footprint.footprint().shape()==ResolvedFootprint.FootprintShape.HEXAGON))
                throw unsupported("roof_voxel_resolution",ParameterSupport.CONDITIONAL,
                        "half_block resolution on HIP/PYRAMID requires a simple rectangular domain; outline="
                                +classifyFromFootprint(footprint.footprint()));
        }
    }
    public static void validateDimensions(RoofTypeKind type,Map<String,Object> p,int width,int depth,int height) {
        int hang=(int)p.getOrDefault("overhang",0);
        int w=RoofPitchGeometry.expandedSpan(width,hang),d=RoofPitchGeometry.expandedSpan(depth,hang);
        int liftCeiling=(int)Math.ceil(RoofCornerLift.parse(p).lift());
        boolean directional=type==RoofTypeKind.GABLE||type==RoofTypeKind.DOUBLE_GABLE||type==RoofTypeKind.XUANSHAN;
        boolean pitched=directional||type==RoofTypeKind.HIP||type==RoofTypeKind.XIESHAN||type==RoofTypeKind.PYRAMID;
        // A separate lower lip consumes one cell on each side and one height band.
        if(doubleEave(p) && (Math.min(w,d)<5 || height<3))
            throw invalid("dimensions","double eaves require a 5-cell expanded span and 3 height bands");
        if(pitched && (height<2||w<2||d<2|| (directional?(ridgeAlongDepth(p,width,depth)?w:d)<3:Math.min(w,d)<3)))
            throw invalid("dimensions","requested pitched form has no positive sampled eave-to-ridge run");
        if((type==RoofTypeKind.CONE||type.isDome())&&(w<2||d<2||height<2))
            throw invalid("dimensions","cone/dome cannot execute its cap; no FLAT replacement");
        if(type.isProfiledGable()&&type!=RoofTypeKind.CROSS_GABLE) {
            var directionParams=new java.util.HashMap<>(p);
            directionParams.putIfAbsent("roof_type",type.name().toLowerCase(Locale.ROOT));
            if((ridgeAlongDepth(directionParams,width,depth)?w:d)<3)
                throw invalid("dimensions","intrinsic profile has no positive sampled crest run");
        }
        if(type==RoofTypeKind.SHED&&(RoofPitchGeometry.shedAcrossWidth(w,d,p)?w:d)<2)
            throw invalid("dimensions","shed has no positive directional surface run");
        if((long)w*d>250_000L||(long)w*d*Math.max(1,height+liftCeiling)>2_000_000L)
            throw invalid("dimensions","roof exceeds existing surface/work budgets");
    }
    /** TECHNICAL_DEFAULT, only when missing. Shared with the existing binding adapter;
     * do not promote a legacy envelope before this provenance/ordering boundary. */
    public static void supplyMissingHeight(Map<String,Object> p,int height) {
        if(!p.containsKey("roof_height")&&!p.containsKey("roof_pitch_degrees")&&height>0)
            com.formacraft.common.generation.design.DesignProvenance.putWithSource(null,p,"roof_height",height,
                    com.formacraft.common.generation.design.DesignParamSource.TECHNICAL_DEFAULT);
    }
    public static Optional<CapabilityGap> parameterGap(Component roof) {
        if(roof==null||roof.dimensions()==null)return Optional.empty();
        try {
            var p=effectiveParameters(roof.params(),roof.features());var type=RoofTypeCatalog.extractExplicitType(roof,p).flatMap(RoofTypeCatalog::parseExplicit).orElse(RoofTypeKind.GABLE);
            validateParameters(type,p,roof.dimensions().width(),roof.dimensions().depth());
            int height=RoofPitchGeometry.resolveRise(type,roof.dimensions().width(),roof.dimensions().depth(),roof.dimensions().height(),p);
            var execution=new java.util.HashMap<>(p);
            supplyMissingHeight(execution,height);
            height = com.formacraft.common.generation.component.impl.RoofGenerator.normalizeStairRoofRise(
                    height,roof.dimensions().width(),roof.dimensions().depth(),type,execution,
                    ridgeAlongDepth(p,roof.dimensions().width(),roof.dimensions().depth()));
            validateDimensions(type,p,roof.dimensions().width(),roof.dimensions().depth(),height);
            return Optional.empty();
        }catch(ParameterFault e){return Optional.of(e.gap(roof));}
    }

    /**
     * Capability of a foundation type × outline pair.
     * <ul>
     *   <li>{@link FootprintCapability#NATIVE} — dedicated outline algorithm verified</li>
     *   <li>{@link FootprintCapability#MASKED} — rect algorithm + footprint mask is correct</li>
     *   <li>{@link FootprintCapability#COMPOSITE_REQUIRED} — needs multi-roof junction (02.4.2+)</li>
     *   <li>{@link FootprintCapability#UNSUPPORTED} — cannot execute correctly yet</li>
     * </ul>
     */
    public enum FootprintCapability {
        NATIVE,
        MASKED,
        COMPOSITE_REQUIRED,
        UNSUPPORTED
    }

    /**
     * Gap when type×outline is unsupported. Preserves existing L-hip / L-mansard / hex pyramid.
     * Traditional / specialty types outside the foundation set are not rejected here
     * (they keep their existing RoofGenerator paths).
     */
    public static Optional<CapabilityGap> unsupportedFootprintGap(
            RoofTypeKind type, boolean rectilinear
    ) {
        return unsupportedFootprintGap(type, rectilinear ? OutlineClass.RECT : OutlineClass.IRREGULAR);
    }

    public static Optional<CapabilityGap> unsupportedFootprintGap(
            RoofTypeKind type, OutlineClass outline
    ) {
        FootprintCapability cap = footprintCapability(type, outline);
        if (cap == FootprintCapability.UNSUPPORTED) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_FOOTPRINT_UNSUPPORTED",
                    "roof type " + type + " × outline " + outline + " is unsupported",
                    "components[].params.roof_type",
                    List.of("Use a supported outline, enable COMPOSITE roof junction, or pick another roof_type")
            ));
        }
        if (cap == FootprintCapability.COMPOSITE_REQUIRED) {
            return Optional.of(new CapabilityGap(
                    "E_ROOF_COMPOSITE_REQUIRED",
                    "roof type " + type + " × outline " + outline
                            + " requires multi-roof composition (Phase 02.4.2+)",
                    "components[].params.roof_type",
                    List.of("Split into composable roof regions or wait for junction solvers")
            ));
        }
        return Optional.empty();
    }

    public static FootprintCapability footprintCapability(RoofTypeKind type, OutlineClass outline) {
        if (type == null) return FootprintCapability.UNSUPPORTED;
        OutlineClass o = outline == null ? OutlineClass.IRREGULAR : outline;
        // Specialty / traditional types keep existing generator paths (not foundation-gated).
        if (!FOUNDATION_TYPES.contains(type)
                && type != RoofTypeKind.CONE
                && type != RoofTypeKind.DOME) {
            return FootprintCapability.NATIVE;
        }
        // Dome / cone: existing SpecialtyRoofSurfaces paths — mask when non-rect.
        if (type == RoofTypeKind.DOME || type == RoofTypeKind.CONE) {
            if (o == OutlineClass.RECT || o == OutlineClass.HEXAGON) {
                return FootprintCapability.NATIVE;
            }
            return FootprintCapability.MASKED;
        }
        // Flat consumes any mask correctly.
        if (type == RoofTypeKind.FLAT) {
            return o == OutlineClass.RECT ? FootprintCapability.NATIVE : FootprintCapability.MASKED;
        }
        if (o == OutlineClass.RECT) return FootprintCapability.NATIVE;
        // Verified native irregular executors.
        if (o == OutlineClass.L_SHAPE
                && (type == RoofTypeKind.HIP || type == RoofTypeKind.MANSARD || type == RoofTypeKind.GABLE)) {
            return FootprintCapability.NATIVE;
        }
        if (o == OutlineClass.HEXAGON
                && (type == RoofTypeKind.PYRAMID || type == RoofTypeKind.HIP)) {
            return FootprintCapability.NATIVE;
        }
        // Courtyard / U: mask clip is executable (not NATIVE ridge/valley). Keep MASKED so
        // existing atrium/CSG hosts still compile; Phase 02.4.2 owns true ring composition.
        if (o == OutlineClass.COURTYARD || o == OutlineClass.U_SHAPE) {
            return FootprintCapability.MASKED;
        }
        if (o == OutlineClass.IRREGULAR) {
            // Shed/gable + mask remains executable; complex hip/pyramid on cross-like
            // irregular needs multi-roof composition (not a disguised template).
            if (type == RoofTypeKind.SHED || type == RoofTypeKind.GABLE) {
                return FootprintCapability.MASKED;
            }
            return FootprintCapability.COMPOSITE_REQUIRED;
        }
        // Remaining L × other foundation types: mask clip is acceptable.
        if (o == OutlineClass.L_SHAPE) return FootprintCapability.MASKED;
        return FootprintCapability.UNSUPPORTED;
    }

    /** {@code cells} must be pack2 XZ keys (see {@link RoofExposedSurface} encoding). */
    public static boolean isRectilinear(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return true;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        int expect = (maxX - minX + 1) * (maxZ - minZ + 1);
        if (cells.size() != expect) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!cells.contains(MassBooleanComposition.pack2(x, z))) return false;
            }
        }
        return true;
    }

    /** Outline class for type×footprint support matrix (classification only for U/COURTYARD). */
    public enum OutlineClass {
        RECT,
        L_SHAPE,
        U_SHAPE,
        COURTYARD,
        HEXAGON,
        IRREGULAR
    }

    public static OutlineClass classifyOutline(Set<Long> pack2Cells) {
        if (pack2Cells == null || pack2Cells.isEmpty()) return OutlineClass.RECT;
        if (isRectilinear(pack2Cells)) return OutlineClass.RECT;
        if (isExactLShape(pack2Cells)) return OutlineClass.L_SHAPE;
        if (isCourtyardRing(pack2Cells)) return OutlineClass.COURTYARD;
        if (isExactUShape(pack2Cells)) return OutlineClass.U_SHAPE;
        if (isExactHexagon(pack2Cells)) return OutlineClass.HEXAGON;
        return OutlineClass.IRREGULAR;
    }

    /** Map ResolvedFootprint shape/pattern when available — avoid CSG re-guess. */
    public static OutlineClass classifyFromFootprint(ResolvedFootprint fp) {
        if (fp == null) return OutlineClass.IRREGULAR;
        if (fp.shape() == ResolvedFootprint.FootprintShape.HEXAGON) return OutlineClass.HEXAGON;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.L_SHAPE) return OutlineClass.L_SHAPE;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.COURTYARD) return OutlineClass.COURTYARD;
        if (fp.pattern() == ResolvedFootprint.PlanPattern.CROSS) return OutlineClass.IRREGULAR;
        if (fp.shape() == ResolvedFootprint.FootprintShape.RECTANGLE
                && fp.pattern() == ResolvedFootprint.PlanPattern.NONE
                && fp.explicitLocalMask() == null) {
            return OutlineClass.RECT;
        }
        if (fp.explicitLocalMask() != null) {
            return classifyOutline(fp.explicitLocalMask());
        }
        return OutlineClass.IRREGULAR;
    }

    /**
     * Exact L: AABB minus exactly one corner rectangle that shares two outer edges.
     * Courtyard / U / cross fail this test.
     */
    static boolean isExactLShape(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        long aabbArea = (long) w * d;
        if (aabbArea > 1_000_000L) return false;
        int missing = (int) aabbArea - cells.size();
        if (missing <= 0 || missing >= aabbArea / 2) return false;
        // Try each corner cut size (cw × cd) that equals missing count and leaves an L.
        int matches = 0;
        for (int cw = 1; cw < w; cw++) {
            if (missing % cw != 0) continue;
            int cd = missing / cw;
            if (cd <= 0 || cd >= d) continue;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, true, true)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, true, false)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, false, true)) matches++;
            if (isCornerCut(cells, minX, maxX, minZ, maxZ, cw, cd, false, false)) matches++;
            if (matches > 1) return false;
        }
        return matches == 1;
    }

    private static boolean isCornerCut(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ,
            int cw, int cd, boolean west, boolean north
    ) {
        int x0 = west ? minX : maxX - cw + 1;
        int z0 = north ? minZ : maxZ - cd + 1;
        // Cut rectangle must be empty; remainder must equal cells.
        for (int x = x0; x < x0 + cw; x++) {
            for (int z = z0; z < z0 + cd; z++) {
                if (cells.contains(MassBooleanComposition.pack2(x, z))) return false;
            }
        }
        int expect = (maxX - minX + 1) * (maxZ - minZ + 1) - cw * cd;
        if (cells.size() != expect) return false;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean inCut = x >= x0 && x < x0 + cw && z >= z0 && z < z0 + cd;
                boolean present = cells.contains(MassBooleanComposition.pack2(x, z));
                if (inCut == present) return false;
            }
        }
        return true;
    }

    /**
     * True courtyard: AABB contains at least one enclosed interior void unreachable
     * by exterior flood-fill. U-notches and crosses fail (open to outside).
     */
    static boolean isCourtyardRing(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null) return false;
        int w = b[1] - b[0] + 1;
        int d = b[3] - b[2] + 1;
        if (w < 3 || d < 3) return false;
        if (isExactLShape(cells)) return false;
        Set<Long> holes = RoofExposedSurface.enclosedInteriorHoles(cells);
        return !holes.isEmpty();
    }

    /** Edge-mid notch (U): missing cells touch exactly one outer edge, not a corner rectangle. */
    static boolean isExactUShape(Set<Long> cells) {
        if (isExactLShape(cells) || isCourtyardRing(cells)) return false;
        int[] b = aabb(cells);
        if (b == null) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        long aabbArea = (long) w * d;
        if (aabbArea > 1_000_000L) return false;
        int missing = (int) aabbArea - cells.size();
        if (missing <= 0 || missing >= aabbArea / 2) return false;
        // Four edge notches: north/south/west/east mid bands.
        return isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 0)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 1)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 2)
                || isEdgeNotch(cells, minX, maxX, minZ, maxZ, missing, 3);
    }

    /** edge: 0=N 1=S 2=W 3=E */
    private static boolean isEdgeNotch(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ, int missing, int edge
    ) {
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        for (int span = 1; span < (edge < 2 ? w : d); span++) {
            if (missing % span != 0) continue;
            int depth = missing / span;
            if (depth <= 0 || depth >= (edge < 2 ? d : w)) continue;
            int startMax = (edge < 2 ? w : d) - span;
            for (int start = 1; start <= startMax - 1; start++) { // not flush to both corners → U
                if (matchesEdgeNotch(cells, minX, maxX, minZ, maxZ, edge, start, span, depth)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesEdgeNotch(
            Set<Long> cells, int minX, int maxX, int minZ, int maxZ,
            int edge, int start, int span, int depth
    ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean inNotch = switch (edge) {
                    case 0 -> z >= minZ && z < minZ + depth
                            && x >= minX + start && x < minX + start + span;
                    case 1 -> z <= maxZ && z > maxZ - depth
                            && x >= minX + start && x < minX + start + span;
                    case 2 -> x >= minX && x < minX + depth
                            && z >= minZ + start && z < minZ + start + span;
                    default -> x <= maxX && x > maxX - depth
                            && z >= minZ + start && z < minZ + start + span;
                };
                boolean present = cells.contains(MassBooleanComposition.pack2(x, z));
                if (inNotch == present) return false;
            }
        }
        return true;
    }

    /** Exact flat-top hex fill of AABB via {@link ResolvedFootprint#isInsideHexagon}. */
    static boolean isExactHexagon(Set<Long> cells) {
        int[] b = aabb(cells);
        if (b == null || cells.size() < 7) return false;
        int minX = b[0], maxX = b[1], minZ = b[2], maxZ = b[3];
        int w = maxX - minX + 1;
        int d = maxZ - minZ + 1;
        if (Math.abs(w - d) > 1) return false;
        int expect = 0;
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean inside = ResolvedFootprint.isInsideHexagon(x, z, w, d, 0);
                boolean present = cells.contains(MassBooleanComposition.pack2(minX + x, minZ + z));
                if (inside != present) return false;
                if (inside) expect++;
            }
        }
        return expect == cells.size() && expect > 0;
    }

    private static int[] aabb(Set<Long> cells) {
        if (cells == null || cells.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cells) {
            int x = MassBooleanComposition.unpackX(k);
            int z = MassBooleanComposition.unpackZ(k);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static boolean resolveRidgeAlongDepth(Map<String, Object> params, int width, int depth) {
        return ridgeAlongDepth(params,width,depth);
    }
}
