package net.marblock.customtunes.audio;

import net.marblock.customtunes.CustomTunes;

import java.io.IOException;
import java.nio.file.Path;

public final class AudioDecoders {
	private AudioDecoders() {
	}

	public static AudioDecoder open(Path path) throws IOException {
		return switch (AudioFormat.fromPath(path)) {
			case OGG -> new OggVorbisDecoder(path);
			case MP3 -> new Mp3Decoder(path);
			case WAV -> new WavDecoder(path);
			case FLAC -> new FlacDecoder(path);
		};
	}

	public static float probeDurationSeconds(Path path) {
		try (AudioDecoder decoder = open(path)) {
			return decoder.getDurationSeconds();
		} catch (IOException | RuntimeException exception) {
			CustomTunes.LOGGER.warn("Could not probe audio duration for {}", path, exception);
			return 0.0f;
		}
	}
}
