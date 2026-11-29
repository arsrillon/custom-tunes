package net.marblock.customtunes.hud;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.playback.AudioPlayerEngine;
import net.marblock.customtunes.playback.PlaybackController;

public final class NowPlayingHud {
	private static final long DISPLAY_MILLIS = 3500L;
	private static final long FADE_IN_MILLIS = 180L;
	private static final long FADE_OUT_MILLIS = 500L;

	private NowPlayingHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(CustomTunes.id("now-playing"), NowPlayingHud::extractRenderState);
	}

	private static void extractRenderState(GuiGraphicsExtractor graphics, net.minecraft.client.DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		PlaybackController player = CustomTunes.PLAYER;
		if (minecraft.player == null || minecraft.gui.screen() != null || minecraft.gui.hud.isHidden() || player == null) {
			return;
		}
		AudioPlayerEngine.State state = player.state();
		if (state == AudioPlayerEngine.State.STOPPED) {
			return;
		}
		long now = System.currentTimeMillis();
		long age = now - player.lastNowPlayingMillis();
		if (age < 0L || age >= DISPLAY_MILLIS) {
			return;
		}
		float alpha = Math.min(1.0f, age / (float) FADE_IN_MILLIS);
		if (age > DISPLAY_MILLIS - FADE_OUT_MILLIS) {
			alpha = Math.min(alpha, (DISPLAY_MILLIS - age) / (float) FADE_OUT_MILLIS);
		}
		var track = player.currentTrack();
		if (track == null) {
			return;
		}
		String title = track.title();
		String heading = Component.translatable("hud.custom-tunes.title").getString();
		String status = Component.translatable(state == AudioPlayerEngine.State.PLAYING
				? "hud.custom-tunes.playing" : "hud.custom-tunes.paused").getString();
		String duration = formatTime(player.positionSeconds()) + " / " + formatTime(player.durationSeconds());
		int width = Math.max(minecraft.font.width(heading),
				Math.max(minecraft.font.width(title), minecraft.font.width(status + "  " + duration))) + 18;
		int x = graphics.guiWidth() - width - 10;
		int y = 10;
		int panelAlpha = Math.round(220 * alpha);
		int textAlpha = Math.round(255 * alpha);
		graphics.fill(x, y, x + width, y + 52, panelAlpha << 24 | 0x00151C28);
		graphics.text(minecraft.font, heading, x + 9, y + 5, textAlpha << 24 | 0x00BBC7D8);
		graphics.text(minecraft.font, title, x + 9, y + 18, textAlpha << 24 | 0x00FFFFFF);
		graphics.text(minecraft.font, status + "  " + duration, x + 9, y + 34, textAlpha << 24 | 0x00BBC7D8);
	}

	private static String formatTime(float seconds) {
		int totalSeconds = Math.max(0, (int) seconds);
		return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
	}
}
