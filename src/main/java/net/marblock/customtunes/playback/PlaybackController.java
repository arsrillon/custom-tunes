package net.marblock.customtunes.playback;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.config.ConfigManager;
import net.marblock.customtunes.library.TrackLibrary;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class PlaybackController implements AutoCloseable {
	private final TrackLibrary library;
	private final ConfigManager config;
	private final AudioPlayerEngine engine = new AudioPlayerEngine();
	private final Deque<String> history = new ArrayDeque<>();
	private final Set<String> shufflePlayed = new HashSet<>();
	private volatile String activeFolder;
	private volatile String searchFilter = "";
	private volatile long lastNowPlayingMillis;
	private TrackLibrary.Track pendingRestoreTrack;
	private String lastTrackPath;
	private float lastGain = -1.0f;

	public PlaybackController(TrackLibrary library, ConfigManager config) {
		this.library = library;
		this.config = config;
		activeFolder = folderExists(config.lastFolder) ? config.lastFolder : "";
		config.lastFolder = activeFolder;
		pendingRestoreTrack = library.find(config.lastTrackRelativePath);
	}

	public void tick() {
		updateVanillaScaledGain();
		if (pendingRestoreTrack != null && engine.load(pendingRestoreTrack, false)) {
			lastTrackPath = pendingRestoreTrack.relativePath();
			if (config.shuffle) {
				shufflePlayed.add(lastTrackPath);
			}
			pendingRestoreTrack = null;
		} else if (pendingRestoreTrack != null && engine.consumeFailure()) {
			pendingRestoreTrack = null;
		}
		if (engine.consumeEnded()) {
			if (config.repeatMode == ConfigManager.RepeatMode.ONE) {
				if (engine.seek(0.0f)) {
					engine.play();
					markNowPlaying();
				} else {
					advance(true);
				}
			} else {
				advance(true);
			}
		} else if (engine.consumeFailure()) {
			advance(true);
		}
	}

	public List<TrackLibrary.Track> visibleTracks() {
		List<TrackLibrary.Track> folderTracks = library.tracksInFolder(activeFolder);
		String filter = searchFilter;
		if (filter.isBlank()) {
			return folderTracks;
		}
		String normalizedFilter = filter.toLowerCase(Locale.ROOT);
		return folderTracks.stream().filter(track ->
				track.title().toLowerCase(Locale.ROOT).contains(normalizedFilter)
						|| track.relativePath().toLowerCase(Locale.ROOT).contains(normalizedFilter)).toList();
	}

	public String activeFolder() {
		return activeFolder;
	}

	public String searchFilter() {
		return searchFilter;
	}

	public void setSearchFilter(String filter) {
		searchFilter = filter == null ? "" : filter;
	}

	public boolean setActiveFolder(String key) {
		if (!folderExists(key)) {
			return false;
		}
		activeFolder = key;
		config.lastFolder = key;
		config.save();
		return true;
	}

	public void rescan() {
		TrackLibrary.Track current = engine.currentTrack();
		library.rescan();
		if (!folderExists(activeFolder)) {
			setActiveFolder("");
		}
		if (current != null && library.find(current.relativePath()) == null) {
			engine.clear();
			lastTrackPath = null;
		}
	}

	public TrackLibrary.Track currentTrack() {
		return engine.currentTrack();
	}

	public AudioPlayerEngine.State state() {
		return engine.state();
	}

	public float positionSeconds() {
		return engine.positionSeconds();
	}

	public float durationSeconds() {
		return engine.durationSeconds();
	}

	public void seek(float seconds) {
		engine.seek(seconds);
	}

	public void play() {
		if (engine.currentTrack() == null) {
			List<TrackLibrary.Track> available = visibleTracks();
			if (available.isEmpty()) {
				return;
			}
			if (!loadTrack(available.get(0), true)) {
				advance(true);
			}
			return;
		}
		boolean wasPlaying = engine.state() == AudioPlayerEngine.State.PLAYING;
		engine.play();
		if (!wasPlaying && engine.state() == AudioPlayerEngine.State.PLAYING) {
			markNowPlaying();
		}
	}

	public void pause() {
		engine.pause();
	}

	public void togglePlayback() {
		if (engine.state() == AudioPlayerEngine.State.PLAYING) {
			pause();
		} else {
			play();
		}
	}

	public void playTrack(TrackLibrary.Track track) {
		if (track == null) {
			return;
		}
		TrackLibrary.Track current = engine.currentTrack();
		if (loadTrack(track, true)) {
			if (current != null && !current.relativePath().equalsIgnoreCase(track.relativePath())) {
				pushHistory(current.relativePath());
			}
			shufflePlayed.add(track.relativePath());
		} else {
			advance(false);
		}
	}

	public void next() {
		advance(false);
	}

	public void previous() {
		List<TrackLibrary.Track> available = visibleTracks();
		if (available.isEmpty()) {
			return;
		}
		TrackLibrary.Track current = engine.currentTrack();
		if (config.shuffle) {
			while (!history.isEmpty()) {
				String path = history.pop();
				TrackLibrary.Track previous = findIn(path, available);
				if (previous != null && loadTrack(previous, true)) {
					markNowPlaying();
					return;
				}
			}
		}
		String currentPath = current != null ? current.relativePath() : lastTrackPath;
		int index = currentPath == null ? -1 : indexOf(currentPath, available);
		int startIndex = index < 0 ? available.size() - 1 : Math.floorMod(index - 1, available.size());
		for (int offset = 0; offset < available.size(); offset++) {
			int candidateIndex = Math.floorMod(startIndex - offset, available.size());
			if (candidateIndex == index && available.size() > 1) {
				continue;
			}
			if (loadTrack(available.get(candidateIndex), true)) {
				return;
			}
		}
	}

	public void setShuffle(boolean shuffle) {
		if (config.shuffle != shuffle) {
			config.shuffle = shuffle;
			shufflePlayed.clear();
			TrackLibrary.Track current = engine.currentTrack();
			if (current != null && shuffle) {
				shufflePlayed.add(current.relativePath());
			}
			config.save();
		}
	}

	public void cycleRepeatMode() {
		config.repeatMode = switch (config.repeatMode) {
			case NONE -> ConfigManager.RepeatMode.ALL;
			case ALL -> ConfigManager.RepeatMode.ONE;
			case ONE -> ConfigManager.RepeatMode.NONE;
		};
		config.save();
	}

	public void toggleMuteVanillaMusic() {
		config.muteVanillaMusic = !config.muteVanillaMusic;
		config.save();
	}

	public void toggleIndependentVolume() {
		config.independentVolume = !config.independentVolume;
		config.save();
		lastGain = -1.0f;
	}

	public void setVolume(float volume) {
		config.setVolume(volume);
		config.save();
		lastGain = -1.0f;
	}

	public ConfigManager config() {
		return config;
	}

	public long lastNowPlayingMillis() {
		return lastNowPlayingMillis;
	}

	public void onSoundEngineReload() {
		engine.onSoundEngineReload();
	}

	public void onOpenAlAvailability(boolean soundEngineLoaded) {
		engine.onOpenAlAvailability(soundEngineLoaded);
	}

	public void beforeSoundEngineReload() {
		engine.beforeSoundEngineReload();
	}

	@Override
	public void close() {
		engine.close();
	}

	private void advance(boolean automatic) {
		List<TrackLibrary.Track> available = visibleTracks();
		if (available.isEmpty()) {
			engine.stop();
			return;
		}
		TrackLibrary.Track current = engine.currentTrack();
		String currentPath = current != null ? current.relativePath() : lastTrackPath;
		int currentIndex = currentPath == null ? -1 : indexOf(currentPath, available);
		if (config.shuffle) {
			if (currentPath != null && automatic) {
				shufflePlayed.add(currentPath);
			}
			List<TrackLibrary.Track> candidates = new ArrayList<>();
			for (TrackLibrary.Track candidate : available) {
				if (!shufflePlayed.contains(candidate.relativePath())) {
					candidates.add(candidate);
				}
			}
			if (candidates.isEmpty() && (!automatic || config.repeatMode == ConfigManager.RepeatMode.ALL)) {
				shufflePlayed.clear();
				if (currentPath != null) {
					shufflePlayed.add(currentPath);
				}
				for (TrackLibrary.Track candidate : available) {
					if (available.size() == 1 || currentPath == null || !candidate.relativePath().equalsIgnoreCase(currentPath)) {
						candidates.add(candidate);
					}
				}
			}
			if (candidates.isEmpty()) {
				engine.stop();
				return;
			}
			while (!candidates.isEmpty()) {
				TrackLibrary.Track candidate = candidates.remove(ThreadLocalRandom.current().nextInt(candidates.size()));
				if (loadTrack(candidate, true)) {
					if (currentPath != null && !currentPath.equalsIgnoreCase(candidate.relativePath())) {
						pushHistory(currentPath);
					}
					shufflePlayed.add(candidate.relativePath());
					return;
				}
			}
			engine.stop();
			return;
		}
		if (automatic && config.repeatMode == ConfigManager.RepeatMode.NONE
				&& currentIndex >= available.size() - 1) {
			engine.stop();
			return;
		}
		int startIndex = currentIndex < 0 ? 0 : (currentIndex + 1) % available.size();
		int candidateCount = automatic && config.repeatMode == ConfigManager.RepeatMode.NONE
				? available.size() - startIndex
				: available.size();
		for (int offset = 0; offset < candidateCount; offset++) {
			int candidateIndex = (startIndex + offset) % available.size();
			TrackLibrary.Track candidate = available.get(candidateIndex);
			if (loadTrack(candidate, true)) {
				if (currentPath != null && !currentPath.equalsIgnoreCase(candidate.relativePath())) {
					pushHistory(currentPath);
				}
				return;
			}
		}
		engine.stop();
	}

	private boolean loadTrack(TrackLibrary.Track track, boolean playImmediately) {
		if (!engine.load(track, playImmediately)) {
			engine.consumeFailure();
			return false;
		}
		lastTrackPath = track.relativePath();
		config.lastTrackRelativePath = track.relativePath();
		if (config.shuffle) {
			shufflePlayed.add(lastTrackPath);
		}
		config.save();
		if (playImmediately && engine.state() == AudioPlayerEngine.State.PLAYING) {
			markNowPlaying();
		}
		return true;
	}

	private TrackLibrary.Track findIn(String path, List<TrackLibrary.Track> tracks) {
		return tracks.stream().filter(track -> track.relativePath().equalsIgnoreCase(path)).findFirst().orElse(null);
	}

	private void pushHistory(String path) {
		history.push(path);
		int maximumSize = Math.max(1, library.tracks().size());
		while (history.size() > maximumSize) {
			history.removeLast();
		}
	}

	private int indexOf(TrackLibrary.Track current, List<TrackLibrary.Track> tracks) {
		return indexOf(current.relativePath(), tracks);
	}

	private int indexOf(String relativePath, List<TrackLibrary.Track> tracks) {
		for (int index = 0; index < tracks.size(); index++) {
			if (tracks.get(index).relativePath().equalsIgnoreCase(relativePath)) {
				return index;
			}
		}
		return -1;
	}

	private boolean folderExists(String key) {
		return key != null && library.folders().stream().anyMatch(folder -> folder.key().equals(key));
	}

	private void updateVanillaScaledGain() {
		float gain = config.volume;
		if (!config.independentVolume) {
			Minecraft minecraft = Minecraft.getInstance();
			gain *= minecraft.options.getSoundSourceVolume(SoundSource.MASTER)
					* minecraft.options.getSoundSourceVolume(SoundSource.MUSIC);
		}
		if (Float.compare(gain, lastGain) != 0) {
			lastGain = gain;
			engine.setGain(gain);
		}
	}

	private void markNowPlaying() {
		lastNowPlayingMillis = System.currentTimeMillis();
	}
}
