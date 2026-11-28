package xyz.talkrhi.clicktoget;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.ToDoubleFunction;

public class ToolPicker {
	public static int findBestTool(Player player, BlockState state) {
		return findBest(player, stack -> toolScore(player, stack, state));
	}

	public static int findBestWeapon(Player player, Entity target) {
		return findBest(player, stack -> weaponScore(player, stack, target));
	}

	public static int findFallbackWeapon(Player player, Entity target) {
		double fists = damagePerSecond(player, ItemStack.EMPTY, null);
		return findBest(player, stack -> {
			if (stack.isEmpty()) return -1;
			double dps = damagePerSecond(player, stack, target);
			return dps > fists ? dps : -1;
		});
	}

	public static double toolScore(Player player, ItemStack stack, BlockState state) {
		if (stack.isEmpty()) return -1;
		if (state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state)) return -1;
		float speed = stack.getDestroySpeed(state);
		if (speed <= 1.0F) return -1;
		return speed + attributeWith(player, stack, Attributes.MINING_EFFICIENCY);
	}

	public static double weaponScore(Player player, ItemStack stack, Entity target) {
		if (stack.is(ItemTags.WEAPON_ENCHANTABLE) || stack.is(ItemTags.TRIDENT_ENCHANTABLE)) {
			return damagePerSecond(player, stack, target);
		}
		return -1;
	}

	public static LivingEntity findNearbyEnemy(Player player, double radius) {
		LivingEntity closest = null;
		double closestDistance = radius * radius;
		for (LivingEntity mob : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius))) {
			if (mob instanceof Enemy && mob.isAlive()) {
				double distance = mob.distanceToSqr(player);
				if (distance <= closestDistance) {
					closest = mob;
					closestDistance = distance;
				}
			}
		}
		return closest;
	}

	private static int findBest(Player player, ToDoubleFunction<ItemStack> scorer) {
		Inventory inventory = player.getInventory();
		int selected = inventory.getSelectedSlot();
		int bestSlot = -1;
		double bestScore = 0;
		boolean bestIsBreaking = false;

		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			double score = scorer.applyAsDouble(stack);
			if (score < 0) continue;

			boolean breaking = stack.nextDamageWillBreak();
			boolean better;
			if (bestSlot == -1) {
				better = true;
			} else if (breaking != bestIsBreaking) {
				better = bestIsBreaking;
			} else {
				better = score > bestScore || (score == bestScore && slot == selected);
			}

			if (better) {
				bestSlot = slot;
				bestScore = score;
				bestIsBreaking = breaking;
			}
		}
		return bestSlot;
	}

	private static double damagePerSecond(Player player, ItemStack stack, Entity target) {
		double damage = attributeWith(player, stack, Attributes.ATTACK_DAMAGE);
		if (target != null && player.level() instanceof ServerLevel level) {
			damage = EnchantmentHelper.modifyDamage(level, stack, target, player.damageSources().playerAttack(player), (float) damage);
		}
		return damage * attributeWith(player, stack, Attributes.ATTACK_SPEED);
	}

	private static double attributeWith(Player player, ItemStack stack, Holder<Attribute> attribute) {
		AttributeInstance instance = new AttributeInstance(attribute, changed -> {});
		instance.setBaseValue(player.getAttributeBaseValue(attribute));
		stack.forEachModifier(EquipmentSlot.MAINHAND, (type, modifier) -> {
			if (type.value() == attribute.value()) instance.addOrUpdateTransientModifier(modifier);
		});
		return instance.getValue();
	}
}
