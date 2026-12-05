package com.formacraft.common.component;

/** One diagnostic attached to a {@link ComponentGenerationOutcome}. */
public record GenerationDiagnostic(String code, String message,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        com.formacraft.common.llm.dto.CapabilityGap capabilityGap) {
    public GenerationDiagnostic(String code,String message){this(code,message,null);}
    public GenerationDiagnostic {
        code = code == null ? "" : code;
        message = message == null ? "" : message;
    }
}
