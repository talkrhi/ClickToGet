package xyz.talkrhi.clicktoget;

import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftingPlannerTest {
	private static final Map<RecipeHolder<CraftingRecipe>, ItemStack> recipes = new LinkedHashMap<>();
	private static RecipeHolder<CraftingRecipe> woodenPickaxe;
	private static RecipeHolder<CraftingRecipe> stonePickaxe;
	private static RecipeHolder<CraftingRecipe> ironPickaxe;

	@BeforeAll
	static void setup() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createLookup())
				.forEach(DataComponentInitializers.PendingComponents::apply);

		Ingredient planks = Ingredient.of(Items.OAK_PLANKS, Items.BIRCH_PLANKS);
		Ingredient stick = Ingredient.of(Items.STICK);
		shapeless("oak_planks", new ItemStack(Items.OAK_PLANKS, 4), Ingredient.of(Items.OAK_LOG));
		shapeless("birch_planks", new ItemStack(Items.BIRCH_PLANKS, 4), Ingredient.of(Items.BIRCH_LOG));
		shaped("stick", new ItemStack(Items.STICK, 4), Map.of('#', planks), "#", "#");
		shaped("crafting_table", new ItemStack(Items.CRAFTING_TABLE), Map.of('#', planks), "##", "##");
		shaped("iron_block", new ItemStack(Items.IRON_BLOCK), Map.of('#', Ingredient.of(Items.IRON_INGOT)), "###", "###", "###");
		shapeless("iron_ingot_from_iron_block", new ItemStack(Items.IRON_INGOT, 9), Ingredient.of(Items.IRON_BLOCK));
		woodenPickaxe = shaped("wooden_pickaxe", new ItemStack(Items.WOODEN_PICKAXE), Map.of('X', planks, '#', stick), "XXX", " # ", " # ");
		stonePickaxe = shaped("stone_pickaxe", new ItemStack(Items.STONE_PICKAXE), Map.of('X', Ingredient.of(Items.COBBLESTONE), '#', stick), "XXX", " # ", " # ");
		ironPickaxe = shaped("iron_pickaxe", new ItemStack(Items.IRON_PICKAXE), Map.of('X', Ingredient.of(Items.IRON_INGOT), '#', stick), "XXX", " # ", " # ");
	}

	@Test
	void logsBecomePlanksAndSticks() {
		CraftingPlanner.Plan plan = planner(true).plan(woodenPickaxe, inventory(new ItemStack(Items.OAK_LOG, 64)), true, true);

		assertNotNull(plan);
		assertTrue(plan.result.is(Items.WOODEN_PICKAXE));
		assertEquals(62, count(plan, Items.OAK_LOG));
		assertEquals(3, count(plan, Items.OAK_PLANKS));
		assertEquals(2, count(plan, Items.STICK));
		assertEquals(0, count(plan, Items.WOODEN_PICKAXE));
		assertEquals(4, plan.crafted.size());
	}

	@Test
	void makesACraftingTableFirstIfNeeded() {
		CraftingPlanner planner = planner(true);
		CraftingPlanner.Plan plan = planner.plan(woodenPickaxe, inventory(new ItemStack(Items.OAK_LOG, 64)), false, true);

		assertNotNull(plan);
		assertTrue(plan.result.is(Items.WOODEN_PICKAXE));
		assertEquals(1, count(plan, Items.CRAFTING_TABLE));
		assertEquals(61, count(plan, Items.OAK_LOG));
		assertEquals(3, count(plan, Items.OAK_PLANKS));
		assertEquals(2, count(plan, Items.STICK));
		assertFalse(planner.wasTableMissing());
	}

	@Test
	void knowsWhenOnlyTheTableIsMissing() {
		CraftingPlanner planner = planner(false);
		assertNull(planner.plan(woodenPickaxe, inventory(new ItemStack(Items.OAK_LOG, 64)), false, true));
		assertTrue(planner.wasTableMissing());
	}

	@Test
	void missingMaterialsArentBlamedOnTheTable() {
		CraftingPlanner planner = planner(false);
		assertNull(planner.plan(stonePickaxe, inventory(new ItemStack(Items.STICK, 2)), false, true));
		assertFalse(planner.wasTableMissing());
	}

	@Test
	void skipsRenamedItems() {
		ItemStack named = new ItemStack(Items.COBBLESTONE, 3);
		named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky rocks"));
		CraftingPlanner planner = planner(true);

		assertNull(planner.plan(stonePickaxe, inventory(named, new ItemStack(Items.STICK, 2)), true, true));

		CraftingPlanner.Plan plan = planner.plan(stonePickaxe,
				inventory(named, new ItemStack(Items.STICK, 2), new ItemStack(Items.COBBLESTONE, 3)), true, true);
		assertNotNull(plan);
		assertTrue(plan.result.is(Items.STONE_PICKAXE));
		assertEquals(3, count(plan, Items.COBBLESTONE));
		assertTrue(plan.items.stream().anyMatch(stack -> stack.has(DataComponents.CUSTOM_NAME)));
	}

	@Test
	void unpacksStorageBlocksWithoutLooping() {
		CraftingPlanner planner = planner(true);
		assertNull(planner.plan(ironPickaxe, inventory(), true, true));

		CraftingPlanner.Plan plan = planner.plan(ironPickaxe, inventory(new ItemStack(Items.IRON_BLOCK), new ItemStack(Items.STICK, 2)), true, true);
		assertNotNull(plan);
		assertTrue(plan.result.is(Items.IRON_PICKAXE));
		assertEquals(0, count(plan, Items.IRON_BLOCK));
		assertEquals(6, count(plan, Items.IRON_INGOT));
	}

	@Test
	void protectedItemsNeedPermission() {
		ClickToGetConfig config = new ClickToGetConfig();
		config.protectedMaterials = List.of("minecraft:iron_block");
		config.validate();
		CraftingPlanner planner = new CraftingPlanner(recipes, config, null);
		NonNullList<ItemStack> inventory = inventory(new ItemStack(Items.IRON_BLOCK), new ItemStack(Items.STICK, 2));

		assertNull(planner.plan(ironPickaxe, inventory, true, false));
		assertNotNull(planner.plan(ironPickaxe, inventory, true, true));
	}

	@Test
	void extrasThatDontFitAreKeptAside() {
		NonNullList<ItemStack> full = inventory();
		for (int i = 0; i < full.size(); i++) full.set(i, new ItemStack(Items.DIRT, 64));
		full.set(9, new ItemStack(Items.OAK_LOG, 2));

		CraftingPlanner.Plan plan = planner(true).plan(woodenPickaxe, full, true, true);
		assertNotNull(plan);
		assertTrue(plan.result.is(Items.WOODEN_PICKAXE));
		assertEquals(0, count(plan, Items.OAK_LOG));
		assertEquals(3, count(plan, Items.OAK_PLANKS));
		assertEquals(2, count(plan, Items.STICK));
		assertEquals(35 * 64, count(plan, Items.DIRT));
		assertTrue(plan.extras.stream().anyMatch(stack -> stack.is(Items.STICK)));
	}

	@Test
	void leavesTheRealInventoryAlone() {
		NonNullList<ItemStack> original = inventory(new ItemStack(Items.OAK_LOG, 64));
		assertNotNull(planner(true).plan(woodenPickaxe, original, false, true));
		assertEquals(64, original.get(0).getCount());
		for (int i = 1; i < original.size(); i++) assertTrue(original.get(i).isEmpty());
	}

	private static CraftingPlanner planner(boolean canMakeTable) {
		ClickToGetConfig config = new ClickToGetConfig();
		config.autoCraftCraftingTable = canMakeTable;
		config.protectedMaterials = List.of();
		config.validate();
		return new CraftingPlanner(recipes, config, null);
	}

	private static NonNullList<ItemStack> inventory(ItemStack... stacks) {
		NonNullList<ItemStack> inventory = NonNullList.withSize(Inventory.INVENTORY_SIZE, ItemStack.EMPTY);
		for (int i = 0; i < stacks.length; i++) inventory.set(i, stacks[i]);
		return inventory;
	}

	private static int count(CraftingPlanner.Plan plan, Item item) {
		int total = 0;
		for (ItemStack stack : plan.items) if (stack.is(item)) total += stack.getCount();
		for (ItemStack stack : plan.extras) if (stack.is(item)) total += stack.getCount();
		return total;
	}

	private static RecipeHolder<CraftingRecipe> shaped(String id, ItemStack output, Map<Character, Ingredient> key, String... pattern) {
		return add(id, new ShapedRecipe(new Recipe.CommonInfo(true), new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.MISC, ""),
				ShapedRecipePattern.of(key, pattern), ItemStackTemplate.fromNonEmptyStack(output)), output);
	}

	private static RecipeHolder<CraftingRecipe> shapeless(String id, ItemStack output, Ingredient... ingredients) {
		return add(id, new ShapelessRecipe(new Recipe.CommonInfo(true), new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.MISC, ""),
				ItemStackTemplate.fromNonEmptyStack(output), List.of(ingredients)), output);
	}

	private static RecipeHolder<CraftingRecipe> add(String id, CraftingRecipe recipe, ItemStack output) {
		ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Identifier.withDefaultNamespace(id));
		RecipeHolder<CraftingRecipe> holder = new RecipeHolder<>(key, recipe);
		recipes.put(holder, output);
		return holder;
	}
}
