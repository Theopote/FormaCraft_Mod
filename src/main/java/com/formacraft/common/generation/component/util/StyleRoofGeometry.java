package com.formacraft.common.generation.component.util;

import com.formacraft.common.compiler.semantic.SemanticComponent;
import java.util.Locale;

/** Roof cross sections, independent of palette. Authored height and pitch remain authoritative. */
public final class StyleRoofGeometry {
    private StyleRoofGeometry() {}
    private static final ThreadLocal<RoofProfile> ACTIVE = new ThreadLocal<>();
    public static final class Scope implements AutoCloseable {
        private final RoofProfile previous=ACTIVE.get();
        private Scope(RoofProfile profile){if(profile==null)ACTIVE.remove();else ACTIVE.set(profile);}
        @Override public void close(){if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}
    }
    /** Execution-scoped parsed cache, restored on nested calls and every failure. */
    public static Scope openProfile(SemanticComponent semantic) {
        return new Scope(RoofProfile.parse(RoofGeometryContract.parameters(semantic.source().params())));
    }

    private static String identity(SemanticComponent semantic) {
        String style = semantic.styleProfile();
        if (style == null || style.isBlank() || "DEFAULT".equalsIgnoreCase(style)) {
            style = String.valueOf(semantic.source().features());
            if (semantic.genome() != null && semantic.genome().culturalStyle != null) {
                var culture = semantic.genome().culturalStyle;
                style += " " + culture.region + " " + culture.keywords;
            }
        }
        return style.toLowerCase(Locale.ROOT);
    }

    public static double profile(SemanticComponent semantic, double progress) {
        double t = Math.clamp(progress, 0.0, 1.0);
        var params = semantic.source().params();
        RoofProfile parsed=ACTIVE.get();
        if(parsed!=null)return parsed.evaluate(t);
        Object authored = params == null ? null : params.getOrDefault("roof_slope_profile", params.get("roofSlopeProfile"));
        if(authored!=null&&(authored.toString().trim().equalsIgnoreCase("power")||authored.toString().trim().equalsIgnoreCase("piecewise_linear")))
            return RoofProfile.parse(RoofGeometryContract.parameters(params)).evaluate(t);
        if (authored != null) return switch (authored.toString().trim().toLowerCase(Locale.ROOT)) {
            case "linear", "none", "japanese", "日式", "hui", "徽" -> t;
            case "curved", "chinese", "中式" -> Math.pow(t,1.7);
            case "thai", "泰式" -> Math.pow(t,2.1);
            case "gothic", "哥特" -> Math.pow(t,.72);
            default -> throw new IllegalArgumentException("E_ROOF_GEOMETRY_INVALID: unsupported roof_slope_profile="+authored);
        };
        String style = authored == null ? identity(semantic) : authored.toString().toLowerCase(Locale.ROOT);
        if (style.contains("linear") || style.equals("none")) return t;
        // Keep the same eave and ridge elevations; vary how quickly the slope rises.
        if (style.contains("thai") || style.contains("泰式")) return Math.pow(t, 2.1);
        if (style.contains("japanese") || style.contains("日式")) return t;
        if (style.contains("hui") || style.contains("徽")) return Math.pow(t, 1.0);
        if (style.contains("chinese") || style.contains("中式") || style.contains("curved")) return Math.pow(t, 1.7);
        if (style.contains("gothic") || style.contains("哥特")) return Math.pow(t, .72);
        return t;
    }

    /** Only used for inferred roofs whose rise was not authored. */
    public static int defaultRise(String identity, int width, int depth, int fallback) {
        String s = identity == null ? "" : identity.toLowerCase(Locale.ROOT);
        double ratio = s.contains("gothic") ? .75 : s.contains("thai") ? .6
                : s.contains("japanese") ? .28 : s.contains("modern") ? .15 : 0;
        return ratio == 0 ? fallback : Math.max(2, Math.min(24, (int) Math.round(Math.min(width, depth) * ratio)));
    }
}
