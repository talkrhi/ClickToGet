package xyz.talkrhi.clicktoget.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.state.BlockState;
import xyz.talkrhi.clicktoget.ToolPicker;
import xyz.talkrhi.clicktoget.UseBestToolPayload;

class ClientFallback {
	private static final double ENEMY_RADIUS = 8.0;

	static void run(Minecraft client, LocalPlayer player, UseBestToolPayload payload) {
		ClientLevel level = client.level;
		if (level == null) return;

		int slot;
		if (payload.aim() == UseBestToolPayload.Aim.BLOCK) {
			BlockState state = level.getBlockState(payload.pos());
			float hardness = state.getDestroySpeed(level, payload.pos());
			if (state.isAir()) {
				tell(player, "no_target");
				return;
			} else if (hardness < 0) {
				tell(player, "unbreakable", state.getBlock().getName());
				return;
			} else if (hardness == 0) {
				tell(player, "instant", state.getBlock().getName());
				return;
			}
			slot = ToolPicker.findBestTool(player, state);
		} else {
			Entity target = payload.aim() == UseBestToolPayload.Aim.ENTITY
					? level.getEntity(payload.entityId())
					: ToolPicker.findNearbyEnemy(player, ENEMY_RADIUS);
			if (target == null) {
				tell(player, "no_target");
				return;
			}
			slot = ToolPicker.findBestWeapon(player, target);
			if (slot < 0) slot = ToolPicker.findFallbackWeapon(player, target);
		}

		if (slot < 0) {
			tell(player, "server_missing");
		} else {
			equip(client, player, slot);
		}
	}

	private static void equip(Minecraft client, LocalPlayer player, int slot) {
		Inventory inventory = player.getInventory();
		Component name = inventory.getItem(slot).getHoverName();
		if (slot == inventory.getSelectedSlot()) {
			tell(player, "already_holding", name);
			return;
		}

		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
		} else {
			int hotbarSlot = inventory.getSuitableHotbarSlot();
			client.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, hotbarSlot, ContainerInput.SWAP, player);
			inventory.setSelectedSlot(hotbarSlot);
		}
		tell(player, "equipped", name);
	}

	private static void tell(LocalPlayer player, String key, Object... args) {
		player.sendOverlayMessage(Component.translatable("clicktoget.message." + key, args));
	}
}
