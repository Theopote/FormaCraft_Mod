package com.formacraft.common.model.build;

/**
 * 建筑风格选项
 * BuildingSpec 2.0 版本的标准风格参数
 * 统一管理所有风格/结构扩展参数
 */
public class StyleOptions {
    // Null fields preserve omissions through Gson. Getters retain the legacy defaults.
    private String doorStyle;       // single / double / arched / none
    private String roofType;          // flat / gable / cone / pyramid / hipped
    private String bridgeType = "flat";        // flat / arched / suspension / beam / rope
    private Double windowRatio;          // 0.0 ~ 1.0
    private String windowStyle;       // pane / fence / stained
    private String wallPattern;    // uniform / striped / gradient / random

    public StyleOptions() {}

    public String getDoorStyle() {
        return hasDoorStyle() ? doorStyle : "single";
    }

    public boolean hasDoorStyle() {
        return doorStyle != null && !doorStyle.isBlank();
    }

    public void setDoorStyle(String doorStyle) {
        this.doorStyle = doorStyle;
    }

    public String getRoofType() {
        return hasRoofType() ? roofType : "flat";
    }

    public boolean hasRoofType() {
        return roofType != null && !roofType.isBlank();
    }

    public void setRoofType(String roofType) {
        this.roofType = roofType;
    }

    public String getBridgeType() {
        return bridgeType;
    }

    public void setBridgeType(String bridgeType) {
        this.bridgeType = bridgeType;
    }

    public double getWindowRatio() {
        return hasWindowRatio() ? windowRatio : 0.3;
    }

    public boolean hasWindowRatio() {
        return windowRatio != null && Double.isFinite(windowRatio);
    }

    public void setWindowRatio(double windowRatio) {
        this.windowRatio = windowRatio;
    }

    public String getWindowStyle() {
        return hasWindowStyle() ? windowStyle : "pane";
    }

    public boolean hasWindowStyle() {
        return windowStyle != null && !windowStyle.isBlank();
    }

    public void setWindowStyle(String windowStyle) {
        this.windowStyle = windowStyle;
    }

    public String getWallPattern() {
        return hasWallPattern() ? wallPattern : "uniform";
    }

    public boolean hasWallPattern() {
        return wallPattern != null && !wallPattern.isBlank();
    }

    public void setWallPattern(String wallPattern) {
        this.wallPattern = wallPattern;
    }
}

