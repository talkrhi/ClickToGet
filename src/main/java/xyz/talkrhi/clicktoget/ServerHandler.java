package xyz.talkrhi.clicktoget;

import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBlockTags;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalItemTags;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

public class ServerHandler {
	private static final int COOLDOWN_TICKS = 4;
	private static final Map<UUID, Integer> lastUse = new HashMap<>();
	private static Map<RecipeHolder<CraftingRecipe>, ItemStack> recipeCache;

	private enum CraftResult { CRAFTED, NEEDS_TABLE, FAILED }

	public static void handle(ServerPlayer player, UseBestToolPayload payload) {
		if (player.isSpectator() || !player.isAlive()) return;

		int tick = player.level().getServer().getTickCount();
		Integer last = lastUse.put(player.getUUID(), tick);
		if (last != null && tick >= last && tick - last < COOLDOWN_TICKS) return;

		ServerLevel level = player.level();
		switch (payload.aim()) {
			case BLOCK -> {
				BlockPos pos = payload.pos();
				BlockState state = level.isLoaded(pos) ? level.getBlockState(pos) : null;
				if (state == null || state.isAir() || !player.isWithinBlockInteractionRange(pos, 1.0)) {
					tell(player, "no_target");
				} else {
					useOnBlock(player, pos, state);
				}
			}
			case ENTITY -> {
				Entity entity = level.getEntity(payload.entityId());
				if (entity == null || !entity.isAlive() || !player.isWithinEntityInteractionRange(entity, 3.0)) {
					tell(player, "no_target");
				} else {
					useOnMob(player, entity);
				}
			}
			case NOTHING -> {
				ClickToGetConfig config = ClickToGetConfig.get();
				LivingEntity enemy = config.weaponWhenEnemiesNearby ? ToolPicker.findNearbyEnemy(player, config.enemySearchRadius) : null;
				if (enemy == null) {
					tell(player, "no_target");
				} else {
					useOnMob(player, enemy);
				}
			}
		}
	}

	public static void forget(ServerPlayer player) {
		lastUse.remove(player.getUUID());
	}

	public static void clearRecipeCache() {
		recipeCache = null;
	}

	private static void useOnBlock(ServerPlayer player, BlockPos pos, BlockState state) {
		Component name = state.getBlock().getName();
		float hardness = state.getDestroySpeed(player.level(), pos);
		if (hardness < 0) {
			tell(player, "unbreakable", name);
			return;
		}
		if (hardness == 0) {
			tell(player, "instant", name);
			return;
		}

		int slot = ToolPicker.findBestTool(player, state);
		if (slot >= 0) {
			equip(player, slot);
			return;
		}

		CraftResult result = tryCraft(player, stack -> ToolPicker.toolScore(player, stack, state));
		if (result == CraftResult.NEEDS_TABLE) {
			tell(player, "needs_table");
		} else if (result == CraftResult.FAILED) {
			tell(player, "no_tool", name);
		}
	}

	private static void useOnMob(ServerPlayer player, Entity target) {
		int slot = ToolPicker.findBestWeapon(player, target);
		if (slot < 0) {
			CraftResult result = tryCraft(player, stack -> ToolPicker.weaponScore(player, stack, target));
			if (result == CraftResult.CRAFTED) return;

			slot = ToolPicker.findFallbackWeapon(player, target);
			if (slot < 0) {
				tell(player, result == CraftResult.NEEDS_TABLE ? "needs_table" : "no_weapon");
				return;
			}
		}
		equip(player, slot);
	}

	private static void equip(ServerPlayer player, int slot) {
		Inventory inventory = player.getInventory();
		Component name = inventory.getItem(slot).getHoverName();
		if (slot == inventory.getSelectedSlot()) {
			tell(player, "already_holding", name);
			return;
		}

		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
		} else {
			inventory.pickSlot(slot);
		}
		sendSelectedSlot(player);
		tell(player, "equipped", name);
	}

	private static CraftResult tryCraft(ServerPlayer player, ToDoubleFunction<ItemStack> scorer) {
		ClickToGetConfig config = ClickToGetConfig.get();
		if (!config.allowCrafting) return CraftResult.FAILED;

		Map<RecipeHolder<CraftingRecipe>, ItemStack> recipes = getRecipes(player);
		List<RecipeHolder<CraftingRecipe>> options = new ArrayList<>();
		for (Map.Entry<RecipeHolder<CraftingRecipe>, ItemStack> entry : recipes.entrySet()) {
			if (scorer.applyAsDouble(entry.getValue()) >= 0) options.add(entry.getKey());
		}
		if (options.isEmpty()) return CraftResult.FAILED;

		CraftingPlanner planner = new CraftingPlanner(recipes, config, player.level());
		boolean hasTable = hasCraftingTable(player, config);
		List<ItemStack> inventory = player.getInventory().getNonEquipmentItems();

		options.sort((a, b) -> {
			ItemStack x = recipes.get(a);
			ItemStack y = recipes.get(b);
			int byScore = Double.compare(scorer.applyAsDouble(y), scorer.applyAsDouble(x));
			return byScore != 0 ? byScore : Integer.compare(durability(y), durability(x));
		});
		CraftingPlanner.Plan plan = firstWorkingPlan(planner, options, inventory, hasTable, false);

		if (plan == null) {
			options.sort((a, b) -> {
				ItemStack x = recipes.get(a);
				ItemStack y = recipes.get(b);
				int byDurability = Integer.compare(durability(x), durability(y));
				return byDurability != 0 ? byDurability : Double.compare(scorer.applyAsDouble(x), scorer.applyAsDouble(y));
			});
			plan = firstWorkingPlan(planner, options, inventory, hasTable, true);
		}

		if (plan == null) {
			return planner.wasTableMissing() ? CraftResult.NEEDS_TABLE : CraftResult.FAILED;
		}
		applyPlan(player, plan);
		return CraftResult.CRAFTED;
	}

	private static CraftingPlanner.Plan firstWorkingPlan(CraftingPlanner planner, List<RecipeHolder<CraftingRecipe>> options,
			List<ItemStack> inventory, boolean hasTable, boolean allowProtected) {
		for (RecipeHolder<CraftingRecipe> option : options) {
			CraftingPlanner.Plan plan = planner.plan(option, inventory, hasTable, allowProtected);
			if (plan != null) return plan;
		}
		return null;
	}

	private static int durability(ItemStack stack) {
		return stack.isDamageableItem() ? stack.getMaxDamage() : Integer.MAX_VALUE;
	}

	private static void applyPlan(ServerPlayer player, CraftingPlanner.Plan plan) {
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < plan.items.size(); slot++) {
			if (!ItemStack.matches(inventory.getItem(slot), plan.items.get(slot))) {
				inventory.setItem(slot, plan.items.get(slot));
			}
		}

		int last = plan.crafted.size() - 1;
		for (int i = 0; i <= last; i++) {
			RecipeHolder<CraftingRecipe> recipe = plan.crafted.get(i);
			CraftingInput input = plan.inputs.get(i);
			ItemStack output = i == last ? plan.result : recipe.value().assemble(input);
			output.onCraftedBy(player, output.getCount());
			player.triggerRecipeCrafted(recipe, input.items());
			player.awardRecipes(List.of(recipe));
		}

		int hotbarSlot = inventory.getSuitableHotbarSlot();
		ItemStack previous = inventory.getItem(hotbarSlot);
		inventory.setItem(hotbarSlot, plan.result);
		inventory.setSelectedSlot(hotbarSlot);
		if (!previous.isEmpty()) inventory.placeItemBackInInventory(previous);
		for (ItemStack extra : plan.extras) inventory.placeItemBackInInventory(extra);
		sendSelectedSlot(player);

		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.2F);
		tell(player, "crafted", plan.result.getHoverName());
	}

	private static void sendSelectedSlot(ServerPlayer player) {
		player.connection.send(new ClientboundSetHeldSlotPacket(player.getInventory().getSelectedSlot()));
		player.inventoryMenu.broadcastChanges();
	}

	private static boolean hasCraftingTable(ServerPlayer player, ClickToGetConfig config) {
		if (!config.requireCraftingTable) return true;
		if (player.getInventory().contains(stack -> stack.is(Items.CRAFTING_TABLE) || stack.is(ConventionalItemTags.PLAYER_WORKSTATIONS_CRAFTING_TABLES))) {
			return true;
		}

		int r = config.craftingTableSearchRadius;
		BlockPos feet = player.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-r, -r, -r), feet.offset(r, r, r))) {
			BlockState state = player.level().getBlockState(pos);
			if (state.is(Blocks.CRAFTING_TABLE) || state.is(ConventionalBlockTags.PLAYER_WORKSTATIONS_CRAFTING_TABLES)) return true;
		}
		return false;
	}

	private static Map<RecipeHolder<CraftingRecipe>, ItemStack> getRecipes(ServerPlayer player) {
		ServerLevel level = player.level();
		if (recipeCache == null) {
			recipeCache = new LinkedHashMap<>();
			ContextMap context = SlotDisplayContext.fromLevel(level);
			for (RecipeHolder<CraftingRecipe> holder : level.recipeAccess().getAllOfType(RecipeType.CRAFTING)) {
				CraftingRecipe recipe = holder.value();
				if (recipe.isSpecial() || !(recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe)) continue;
				ItemStack output = getOutput(recipe, context);
				if (!output.isEmpty()) recipeCache.put(holder, output);
			}
		}

		if (!level.getGameRules().get(GameRules.LIMITED_CRAFTING)) return recipeCache;
		Map<RecipeHolder<CraftingRecipe>, ItemStack> unlocked = new LinkedHashMap<>();
		for (Map.Entry<RecipeHolder<CraftingRecipe>, ItemStack> entry : recipeCache.entrySet()) {
			if (player.getRecipeBook().contains(entry.getKey().id())) unlocked.put(entry.getKey(), entry.getValue());
		}
		return unlocked;
	}

	private static ItemStack getOutput(CraftingRecipe recipe, ContextMap context) {
		try {
			for (RecipeDisplay display : recipe.display()) {
				ItemStack stack = display.result().resolveForFirstStack(context);
				if (!stack.isEmpty()) return stack;
			}
		} catch (RuntimeException e) {
			ClickToGet.LOGGER.debug("Couldn't read the output of a recipe", e);
		}
		return ItemStack.EMPTY;
	}

	private static void tell(ServerPlayer player, String key, Object... args) {
		player.sendOverlayMessage(Component.translatable("clicktoget.message." + key, args));
	}
}
