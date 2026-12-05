package com.nort.pixelmod.core;

import net.minecraft.entity.player.PlayerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Registry of {@link PlayerPixels} instances.
 *
 * <p>Two indexes are kept: a weak map keyed by the player instance (server side, and the local
 * player on the client) and a UUID map used by the client renderer which only knows an entity id
 * through the render state. The UUID map is cleared on disconnect by {@link #clearClient()}.</p>
 */
public final class PixelAttachments {
    private static final Map<PlayerEntity, PlayerPixels> MAP = new WeakHashMap<>();
    /** Client-side: remote players by UUID (kept alive on purpose, cleared on world unload). */
    private static final Map<UUID, PlayerPixels> CLIENT = new HashMap<>();
    /** Client-side: entity id -> UUID, filled when a sync payload arrives. */
    private static final Map<Integer, UUID> CLIENT_IDS = new HashMap<>();

    private PixelAttachments() {
    }

    public static PlayerPixels get(PlayerEntity player) {
        return MAP.computeIfAbsent(player, p -> {
            PlayerPixels pixels = new PlayerPixels();
            CLIENT.put(p.getUuid(), pixels);
            CLIENT_IDS.put(p.getId(), p.getUuid());
            return pixels;
        });
    }

    public static PlayerPixels peek(PlayerEntity player) {
        return MAP.get(player);
    }

    public static void remove(PlayerEntity player) {
        MAP.remove(player);
        CLIENT.remove(player.getUuid());
        CLIENT_IDS.remove(player.getId());
    }

    public static PixelForm formOf(PlayerEntity player) {
        PlayerPixels pixels = peek(player);
        return pixels == null ? PixelForm.HUMAN : pixels.getFormType();
    }

    /** Called by the client renderer with the render state's entity id. */
    public static PixelForm formOfClient(int entityId) {
        UUID uuid = CLIENT_IDS.get(entityId);
        if (uuid == null) {
            return PixelForm.HUMAN;
        }
        PlayerPixels pixels = CLIENT.get(uuid);
        return pixels == null ? PixelForm.HUMAN : pixels.getFormType();
    }

    /** Client: registers a remote player's pixels and binds them to a render-state entity id. */
    public static PlayerPixels bindClient(int entityId, UUID uuid) {
        CLIENT_IDS.put(entityId, uuid);
        return CLIENT.computeIfAbsent(uuid, u -> new PlayerPixels());
    }

    public static PlayerPixels clientPixels(int entityId) {
        UUID uuid = CLIENT_IDS.get(entityId);
        return uuid == null ? null : CLIENT.get(uuid);
    }

    public static void clearClient() {
        CLIENT.clear();
        CLIENT_IDS.clear();
    }
}
