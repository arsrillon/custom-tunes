package net.marblock.customtunes.audio;

import net.marblock.customtunes.CustomTunes;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

final class OggVorbisDecoder implements AudioDecoder {
	private final Path path;
	private ByteBuffer fileData;
	private ShortBuffer sampleData;
	private long decoder;
	private int sampleRate;
	private int channels;
	private int totalFrames;
	private long currentFrame;

	OggVorbisDecoder(Path path) throws IOException {
		this.path = path;
		try {
			long size = Files.size(path);
			if (size <= 0L || size > Integer.MAX_VALUE) {
				throw new IOException("Ogg file is empty or too large");
			}
			fileData = MemoryUtil.memAlloc((int) size);
			try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
				while (fileData.hasRemaining()) {
					if (channel.read(fileData) < 0) {
						throw new IOException("Unexpected end of Ogg file");
					}
				}
			}
			fileData.flip();
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer error = stack.mallocInt(1);
				decoder = STBVorbis.stb_vorbis_open_memory(fileData, error, null);
				if (decoder == 0L) {
					throw new IOException("STBVorbis rejected this file (error " + error.get(0) + ")");
				}
			}
			try (STBVorbisInfo info = STBVorbisInfo.malloc()) {
				STBVorbis.stb_vorbis_get_info(decoder, info);
				channels = info.channels();
				sampleRate = info.sample_rate();
			}
			if ((channels != 1 && channels != 2) || sampleRate <= 0) {
				throw new IOException("Unsupported Ogg channel count or sample rate");
			}
			totalFrames = STBVorbis.stb_vorbis_stream_length_in_samples(decoder);
			if (totalFrames <= 0) {
				throw new IOException("Ogg stream contains no audio samples");
			}
			sampleData = MemoryUtil.memAllocShort(8192 * channels);
		} catch (IOException | RuntimeException exception) {
			close();
			throw exception;
		}
	}

	@Override
	public int getSampleRate() {
		return sampleRate;
	}

	@Override
	public int getChannels() {
		return channels;
	}

	@Override
	public float getDurationSeconds() {
		return (float) totalFrames / sampleRate;
	}

	@Override
	public long getTotalFrames() {
		return totalFrames;
	}

	@Override
	public long getCurrentFrame() {
		return currentFrame;
	}

	@Override
	public void seekSeconds(float targetSeconds) throws IOException {
		float safeTarget = Float.isFinite(targetSeconds) ? Math.max(0.0f, targetSeconds) : 0.0f;
		int targetFrame = (int) Math.min(totalFrames, Math.round(safeTarget * sampleRate));
		if (!STBVorbis.stb_vorbis_seek(decoder, targetFrame)) {
			throw new IOException("STBVorbis could not seek in " + path);
		}
		currentFrame = targetFrame;
	}

	@Override
	public int readFrames(short[] outInterleaved, int maxFrames) throws IOException {
		int framesToRead = Math.min(maxFrames, outInterleaved.length / channels);
		if (framesToRead <= 0 || currentFrame >= totalFrames) {
			return 0;
		}
		sampleData.clear();
		sampleData.limit(framesToRead * channels);
		int framesRead = STBVorbis.stb_vorbis_get_samples_short_interleaved(decoder, channels, sampleData);
		if (framesRead <= 0) {
			return 0;
		}
		sampleData.position(0);
		sampleData.limit(framesRead * channels);
		sampleData.get(outInterleaved, 0, framesRead * channels);
		currentFrame = Math.min(totalFrames, currentFrame + framesRead);
		return framesRead;
	}

	@Override
	public void close() {
		if (decoder != 0L) {
			long oldDecoder = decoder;
			decoder = 0L;
			try {
				STBVorbis.stb_vorbis_close(oldDecoder);
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not close Ogg decoder for {}", path, exception);
			}
		}
		if (sampleData != null) {
			ShortBuffer oldBuffer = sampleData;
			sampleData = null;
			try {
				MemoryUtil.memFree(oldBuffer);
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not free Ogg sample buffer for {}", path, exception);
			}
		}
		if (fileData != null) {
			ByteBuffer oldData = fileData;
			fileData = null;
			try {
				MemoryUtil.memFree(oldData);
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not free Ogg file buffer for {}", path, exception);
			}
		}
	}
}
