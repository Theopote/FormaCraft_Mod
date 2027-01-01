package com.formacraft.server.generation.typology.interpreter;

import com.formacraft.common.typology.TypologyGenerationException;
import com.formacraft.server.generation.structure.util.StructureSpecParsers;
import java.util.List;
import java.util.Map;

/** Validate and normalize integer parameters before the template can clamp or round them. */
record PlanDimensionValidator(String typologyId, String errorCode, Map<String, Object> params) {
    int axis(String key, int fallback, int min, int max, boolean odd) {
        Integer value = params.containsKey(key) ? StructureSpecParsers.intValueOrNull(params.get(key)) : Integer.valueOf(fallback);
        boolean truncated = params.get(key) instanceof Number number && value != null
                && number.doubleValue() != value.doubleValue();
        if (truncated || value == null || value < min || value > max || (odd && value % 2 == 0)) {
            String message = key + " 需为 " + min + " 至 " + max + (odd ? " 的奇数" : " 的整数");
            throw new TypologyGenerationException(typologyId, errorCode, message, List.of(message));
        }
        params.put(key, value);
        return value;
    }
}
