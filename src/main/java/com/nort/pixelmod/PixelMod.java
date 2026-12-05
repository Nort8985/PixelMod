package com.nort.pixelmod;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.module.PlayerTransformation;
import com.nort.pixelmod.net.PixelModNetworking;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Common (both sides) entrypoint of PixelMod. */
public final class PixelMod implements ModInitializer {
    public static final String MOD_ID = "pixelmod";
    public static final Logger LOGGER = LoggerFactory.getLogger("PixelMod");

    @Override
    public void onInitialize() {
        PixelModNetworking.registerCommon();

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            PixelModNetworking.tickBroadcastCooldowns();
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                PlayerTransformation.tick(player);
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                server.execute(() -> PixelModNetworking.syncAll(handler.getPlayer())));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                PixelAttachments.remove(handler.getPlayer()));

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LOGGER.info("[PixelMod] server stopped"));

        LOGGER.info("[PixelMod] common bootstrap done");
    }

    public static boolean isTransformed(ServerPlayerEntity player) {
        return PixelAttachments.get(player).getFormType() != PixelForm.HUMAN;
    }
}
