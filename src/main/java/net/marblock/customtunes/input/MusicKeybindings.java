package net.marblock.customtunes.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.marblock.customtunes.CustomTunes;

public final class MusicKeybindings {
	private static KeyMapping openPlayer;
	private static KeyMapping playPause;
	private static KeyMapping nextTrack;
	private static KeyMapping previousTrack;

	private MusicKeybindings() {
	}

	public static void register() {
		KeyMapping.Category category = KeyMapping.Category.register(CustomTunes.id("controls"));
		openPlayer = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.open",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_M,
				category));
		playPause = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.play_pause",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category));
		nextTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.next",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category));
		previousTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.previous",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category));
	}

	public static void tick(Minecraft minecraft) {
		boolean screenOpen = minecraft.gui.screen() != null;
		while (openPlayer.consumeClick()) {
			if (!screenOpen) {
				CustomTunes.OPEN_SCREEN = true;
			}
		}
		while (playPause.consumeClick()) {
			if (!screenOpen) {
				CustomTunes.PLAYER.togglePlayback();
			}
		}
		while (nextTrack.consumeClick()) {
			if (!screenOpen) {
				CustomTunes.PLAYER.next();
			}
		}
		while (previousTrack.consumeClick()) {
			if (!screenOpen) {
				CustomTunes.PLAYER.previous();
			}
		}
	}
}
