package xyz.talkrhi.clicktoget;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ClickToGetConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static ClickToGetConfig instance = new ClickToGetConfig();

	public boolean allowCrafting = true;
	public List<String> protectedMaterials = new ArrayList<>(List.of(
			"minecraft:diamond", "minecraft:diamond_block",
			"minecraft:gold_ingot", "minecraft:gold_block",
			"minecraft:netherite_ingot", "minecraft:netherite_block",
			"minecraft:emerald", "minecraft:emerald_block"));
	public boolean requireCraftingTable = true;
	public int craftingTableSearchRadius = 4;
	public boolean autoCraftCraftingTable = true;
	public int maxCraftingDepth = 4;
	public int maxRecipeAttempts = 2000;
	public boolean weaponWhenEnemiesNearby = true;
	public double enemySearchRadius = 8.0;

	private transient Set<Identifier> protectedItems = new HashSet<>();
	private transient List<TagKey<Item>> protectedTags = new ArrayList<>();

	public static ClickToGetConfig get() {
		return instance;
	}

	public static void load(Path file) {
		ClickToGetConfig config = null;
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				config = GSON.fromJson(reader, ClickToGetConfig.class);
			} catch (IOException | JsonParseException e) {
				ClickToGet.LOGGER.warn("Couldn't read {}, using the defaults", file, e);
			}
		}
		if (config == null) config = new ClickToGetConfig();
		config.validate();
		instance = config;

		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file)) {
				GSON.toJson(config, writer);
			}
		} catch (IOException e) {
			ClickToGet.LOGGER.warn("Couldn't save {}", file, e);
		}
	}

	public boolean isProtected(ItemStack stack) {
		if (stack.isEmpty()) return false;
		if (protectedItems.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return true;
		for (TagKey<Item> tag : protectedTags) {
			if (stack.is(tag)) return true;
		}
		return false;
	}

	void validate() {
		craftingTableSearchRadius = Math.clamp(craftingTableSearchRadius, 0, 16);
		maxCraftingDepth = Math.clamp(maxCraftingDepth, 0, 8);
		maxRecipeAttempts = Math.clamp(maxRecipeAttempts, 100, 100_000);
		enemySearchRadius = Math.clamp(enemySearchRadius, 0.0, 32.0);
		if (protectedMaterials == null) protectedMaterials = new ArrayList<>();

		protectedItems = new HashSet<>();
		protectedTags = new ArrayList<>();
		for (String name : protectedMaterials) {
			if (name == null) continue;
			boolean tag = name.startsWith("#");
			Identifier id = Identifier.tryParse(tag ? name.substring(1) : name);
			if (id == null) {
				ClickToGet.LOGGER.warn("Ignoring '{}' in protectedMaterials, it isn't a valid id", name);
			} else if (tag) {
				protectedTags.add(TagKey.create(Registries.ITEM, id));
			} else {
				protectedItems.add(id);
			}
		}
	}
}
