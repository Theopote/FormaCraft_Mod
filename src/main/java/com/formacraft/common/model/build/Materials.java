package com.formacraft.common.model.build;

/**
 * 材质结构
 */
public class Materials {
    // Null fields preserve omissions through Gson. Getters retain the legacy defaults.
    private String wall;
    private String roof;
    private String floor;
    private String window;
    private String foundation;

    public Materials() {}

    public String getWall() {
        return hasWall() ? wall : "minecraft:stone";
    }

    public boolean hasWall() {
        return wall != null && !wall.isBlank();
    }

    public void setWall(String wall) {
        this.wall = wall;
    }

    public String getRoof() {
        return hasRoof() ? roof : "minecraft:oak_planks";
    }

    public boolean hasRoof() {
        return roof != null && !roof.isBlank();
    }

    public void setRoof(String roof) {
        this.roof = roof;
    }

    public String getFloor() {
        return hasFloor() ? floor : "minecraft:oak_planks";
    }

    public boolean hasFloor() {
        return floor != null && !floor.isBlank();
    }

    public void setFloor(String floor) {
        this.floor = floor;
    }

    public String getWindow() {
        return hasWindow() ? window : "minecraft:glass_pane";
    }

    public boolean hasWindow() {
        return window != null && !window.isBlank();
    }

    public void setWindow(String window) {
        this.window = window;
    }

    public String getFoundation() {
        return hasFoundation() ? foundation : "minecraft:stone";
    }

    public boolean hasFoundation() {
        return foundation != null && !foundation.isBlank();
    }

    public void setFoundation(String foundation) {
        this.foundation = foundation;
    }
}

