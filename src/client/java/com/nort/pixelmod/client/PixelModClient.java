package com.nort.pixelmod.client;

import com.nort.pixelmod.client.input.KeybindHandler;
import com.nort.pixelmod.client.net.ClientNetworking;
import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;

/** Client entrypoint of PixelMod: input, networking and render caches. */
public final class PixelModClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        KeybindHandler.register();
        ClientNetworking.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.world == null) {
                return;
            }
            KeybindHandler.tick(client);
            VoxelModelCache.tick();
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            com.nort.pixelmod.core.PixelAttachments.clearClient();
            VoxelModelCache.clear();
        });

    }

    /** Available for the debug overlay: number of cached voxel bodies. */
    public static int cachedBodies() {
        return VoxelModelCache.cachedCount();
    }

    /** Current client tick, exposed for animation phases. */
    public static float ageTicks() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client.world == null ? 0.0F : client.world.getTimeOfDay();
    }
}
