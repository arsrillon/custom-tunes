package net.marblock.customtunes.audio;

import java.nio.file.Path;
import java.util.Locale;

public enum AudioFormat {
	OGG("ogg"),
	MP3("mp3"),
	WAV("wav"),
	FLAC("flac");

	private final String extension;

	AudioFormat(String extension) {
		this.extension = extension;
	}

	public String extension() {
		return extension;
	}

	public String badge() {
		return "[" + extension.toUpperCase(Locale.ROOT) + "]";
	}

	public static AudioFormat fromPath(Path path) {
		String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
		int separator = name.lastIndexOf('.');
		if (separator < 0) {
			throw new IllegalArgumentException("Audio file has no extension: " + path);
		}
		return switch (name.substring(separator + 1)) {
			case "ogg" -> OGG;
			case "mp3" -> MP3;
			case "wav" -> WAV;
			case "flac" -> FLAC;
			default -> throw new IllegalArgumentException("Unsupported audio format: " + path);
		};
	}
}
