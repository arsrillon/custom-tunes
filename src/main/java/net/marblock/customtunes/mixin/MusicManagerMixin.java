package net.marblock.customtunes.mixin;

import net.minecraft.client.sounds.MusicManager;
import net.minecraft.sounds.Music;
import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.playback.AudioPlayerEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MusicManager.class)
public abstract class MusicManagerMixin {
	@Shadow
	public abstract void stopPlaying();

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void customTunes$muteMusicTick(CallbackInfo callbackInfo) {
		if (shouldMute()) {
			stopPlaying();
			callbackInfo.cancel();
		}
	}

	@Inject(method = "startPlaying(Lnet/minecraft/sounds/Music;)V", at = @At("HEAD"), cancellable = true)
	private void customTunes$muteMusicStart(Music music, CallbackInfo callbackInfo) {
		if (shouldMute()) {
			stopPlaying();
			callbackInfo.cancel();
		}
	}

	private static boolean shouldMute() {
		return CustomTunes.CONFIG != null
				&& CustomTunes.CONFIG.muteVanillaMusic
				&& CustomTunes.PLAYER != null
				&& CustomTunes.PLAYER.state() == AudioPlayerEngine.State.PLAYING;
	}
}
