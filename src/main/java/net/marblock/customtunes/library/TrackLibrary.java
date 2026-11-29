package net.marblock.customtunes.library;

import net.fabricmc.loader.api.FabricLoader;
import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.audio.AudioDecoders;
import net.marblock.customtunes.audio.AudioFormat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public final class TrackLibrary {
	private static final Comparator<String> DISPLAY_ORDER = String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());
	private volatile List<Track> tracks = List.of();
	private volatile List<Folder> folders = List.of(new Folder("", "All Tracks", 0), new Folder("/", "Root", 0));

	public Path root() {
		return FabricLoader.getInstance().getGameDir().resolve("music");
	}

	public synchronized void rescan() {
		Path root = root();
		try {
			Files.createDirectories(root);
			List<Track> scannedTracks = new ArrayList<>();
			Set<String> folderKeys = new HashSet<>();
			try (Stream<Path> paths = Files.walk(root)) {
				paths.forEach(path -> {
					if (Files.isDirectory(path)) {
						if (!path.equals(root)) {
							folderKeys.add(normalizeRelativePath(root.relativize(path)));
						}
					} else if (Files.isRegularFile(path)) {
						AudioFormat format = supportedFormat(path);
						if (format == null) {
							return;
						}
						String relativePath = normalizeRelativePath(root.relativize(path));
						String fileName = path.getFileName().toString();
						int extensionStart = fileName.lastIndexOf('.');
						scannedTracks.add(new Track(path, fileName.substring(0, extensionStart), relativePath, format));
					}
				});
			}
			scannedTracks.sort(Comparator.comparing(Track::title, DISPLAY_ORDER).thenComparing(Track::relativePath, DISPLAY_ORDER));
			List<Folder> scannedFolders = new ArrayList<>();
			scannedFolders.add(new Folder("", "All Tracks", scannedTracks.size()));
			scannedFolders.add(new Folder("/", "Root", (int) scannedTracks.stream().filter(track -> !track.relativePath.contains("/")).count()));
			folderKeys.stream()
					.sorted(DISPLAY_ORDER)
					.forEach(key -> scannedFolders.add(new Folder(key, displayFolderName(key),
							(int) scannedTracks.stream().filter(track -> track.relativePath.startsWith(key + "/")).count())));
			scannedFolders.sort(Comparator.comparing(Folder::name, DISPLAY_ORDER).thenComparing(Folder::key, DISPLAY_ORDER));
			folders = List.copyOf(scannedFolders);
			tracks = List.copyOf(scannedTracks);
		} catch (IOException | UncheckedIOException | SecurityException exception) {
			CustomTunes.LOGGER.error("Could not scan music library at {}", root, exception);
		}
	}

	public List<Track> tracks() {
		return tracks;
	}

	public List<Folder> folders() {
		return folders;
	}

	public List<Track> tracksInFolder(String key) {
		if (key == null || key.isEmpty()) {
			return tracks;
		}
		if (key.equals("/")) {
			return tracks.stream().filter(track -> !track.relativePath.contains("/")).toList();
		}
		String prefix = key + "/";
		return tracks.stream().filter(track -> track.relativePath.startsWith(prefix)).toList();
	}

	public Track find(String relativePath) {
		if (relativePath == null || relativePath.isBlank()) {
			return null;
		}
		String normalized = relativePath.replace('\\', '/');
		return tracks.stream().filter(track -> track.relativePath.equalsIgnoreCase(normalized)).findFirst().orElse(null);
	}

	private static String normalizeRelativePath(Path path) {
		return path.toString().replace('\\', '/');
	}

	private static AudioFormat supportedFormat(Path path) {
		try {
			return AudioFormat.fromPath(path);
		} catch (IllegalArgumentException ignored) {
			return null;
		}
	}

	private static String displayFolderName(String key) {
		int separator = key.lastIndexOf('/');
		return separator < 0 ? key : key.substring(separator + 1);
	}

	public record Folder(String key, String name, int trackCount) {
	}

	public static final class Track {
		private final Path file;
		private final String title;
		private final String relativePath;
		private final AudioFormat format;
		private volatile float durationSeconds = -1.0f;

		public Track(Path file, String title, String relativePath, AudioFormat format) {
			this.file = file;
			this.title = title;
			this.relativePath = relativePath;
			this.format = format;
		}

		public Path file() {
			return file;
		}

		public String title() {
			return title;
		}

		public String relativePath() {
			return relativePath;
		}

		public AudioFormat format() {
			return format;
		}

		public float durationSeconds() {
			if (durationSeconds >= 0.0f) {
				return durationSeconds;
			}
			synchronized (this) {
				if (durationSeconds < 0.0f) {
					durationSeconds = AudioDecoders.probeDurationSeconds(file);
				}
				return durationSeconds;
			}
		}
	}
}
