package com.formacraft.common.build;

/** Diagnostic provenance only; never grants permission to edit a program or world. */
public record GeometrySource(String componentPath, String slotId, String node, String instance,
                             String path, String producer,
                             @com.fasterxml.jackson.annotation.JsonIgnore PreviewData previewData) {
    /** Server-owned, in-memory diagnostic data. Never part of a plan or a block identity. */
    public interface PreviewData {}
    public GeometrySource(String componentPath,String slotId,String node,String instance,String path,String producer) {
        this(componentPath,slotId,node,instance,path,producer,null);
    }

    public static GeometrySource generated(String producer) {
        return new GeometrySource(null, null, null, null, null, producer);
    }
}
