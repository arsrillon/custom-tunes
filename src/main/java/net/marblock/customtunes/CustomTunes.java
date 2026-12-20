package net.marblock.customtunes;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.marblock.customtunes.command.MusicCommands;
import net.marblock.customtunes.config.ConfigManager;
import net.marblock.customtunes.hud.NowPlayingHud;
import net.marblock.customtunes.input.MusicKeybindings;
import net.marblock.customtunes.library.TrackLibrary;
import net.marblock.customtunes.playback.AudioPlayerEngine;
import net.marblock.customtunes.playback.PlaybackController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CustomTunes implements ClientModInitializer {
	public static final String MOD_ID = "custom-tunes";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static ConfigManager CONFIG;
	public static TrackLibrary LIBRARY;
	public static PlaybackController PLAYER;
	public static volatile boolean OPEN_SCREEN;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitializeClient() {
		CONFIG = new ConfigManager();
		CONFIG.load();
		LIBRARY = new TrackLibrary();
		LIBRARY.rescan();
		PLAYER = new PlaybackController(LIBRARY, CONFIG);
		MusicKeybindings.register();
		MusicCommands.register();
		NowPlayingHud.register();
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			if (CONFIG.pauseOnDisconnect && PLAYER.state() == AudioPlayerEngine.State.PLAYING) {
				PLAYER.pause();
			}
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			PLAYER.close();
			CONFIG.save();
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			PLAYER.tick();
			MusicKeybindings.tick(client);
			if (OPEN_SCREEN) {
				OPEN_SCREEN = false;
				client.gui.setScreen(new net.marblock.customtunes.screen.MusicPlayerScreen());
			}
		});
	}
}
