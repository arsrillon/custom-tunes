package net.marblock.customtunes.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.marblock.customtunes.CustomTunes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ConfigManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public float volume = 0.7f;
	public boolean shuffle;
	public RepeatMode repeatMode = RepeatMode.NONE;
	public String lastTrackRelativePath = "";
	public String lastFolder = "";
	public boolean muteVanillaMusic = true;
	public boolean independentVolume;
	public boolean pauseOnDisconnect = true;

	private Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve(CustomTunes.MOD_ID + ".json");
	}

	public synchronized void load() {
		Path path = configFile();
		if (!Files.exists(path)) {
			save();
			return;
		}
		try {
			ConfigManager loaded = GSON.fromJson(Files.readString(path), ConfigManager.class);
			if (loaded != null) {
				volume = clampVolume(loaded.volume);
				shuffle = loaded.shuffle;
				repeatMode = loaded.repeatMode == null ? RepeatMode.NONE : loaded.repeatMode;
				lastTrackRelativePath = loaded.lastTrackRelativePath == null ? "" : loaded.lastTrackRelativePath;
				lastFolder = loaded.lastFolder == null ? "" : loaded.lastFolder;
				muteVanillaMusic = loaded.muteVanillaMusic;
				independentVolume = loaded.independentVolume;
				pauseOnDisconnect = loaded.pauseOnDisconnect;
			}
		} catch (RuntimeException | IOException exception) {
			CustomTunes.LOGGER.error("Could not load configuration from {}", path, exception);
		}
	}

	public synchronized void save() {
		Path path = configFile();
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(this));
		} catch (IOException exception) {
			CustomTunes.LOGGER.error("Could not save configuration to {}", path, exception);
		}
	}

	public synchronized void setVolume(float value) {
		volume = clampVolume(value);
	}

	private static float clampVolume(float value) {
		if (!Float.isFinite(value)) {
			return 0.7f;
		}
		return Math.max(0.0f, Math.min(1.0f, value));
	}

	public enum RepeatMode {
		NONE,
		ALL,
		ONE
	}
}
