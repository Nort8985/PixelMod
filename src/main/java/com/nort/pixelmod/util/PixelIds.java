package com.nort.pixelmod.util;

import net.minecraft.util.Identifier;

public final class PixelIds {
    public static final String MOD_ID = "pixelmod";

    private PixelIds() {
    }

    public static Identifier of(String path) {
        return Identifier.of(MOD_ID, path);
    }

    public static Identifier vanilla(String path) {
        return Identifier.ofVanilla(path);
    }
}
