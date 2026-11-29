package net.marblock.customtunes.mixin;

import net.marblock.customtunes.CustomTunes;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@Shadow
	private boolean loaded;

	@Inject(method = "loadLibrary()V", at = @At("RETURN"))
	private void customTunes$updateOpenAlAvailability(CallbackInfo callbackInfo) {
		if (CustomTunes.PLAYER != null) {
			CustomTunes.PLAYER.onOpenAlAvailability(loaded);
		}
	}

	@Inject(method = "reload()V", at = @At("HEAD"))
	private void customTunes$prepareForReload(CallbackInfo callbackInfo) {
		if (CustomTunes.PLAYER != null) {
			CustomTunes.PLAYER.beforeSoundEngineReload();
		}
	}

	@Inject(method = "reload()V", at = @At("RETURN"))
	private void customTunes$restoreAfterReload(CallbackInfo callbackInfo) {
		if (CustomTunes.PLAYER != null) {
			CustomTunes.PLAYER.onSoundEngineReload();
		}
	}
}
