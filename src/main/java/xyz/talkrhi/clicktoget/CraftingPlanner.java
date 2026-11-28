package xyz.talkrhi.clicktoget;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class CraftingPlanner {
	private final Map<RecipeHolder<CraftingRecipe>, ItemStack> recipes;
	private final ClickToGetConfig config;
	private final Level level;
	private final Map<Ingredient, List<RecipeHolder<CraftingRecipe>>> producers = new HashMap<>();
	private final Set<RecipeHolder<?>> inProgress = new HashSet<>();

	private int[] slotOrder;
	private int attemptsLeft;
	private boolean allowProtected;
	private boolean makingTable;
	private boolean tableMissing;

	public CraftingPlanner(Map<RecipeHolder<CraftingRecipe>, ItemStack> recipes, ClickToGetConfig config, Level level) {
		this.recipes = recipes;
		this.config = config;
		this.level = level;
	}

	public Plan plan(RecipeHolder<CraftingRecipe> recipe, List<ItemStack> inventory, boolean hasTable, boolean allowProtected) {
		this.allowProtected = allowProtected;
		attemptsLeft = config.maxRecipeAttempts;
		inProgress.clear();
		slotOrder = new int[inventory.size()];
		int n = 0;
		for (int i = Inventory.getSelectionSize(); i < inventory.size(); i++) slotOrder[n++] = i;
		for (int i = 0; i < Math.min(Inventory.getSelectionSize(), inventory.size()); i++) slotOrder[n++] = i;

		Plan plan = new Plan(inventory, hasTable);
		ItemStack result = craft(plan, recipe, 0);
		if (result == null) return null;
		plan.result = result;
		return plan;
	}

	public boolean wasTableMissing() {
		return tableMissing;
	}

	private ItemStack craft(Plan plan, RecipeHolder<CraftingRecipe> holder, int depth) {
		if (attemptsLeft-- <= 0 || !inProgress.add(holder)) return null;
		try {
			CraftingRecipe recipe = holder.value();
			List<Ingredient> cells = new ArrayList<>();
			int width;
			int height;
			if (recipe instanceof ShapedRecipe shaped) {
				width = shaped.getWidth();
				height = shaped.getHeight();
				for (Optional<Ingredient> cell : shaped.getIngredients()) cells.add(cell.orElse(null));
			} else if (recipe instanceof ShapelessRecipe) {
				cells.addAll(recipe.placementInfo().ingredients());
				if (cells.isEmpty()) return null;
				width = height = cells.size() > 4 ? 3 : 2;
				while (cells.size() < width * height) cells.add(null);
			} else {
				return null;
			}
			if (width > 3 || height > 3 || cells.size() != width * height) return null;

			List<ItemStack> grid = new ArrayList<>();
			for (Ingredient ingredient : cells) {
				if (ingredient == null) {
					grid.add(ItemStack.EMPTY);
				} else {
					ItemStack item = obtain(plan, ingredient, depth);
					if (item == null) return null;
					grid.add(item);
				}
			}

			if ((width > 2 || height > 2) && !plan.hasTable && !makeTable(plan, depth)) {
				tableMissing = true;
				return null;
			}

			CraftingInput input = CraftingInput.of(width, height, grid);
			if (!recipe.matches(input, level)) return null;
			ItemStack result = recipe.assemble(input);
			if (result.isEmpty()) return null;
			for (ItemStack leftover : recipe.getRemainingItems(input)) {
				if (!leftover.isEmpty()) insert(plan, leftover);
			}
			plan.crafted.add(holder);
			plan.inputs.add(input);
			return result;
		} finally {
			inProgress.remove(holder);
		}
	}

	private ItemStack obtain(Plan plan, Ingredient ingredient, int depth) {
		ItemStack item = take(plan, ingredient);
		if (item != null || depth >= config.maxCraftingDepth) return item;

		for (RecipeHolder<CraftingRecipe> producer : producersOf(ingredient)) {
			if (inProgress.contains(producer)) continue;
			Plan attempt = plan.copy();
			ItemStack made = craft(attempt, producer, depth + 1);
			if (made == null) continue;
			insert(attempt, made);
			item = take(attempt, ingredient);
			if (item != null) {
				plan.copyFrom(attempt);
				return item;
			}
		}
		return null;
	}

	private boolean makeTable(Plan plan, int depth) {
		if (!config.autoCraftCraftingTable || makingTable) return false;
		makingTable = true;
		try {
			for (Map.Entry<RecipeHolder<CraftingRecipe>, ItemStack> entry : recipes.entrySet()) {
				if (!entry.getValue().is(Items.CRAFTING_TABLE)) continue;
				Plan attempt = plan.copy();
				ItemStack table = craft(attempt, entry.getKey(), depth);
				if (table != null) {
					insert(attempt, table);
					attempt.hasTable = true;
					plan.copyFrom(attempt);
					return true;
				}
			}
			return false;
		} finally {
			makingTable = false;
		}
	}

	private List<RecipeHolder<CraftingRecipe>> producersOf(Ingredient ingredient) {
		List<RecipeHolder<CraftingRecipe>> list = producers.get(ingredient);
		if (list == null) {
			list = new ArrayList<>();
			for (Map.Entry<RecipeHolder<CraftingRecipe>, ItemStack> entry : recipes.entrySet()) {
				if (ingredient.test(entry.getValue())) list.add(entry.getKey());
			}
			list.sort((a, b) -> Integer.compare(a.value().placementInfo().ingredients().size(), b.value().placementInfo().ingredients().size()));
			producers.put(ingredient, list);
		}
		return list;
	}

	private ItemStack take(Plan plan, Ingredient ingredient) {
		Map<Item, Integer> counts = new LinkedHashMap<>();
		for (ItemStack stack : plan.extras) {
			if (canUse(stack, ingredient)) counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
		}
		for (int slot : slotOrder) {
			ItemStack stack = plan.items.get(slot);
			if (canUse(stack, ingredient)) counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
		}

		Item item = null;
		int most = 0;
		for (Map.Entry<Item, Integer> entry : counts.entrySet()) {
			if (entry.getValue() > most) {
				item = entry.getKey();
				most = entry.getValue();
			}
		}
		if (item == null) return null;

		for (int i = 0; i < plan.extras.size(); i++) {
			ItemStack stack = plan.extras.get(i);
			if (stack.is(item) && canUse(stack, ingredient)) {
				ItemStack one = stack.split(1);
				if (stack.isEmpty()) plan.extras.remove(i);
				return one;
			}
		}
		for (int slot : slotOrder) {
			ItemStack stack = plan.items.get(slot);
			if (stack.is(item) && canUse(stack, ingredient)) return stack.split(1);
		}
		return null;
	}

	private boolean canUse(ItemStack stack, Ingredient ingredient) {
		if (stack.isEmpty() || !ingredient.test(stack)) return false;
		if (!Inventory.isUsableForCrafting(stack)) return false;
		return allowProtected || !config.isProtected(stack);
	}

	private void insert(Plan plan, ItemStack stack) {
		ItemStack rest = stack.copy();
		for (int slot : slotOrder) {
			ItemStack existing = plan.items.get(slot);
			if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, rest)) {
				int space = existing.getMaxStackSize() - existing.getCount();
				if (space > 0) {
					int moved = Math.min(space, rest.getCount());
					existing.grow(moved);
					rest.shrink(moved);
					if (rest.isEmpty()) return;
				}
			}
		}
		for (int slot : slotOrder) {
			if (plan.items.get(slot).isEmpty()) {
				plan.items.set(slot, rest.split(Math.min(rest.getCount(), rest.getMaxStackSize())));
				if (rest.isEmpty()) return;
			}
		}
		plan.extras.add(rest);
	}

	public static class Plan {
		public final NonNullList<ItemStack> items;
		public final List<ItemStack> extras = new ArrayList<>();
		public final List<RecipeHolder<CraftingRecipe>> crafted = new ArrayList<>();
		public final List<CraftingInput> inputs = new ArrayList<>();
		public ItemStack result = ItemStack.EMPTY;
		boolean hasTable;

		Plan(List<ItemStack> inventory, boolean hasTable) {
			items = NonNullList.withSize(inventory.size(), ItemStack.EMPTY);
			for (int i = 0; i < inventory.size(); i++) items.set(i, inventory.get(i).copy());
			this.hasTable = hasTable;
		}

		Plan copy() {
			Plan copy = new Plan(items, hasTable);
			for (ItemStack stack : extras) copy.extras.add(stack.copy());
			copy.crafted.addAll(crafted);
			copy.inputs.addAll(inputs);
			return copy;
		}

		void copyFrom(Plan other) {
			for (int i = 0; i < items.size(); i++) items.set(i, other.items.get(i));
			extras.clear();
			extras.addAll(other.extras);
			crafted.clear();
			crafted.addAll(other.crafted);
			inputs.clear();
			inputs.addAll(other.inputs);
			hasTable = other.hasTable;
		}
	}
}
