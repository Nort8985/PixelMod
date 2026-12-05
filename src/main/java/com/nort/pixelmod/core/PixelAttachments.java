package com.nort.pixelmod.core;

import net.minecraft.entity.player.PlayerEntity;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Registry of {@link PlayerPixels} instances. Backed by a weak map so players that unload
 * are collected automatically (no leaks on servers with many players).
 */
public final class PixelAttachments {
    private static final Map<PlayerEntity, PlayerPixels> MAP = new WeakHashMap<>();

    private PixelAttachments() {
    }

    public static PlayerPixels get(PlayerEntity player) {
        return MAP.computeIfAbsent(player, p -> new PlayerPixels());
    }

    public static PlayerPixels peek(PlayerEntity player) {
        return MAP.get(player);
    }

    public static void remove(PlayerEntity player) {
        MAP.remove(player);
    }

    public static PixelForm formOf(PlayerEntity player) {
        PlayerPixels pixels = peek(player);
        return pixels == null ? PixelForm.HUMAN : pixels.getFormType();
    }
}
