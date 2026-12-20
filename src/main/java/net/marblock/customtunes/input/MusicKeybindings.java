package net.marblock.customtunes.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import net.marblock.customtunes.CustomTunes;

import java.util.HashSet;
import java.util.Set;

public final class MusicKeybindings {
	private static final Set<ScreenKey> PRESSED_SCREEN_KEYS = new HashSet<>();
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
				category), KeyMappingContext.ALL);
		playPause = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.play_pause",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category), KeyMappingContext.ALL);
		nextTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.next",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category), KeyMappingContext.ALL);
		previousTrack = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.custom-tunes.previous",
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				category), KeyMappingContext.ALL);
		ScreenEvents.AFTER_INIT.register((minecraft, screen, width, height) -> {
			ScreenKeyboardEvents.beforeKeyPress(screen).register(MusicKeybindings::handleScreenKey);
			ScreenKeyboardEvents.beforeKeyRelease(screen).register(MusicKeybindings::handleScreenKeyRelease);
		});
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

	private static void handleScreenKey(Screen screen, KeyEvent event) {
		boolean openPlayerPressed = KeyMappingHelper.isActiveAndMatches(openPlayer, event);
		boolean playPausePressed = KeyMappingHelper.isActiveAndMatches(playPause, event);
		boolean nextTrackPressed = KeyMappingHelper.isActiveAndMatches(nextTrack, event);
		boolean previousTrackPressed = KeyMappingHelper.isActiveAndMatches(previousTrack, event);

		boolean firstPress = (openPlayerPressed || playPausePressed || nextTrackPressed || previousTrackPressed)
				&& PRESSED_SCREEN_KEYS.add(new ScreenKey(event.key(), event.keycode()));

		if (openPlayerPressed) {
			openPlayer.consumeClick();
		}
		if (playPausePressed) {
			playPause.consumeClick();
		}
		if (nextTrackPressed) {
			nextTrack.consumeClick();
		}
		if (previousTrackPressed) {
			previousTrack.consumeClick();
		}

		if (!firstPress || screen instanceof KeyBindsScreen || screen.getFocused() instanceof EditBox) {
			return;
		}
		if (openPlayerPressed) {
			CustomTunes.OPEN_SCREEN = true;
		}
		if (playPausePressed) {
			CustomTunes.PLAYER.togglePlayback();
		}
		if (nextTrackPressed) {
			CustomTunes.PLAYER.next();
		}
		if (previousTrackPressed) {
			CustomTunes.PLAYER.previous();
		}
	}

	private static void handleScreenKeyRelease(Screen screen, KeyEvent event) {
		PRESSED_SCREEN_KEYS.remove(new ScreenKey(event.key(), event.keycode()));
	}

	private record ScreenKey(int key, int keycode) {
	}
}
