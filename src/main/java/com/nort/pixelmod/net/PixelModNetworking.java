package com.nort.pixelmod.net;

import com.nort.pixelmod.PixelMod;
import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.module.KeyActions;
import com.nort.pixelmod.module.MobTransformation;
import com.nort.pixelmod.module.PlayerTransformation;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Network layer. The server owns all state; clients only send intents.
 */
public final class PixelModNetworking {
    /** How often (in ticks) the full state of every transformed player is re-broadcast. */
    public static final int SYNC_INTERVAL = 20;
    private static final Map<UUID, Integer> BROADCAST_COOLDOWN = new HashMap<>();

    private PixelModNetworking() {
    }

    public static void registerCommon() {
        PayloadTypeRegistry.playC2S().register(PixelPayloads.ActionPayload.ID, PixelPayloads.ActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PixelPayloads.MobCopyPayload.ID, PixelPayloads.MobCopyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PixelPayloads.SyncPayload.ID, PixelPayloads.SyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PixelPayloads.EffectPayload.ID, PixelPayloads.EffectPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PixelPayloads.TeleportMarkerPayload.ID, PixelPayloads.TeleportMarkerPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PixelPayloads.ActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                KeyActions action = KeyActions.byId(payload.actionId());
                if (action == null) {
                    return;
                }
                PlayerTransformation.request(player, action);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(PixelPayloads.MobCopyPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                Entity target = player.getServerWorld().getEntityById(payload.entityId());
                if (target == null) {
                    return;
                }
                if (target.squaredDistanceTo(player) > 64.0D) {
                    return;
                }
                PixelForm form = PixelAttachments.get(player).getFormType();
                if (form == PixelForm.HUMAN) {
                    return;
                }
                PlayerTransformation.copyMob(player, target);
            });
        });
    }

    /** Sends the authoritative state of {@code player} to everybody (including the player). */
    public static void broadcast(ServerPlayerEntity player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        PixelPayloads.SyncPayload payload = buildSync(player);
        for (ServerPlayerEntity viewer : server.getPlayerManager().getPlayerList()) {
            ServerPlayNetworking.send(viewer, payload);
        }
        BROADCAST_COOLDOWN.put(player.getUuid(), 10);
    }

    /** Throttled broadcast (used by per-tick water/boat effects). */
    public static void broadcastIfNeeded(ServerPlayerEntity player) {
        Integer cooldown = BROADCAST_COOLDOWN.get(player.getUuid());
        if (cooldown == null || cooldown <= 0) {
            broadcast(player);
        } else {
            BROADCAST_COOLDOWN.put(player.getUuid(), cooldown - 1);
        }
    }

    public static void tickBroadcastCooldowns() {
        BROADCAST_COOLDOWN.entrySet().removeIf(entry -> {
            if (entry.getValue() <= 0) {
                return true;
            }
            entry.setValue(entry.getValue() - 1);
            return false;
        });
    }

    /** Sends the state of every player to a freshly joined player. */
    public static void syncAll(ServerPlayerEntity target) {
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        for (ServerPlayerEntity other : server.getPlayerManager().getPlayerList()) {
            ServerPlayNetworking.send(target, buildSync(other));
        }
    }

    public static PixelPayloads.SyncPayload buildSync(ServerPlayerEntity player) {
        PlayerPixels pixels = PixelAttachments.get(player);
        FormData data = pixels.getForm();
        return new PixelPayloads.SyncPayload(player.getId(), data.form(), data.blockState(), data.entityType(),
                data.entityData(), data.anim());
    }

    /** Server -> client: play a transient effect. */
    public static void sendEffect(ServerPlayerEntity player, int effect, float strength) {
        PixelPayloads.EffectPayload payload = new PixelPayloads.EffectPayload(player.getId(), effect, strength);
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        for (ServerPlayerEntity viewer : server.getPlayerManager().getPlayerList()) {
            ServerPlayNetworking.send(viewer, payload);
        }
    }

    /** Server -> one client: teleport marker. */
    public static void sendMarker(ServerPlayerEntity player, double x, double y, double z, boolean visible) {
        ServerPlayNetworking.send(player, new PixelPayloads.TeleportMarkerPayload(x, y, z, visible));
    }

    /** Client -> server helper (called from the client module). */
    public static void sendActionToServer(int actionId) {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new PixelPayloads.ActionPayload(actionId));
    }

    public static void sendMobCopyToServer(int entityId) {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new PixelPayloads.MobCopyPayload(entityId));
    }

    /** Applies a sync payload on the client. */
    public static void applySync(net.minecraft.client.world.ClientWorld world, PixelPayloads.SyncPayload payload) {
        if (world == null) {
            return;
        }
        Entity entity = world.getEntityById(payload.entityId());
        if (entity instanceof net.minecraft.entity.player.PlayerEntity player) {
            PlayerPixels pixels = PixelAttachments.get(player);
            pixels.setForm(PixelPayloads.toFormData(payload));
            pixels.setAbilityEnabled(payload.form() != PixelForm.HUMAN);
        }
    }
}
