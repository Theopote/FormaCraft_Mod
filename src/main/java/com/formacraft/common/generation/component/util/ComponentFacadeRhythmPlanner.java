package com.formacraft.common.generation.component.util;

import com.formacraft.common.alignment.BayGridRhythmPlanner;
import com.formacraft.common.alignment.BayGridResolver;
import com.formacraft.common.compiler.semantic.SemanticComponent;
import com.formacraft.common.facade.rhythm.RepeatingPattern;
import com.formacraft.common.facade.rhythm.RepeatingPatternParser;
import com.formacraft.common.facade.rhythm.RepeatingPatternTiler;
import com.formacraft.common.genome.BuildingGenome;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.mass.derived.FacadeRhythmProfile;
import com.formacraft.common.mass.rhythm.FacadeRhythmPreset;
import com.formacraft.common.mass.rhythm.FacadeRhythmPresetLibrary;

import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 主路径（components[]）立面节奏规划器。
 * <p>
 * 从 rhythm_preset / facade_profile / genome 解析预设，在立面上计算确定性窗位、柱位，
 * 替代 {@code axis % spacing} 的取模开窗，避免窗落在柱位或不对称。
 */
public final class ComponentFacadeRhythmPlanner {

    public static final String PRESET_CLASSICAL_PILASTER_BAY = "CLASSICAL_PILASTER_BAY";

    private ComponentFacadeRhythmPlanner() {}

    public record RhythmPlan(
            int axisMax,
            BitSet windowAxes,
            BitSet pilasterAxes,
            BitSet entranceBayWindowAxes,
            String presetId
    ) {
        public boolean active() {
            return presetId != null && !presetId.isBlank() && windowAxes != null && !windowAxes.isEmpty();
        }

        public boolean isWindowAxis(int axis) {
            return windowAxes != null && axis >= 0 && axis < axisMax && windowAxes.get(axis);
        }

        public boolean isPilasterAxis(int axis) {
            return pilasterAxes != null && axis >= 0 && axis < axisMax && pilasterAxes.get(axis);
        }

        public boolean isEntranceBayAxis(int axis) {
            return entranceBayWindowAxes != null && axis >= 0 && axis < axisMax && entranceBayWindowAxes.get(axis);
        }

        public boolean hasRhythmPilasters() {
            return pilasterAxes != null && !pilasterAxes.isEmpty();
        }

        /** True when at least one window axis lies outside the entrance bay (side bays). */
        public boolean hasNonEntranceWindowAxes() {
            if (windowAxes == null || windowAxes.isEmpty()) {
                return false;
            }
            if (entranceBayWindowAxes == null || entranceBayWindowAxes.isEmpty()) {
                return true;
            }
            for (int i = windowAxes.nextSetBit(0); i >= 0; i = windowAxes.nextSetBit(i + 1)) {
                if (!entranceBayWindowAxes.get(i)) {
                    return true;
                }
            }
            return false;
        }

        public static RhythmPlan inactive(int axisMax) {
            return new RhythmPlan(axisMax, null, null, null, null);
        }
    }

    public static RhythmPlan resolve(SemanticComponent semantic, Map<String, Object> params, int axisMax) {
        if (axisMax <= 2) {
            return RhythmPlan.inactive(axisMax);
        }

        if (params != null) {
            BayGridResolver.ResolvedAxisGrid bayGrid = BayGridRhythmPlanner.pickGrid(params, axisMax);
            if (bayGrid != null && !bayGrid.bays().isEmpty()) {
                RepeatingPattern pattern = RepeatingPatternParser.parse(params);
                if (pattern == null) {
                    String presetId = resolvePresetId(semantic, params);
                    pattern = RepeatingPattern.fromPresetId(presetId);
                }
                return BayGridRhythmPlanner.toRhythmPlan(bayGrid, axisMax, pattern);
            }
        }

        RepeatingPattern explicit = RepeatingPatternParser.parse(params);
        if (explicit != null) {
            return fromRepeatingPattern(explicit, axisMax, "REPEATING_PATTERN");
        }

        String presetId = resolvePresetId(semantic, params);
        if (presetId != null && !presetId.isBlank()) {
            RepeatingPattern fromPreset = RepeatingPattern.fromPresetId(presetId);
            if (fromPreset != null) {
                if (PRESET_CLASSICAL_PILASTER_BAY.equals(presetId) && axisMax >= 5) {
                    var axes = classicalAxes(axisMax);
                    return new RhythmPlan(axisMax, axes.windowAxes(), axes.pilasterAxes(),
                            axes.entranceBayWindowAxes(), presetId);
                }
                return fromRepeatingPattern(fromPreset, axisMax, presetId);
            }
        }

        if (presetId == null || presetId.isBlank()) {
            return RhythmPlan.inactive(axisMax);
        }
        FacadeRhythmPresetLibrary.initialize();
        FacadeRhythmPreset preset = FacadeRhythmPresetLibrary.getPreset(presetId);
        int spacing = preset != null && preset.profile() != null ? preset.profile().spacing : 3;
        boolean bilateral = isBilateral(semantic, preset);
        BitSet windows = computeWindowAxes(presetId, axisMax, spacing, bilateral);
        if (windows.isEmpty()) {
            return RhythmPlan.inactive(axisMax);
        }
        BitSet pilasters = computePilasterAxes(presetId, axisMax, windows);
        BitSet entranceBay = computeEntranceBayWindowAxes(presetId, axisMax);
        return new RhythmPlan(axisMax, windows, pilasters, entranceBay, presetId);
    }

    public static RhythmPlan fromRepeatingPattern(RepeatingPattern pattern, int axisMax) {
        return fromRepeatingPattern(pattern, axisMax, "REPEATING_PATTERN");
    }

    public static RhythmPlan fromRepeatingPattern(RepeatingPattern pattern, int axisMax, String presetId) {
        if (pattern == null || !pattern.isValid() || axisMax <= 2) {
            return RhythmPlan.inactive(axisMax);
        }
        RepeatingPatternTiler.TiledAxes tiled = RepeatingPatternTiler.tile(pattern, axisMax);
        if (tiled.windowAxes().isEmpty()) {
            return RhythmPlan.inactive(axisMax);
        }
        return new RhythmPlan(
                axisMax,
                tiled.windowAxes(),
                tiled.pilasterAxes(),
                tiled.entranceBayWindowAxes(),
                presetId
        );
    }

    static BitSet computeWindowAxes(String presetId, int axisMax, int spacing, boolean bilateral) {
        if (presetId == null || axisMax <= 2) {
            return new BitSet();
        }
        String id = presetId.trim().toUpperCase(Locale.ROOT);
        return switch (id) {
            case PRESET_CLASSICAL_PILASTER_BAY -> computeClassicalPilasterBayAxes(axisMax);
            case "PALACE_HIERARCHICAL", "TEMPLE_AXIAL" ->
                    bilateral ? computeRegularBilateralAxes(axisMax, Math.max(3, spacing)) : computeRegularAxes(axisMax, Math.max(3, spacing));
            case "RESIDENTIAL_GROUPED" -> computeRegularBilateralAxes(axisMax, Math.max(4, spacing));
            case "INDUSTRIAL_GRID" -> computeEdgeAlignedAxes(axisMax, Math.max(2, spacing));
            case "RESIDENTIAL_REGULAR" -> computeRegularAxes(axisMax, Math.max(2, spacing));
            default -> computeRegularBilateralAxes(axisMax, Math.max(2, spacing));
        };
    }

    // Adapt only the automatic preset. Explicit patterns retain their authored unit widths.
    private static RepeatingPatternTiler.TiledAxes classicalAxes(int width) {
        var axes = RepeatingPatternTiler.tile(RepeatingPattern.classicalPilasterBay(), width | 1);
        if ((width & 1) != 0) return axes;
        // Remove the middle cell of the three-wide central opening on all three masks.
        return new RepeatingPatternTiler.TiledAxes(width, omitCenter(axes.windowAxes(), width),
                omitCenter(axes.pilasterAxes(), width), omitCenter(axes.entranceBayWindowAxes(), width));
    }

    private static BitSet omitCenter(BitSet source, int width) {
        int center = width / 2;
        BitSet result = source.get(0, center);
        for (int i = source.nextSetBit(center + 1); i >= 0; i = source.nextSetBit(i + 1)) {
            result.set(i - 1);
        }
        return result;
    }

    static BitSet computeClassicalPilasterBayAxes(int axisMax) {
        return axisMax <= 4 ? new BitSet() : classicalAxes(axisMax).windowAxes();
    }

    static BitSet computeClassicalPilasterAxes(int axisMax) {
        if (axisMax > 4) return classicalAxes(axisMax).pilasterAxes();
        BitSet corners = new BitSet();
        if (axisMax > 2) {
            corners.set(0);
            corners.set(axisMax - 1);
        }
        return corners;
    }

    static BitSet computeClassicalEntranceBayWindowAxes(int axisMax) {
        return axisMax <= 4 ? new BitSet() : classicalAxes(axisMax).entranceBayWindowAxes();
    }

    static BitSet computePilasterAxes(String presetId, int axisMax, BitSet windowAxes) {
        if (presetId == null || axisMax <= 2) {
            return new BitSet();
        }
        String id = presetId.trim().toUpperCase(Locale.ROOT);
        if (PRESET_CLASSICAL_PILASTER_BAY.equals(id)) {
            return computeClassicalPilasterAxes(axisMax);
        }
        return new BitSet();
    }

    static BitSet computeEntranceBayWindowAxes(String presetId, int axisMax) {
        if (presetId == null || axisMax <= 4) {
            return new BitSet();
        }
        String id = presetId.trim().toUpperCase(Locale.ROOT);
        if (PRESET_CLASSICAL_PILASTER_BAY.equals(id)) {
            return computeClassicalEntranceBayWindowAxes(axisMax);
        }
        return new BitSet();
    }

    /** Even spans have a half-cell center. Keep the nearest symmetric pair one pitch apart
     * (one cell less for even pitch), then repeat at the requested pitch on either side. */
    public static boolean isBilateralAxis(int axis, int span, int spacing) {
        if (spacing <= 0 || axis <= 0 || axis >= span - 1) return false;
        int distance = Math.max(axis, span - 1 - axis) - span / 2;
        int first = span % 2 == 0 ? Math.min((spacing - 1) / 2, span / 2 - 2) : 0;
        return distance >= first && (distance - first) % spacing == 0;
    }

    static BitSet computeRegularBilateralAxes(int axisMax, int spacing) {
        BitSet axes = new BitSet();
        for (int i = 1; i < axisMax - 1; i++) {
            if (isBilateralAxis(i, axisMax, spacing)) axes.set(i);
        }
        return axes;
    }

    static BitSet computeRegularAxes(int axisMax, int spacing) {
        BitSet axes = new BitSet();
        if (axisMax <= 2 || spacing <= 0) {
            return axes;
        }
        for (int axis = 1; axis < axisMax - 1; axis += spacing) {
            axes.set(axis);
        }
        return axes;
    }

    static BitSet computeEdgeAlignedAxes(int axisMax, int spacing) {
        BitSet axes = new BitSet();
        if (axisMax <= 2 || spacing <= 0) {
            return axes;
        }
        for (int axis = 1; axis < axisMax - 1; axis += spacing) {
            axes.set(axis);
        }
        return axes;
    }

    /** Check style hints before a caller inserts a fallback repeating pattern. */
    public static boolean hasPresetHint(Map<String, Object> params) {
        String id = resolvePresetId(null, params);
        return id != null && !id.isBlank();
    }

    static String resolvePresetId(SemanticComponent semantic, Map<String, Object> params) {
        String explicit = getParamString(params, "rhythm_preset", "rhythmPreset", "facade_rhythm_preset");
        if (explicit != null && !explicit.isBlank()) {
            return normalizePresetAlias(explicit);
        }
        String rhythm = getParamString(params, "rhythm");
        if ("vertical_bay".equalsIgnoreCase(rhythm) || "pilaster_bay".equalsIgnoreCase(rhythm)) {
            return PRESET_CLASSICAL_PILASTER_BAY;
        }
        String facadeProfile = getParamString(params, "facade_profile", "facadeProfile", "facade");
        if (facadeProfile != null) {
            String fp = facadeProfile.toLowerCase(Locale.ROOT);
            if (fp.contains("pilaster") || fp.contains("colonnade") || fp.contains("classical")) {
                return PRESET_CLASSICAL_PILASTER_BAY;
            }
            if (fp.contains("mullion") || fp.contains("module_grid") || fp.contains("curtain")) {
                return "INDUSTRIAL_GRID";
            }
        }
        Component c = semantic != null ? semantic.source() : null;
        if (c != null && c.features() != null) {
            for (String feature : c.features()) {
                if (feature == null) {
                    continue;
                }
                String lower = feature.toLowerCase(Locale.ROOT);
                if (lower.contains("facade_rhythm") || lower.contains("pilaster")) {
                    return PRESET_CLASSICAL_PILASTER_BAY;
                }
            }
        }
        BuildingGenome genome = semantic != null ? semantic.genome() : null;
        if (genome != null) {
            if (genome.symmetry != null) {
                String sym = genome.symmetry.type != null ? genome.symmetry.type.toLowerCase(Locale.ROOT) : "";
                if (sym.contains("bilateral") || Boolean.TRUE.equals(genome.symmetry.mirror)) {
                    String formRhythm = genome.form != null ? genome.form.rhythm : null;
                    if ("segmented".equalsIgnoreCase(formRhythm)) {
                        return "RESIDENTIAL_GROUPED";
                    }
                    if ("irregular".equalsIgnoreCase(formRhythm)) {
                        return null;
                    }
                }
            }
            if (genome.form != null && "vertical".equalsIgnoreCase(genome.form.repetition)) {
                // Japanese / shoji facades must not inherit classical pilaster bays from vertical repetition.
                if (!looksNonClassicalFacade(c, params)) {
                    return PRESET_CLASSICAL_PILASTER_BAY;
                }
            }
        }
        return null;
    }

    private static boolean looksNonClassicalFacade(Component c, Map<String, Object> params) {
        String blob = "";
        if (params != null) {
            for (String key : List.of("window_style", "windowStyle", "facade_profile", "facadeProfile")) {
                Object v = params.get(key);
                if (v != null) blob += " " + v;
            }
        }
        if (c != null && c.features() != null) {
            for (String f : c.features()) {
                if (f != null) blob += " " + f;
            }
        }
        String lower = blob.toLowerCase(Locale.ROOT);
        return lower.contains("shoji") || lower.contains("障子") || lower.contains("japanese")
                || lower.contains("和風") || lower.contains("日式") || lower.contains("格子")
                || lower.contains("lattice") || lower.contains("mullion_grid") || lower.contains("curtain");
    }

    private static boolean isBilateral(SemanticComponent semantic, FacadeRhythmPreset preset) {
        if (preset != null && preset.profile() != null) {
            FacadeRhythmProfile.SymmetryMode mode = preset.profile().symmetry;
            if (mode == FacadeRhythmProfile.SymmetryMode.BILATERAL) {
                return true;
            }
        }
        BuildingGenome genome = semantic != null ? semantic.genome() : null;
        if (genome == null || genome.symmetry == null) {
            return true;
        }
        String sym = genome.symmetry.type != null ? genome.symmetry.type.toLowerCase(Locale.ROOT) : "";
        return sym.contains("bilateral") || sym.contains("mirror") || Boolean.TRUE.equals(genome.symmetry.mirror);
    }

    private static String normalizePresetAlias(String raw) {
        String v = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if ("VERTICAL_BAY".equals(v) || "PILASTER_BAY".equals(v) || "CLASSICAL_BAY".equals(v)) {
            return PRESET_CLASSICAL_PILASTER_BAY;
        }
        return v;
    }

    private static String getParamString(Map<String, Object> params, String... keys) {
        if (params == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            Object v = params.get(key);
            if (v == null) {
                continue;
            }
            String s = String.valueOf(v).trim();
            if (!s.isEmpty()) {
                return s;
            }
        }
        return null;
    }
}
