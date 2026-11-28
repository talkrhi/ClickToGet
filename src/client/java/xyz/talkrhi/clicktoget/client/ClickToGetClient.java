package xyz.talkrhi.clicktoget.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;
import xyz.talkrhi.clicktoget.ClickToGet;
import xyz.talkrhi.clicktoget.UseBestToolPayload;

public class ClickToGetClient implements ClientModInitializer {
	private static KeyMapping useBestTool;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(ClickToGet.id("main"));
		useBestTool = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.clicktoget.use_best_tool",
				InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean pressed = false;
			while (useBestTool.consumeClick()) pressed = true;
			if (pressed) keyPressed(client);
		});
	}

	private static void keyPressed(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null || player.isSpectator()) return;

		UseBestToolPayload payload = UseBestToolPayload.nothing();
		HitResult hit = client.hitResult;
		if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
			payload = UseBestToolPayload.block(((BlockHitResult) hit).getBlockPos());
		} else if (hit != null && hit.getType() == HitResult.Type.ENTITY) {
			payload = UseBestToolPayload.entity(((EntityHitResult) hit).getEntity().getId());
		}

		if (ClientPlayNetworking.canSend(UseBestToolPayload.TYPE)) {
			ClientPlayNetworking.send(payload);
		} else {
			ClientFallback.run(client, player, payload);
		}
	}
}
