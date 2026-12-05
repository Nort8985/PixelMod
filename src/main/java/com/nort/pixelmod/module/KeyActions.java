package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PixelForm;

/**
 * Logical actions triggered by keys. The client sends the action id to the server, which
 * validates it and mutates the player's authoritative state.
 */
public enum KeyActions {
    /** V — toggle the ability (enable / disable) or return from any special form. */
    TOGGLE_ABILITY(0),
    /** B — water puddle toggle. */
    TOGGLE_PUDDLE(1),
    /** R — teleport to the block the player is looking at. */
    TELEPORT(2),
    /** C — compress the swarm into a single small cube. */
    TOGGLE_CUBE(3),
    /** G — slime form (wall/ceiling crawling). */
    TOGGLE_SLIME(4),
    /** X — disguise as the block in the main hand. */
    TOGGLE_BLOCK(5),
    /** Shift on water (client) — return to human form and start swimming. */
    LEAVE_WATER_FORM(6),
    /** Shift + right click on water — re-activate the swarm and resurface. */
    SURFACE(7),
    /** Right click on a mob while the ability is active. */
    COPY_MOB(8);

    private final int id;

    KeyActions(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public static KeyActions byId(int id) {
        for (KeyActions action : values()) {
            if (action.id == id) {
                return action;
            }
        }
        return null;
    }

    /** True when the action is only interesting while the ability is enabled. */
    public boolean requiresAbility() {
        return this == COPY_MOB || this == TOGGLE_PUDDLE || this == TELEPORT || this == TOGGLE_CUBE
                || this == TOGGLE_SLIME || this == TOGGLE_BLOCK || this == SURFACE;
    }

    /** Forms this action is allowed to start from. */
    public boolean accepts(PixelForm current) {
        return switch (this) {
            case TOGGLE_ABILITY -> true;
            case COPY_MOB, TELEPORT -> current == PixelForm.VOXEL || current == PixelForm.CUBE || current == PixelForm.SLIME;
            case TOGGLE_PUDDLE -> current == PixelForm.VOXEL || current == PixelForm.PUDDLE;
            case TOGGLE_CUBE -> current == PixelForm.VOXEL || current == PixelForm.CUBE;
            case TOGGLE_SLIME -> current == PixelForm.VOXEL || current == PixelForm.SLIME;
            case TOGGLE_BLOCK -> current == PixelForm.VOXEL || current == PixelForm.BLOCK;
            case LEAVE_WATER_FORM, SURFACE -> true;
        };
    }
}
