package xyz.talkrhi.clicktoget;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ClickToGet implements ModInitializer {
	public static final String MOD_ID = "clicktoget";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ClickToGetConfig.load(FabricLoader.getInstance().getConfigDir().resolve("clicktoget.json"));

		PayloadTypeRegistry.serverboundPlay().register(UseBestToolPayload.TYPE, UseBestToolPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(UseBestToolPayload.TYPE, (payload, context) -> ServerHandler.handle(context.player(), payload));

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ServerHandler.forget(handler.player));
		ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> ServerHandler.clearRecipeCache());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> ServerHandler.clearRecipeCache());
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
