package com.nort.pixelmod.client.net;

import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;

/**
 * Client side of the network layer.
 *
 * <p>Receives authoritative state from the server and stores it in the client-side
 * {@link PixelAttachments}; the renderer only ever reads that state. Nothing here decides game
 * rules — the server is the single authority.</p>
 */
public final class ClientNetworking {
    private static double markerX;
    private static double markerY;
    private static double markerZ;
    private static boolean markerVisible;

    private ClientNetworking() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PixelPayloads.SyncPayload.ID, (payload, context) -> {
            MinecraftClient client = context.client();
            client.execute(() -> apply(payload));
        });
        ClientPlayNetworking.registerGlobalReceiver(PixelPayloads.EffectPayload.ID, (payload, context) -> {
            MinecraftClient client = context.client();
            client.execute(() -> effect(client, payload));
        });
        ClientPlayNetworking.registerGlobalReceiver(PixelPayloads.TeleportMarkerPayload.ID, (payload, context) -> {
            markerX = payload.x();
            markerY = payload.y();
            markerZ = payload.z();
            markerVisible = payload.visible();
        });
    }

    private static void apply(PixelPayloads.SyncPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientWorld world = client.world;
        if (world == null) {
            return;
        }
        Entity entity = world.getEntityById(payload.entityId());
        if (entity == null) {
            return;
        }
        if (!(entity instanceof net.minecraft.entity.player.PlayerEntity player)) {
            return;
        }
        PlayerPixels pixels = PixelAttachments.get(player);
        FormData data = PixelPayloads.toFormData(payload);
        PixelForm previous = pixels.getFormType();
        pixels.setForm(data);
        if (previous != data.form()) {
            // Geometry and hitbox changed: drop cached voxels for this player only.
            VoxelModelCache.evict(payload.entityId());
            if (entity instanceof ClientPlayerEntity local && local == client.player) {
                local.calculateDimensions();
            }
        }
        if (data.form() == PixelForm.HUMAN) {
            VoxelModelCache.evict(payload.entityId());
        }
    }

    private static void effect(MinecraftClient client, PixelPayloads.EffectPayload payload) {
        ClientWorld world = client.world;
        if (world == null) {
            return;
        }
        Entity entity = world.getEntityById(payload.entityId());
        if (entity == null) {
            return;
        }
        if (!(entity instanceof net.minecraft.entity.player.PlayerEntity player)) {
            return;
        }
        PlayerPixels pixels = PixelAttachments.peek(player);
        if (pixels == null) {
            return;
        }
        switch (payload.effect()) {
            case 0 -> pixels.setBurst(entity.getX(), entity.getY(), entity.getZ(), payload.strength(), 16);
            case 1 -> pixels.setDissolveTicks((int) payload.strength());
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ senders

    public static void sendAction(int actionId) {
        if (ClientPlayNetworking.canSend(PixelPayloads.ActionPayload.ID)) {
            ClientPlayNetworking.send(new PixelPayloads.ActionPayload(actionId));
        }
    }

    public static void sendMobCopy(int entityId) {
        if (ClientPlayNetworking.canSend(PixelPayloads.MobCopyPayload.ID)) {
            ClientPlayNetworking.send(new PixelPayloads.MobCopyPayload(entityId));
        }
    }

    public static boolean markerVisible() {
        return markerVisible;
    }

    public static double[] marker() {
        return new double[]{markerX, markerY, markerZ};
    }
}
