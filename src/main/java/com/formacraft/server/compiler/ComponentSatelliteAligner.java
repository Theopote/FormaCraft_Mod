package com.formacraft.server.compiler;

import com.formacraft.FormacraftMod;
import com.formacraft.common.generation.component.util.ComponentFootprintUtil;
import com.formacraft.common.generation.component.util.ComponentParamParsers;
import com.formacraft.common.llm.dto.Component;
import com.formacraft.common.llm.dto.Dimensions;
import com.formacraft.common.llm.dto.GlobalConstraints;
import com.formacraft.common.llm.dto.LlmPlan;
import com.formacraft.common.llm.dto.Slot;
import com.formacraft.common.llm.dto.Vec3i;
import com.formacraft.common.proportion.CrownGrammarResolver;
import com.formacraft.common.proportion.OpeningGrammarResolver;
import com.formacraft.common.style.StyleIntentResolver;
import com.formacraft.server.assembly.AssemblyCompileDiagnostics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Satellite-to-MASS realignment for roofs, facades, entrances, foundations, and crowns.
 * <p>
 * Extracted from {@link ComponentPlanCompiler} (PR1). Factory helpers ({@code make*}) remain on the
 * compiler until the inference extract (PR2); this class calls them as package-private bridges.
 */
final class ComponentSatelliteAligner {
    private ComponentSatelliteAligner() {}

    /**
     * LLM 常把 ROOF/FACADE/ENTRANCE 的 relative_position 写成与 MASS 相同的中心坐标；
     * 这些附属组件生成器按 min_corner 解释坐标。在此统一贴回 {@link ComponentPlanCompiler#resolveMassOrigin(Component)}。
     * <p>assembly-primary slot 无 MASS 锚点，跳过以免误对齐。</p>
     */
    static void realignSatellitesToMass(
            List<Component> components,
            LlmPlan plan,
            Map<String, Slot> slotMap,
            Set<String> assemblyPrimarySlots
    ) {
        if (components == null || components.isEmpty()) {
            return;
        }

        Map<String, Component> massBySlot = new HashMap<>();
        for (Component c : components) {
            if (c == null) {
                continue;
            }
            if (assemblyPrimarySlots != null && assemblyPrimarySlots.contains(ComponentPlanTypes.slotKey(c))) {
                continue;
            }
            if (isSatelliteHostMass(c)
                    && !com.formacraft.common.generation.component.util.MassComponentKinds.isPlate(c)) {
                massBySlot.putIfAbsent(ComponentPlanTypes.slotKey(c), c);
            }
        }
        if (massBySlot.isEmpty()) {
            realignEntrancePaving(components, plan, slotMap, assemblyPrimarySlots);
            return;
        }

        int realigned = 0;
        // Resolve roof frames before their attached details without reordering the plan itself.
        List<Integer> alignmentOrder = new ArrayList<>();
        for (int i = 0; i < components.size(); i++) alignmentOrder.add(i);
        alignmentOrder.sort(java.util.Comparator.comparingInt(i -> components.get(i) != null
                && ("CHIMNEY".equals(ComponentPlanTypes.normalizeType(components.get(i).componentType()))
                    || isDormer(components.get(i))) ? 1 : 0));
        for (int i : alignmentOrder) {
            Component c = components.get(i);
            if (c == null) {
                continue;
            }
            String slotKey = ComponentPlanTypes.slotKey(c);
            if (assemblyPrimarySlots != null && assemblyPrimarySlots.contains(slotKey)) {
                continue;
            }
            String type = ComponentPlanTypes.normalizeType(c.componentType());
            // Courtyards, channels, corridors, site masses, etc. must not pick up a slot MASS host.
            if (!isSatelliteAlignmentCandidate(type) && !isDormer(c)
                    && !ComponentPlanTypes.isMassType(type) && !"TOWER".equals(type)) {
                continue;
            }
            // Small roof-top masses (palace gold finials) skip the satellite path unless centered here.
            if (ComponentPlanTypes.isMassType(type) || "TOWER".equals(type) || isDormer(c)) {
                if (isDormer(c)) {
                    Component roof = explicitDormerRoof(c, components, slotKey);
                    if (roof != null) {
                        Component bounded = boundDormerToRoof(c, roof);
                        if (bounded != c) {
                            components.set(i, bounded);
                            realigned++;
                        }
                    }
                    // Dormers are separate openings, never a shared central roof ornament.
                    continue;
                }
                Component ornamentHost = resolveRoofOrnamentHost(c, components, slotKey);
                if (ornamentHost != null) {
                    Component centered = alignHostedDetail(c, ornamentHost);
                    if (centered != null && centered != c) {
                        components.set(i, centered);
                        realigned++;
                    }
                }
                continue;
            }
            if (ComponentSatelliteInference.isResolvedPartRoof(c, components, plan)) {
                continue;
            }
            String hostId = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
            // Decks / plazas / channels without authored host stay independent — slot ≠ ownership.
            if (isAuthoredHostOnlyDeck(type) && hostId == null) {
                continue;
            }
            Component mass = massBySlot.get(slotKey);
            if (hostId != null) {
                mass = null;
                for (Component candidate : components) {
                    if (!(isSatelliteHostMass(candidate)
                            || ("CHIMNEY".equals(type) && ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(candidate.componentType()))))
                            || candidate.params() == null
                            || !hostId.equals(candidate.params().get("component_id"))) continue;
                    // Explicit ownership cannot equate different real slot coordinate frames.
                    if (ComponentPlanTypes.slotKey(candidate).equals(slotKey)
                            || (slotMap != null && !slotMap.containsKey(candidate.slotId())
                                && !slotMap.containsKey(c.slotId()))) {
                        mass = candidate;
                        break;
                    }
                }
            }
            if (mass == null) {
                continue;
            }
            // Several unassigned masses share a slot. Prefer a uniquely nearest body for
            // facades/roofs. Foundations/bases without host_id require exactly one MASS_MAIN
            // in the slot — never the first of many.
            if (hostId == null && c.relativePosition() != null) {
                if ("FOUNDATION".equals(type) || "BASE".equals(type)) {
                    Component onlyMain = soleMassMainInSlot(components, slotKey);
                    if (onlyMain == null) {
                        continue;
                    }
                    mass = onlyMain;
                } else {
                    Component nearest = uniqueNearestMassHost(c, components, slotKey);
                    if (nearest != null) {
                        mass = nearest;
                    } else {
                        int hosts = 0;
                        Component only = null;
                        for (Component candidate : components) {
                            if (!isSatelliteHostMass(candidate)
                                    || !ComponentPlanTypes.slotKey(candidate).equals(slotKey)
                                    || com.formacraft.common.generation.component.util.MassComponentKinds.isPlate(candidate)) {
                                continue;
                            }
                            hosts++;
                            only = candidate;
                            if (hosts > 1) break;
                        }
                        if (hosts == 1) mass = only;
                        else continue;
                    }
                }
            }

            GlobalConstraints.Facing facing = resolveSlotFacing(plan, slotMap, c.slotId());
            Component aligned = switch (type) {
                case "FACADE_WINDOWS" -> alignFacadeToMass(c, mass, plan, facing);
                case "ENTRANCE" -> ExteriorStairEndpointRepair.preservesAuthoredDoor(c,mass,components)
                        ? ExteriorStairEndpointRepair.preserveDoor(c) : alignEntranceToMass(c, mass, plan, facing);
                case "CROWN", "CUPOLA", "DOME" -> alignCrownToMass(c, mass, plan, components);
                case "FOUNDATION", "TERRACE", "BASE" -> alignFoundationToMass(c, mass);
                case "PAVING" -> hostId != null && ComponentFootprintUtil.isVisiblePlinth(c)
                        ? alignFoundationToMass(c, mass) : c;
                case "CHIMNEY" -> ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(mass.componentType()))
                        ? alignChimneyToRoof(c, mass) : alignHostedDetail(c, mass);
                case "DECOR_DETAIL", "DECOR", "ORNAMENT", "SIGNAGE" -> alignHostedDetail(c, mass);
                default -> ComponentPlanTypes.isRoofType(type) ? alignRoofToMass(c, mass, plan) : c;
            };
            if (AssemblyCompileDiagnostics.hasGap()) {
                return;
            }
            // Only geometry satellites get host/building stamps — never COURTYARD / site channels / etc.
            if (aligned != null
                    && shouldInjectSatelliteHostBinding(type, hostId)
                    && mass.params() != null
                    && mass.params().get("component_id") != null) {
                var params = new HashMap<String, Object>();
                if (aligned.params() != null) params.putAll(aligned.params());
                // Collapse any leftover camelCase alias after injection.
                params.remove("hostId");
                Object massComponentId = mass.params().get("component_id");
                if (hostId != null) {
                    params.putIfAbsent("host_id", massComponentId);
                } else {
                    // Geometric slot align without authored host — mark as compiler-inferred.
                    params.putIfAbsent("host_id", massComponentId);
                    params.putIfAbsent("compiler_inferred_host_id", massComponentId);
                }
                params.putIfAbsent("building_id", mass.params().getOrDefault("building_id", mass.params().get("component_id")));
                if (Set.of("ENTRANCE", "FACADE_WINDOWS", "ROOF", "ROOF_STRUCTURE").contains(type) && ComponentPlanTypes.hasComponentRequest(aligned.features())) {
                    params.put("resolved_host_attachment", true);
                }
                if (com.formacraft.common.style.ExplicitDesignPolicy.noComplexDecor(plan, mass.params())) params.put("no_complex_decor", true);
                aligned = new Component(aligned.componentType(), aligned.slotId(), aligned.relativePosition(),
                        aligned.dimensions(), aligned.features(), params);
            }
            if (aligned != null && aligned != c) {
                components.set(i, aligned);
                realigned++;
            }
        }
        realigned += EntranceApproachAlignment.apply(components, plan, slotMap, assemblyPrimarySlots);
        if (realigned > 0) {
            FormacraftMod.LOGGER.info("ComponentPlanCompiler: realigned {} satellite component(s) to MASS min_corner", realigned);
        }
    }

    /** Exactly one MASS_MAIN in the slot, otherwise null. */
    private static Component soleMassMainInSlot(List<Component> components, String slotKey) {
        Component only = null;
        for (Component candidate : components) {
            if (candidate == null) continue;
            if (!"MASS_MAIN".equals(ComponentPlanTypes.normalizeType(candidate.componentType()))) continue;
            if (!ComponentPlanTypes.slotKey(candidate).equals(slotKey)) continue;
            if (only != null) return null;
            only = candidate;
        }
        return only;
    }

    /**
     * Nearest MASS_MAIN in the same slot, only when the distance is unique.
     * Ties / no candidates → null (caller must not guess the first mass).
     */
    private static Component uniqueNearestMassHost(Component satellite, List<Component> components, String slotKey) {
        if (satellite == null || satellite.relativePosition() == null || components == null) return null;
        Component best = null;
        double nearest = Double.POSITIVE_INFINITY;
        boolean tie = false;
        for (Component candidate : components) {
            if (!"MASS_MAIN".equals(ComponentPlanTypes.normalizeType(candidate.componentType()))
                    || !ComponentPlanTypes.slotKey(candidate).equals(slotKey)) continue;
            Vec3i origin = ComponentPlanCompiler.resolveMassOrigin(candidate);
            if (origin == null || candidate.dimensions() == null) continue;
            double cx = origin.x() + (candidate.dimensions().width() - 1) / 2.0;
            double cz = origin.z() + (candidate.dimensions().depth() - 1) / 2.0;
            double x = satellite.relativePosition().x(), z = satellite.relativePosition().z();
            if (ComponentFootprintUtil.isCornerAnchor(satellite.params()) && satellite.dimensions() != null) {
                x += (satellite.dimensions().width() - 1) / 2.0;
                z += (satellite.dimensions().depth() - 1) / 2.0;
            }
            double distance = (cx - x) * (cx - x) + (cz - z) * (cz - z);
            if (distance < nearest - 1e-9) {
                nearest = distance;
                best = candidate;
                tie = false;
            } else if (Math.abs(distance - nearest) <= 1e-9) {
                tie = true;
            }
        }
        return tie ? null : best;
    }

    /** Hosts that may own roofs / doors / foundations — includes GATE and MASS_ANCILLARY. */
    private static boolean isSatelliteHostMass(Component c) {
        if (c == null || c.componentType() == null) return false;
        String type = ComponentPlanTypes.normalizeType(c.componentType());
        if (type == null) {
            type = c.componentType().trim().toUpperCase(Locale.ROOT);
        }
        return ComponentPlanTypes.isMassType(type)
                || "TOWER".equals(type)
                || "MASS_ANCILLARY".equals(type)
                || "GATE".equals(type)
                || "GATE_STRUCTURE".equals(type)
                || "HALL".equals(type)
                || "STRUCTURE".equals(type);
    }

    static GlobalConstraints.Facing resolveSlotFacing(LlmPlan plan, Map<String, Slot> slotMap, String slotId) {
        if (slotId != null && slotMap != null) {
            Slot slot = slotMap.get(slotId);
            if (slot != null) {
                // Generators default a real slot without facing to SOUTH, not the global facing.
                return slot.facing() != null ? slot.facing() : GlobalConstraints.Facing.SOUTH;
            }
        }
        if (plan != null && plan.globalConstraints() != null && plan.globalConstraints().facing() != null) {
            return plan.globalConstraints().facing();
        }
        return GlobalConstraints.Facing.SOUTH;
    }

    private static Component alignChimneyToRoof(Component chimney, Component roof) {
        Vec3i origin = roof.relativePosition();
        Dimensions body = roof.dimensions(), dims = chimney.dimensions();
        if (origin == null || body == null || dims == null || chimney.relativePosition() == null) return chimney;
        if (!ComponentFootprintUtil.isCornerAnchor(roof.params())) {
            origin = new Vec3i(origin.x() - body.width() / 2, origin.y(), origin.z() - body.depth() / 2);
        }
        int x = Math.max(origin.x(), Math.min(origin.x() + body.width() - dims.width(), chimney.relativePosition().x()));
        int z = Math.max(origin.z(), Math.min(origin.z() + body.depth() - dims.depth(), chimney.relativePosition().z()));
        int bottom = Math.min(chimney.relativePosition().y(), origin.y());
        int top = chimney.relativePosition().y() + dims.height();
        var params = new HashMap<String, Object>();
        if (chimney.params() != null) params.putAll(chimney.params());
        params.put("anchor_mode", "min_corner");
        params.put("resolved_host_attachment", true);
        return new Component(chimney.componentType(), chimney.slotId(), new Vec3i(x, bottom, z),
                new Dimensions(dims.width(), dims.depth(), Math.max(1, top - bottom)), chimney.features(), params);
    }

    static boolean isDormer(Component component) {
        if (component == null) return false;
        String type = ComponentPlanTypes.normalizeType(component.componentType());
        if (!ComponentPlanTypes.isMassType(type) && !"MASS_ANCILLARY".equals(type)) return false;
        // Floor plates / solid extrusions are never dormers — DistinguishingFeaturesBridge may
        // inject research tokens like "oval_pediment_dormers" onto every MASS_SECONDARY.
        String extrude = ComponentPlanTypes.getParamString(
                component.params(), "extrude_mode", "extrudeMode", "plate_role", "plateRole");
        if (extrude != null) {
            String e = extrude.toLowerCase(Locale.ROOT);
            if (e.contains("plate") || "floor".equals(e)) return false;
        }
        String id = ComponentPlanTypes.getParamString(component.params(), "component_id");
        if (id != null) {
            String idLower = id.toLowerCase(Locale.ROOT);
            if (idLower.contains("floor_plate") || idLower.contains("floorplate")
                    || idLower.endsWith("_plate") || idLower.startsWith("plate_")) {
                return false;
            }
        }
        String kind = ComponentPlanTypes.getParamString(
                component.params(), "detail_kind", "detailKind", "decor_type", "decorType");
        if (kind != null) {
            String k = kind.toLowerCase(Locale.ROOT);
            if (k.contains("dormer") || k.contains("老虎窗")) return true;
        }
        if (id != null) {
            String idLower = id.toLowerCase(Locale.ROOT);
            if (idLower.contains("dormer") || idLower.contains("老虎窗")) return true;
        }
        if (component.features() == null) return false;
        for (String feature : component.features()) {
            if (feature == null || feature.isBlank()) continue;
            String lower = feature.toLowerCase(Locale.ROOT).trim();
            // Whole-token match only — avoid "oval_pediment_dormers" research blobs on floor plates.
            if (lower.equals("dormer") || lower.equals("老虎窗") || lower.equals("mansard_dormer")
                    || lower.equals("roof_dormer") || lower.startsWith("dormer_")
                    || lower.endsWith("_dormer") || lower.contains("老虎窗")) {
                return true;
            }
        }
        return false;
    }

    private static Component explicitDormerRoof(Component dormer, List<Component> components, String slotKey) {
        String host = ComponentPlanTypes.getParamString(dormer.params(), "host_id", "hostId");
        if (host == null) return null;
        for (Component candidate : components) {
            if (candidate != null && ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(candidate.componentType()))
                    && slotKey.equals(ComponentPlanTypes.slotKey(candidate))
                    && host.equals(ComponentPlanTypes.getParamString(candidate.params(), "component_id"))) return candidate;
        }
        return null;
    }

    /** Constrain the authored footprint only; roof-slope support needs a separate surface contract. */
    private static Component boundDormerToRoof(Component dormer, Component roof) {
        Vec3i origin = ComponentPlanCompiler.resolveMassOrigin(roof);
        Vec3i position = ComponentPlanCompiler.resolveMassOrigin(dormer);
        Dimensions body = roof.dimensions(), dims = dormer.dimensions();
        if (origin == null || position == null || body == null || dims == null
                || dims.width() > body.width() || dims.depth() > body.depth()) return dormer;
        int x = Math.max(origin.x(), Math.min(origin.x() + body.width() - dims.width(), position.x()));
        int z = Math.max(origin.z(), Math.min(origin.z() + body.depth() - dims.depth(), position.z()));
        var params = new HashMap<String, Object>();
        if (dormer.params() != null) params.putAll(dormer.params());
        params.put("anchor_mode", "min_corner");
        return new Component(dormer.componentType(), dormer.slotId(), new Vec3i(x, position.y(), z),
                dims, dormer.features(), params);
    }

    private static Component alignHostedDetail(Component detail, Component mass) {
        Vec3i origin = ComponentPlanCompiler.resolveMassOrigin(mass);
        Dimensions body = mass.dimensions(), dims = detail.dimensions();
        if (origin == null || body == null || dims == null || detail.relativePosition() == null) return detail;
        String identity = ComponentPlanTypes.getParamString(detail.params(), "component_id");
        String idLower = identity == null ? "" : identity.toLowerCase(Locale.ROOT);
        boolean chimney = "CHIMNEY".equals(ComponentPlanTypes.normalizeType(detail.componentType()))
                || idLower.contains("chimney");
        // Balcony / stair / bridge rails stay where authored — never re-center as roof cresting.
        boolean railing = idLower.contains("rail") || idLower.contains("parapet") || idLower.contains("护栏")
                || idLower.contains("battlement") || idLower.contains("guard")
                || Boolean.TRUE.equals(detail.params() == null ? null : detail.params().get("railing"))
                || "railing".equals(detail.params() == null ? null : detail.params().get("role"));
        if (railing) {
            return detail;
        }
        boolean ridgeOrSpire = idLower.contains("ridge") || idLower.contains("crest")
                || idLower.contains("spire") || idLower.contains("finial") || idLower.contains("cupola")
                || idLower.contains("peak") || idLower.contains("pagoda") || idLower.contains("baota")
                || idLower.contains("宝塔") || idLower.contains("尖顶")
                || idLower.contains("ornament") || idLower.contains("stupa") || idLower.contains("finial")
                || idLower.contains("roof_decor") || idLower.contains("屋脊") || idLower.contains("脊饰")
                || idLower.contains("金顶") || idLower.contains("cross") || idLower.contains("gilded")
                || idLower.contains("疙瘩") || idLower.contains("宝顶") || idLower.contains("脊刹")
                || idLower.contains("rooftop") || idLower.contains("roof_ornament")
                || idLower.contains("lantern") || idLower.contains("oculus") || idLower.contains("采光")
                || "spire".equalsIgnoreCase(ComponentPlanTypes.getParamString(detail.params(), "detail_kind"))
                || looksRidgeFeature(detail.features());
        // Small roof-top ornaments (palace gold finials, church crosses) often lack ridge tokens —
        // still center when they sit on/above the host roof plane.
        boolean smallRoofOrnament = !ridgeOrSpire
                && dims.width() <= Math.max(5, body.width() / 3)
                && dims.depth() <= Math.max(5, body.depth() / 3)
                && detail.relativePosition().y() >= origin.y() + Math.max(0, body.height() - 3);
        boolean perimeter = dims.width() >= body.width() - 2 && dims.depth() >= body.depth() - 2
                && dims.height() <= 1;
        Vec3i rp = detail.relativePosition();
        boolean overlapsHost = rp.x() + dims.width() > origin.x()
                && rp.x() < origin.x() + body.width()
                && rp.z() + dims.depth() > origin.z()
                && rp.z() < origin.z() + body.depth();
        // Detached frames / mullion boxes next to a curtain-wall mass: snap onto the host
        // instead of leaving an offset satellite (DECOR_CLIPPED then leaves a floating remnant).
        boolean detachedSatellite = !overlapsHost
                && dims.width() <= body.width() + 6
                && dims.depth() <= body.depth() + 6;
        if (!chimney && !perimeter && !ridgeOrSpire && !smallRoofOrnament && !detachedSatellite) {
            return detail;
        }
        if (detachedSatellite && !ridgeOrSpire && !smallRoofOrnament && !perimeter && !chimney) {
            ridgeOrSpire = true;
        }
        if (smallRoofOrnament) ridgeOrSpire = true;
        var params = new HashMap<String, Object>();
        if (detail.params() != null) params.putAll(detail.params());
        params.put("anchor_mode", "min_corner");
        params.put("resolved_host_attachment", true);
        Vec3i position;
        if (chimney) {
            int x = Math.max(origin.x() + 1, Math.min(origin.x() + body.width() - dims.width() - 1, detail.relativePosition().x()));
            int z = Math.max(origin.z() + 1, Math.min(origin.z() + body.depth() - dims.depth() - 1, detail.relativePosition().z()));
            position = new Vec3i(x, origin.y() + body.height() - 1, z);
        } else if (ridgeOrSpire) {
            // Center ridge / spire / cresting on the host roof plane — LLM often shifts these off-axis.
            int x = origin.x() + Math.max(0, (body.width() - dims.width()) / 2);
            int z = origin.z() + Math.max(0, (body.depth() - dims.depth()) / 2);
            int y = Math.max(detail.relativePosition().y(), origin.y() + body.height() - 1);
            // Thin long ridge: keep authored axis span but center the thin axis.
            if (dims.width() <= 3 && dims.depth() > body.depth()) {
                dims = new Dimensions(dims.width(), body.depth(), dims.height());
                z = origin.z();
                x = origin.x() + Math.max(0, (body.width() - dims.width()) / 2);
            } else if (dims.depth() <= 3 && dims.width() > body.width()) {
                dims = new Dimensions(body.width(), dims.depth(), dims.height());
                x = origin.x();
                z = origin.z() + Math.max(0, (body.depth() - dims.depth()) / 2);
            } else {
                // Spire / pagoda / finial (any footprint): always center on the host roof.
                int maxW = Math.min(dims.width(), Math.max(3, body.width() - 2));
                int maxD = Math.min(dims.depth(), Math.max(3, body.depth() - 2));
                if (maxW != dims.width() || maxD != dims.depth()) {
                    dims = new Dimensions(maxW, maxD, dims.height());
                }
                x = origin.x() + Math.max(0, (body.width() - dims.width()) / 2);
                z = origin.z() + Math.max(0, (body.depth() - dims.depth()) / 2);
            }
            position = new Vec3i(x, y, z);
        } else {
            // A cornice surrounds the facade; it must not fill the glazing plane.
            dims = new Dimensions(Math.max(dims.width(), body.width() + 2), Math.max(dims.depth(), body.depth() + 2), 1);
            position = new Vec3i(origin.x() - Math.max(0, (dims.width() - body.width()) / 2),
                    origin.y() + body.height() - 1,
                    origin.z() - Math.max(0, (dims.depth() - body.depth()) / 2));
        }
        return new Component(chimney ? "CHIMNEY" : detail.componentType(), detail.slotId(), position,
                dims, detail.features(), params);
    }

    private static boolean looksRidgeFeature(List<String> features) {
        if (features == null) return false;
        for (String f : features) {
            if (f == null) continue;
            String lower = f.toLowerCase(Locale.ROOT);
            if (lower.contains("ridge") || lower.contains("crest") || lower.contains("spire")
                    || lower.contains("finial") || lower.contains("cupola") || lower.contains("尖顶")
                    || lower.contains("pagoda") || lower.contains("baota") || lower.contains("宝塔")
                    || lower.contains("ornament") || lower.contains("stupa") || lower.contains("屋脊")
                    || lower.contains("脊饰") || lower.contains("金顶") || lower.contains("cross")
                    || lower.contains("疙瘩") || lower.contains("宝顶") || lower.contains("脊刹")) {
                return true;
            }
        }
        return false;
    }

    /** Package-visible for alignment unit tests. */
    static Component alignFoundationToMassForTest(Component foundation, Component mass) {
        return alignFoundationToMass(foundation, mass);
    }

    private static Component alignFoundationToMass(Component foundation, Component mass) {
        // A terrace is an authored deck, not buried support beneath the host.
        if ("TERRACE".equalsIgnoreCase(foundation.componentType())) return foundation;
        Vec3i massOrigin = ComponentPlanCompiler.resolveMassOrigin(mass);
        Vec3i fp = foundation.relativePosition();
        Dimensions dims = foundation.dimensions();
        if (massOrigin == null || fp == null || dims == null) return foundation;
        Map<String, Object> params = new HashMap<>();
        if (foundation.params() != null) params.putAll(foundation.params());
        boolean stilts = Set.of("stilt", "stilts", "piles", "piling")
                .contains(String.valueOf(params.get("foundation_type")).toLowerCase(Locale.ROOT));
        // Stilts keep authored pier height / footprint; only snap XZ under the host deck.
        if (stilts && mass.dimensions() != null) {
            params.put("anchor_mode", "min_corner");
            params.putIfAbsent("material", "minecraft:oak_log");
            int bottom = Math.min(fp.y(), massOrigin.y() - Math.max(3, dims.height()));
            int height = Math.max(dims.height(), massOrigin.y() - bottom);
            return new Component(foundation.componentType(), foundation.slotId(),
                    new Vec3i(massOrigin.x(), bottom, massOrigin.z()),
                    new Dimensions(mass.dimensions().width(), mass.dimensions().depth(), height),
                    foundation.features(), params);
        }
        // Visible 台基 / plinth: true center under the host; keep authored width/depth/height.
        // Narrower podiums must inset (not clamp to mass min-corner); wider ones overhang evenly.
        if (ComponentFootprintUtil.isVisiblePlinth(foundation) && mass.dimensions() != null) {
            int height = Math.max(1, dims.height());
            Object ph = params.get("plinth_height");
            if (ph == null) ph = params.get("plinthHeight");
            if (ph instanceof Number n) height = Math.max(1, n.intValue());
            params.put("anchor_mode", "min_corner");
            int ox = massOrigin.x() + (mass.dimensions().width() - dims.width()) / 2;
            int oz = massOrigin.z() + (mass.dimensions().depth() - dims.depth()) / 2;
            int bottom = massOrigin.y() - height;
            return new Component(foundation.componentType(), foundation.slotId(),
                    new Vec3i(ox, bottom, oz),
                    new Dimensions(dims.width(), dims.depth(), height),
                    foundation.features(), params);
        }
        boolean rebased = Boolean.TRUE.equals(params.get("coordinate_frame_rebased"));
        boolean corner = ComponentFootprintUtil.isCornerAnchor(params) && !rebased;
        boolean centered = !rebased && "center".equalsIgnoreCase(
                ComponentPlanTypes.getParamString(params, "anchor_mode", "anchorMode"));
        params.put("anchor_mode", "min_corner");
        // Fill support up to the host floor.
        int bottom = Math.min(fp.y(), massOrigin.y() - 1);
        if (Boolean.TRUE.equals(params.get("terrain_adaptive")) && !params.containsKey("foundation_margin")) {
            if (mass.dimensions() != null) {
                return new Component(foundation.componentType(), foundation.slotId(),
                        new Vec3i(massOrigin.x(), bottom, massOrigin.z()),
                        new Dimensions(mass.dimensions().width(), mass.dimensions().depth(), massOrigin.y()-bottom),
                        foundation.features(), params);
            }
        }
        return new Component(foundation.componentType(), foundation.slotId(),
                new Vec3i(centered ? fp.x() - dims.width()/2 : corner ? fp.x() : massOrigin.x() - (rebased ? Math.max(0, (dims.width() - mass.dimensions().width()) / 2) : 0),
                        bottom, centered ? fp.z() - dims.depth()/2 : corner ? fp.z() : massOrigin.z() - (rebased ? Math.max(0, (dims.depth() - mass.dimensions().depth()) / 2) : 0)),
                new Dimensions(dims.width(), dims.depth(), massOrigin.y() - bottom), foundation.features(), params);
    }

    /** Small MASS/TOWER sitting on a larger host roof plane — center like DECOR_DETAIL. */
    private static Component resolveRoofOrnamentHost(Component ornament, List<Component> components, String slotKey) {
        if (ornament == null || ornament.dimensions() == null || ornament.relativePosition() == null) return null;
        Dimensions dims = ornament.dimensions();
        if (dims.width() > 7 || dims.depth() > 7 || dims.height() > 10) return null;
        Object hostId = ornament.params() == null ? null : ornament.params().get("host_id");
        Component best = null;
        double bestArea = 0;
        for (Component candidate : components) {
            if (candidate == null || candidate == ornament || candidate.dimensions() == null
                    || candidate.relativePosition() == null || candidate.params() == null) continue;
            String ctype = ComponentPlanTypes.normalizeType(candidate.componentType());
            if (!ComponentPlanTypes.isMassType(ctype) && !ComponentPlanTypes.isRoofType(ctype)) continue;
            if (!ComponentPlanTypes.slotKey(candidate).equals(slotKey)) continue;
            if (hostId != null && !hostId.equals(candidate.params().get("component_id"))) continue;
            if (candidate.dimensions().width() < dims.width() * 2
                    || candidate.dimensions().depth() < dims.depth() * 2) continue;
            Vec3i origin = ComponentPlanCompiler.resolveMassOrigin(candidate);
            if (origin == null) continue;
            int roofY = origin.y() + Math.max(1, candidate.dimensions().height() - 2);
            if (ornament.relativePosition().y() < roofY - 1) continue;
            double area = (double) candidate.dimensions().width() * candidate.dimensions().depth();
            if (area > bestArea) {
                bestArea = area;
                best = candidate;
            }
        }
        return best;
    }

    static Component alignRoofToMass(Component llmRoof, Component mass, LlmPlan plan) {
        Component designHost = roofDesignHost(mass, plan);
        // FORMAT_REPAIR: when the explicit ROOF component already authored roof_type
        // (e.g. a spire on a tower body whose MASS_SECONDARY omitted roof_type), seed the
        // template host with that authored roof_type so makeRoofComponent computes geometry
        // for the authored roof instead of failing with E_ROOF_INTENT_UNRESOLVED.
        String hostRoofType = ComponentPlanTypes.getParamString(designHost.params(), "roof_type", "roofType");
        String llmRoofType = llmRoof == null ? null : ComponentPlanTypes.getParamString(llmRoof.params(), "roof_type", "roofType");
        if ((hostRoofType == null || hostRoofType.isBlank()) && llmRoofType != null && !llmRoofType.isBlank()) {
            Map<String, Object> seededParams = new HashMap<>(designHost.params() == null ? Map.of() : designHost.params());
            seededParams.put("roof_type", llmRoofType);
            designHost = new Component(designHost.componentType(), designHost.slotId(),
                    designHost.relativePosition(), designHost.dimensions(), designHost.features(), seededParams);
        }
        Component template = ComponentSatelliteInference.makeRoofComponent(plan, designHost, mass.slotId());
        if (template == null) {
            return llmRoof;
        }

        Map<String, Object> params = new HashMap<>();
        if (template.params() != null) {
            params.putAll(template.params());
        }
        if (llmRoof.params() != null) {
            try {params = com.formacraft.common.generation.component.util.RoofGeometryContract.mergeParameters(params,llmRoof.params());}
            catch(com.formacraft.common.generation.component.util.RoofGeometryContract.ParameterFault fault) {
                AssemblyCompileDiagnostics.set(fault.gap(llmRoof));return null;
            }
        }
        copyFootprintParams(mass.params(), params);
        // A roof with authored corner_lift (> 0) requires a rectangular roof domain; do not let an
        // inherited non-rectangular host shape (e.g. shape=circle on a pagoda base) break it.
        if (hasPositiveCornerLift(params)) {
            for (String sk : List.of("shape", "footprint_shape", "footprintShape")) {
                boolean llmSet = llmRoof.params() != null && llmRoof.params().containsKey(sk);
                if (!llmSet && params.containsKey(sk)) {
                    String sv = String.valueOf(params.get(sk)).trim().toLowerCase(Locale.ROOT);
                    if (!"rectangle".equals(sv) && !"rect".equals(sv) && !"box".equals(sv) && !"square".equals(sv)) {
                        params.remove(sk);
                        if ("circle".equals(sv) || "round".equals(sv) || "cylinder".equals(sv)) {
                            params.put("circular_host_rectangular_eave", true);
                        }
                    }
                }
            }
        }
        params.put("anchor_mode", "min_corner");

        Dimensions templateDims = template.dimensions();
        Dimensions llmDims = llmRoof.dimensions();
        int roofHeight = templateDims != null ? templateDims.height() : 3;
        if (llmDims != null && llmDims.height() > 0) {
            roofHeight = llmDims.height();
        }

        int baseW = templateDims != null ? templateDims.width() : 1;
        int baseD = templateDims != null ? templateDims.depth() : 1;
        // Level-2 composition: keep authored arm footprints. Template is mass-sized and
        // would collapse CROSS/L/T peers into one host AABB (DESIGN_OVERRIDE if forced).
        boolean compositionArm = isCompositionRoofArm(llmRoof, mass, params);
        if (compositionArm && llmDims != null) {
            baseW = Math.max(1, llmDims.width());
            baseD = Math.max(1, llmDims.depth());
        }
        if (llmDims != null && mass.dimensions() != null) {
            int massW = Math.max(1, mass.dimensions().width());
            int massD = Math.max(1, mass.dimensions().depth());
            int fromMass = Math.max(
                    Math.max(0, llmDims.width() - massW) / 2,
                    Math.max(0, llmDims.depth() - massD) / 2);
            int fromTemplate = Math.max(
                    Math.max(0, llmDims.width() - baseW) / 2,
                    Math.max(0, llmDims.depth() - baseD) / 2);
            Integer explicitOverhang = ComponentParamParsers.intOrNull(params,
                    ComponentParamParsers.keysFor("overhang"));
            boolean overhangLocked = com.formacraft.common.generation.design.DesignParameterRegistry
                    .isDesignLocked(plan, params, "overhang");
            boolean overhangExplicit = explicitOverhang != null || overhangLocked
                    || hasRawOverhangKey(params);
            if (overhangExplicit) {
                int existing = explicitOverhang != null ? explicitOverhang
                        : ComponentParamParsers.intParam(params, 0, ComponentParamParsers.keysFor("overhang"));
                // Roof sized exactly to mass + 2*overhang — trust the param (unretreated host eaves).
                boolean exactMassEaves = existing >= 0
                        && llmDims.width() == massW + 2 * existing
                        && llmDims.depth() == massD + 2 * existing;
                boolean sizedToMass = llmDims.width() == massW && llmDims.depth() == massD;
                // Geometric eaves: vs host when roof extends past it; vs template when roof
                // matches the host (setback / retreated top — SteppedRoof conflict case).
                int geometric = sizedToMass ? fromTemplate : fromMass;
                if (!exactMassEaves && geometric > 0 && existing != geometric) {
                    // Locked / AI_PLANNED stay hard-fail. Sized-to-mass may only soft-lower
                    // (LLM overstated eaves); silently raising would mask stepped conflicts.
                    boolean wouldRaiseOnRetreatedTop = sizedToMass && geometric > existing;
                    if (overhangLocked || wouldRaiseOnRetreatedTop) {
                        AssemblyCompileDiagnostics.set(new com.formacraft.common.llm.dto.CapabilityGap(
                                "E_ROOF_OVERHANG_CONFLICT",
                                "explicit overhang=" + existing + " conflicts with roof bbox overhang="
                                        + geometric + " host=" + ComponentPlanTypes.paramIdentity(mass),
                                "components[].params.overhang",
                                List.of("Match overhang to roof dimensions",
                                        "Or omit overhang and let alignment infer it")));
                        return null;
                    }
                    // Unlocked historical LLM noise: roof bbox is the eaves contract.
                    FormacraftMod.LOGGER.info(
                            "ComponentSatelliteAligner: reconcile overhang {}→{} host={}",
                            existing, geometric, ComponentPlanTypes.paramIdentity(mass));
                    params.put("overhang", geometric);
                }
            } else if (fromMass > 0) {
                params.put("overhang", fromMass);
            } else if (fromTemplate > 0) {
                params.put("overhang", fromTemplate);
            }
        }

        Vec3i roofOrigin = template.relativePosition();
        if (compositionArm && llmRoof.relativePosition() != null) {
            // Preserve authored XZ arms; Y still follows host seat adjustments below.
            Vec3i authored = llmRoof.relativePosition();
            roofOrigin = new Vec3i(authored.x(),
                    roofOrigin == null ? authored.y() : roofOrigin.y(),
                    authored.z());
            // Prefer authored Y when it already sits on the host crown band.
            if (authored.y() >= (roofOrigin.y() - 1)) {
                roofOrigin = authored;
            }
        } else if (llmRoof.relativePosition() != null && mass.dimensions() != null && plan != null && plan.components() != null) {
            // GEOMETRY: multi-eave pagoda / double-eave hall where multiple ROOFs share one
            // core host at distinct authored intermediate Y levels. Preserve each intermediate
            // eave's authored Y instead of snapping all tiers onto hostTop.
            String massId = ComponentPlanTypes.paramIdentity(mass);
            Vec3i massOrigin = ComponentPlanCompiler.resolveMassOrigin(mass);
            if (massId != null && !massId.isBlank() && massOrigin != null) {
                int hostTop = massOrigin.y() + Math.max(1, mass.dimensions().height() - 1);
                int authoredY = llmRoof.relativePosition().y();
                long distinctSiblingYs = plan.components().stream()
                        .filter(c -> c != null && ComponentPlanTypes.isRoofType(ComponentPlanTypes.normalizeType(c.componentType()))
                                && c.relativePosition() != null
                                && massId.equals(ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId")))
                        .mapToInt(c -> c.relativePosition().y())
                        .distinct()
                        .count();
                if (distinctSiblingYs >= 2 && authoredY > massOrigin.y() && authoredY < hostTop) {
                    roofOrigin = new Vec3i(
                            roofOrigin == null ? llmRoof.relativePosition().x() : roofOrigin.x(),
                            authoredY,
                            roofOrigin == null ? llmRoof.relativePosition().z() : roofOrigin.z());
                    params.put("intermediate_eave_tier", true);
                }
            }
        }
        // A one-layer pavilion body is a deck, not an enclosed four-high house.
        // Its explicitly hosted columns define the roof bearing plane.
        if (mass.dimensions().height() == 1 && mass.params() != null
                && ("plate".equals(mass.params().get("extrude_mode"))
                    || Boolean.FALSE.equals(mass.params().get("hollow")))) {
            int top = roofOrigin.y();
            for (Component support : plan.components()) {
                if (support == null || support.params() == null || support.dimensions() == null
                        || support.relativePosition() == null || !java.util.Objects.equals(support.slotId(), mass.slotId())) continue;
                String host = ComponentPlanTypes.getParamString(support.params(), "host_id", "supports");
                if (ComponentPlanTypes.paramIdentity(mass).equals(host)
                        && "column".equalsIgnoreCase(ComponentPlanTypes.getParamString(support.params(), "role")))
                    top = Math.max(top, support.relativePosition().y() + support.dimensions().height());
            }
            roofOrigin = new Vec3i(roofOrigin.x(), top, roofOrigin.z());
        } else if (com.formacraft.common.generation.component.util.OpenFramePolicy.isOpen(mass.params())
                && mass.dimensions() != null) {
            Vec3i massOrigin = ComponentPlanCompiler.resolveMassOrigin(mass);
            if (massOrigin != null) {
                int openTop = massOrigin.y() + mass.dimensions().height();
                if (roofOrigin.y() < openTop) {
                    roofOrigin = new Vec3i(roofOrigin.x(), openTop, roofOrigin.z());
                }
            }
        }
        return ComponentSatelliteInference.applyRoofGrammar(plan, new Component(
                llmRoof.componentType(),
                llmRoof.slotId(),
                roofOrigin,
                new Dimensions(baseW, baseD, roofHeight),
                mergeFeatureLists(template.features(), llmRoof.features()),
                params
        ));
    }

    /** FORMAT_REPAIR: compiler_suppressed_roof disables duplicate host emission;
     * its synthetic none is not an inherited user design decision. Read the
     * existing plan's host fields, retaining the already resolved host pose. */
    private static Component roofDesignHost(Component mass,LlmPlan plan) {
        if(mass.params()==null||!Boolean.TRUE.equals(mass.params().get("compiler_suppressed_roof"))
                ||plan==null||plan.components()==null)return mass;
        String id=ComponentPlanTypes.paramIdentity(mass);
        var originals=plan.components().stream().filter(c->c!=null&&c.params()!=null
                &&id.equals(ComponentPlanTypes.paramIdentity(c))&&!Boolean.TRUE.equals(c.params().get("compiler_suppressed_roof"))).toList();
        var params=new HashMap<String,Object>(mass.params());
        Map<String,Object> sources=new HashMap<>();
        if(params.get("design_sources") instanceof Map<?,?> raw)raw.forEach((k,v)->sources.put(String.valueOf(k),v));
        for(String key:ComponentParamParsers.keysFor("roof_type")) {
            params.remove(key);sources.remove(key);
            // Hosts without an authored id may have received a generated identity
            // during prepare. With no unique original, synthetic none still has
            // no design authority; leave the type absent for the existing default.
            var original=originals.size()==1?originals.getFirst().params():Map.<String,Object>of();
            if(original.containsKey(key))params.put(key,original.get(key));
            if(original.get("design_sources") instanceof Map<?,?> raw&&raw.containsKey(key))sources.put(key,raw.get(key));
        }
        params.put("design_sources",sources);
        return new Component(mass.componentType(),mass.slotId(),mass.relativePosition(),mass.dimensions(),mass.features(),params);
    }

    /**
     * True when the roof is an authored multi-roof composition arm (explicit junction peer
     * / valley / cross / merged). Lone roofs still take the mass template seat.
     * Classification: GEOMETRY — preserves USER/AI junction arms only.
     */
    private static boolean isCompositionRoofArm(
            Component llmRoof, Component mass, Map<String, Object> params
    ) {
        if (llmRoof == null) return false;
        if (params == null || params.isEmpty()) return false;
        Object intent = params.get("roof_junction_intent");
        if (intent == null) intent = params.get("roofJunctionIntent");
        if (intent != null) {
            String s = String.valueOf(intent).trim().toLowerCase(Locale.ROOT).replace('-', '_');
            if (s.contains("valley") || s.contains("cross") || s.contains("merged")) return true;
        }
        return params.get("roof_junction_peer_id") != null
                || params.get("roofJunctionPeerId") != null
                || params.get("roof_junction_by_peer") != null;
    }

    static Component alignFacadeToMass(
            Component llmFacade,
            Component mass,
            LlmPlan plan,
            GlobalConstraints.Facing facing
    ) {
        Component template = ComponentSatelliteInference.makeFacadeComponent(mass, mass.slotId());
        template = StyleIntentResolver.apply(plan, template);
        template = OpeningGrammarResolver.apply(plan, template);

        Map<String, Object> params = new HashMap<>();
        if (template.params() != null) {
            params.putAll(template.params());
        }
        if (llmFacade.params() != null) {
            params.putAll(llmFacade.params());
        }
        params.put("anchor_mode", "min_corner");
        // Inherit host wall thickness only when facade did not author its own.
        if (ComponentParamParsers.intOrNull(llmFacade.params(), "wall_thickness", "wallThickness") == null) {
            params.put("wall_thickness",
                    ComponentParamParsers.intParam(mass.params(), 1, "wall_thickness", "wallThickness"));
        }

        Dimensions massDims = mass.dimensions();
        Dimensions llmDims = llmFacade.dimensions();
        Vec3i massOrigin = template.relativePosition();
        if (massDims == null || massOrigin == null) {
            return llmFacade;
        }

        List<String> features = mergeFeatureLists(template.features(), llmFacade.features());
        int openingWidth = ComponentParamParsers.intParam(llmFacade.params(),"window_width","windowWidth");
        int openingHeight = ComponentParamParsers.intParam(llmFacade.params(),"window_height","windowHeight");
        int authoredCount = ComponentParamParsers.intParam(llmFacade.params(),"window_count");
        boolean authoredSingleRow = ComponentParamParsers.intParam(llmFacade.params(),"rows") == 1 || authoredCount > 0;
        // Authored thin strips with an explicit face= but offset off the host wall (museum ribbons
        // at x=-12 for a mass at x=0) must snap onto the named face before localized early-return.
        Vec3i snappedStripPos = snapOffsetFacadeStrip(llmFacade, massOrigin, massDims);
        Component stripSource = llmFacade;
        if (snappedStripPos != null && llmFacade.relativePosition() != null
                && !snappedStripPos.equals(llmFacade.relativePosition())) {
            stripSource = new Component(
                    llmFacade.componentType(), llmFacade.slotId(), snappedStripPos,
                    llmFacade.dimensions(), llmFacade.features(), llmFacade.params());
        }
        if (llmDims != null && stripSource.relativePosition() != null && openingWidth > 0 && openingHeight > 0
                && (llmDims.width() == 1 || llmDims.depth() == 1)
                && (authoredSingleRow || (llmDims.width() == 1 ? llmDims.depth() : llmDims.width()) <= openingWidth+2)
                && llmDims.height() <= openingHeight+2
                && stripSource.relativePosition().y()+openingHeight <= massOrigin.y()+massDims.height()
                && isFacadeStripOnHost(stripSource,massOrigin,massDims)) {
            params.put("localized_window",authoredCount > 0 || (llmDims.width() == 1 ? llmDims.depth() : llmDims.width()) <= openingWidth+2);
            params.put("floor_count",1);
            params.put("floor_height",llmDims.height());
            var pos = stripSource.relativePosition();
            params.put("localized_face",llmDims.width()==1 && llmDims.depth()>1
                    ? (pos.x() <= massOrigin.x() ? "EAST" : "WEST")
                    : (pos.z() <= massOrigin.z() ? "SOUTH" : "NORTH"));
            return new Component("FACADE_WINDOWS",llmFacade.slotId(),pos,llmDims,features,params);
        }
        // A thin authored strip identifies a wall and often one floor. Do not
        // expand every strip into the same full-building facade.
        if (llmDims != null && llmFacade.relativePosition() != null
                && (llmDims.width() == 1 || llmDims.depth() == 1)
                && isFacadeStripOnHost(llmFacade, massOrigin, massDims)) {
            var position = llmFacade.relativePosition();
            // Do not invent faces when the satellite omitted them — empty faces means full-mass
            // opening delegation. Injecting a wall face here would downgrade full+partial merges.
            int fh = ComponentParamParsers.intParam(mass.params(), "floor_height", "floorHeight");
            int fc = ComponentParamParsers.intParam(mass.params(), "floor_count", "floorCount");
            if ("clerestory".equalsIgnoreCase(String.valueOf(params.get("height_level"))) && fh > 0) {
                params.putIfAbsent("sill_offset", Math.max(1, Math.floorMod(position.y()-massOrigin.y(), fh)));
            }
            if (fh > 0 && fc > 0 && llmDims.height() < massDims.height()) {
                int first = Math.max(0, Math.min(fc-1, (position.y()-massOrigin.y())/fh));
                int last = Math.max(first, Math.min(fc-1, (position.y()-massOrigin.y()+llmDims.height()-1)/fh));
                params.putIfAbsent("min_floor", first);
                params.putIfAbsent("max_floor", last);
            }
            var scopedFeatures = new ArrayList<>(features);
            scopedFeatures.add("wrap");
            features = scopedFeatures;
        }
        boolean wrap = hasWrapFeature(features);
        GlobalConstraints.Facing effectiveFacing = facing != null ? facing : GlobalConstraints.Facing.SOUTH;
        if ("front".equalsIgnoreCase(String.valueOf(params.get("wall")))) {
            // Explicit front-wall openings below the roof override a broad gable-wall opt-out.
            params.remove("excluded_window_axis");
        } else if (mass.params() != null && Boolean.FALSE.equals(mass.params().get("gable_windows"))) {
            params.put("excluded_window_axis", massDims.depth() >= massDims.width() ? "z" : "x");
        }

        // Window rows use the resolved host envelope, not stale model dimensions.
        int height = Math.max(2, massDims.height());
        int hostFloorHeight = ComponentParamParsers.intParam(mass.params(), "floor_height", "floorHeight");
        int hostFloorCount = ComponentParamParsers.intParam(mass.params(), "floor_count", "floorCount");
        if (hostFloorCount <= 0 && openingHeight >= hostFloorHeight && openingHeight < massDims.height()
                && openingWidth > 0 && plan.components() != null) {
            Object hostId = mass.params().get("component_id");
            boolean hasRaisedPlate = plan.components().stream().anyMatch(c -> c.params()!=null && c.relativePosition()!=null
                    && hostId!=null && hostId.equals(c.params().get("host_id"))
                    && "plate".equals(c.params().get("extrude_mode"))
                    && c.relativePosition().y()>massOrigin.y());
            if (!hasRaisedPlate) { hostFloorCount=1; hostFloorHeight=massDims.height(); }
        }
        if (hostFloorHeight > 0) params.put("floor_height", hostFloorHeight);
        if (hostFloorCount > 0) params.put("floor_count", hostFloorCount);
        // A height-only slit hint may exceed the clear wall band of a short
        // storey. Fit that hint; full explicit rectangles and locked dimensions
        // remain authoritative, as do locally authored tall openings above.
        if (openingWidth <= 0 && openingHeight >= hostFloorHeight && hostFloorHeight > 1 && hostFloorCount > 1
                && com.formacraft.common.generation.design.DesignProvenance.canMutateParam(plan,params,"window_height")) {
            params.put("window_height",hostFloorHeight-1);
            AssemblyCompileDiagnostics.addSoftWarning("WINDOW_HEIGHT_FITTED",
                    "窗高提示已适配楼层净空："+openingHeight+" -> "+(hostFloorHeight-1),
                    "FACADE_WINDOWS",ComponentPlanTypes.paramIdentity(llmFacade));
        }

        int width;
        int depth;
        Vec3i origin = massOrigin;
        if (wrap) {
            width = massDims.width();
            depth = massDims.depth();
            if (llmDims != null && llmDims.depth() > 0 && llmDims.depth() != depth) {
                FormacraftMod.LOGGER.debug(
                        "ComponentPlanCompiler: clamped FACADE_WINDOWS depth from {} to mass depth {} (wrap/perimeter)",
                        llmDims.depth(), depth);
            }
        } else {
            OrientedFacade oriented = orientSingleFaceFacade(massOrigin, massDims, effectiveFacing);
            width = oriented.width();
            depth = oriented.depth();
            origin = oriented.origin();
            if (llmDims != null && llmDims.depth() > 1) {
                FormacraftMod.LOGGER.debug(
                        "ComponentPlanCompiler: ignored FACADE_WINDOWS depth {} (single-face facade uses depth=1)",
                        llmDims.depth());
            }
        }

        return new Component(
                "FACADE_WINDOWS",
                llmFacade.slotId(),
                origin,
                new Dimensions(width, depth, height),
                features,
                params
        );
    }

    private record OrientedFacade(int width, int depth, Vec3i origin) {}

    private static OrientedFacade orientSingleFaceFacade(
            Vec3i massOrigin,
            Dimensions massDims,
            GlobalConstraints.Facing facing
    ) {
        int mw = Math.max(1, massDims.width());
        int md = Math.max(1, massDims.depth());
        return switch (facing) {
            case NORTH -> new OrientedFacade(
                    mw, 1,
                    new Vec3i(massOrigin.x(), massOrigin.y(), massOrigin.z() + md - 1));
            case EAST -> new OrientedFacade(1, md, massOrigin);
            case WEST -> new OrientedFacade(
                    1, md,
                    new Vec3i(massOrigin.x() + mw - 1, massOrigin.y(), massOrigin.z()));
            case SOUTH -> new OrientedFacade(mw, 1, massOrigin);
        };
    }

    private static boolean isFacadeStripOnHost(Component facade, Vec3i origin, Dimensions dims) {
        var p = facade.relativePosition();
        if (facade.dimensions() == null || p == null || origin == null || dims == null) return false;
        if (facade.dimensions().width() == 1 && facade.dimensions().depth() > 1)
            return Math.min(Math.abs(p.x()-origin.x()), Math.abs(p.x()-(origin.x()+dims.width()-1))) <= 1;
        return Math.min(Math.abs(p.z()-origin.z()), Math.abs(p.z()-(origin.z()+dims.depth()-1))) <= 1;
    }

    /**
     * Snap a thin facade ribbon that named a face (west/east/north/south) but sits far off the
     * host wall — common museum LLM error (ribbon at x=-12 for mass origin x=0, width 24).
     */
    private static Vec3i snapOffsetFacadeStrip(Component facade, Vec3i origin, Dimensions massDims) {
        if (facade == null || facade.relativePosition() == null || facade.dimensions() == null
                || origin == null || massDims == null) {
            return null;
        }
        Dimensions d = facade.dimensions();
        if (!(d.width() == 1 || d.depth() == 1)) return null;
        if (isFacadeStripOnHost(facade, origin, massDims)) {
            return facade.relativePosition();
        }
        String face = explicitFacadeFace(facade);
        Vec3i p = facade.relativePosition();
        if (face == null) {
            // Infer from strip axis + which side is farther outside the host.
            if (d.width() == 1 && d.depth() > 1) {
                face = p.x() + d.width() <= origin.x() ? "WEST" : "EAST";
            } else if (d.depth() == 1 && d.width() > 1) {
                face = p.z() + d.depth() <= origin.z() ? "SOUTH" : "NORTH";
            } else {
                return null;
            }
        }
        int x = p.x();
        int z = p.z();
        switch (face) {
            case "WEST", "EAST" -> {
                if (d.width() != 1) return null;
                x = "WEST".equals(face) ? origin.x() : origin.x() + massDims.width() - 1;
                // Keep strip length centered on host when it overruns.
                if (d.depth() > 0) {
                    int maxZ = origin.z() + Math.max(0, massDims.depth() - d.depth());
                    z = Math.max(origin.z(), Math.min(maxZ, z));
                }
            }
            case "SOUTH", "NORTH" -> {
                if (d.depth() != 1) return null;
                z = "SOUTH".equals(face) ? origin.z() : origin.z() + massDims.depth() - 1;
                if (d.width() > 0) {
                    int maxX = origin.x() + Math.max(0, massDims.width() - d.width());
                    x = Math.max(origin.x(), Math.min(maxX, x));
                }
            }
            default -> {
                return null;
            }
        }
        return new Vec3i(x, p.y(), z);
    }

    private static String explicitFacadeFace(Component facade) {
        if (facade.params() == null) return null;
        for (String key : List.of("face", "localized_face", "wall", "side")) {
            Object v = facade.params().get(key);
            if (v == null) continue;
            String s = String.valueOf(v).trim().toUpperCase(Locale.ROOT);
            if (s.equals("W") || s.equals("WEST") || s.contains("WEST") || s.contains("西")) return "WEST";
            if (s.equals("E") || s.equals("EAST") || s.contains("EAST") || s.contains("东")) return "EAST";
            if (s.equals("N") || s.equals("NORTH") || s.contains("NORTH") || s.contains("北")) return "NORTH";
            if (s.equals("S") || s.equals("SOUTH") || s.contains("SOUTH") || s.contains("南")) return "SOUTH";
        }
        Object faces = facade.params().get("faces");
        if (faces instanceof List<?> list && !list.isEmpty() && list.getFirst() != null) {
            String s = String.valueOf(list.getFirst()).trim().toUpperCase(Locale.ROOT);
            if (s.startsWith("W") || s.contains("西")) return "WEST";
            if (s.startsWith("E") || s.contains("东")) return "EAST";
            if (s.startsWith("N") || s.contains("北")) return "NORTH";
            if (s.startsWith("S") || s.contains("南")) return "SOUTH";
        }
        return null;
    }

    private static boolean hasWrapFeature(List<String> features) {
        if (features == null || features.isEmpty()) {
            return false;
        }
        for (String feature : features) {
            if (feature == null) {
                continue;
            }
            String lower = feature.toLowerCase(Locale.ROOT);
            if ("wrap".equals(lower) || lower.contains("all_sides") || lower.contains("perimeter")
                    || lower.contains("around")) {
                return true;
            }
        }
        return false;
    }

    /** Re-seat entry paving after door Y has been finalized above the host floor. */
    static void realignEntrancePaving(
            List<Component> components, LlmPlan plan, Map<String, Slot> slotMap, Set<String> assemblyPrimarySlots
    ) {
        EntranceApproachAlignment.apply(components, plan, slotMap, assemblyPrimarySlots);
    }

    static Component alignEntranceToMass(Component llmEntrance, Component mass, LlmPlan plan,
                                                 GlobalConstraints.Facing facing) {
        // Balcony / platform doors keep authored upper-floor Y; main doors snap to the mass floor.
        if (isUpperPlatformDoor(llmEntrance)) {
            return llmEntrance;
        }
        // Authored facing (and stair connections) must place the opening on that wall.
        // Template rebuild would ignore the authored face and re-anchor to slot facing.
        if (llmEntrance.params() != null && (llmEntrance.params().containsKey("stair_connection")
                || llmEntrance.params().containsKey("facing"))) {
            return alignStairEntrance(llmEntrance, mass, plan);
        }
        Component template = ComponentSatelliteInference.makeEntranceComponent(plan, mass, mass.slotId(), facing);
        if (template == null) {
            return snapEntranceToMassFloor(llmEntrance, mass);
        }
        if (template.params().get("facing") != null)
            facing = GlobalConstraints.Facing.valueOf(String.valueOf(template.params().get("facing")));

        Map<String, Object> params = new HashMap<>();
        if (template.params() != null) {
            params.putAll(template.params());
        }
        if (llmEntrance.params() != null) {
            params.putAll(llmEntrance.params());
        }
        // Prefer explicit request / mass door width over an undersized LLM entrance leaf count.
        int requestedDoor = PlanIntentFidelityRepair.requestedDoorWidth(plan);
        if (requestedDoor <= 0) {
            requestedDoor = ComponentParamParsers.intParam(mass.params(), 0, "door_width", "doorWidth");
        }
        if (requestedDoor > 0) {
            params.put("door_width", requestedDoor);
        }

        int floorHeight = ComponentParamParsers.intParam(mass.params(), "floor_height", "floorHeight");
        int authoredDoorHeight = ComponentParamParsers.intParam(params, 2, "door_height", "doorHeight");
        params.put("door_height", Math.max(2, Math.min(authoredDoorHeight, floorHeight > 0 ? floorHeight - 1 : 3)));
        return new Component(
                "ENTRANCE",
                llmEntrance.slotId(),
                template.relativePosition(),
                entranceDimensions(template.dimensions(), params, facing),
                mergeFeatureLists(template.features(), llmEntrance.features()),
                params
        );
    }

    /** True for balcony / upper-deck doors that intentionally sit above the ground storey. */
    static boolean isUpperPlatformDoor(Component door) {
        if (door == null) return false;
        String id = ComponentPlanTypes.getParamString(door.params(), "component_id");
        if (id != null) {
            String lower = id.toLowerCase(Locale.ROOT);
            if (lower.contains("platform_door") || lower.contains("balcony") || lower.contains("#platform")) {
                return true;
            }
        }
        if (door.features() != null) {
            for (String f : door.features()) {
                if (f != null && (f.toLowerCase(Locale.ROOT).contains("balcony")
                        || f.toLowerCase(Locale.ROOT).contains("platform"))) {
                    return true;
                }
            }
        }
        if (door.params() == null) return false;
        if (Boolean.TRUE.equals(door.params().get("platform_door"))) return true;
        Object platform = door.params().get("platform_connection");
        if (platform == null) platform = door.params().get("platformConnection");
        return platform != null && !String.valueOf(platform).isBlank();
    }

    private static Component snapEntranceToMassFloor(Component door, Component mass) {
        Vec3i origin = ComponentPlanCompiler.resolveMassOrigin(mass);
        if (origin == null || door.relativePosition() == null || mass.dimensions() == null) return door;
        int y = origin.y() + 1;
        Vec3i p = door.relativePosition();
        if (p.y() <= origin.y() + 1) return door;
        FormacraftMod.LOGGER.info(
                "alignEntranceToMass: snap door Y {}→{} onto mass floor", p.y(), y);
        return new Component(door.componentType(), door.slotId(), new Vec3i(p.x(), y, p.z()),
                door.dimensions(), door.features(), door.params());
    }

    /** Preserve a flight's actual entrance, including upper-floor Y and wall side. */
    static Component alignStairEntrance(Component door, Component mass, LlmPlan plan) {
        var params = new HashMap<String,Object>(door.params());
        var origin = ComponentPlanCompiler.resolveMassOrigin(mass);
        var rp = door.relativePosition();
        var dims = door.dimensions();
        if (origin == null || rp == null || dims == null) return door;
        String face = String.valueOf(params.getOrDefault("facing", "SOUTH")).toUpperCase(Locale.ROOT);
        if (!params.containsKey("facing")) {
            face = dims.width()==1 && dims.depth()>1
                    ? (Math.abs(rp.x()-origin.x()) <= Math.abs(rp.x()-(origin.x()+mass.dimensions().width()-1)) ? "EAST" : "WEST")
                    : (Math.abs(rp.z()-origin.z()) <= Math.abs(rp.z()-(origin.z()+mass.dimensions().depth()-1)) ? "SOUTH" : "NORTH");
        }
        if (Boolean.TRUE.equals(params.remove("entrance_world_facing"))) {
            // Legacy facade names point inward; portal contracts use world outward normals.
            face = switch(face) { case "EAST" -> "WEST"; case "WEST" -> "EAST";
                case "NORTH" -> "SOUTH"; default -> "NORTH"; };
        } else if (!params.containsKey("stair_connection") && params.containsKey("facing") && mass.dimensions() != null) {
            // GEOMETRY: when an authored non-stair entrance already sits directly on the wall
            // matching the world-outward normal (e.g. facing=WEST at x=origin.x()), keep it on
            // that wall instead of teleporting it to the opposite side of the building.
            int minX = origin.x(), maxX = origin.x() + mass.dimensions().width() - 1;
            int minZ = origin.z(), maxZ = origin.z() + mass.dimensions().depth() - 1;
            if ("WEST".equals(face) && Math.abs(rp.x() - minX) <= 1 && Math.abs(rp.x() - maxX) > 2) {
                face = "EAST";
            } else if ("EAST".equals(face) && Math.abs(rp.x() - maxX) <= 1 && Math.abs(rp.x() - minX) > 2) {
                face = "WEST";
            } else if ("NORTH".equals(face) && Math.abs(rp.z() - minZ) <= 1 && Math.abs(rp.z() - maxZ) > 2) {
                face = "SOUTH";
            } else if ("SOUTH".equals(face) && Math.abs(rp.z() - maxZ) <= 1 && Math.abs(rp.z() - minZ) > 2) {
                face = "NORTH";
            }
        }
        params.put("facing",face);
        boolean side = Set.of("EAST", "WEST").contains(face);
        int width = ComponentParamParsers.intParam(params, 3, "door_width");
        int height = ComponentParamParsers.intParam(params, 3, "door_height");
        int thickness = Math.max(1, ComponentParamParsers.intParam(mass.params(),1,"wall_thickness"));
        int center = side ? rp.z()+dims.depth()/2 : rp.x()+dims.width()/2;
        Object intent = plan==null || plan.proportionHints()==null ? null : plan.proportionHints().get("architecture_intent");
        String intentText = intent instanceof Map<?,?> observation
                ? String.valueOf(observation.get("original_text")) : "";
        // Narrow towers / explicit center-door cues: snap opening to mass mid-face.
        int massSpan = side ? mass.dimensions().depth() : mass.dimensions().width();
        boolean centerCue = intentText.contains("中央入口") || intentText.contains("对称")
                || intentText.contains("钟楼") || intentText.toLowerCase(Locale.ROOT).contains("bell tower")
                || intentText.toLowerCase(Locale.ROOT).contains("gothic");
        if (!params.containsKey("stair_connection") && (centerCue || massSpan <= 12))
            center = side ? origin.z()+mass.dimensions().depth()/2 : origin.x()+mass.dimensions().width()/2;
        int span = side ? mass.dimensions().depth() : mass.dimensions().width();
        int base = side ? origin.z() : origin.x();
        int bay = Math.min(width+2,span);
        // A full opening and its jambs must fit the chosen wall, never spill around a corner.
        int start = Math.max(base,Math.min(base+span-bay,center-bay/2));
        int x = side ? ("EAST".equals(face) ? origin.x() : origin.x()+mass.dimensions().width()-thickness) : start;
        int z = side ? start : ("SOUTH".equals(face) ? origin.z() : origin.z()+mass.dimensions().depth()-thickness);
        // Explicit wall-facing main doors share this alignment path with stair portals.
        // Keep their authored canopy outside the wall; stair portals keep their clearance.
        int canopy = params.containsKey("stair_connection") ? 0
                : Math.max(0, ComponentParamParsers.intParam(params, 0, "canopy_depth", "canopyDepth"));
        canopy = Math.min(canopy, Math.max(1, (side ? mass.dimensions().width() : mass.dimensions().depth()) / 2));
        if ("EAST".equals(face)) x -= canopy;
        if ("SOUTH".equals(face)) z -= canopy;
        params.put("anchor_mode","min_corner");
        params.put("canopy_depth",canopy);
        int openingY = rp.y() + (Boolean.TRUE.equals(params.get("entrance_at_deck_level")) ? 1 : 0);
        return new Component("ENTRANCE",door.slotId(),new Vec3i(x,openingY,z),
                new Dimensions(side ? thickness + canopy : bay,side ? bay : thickness + canopy,height+1),
                door.features(),params);
    }

    private static Dimensions entranceDimensions(Dimensions dims, Map<String, Object> params, GlobalConstraints.Facing facing) {
        int width = ComponentParamParsers.intParam(params, 0, "door_width", "doorWidth");
        if (width <= 0 || dims == null) return dims;
        return facing == GlobalConstraints.Facing.EAST || facing == GlobalConstraints.Facing.WEST
                ? new Dimensions(dims.width(), Math.max(dims.depth(), width+1), dims.height())
                : new Dimensions(Math.max(dims.width(), width+1), dims.depth(), dims.height());
    }

    static void copyFootprintParams(Map<String, Object> from, Map<String, Object> to) {
        if (from == null || to == null) {
            return;
        }
        boolean roofHasCornerLift = hasPositiveCornerLift(to);
        for (String key : List.of(
                "plan_type", "planType",
                "shape", "footprint_shape", "footprintShape",
                "corner_cut", "cornerCut", "cut_corner", "cutCorner", "cut_size",
                "l_corner", "lCorner", "l_cut", "lCut",
                "arm_width", "cross_arm", "cross_arm_width", "armWidth",
                "courtyard_ratio", "courtyardRatio", "court_ratio", "void_ratio", "voidRatio",
                "wall_thickness", "wallThickness",
                "corner_radius", "cornerRadius"
        )) {
            if (from.containsKey(key)) {
                if (roofHasCornerLift
                        && ("shape".equals(key) || "footprint_shape".equals(key) || "footprintShape".equals(key))
                        && !to.containsKey(key)) {
                    String sv = String.valueOf(from.get(key)).trim().toLowerCase(Locale.ROOT);
                    if (!"rectangle".equals(sv) && !"rect".equals(sv) && !"box".equals(sv) && !"square".equals(sv)) {
                        continue;
                    }
                }
                to.put(key, from.get(key));
            }
        }
    }

    private static boolean hasPositiveCornerLift(Map<String, Object> params) {
        if (params == null) return false;
        Object raw = params.get("corner_lift");
        if (raw == null) raw = params.get("cornerLift");
        if (raw instanceof Number n) return n.doubleValue() > 0;
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim()) > 0;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    private static boolean hasRawOverhangKey(Map<String, Object> params) {
        if (params == null) {
            return false;
        }
        for (String key : ComponentParamParsers.keysFor("overhang")) {
            if (key != null && params.containsKey(key) && params.get(key) != null) {
                return true;
            }
        }
        return false;
    }

    static List<String> mergeFeatureLists(List<String> primary, List<String> secondary) {
        List<String> merged = new ArrayList<>();
        if (primary != null) {
            merged.addAll(primary);
        }
        if (secondary != null) {
            for (String feature : secondary) {
                if (feature != null && !merged.contains(feature)) {
                    merged.add(feature);
                }
            }
        }
        return merged;
    }

    private static Component alignCrownToMass(Component llmCrown, Component mass, LlmPlan plan, List<Component> all) {
        Component roof = ComponentSatelliteInference.findRoofForSlot(all, List.of(), ComponentPlanTypes.slotKey(mass));
        if (roof == null) {
            roof = ComponentSatelliteInference.makeRoofComponent(plan, mass, mass.slotId());
        }
        Component template = ComponentSatelliteInference.makeCrownComponent(plan, mass, roof, mass.slotId());
        if (template == null) {
            return CrownGrammarResolver.apply(plan, llmCrown);
        }

        Map<String, Object> params = new HashMap<>();
        if (template.params() != null) {
            params.putAll(template.params());
        }
        if (llmCrown.params() != null) {
            params.putAll(llmCrown.params());
        }
        // Crown always hosts the carrying mass; never inherit the mass's upstream host_id.
        String massId = ComponentPlanTypes.getParamString(mass.params(), "component_id", "componentId");
        if (massId != null) {
            params.put("host_id", massId);
            String crownId = ComponentPlanTypes.getParamString(params, "component_id", "componentId");
            if (crownId == null || massId.equals(crownId) || crownId.equals(massId + "#crown")
                    || isAutoCrownIdForMass(crownId, massId)) {
                params.put("component_id", nextCrownComponentId(massId, all, llmCrown));
            }
        }

        Dimensions templateDims = template.dimensions();
        Dimensions llmDims = llmCrown.dimensions();
        int crownHeight = templateDims != null ? templateDims.height() : 6;
        int crownWidth = templateDims != null ? templateDims.width() : 5;
        if (llmDims != null) {
            if (llmDims.height() > 0) {
                crownHeight = llmDims.height();
            }
            if (llmDims.width() > 0) {
                crownWidth = llmDims.width();
            }
        }

        // Single centered crown may use the mass-top template; multiple crowns or a spire seated
        // atop a tall multi-tier superstructure above the base mass keep their authored position.
        Vec3i position = template.relativePosition();
        if (llmCrown.relativePosition() != null
                && (countCrownsResolvingToMass(all, mass, massId) > 1
                    || (position != null && llmCrown.relativePosition().y() > position.y() + 2))) {
            position = llmCrown.relativePosition();
            if (!params.containsKey("anchor_mode") && mass.params() != null && mass.params().get("anchor_mode") != null) {
                params.put("anchor_mode", mass.params().get("anchor_mode"));
            }
        }

        Component aligned = new Component(
                "CROWN",
                llmCrown.slotId(),
                position,
                new Dimensions(crownWidth, crownWidth, crownHeight),
                mergeFeatureLists(template.features(), llmCrown.features()),
                params
        );
        return CrownGrammarResolver.apply(plan, aligned);
    }

    /** Types that participate in satellite↔mass geometric realignment. */
    private static boolean isSatelliteAlignmentCandidate(String type) {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case "FACADE_WINDOWS", "ENTRANCE",
                 "CROWN", "CUPOLA", "DOME",
                 "FOUNDATION", "TERRACE", "BASE",
                 "PAVING", "CHIMNEY",
                 "DECOR_DETAIL", "DECOR", "ORNAMENT", "SIGNAGE" -> true;
            default -> ComponentPlanTypes.isRoofType(type);
        };
    }

    /**
     * Independent decks/plazas need an authored host — shared slot is not ownership.
     * FOUNDATION/BASE may still align without host_id only when the slot has exactly one MASS_MAIN.
     */
    private static boolean isAuthoredHostOnlyDeck(String type) {
        return "TERRACE".equals(type) || "PAVING".equals(type);
    }

    private static boolean shouldInjectSatelliteHostBinding(String type, String authoredHostId) {
        if (!isSatelliteAlignmentCandidate(type)) {
            return false;
        }
        // Independent decks only stamp host when the plan already declared attachment.
        if (isAuthoredHostOnlyDeck(type)) {
            return authoredHostId != null;
        }
        return true;
    }

    /**
     * Crowns that already host {@code massId}, or share the mass slot with no host yet
     * (they will resolve to this mass during the same realign pass).
     */
    private static int countCrownsResolvingToMass(List<Component> all, Component mass, String massId) {
        if (all == null || mass == null || massId == null) {
            return 0;
        }
        String massSlot = ComponentPlanTypes.slotKey(mass);
        int n = 0;
        for (Component c : all) {
            if (c == null) continue;
            String type = ComponentPlanTypes.normalizeType(c.componentType());
            if (!"CROWN".equals(type) && !"CUPOLA".equals(type) && !"DOME".equals(type)) {
                continue;
            }
            String host = ComponentPlanTypes.getParamString(c.params(), "host_id", "hostId");
            if (massId.equals(host)) {
                n++;
                continue;
            }
            if (host == null && massSlot.equals(ComponentPlanTypes.slotKey(c))) {
                n++;
            }
        }
        return n;
    }

    /** True when id looks like an auto-assigned crown id for {@code massId} ({@code mass#crown} or {@code mass#crown#N}). */
    private static boolean isAutoCrownIdForMass(String crownId, String massId) {
        if (crownId == null || massId == null) {
            return false;
        }
        String prefix = massId + "#crown";
        if (crownId.equals(prefix)) {
            return true;
        }
        if (!crownId.startsWith(prefix + "#")) {
            return false;
        }
        String suffix = crownId.substring(prefix.length() + 1);
        if (suffix.isEmpty()) {
            return false;
        }
        for (int i = 0; i < suffix.length(); i++) {
            if (!Character.isDigit(suffix.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Stable unique crown identity for the carrying mass. First free id is {@code massId#crown},
     * then {@code massId#crown#2}, {@code #3}, … skipping ids already present in {@code all}
     * (except the crown currently being aligned).
     */
    private static String nextCrownComponentId(String massId, List<Component> all, Component current) {
        String base = massId + "#crown";
        if (!crownIdTaken(base, all, current)) {
            return base;
        }
        for (int n = 2; n < 10_000; n++) {
            String candidate = base + "#" + n;
            if (!crownIdTaken(candidate, all, current)) {
                return candidate;
            }
        }
        return base + "#" + System.identityHashCode(current);
    }

    private static boolean crownIdTaken(String id, List<Component> all, Component current) {
        if (all == null || id == null) {
            return false;
        }
        for (Component c : all) {
            if (c == null || c == current) {
                continue;
            }
            String existing = ComponentPlanTypes.getParamString(c.params(), "component_id", "componentId");
            if (id.equals(existing)) {
                return true;
            }
        }
        return false;
    }

}
