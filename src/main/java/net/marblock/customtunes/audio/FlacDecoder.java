package net.marblock.customtunes.audio;

import net.marblock.customtunes.CustomTunes;
import org.jflac.FLACDecoder;
import org.jflac.frame.Frame;
import org.jflac.io.RandomFileInputStream;
import org.jflac.metadata.StreamInfo;
import org.jflac.util.ByteData;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

final class FlacDecoder implements AudioDecoder {
	private final Path path;
	private RandomFileInputStream input;
	private FLACDecoder decoder;
	private int sampleRate;
	private int channels;
	private int bitsPerSample;
	private int bytesPerSample;
	private long totalFrames;
	private long currentFrame;
	private long framesToDiscard;
	private short[] decodedSamples;
	private int decodedFrames;
	private int decodedOffset;
	private boolean endOfStream;

	FlacDecoder(Path path) throws IOException {
		this.path = path;
		try {
			openDecoder();
			if (totalFrames <= 0L) {
				throw new IOException("FLAC stream does not declare a positive sample count");
			}
			if ((channels != 1 && channels != 2)
					|| sampleRate <= 0
					|| (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24)) {
				throw new IOException("Unsupported FLAC channel count or sample format");
			}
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
		long targetFrame = Math.min(totalFrames, Math.round((double) safeTarget * sampleRate));
		decodedSamples = null;
		decodedFrames = 0;
		decodedOffset = 0;
		currentFrame = targetFrame;
		endOfStream = targetFrame >= totalFrames;
		framesToDiscard = 0L;
		if (endOfStream) {
			return;
		}
		try {
			long frameStart = decoder.seek(targetFrame);
			if (frameStart < 0L || frameStart > targetFrame) {
				throw new IOException("FLAC seek returned an invalid sample position");
			}
			framesToDiscard = targetFrame - frameStart;
		} catch (IOException | RuntimeException seekException) {
			try {
				openDecoder();
				framesToDiscard = targetFrame;
				currentFrame = targetFrame;
			} catch (IOException | RuntimeException reopenException) {
				reopenException.addSuppressed(seekException);
				if (reopenException instanceof IOException ioException) {
					throw ioException;
				}
				throw new IOException("Could not recover FLAC decoder after seek failure", reopenException);
			}
		}
	}

	@Override
	public int readFrames(short[] outInterleaved, int maxFrames) throws IOException {
		int maximum = Math.min(maxFrames, outInterleaved.length / channels);
		if (maximum <= 0 || currentFrame >= totalFrames || endOfStream) {
			return 0;
		}
		int written = 0;
		while (written < maximum && currentFrame < totalFrames) {
			if (decodedSamples == null || decodedOffset >= decodedFrames) {
				if (!decodeNextFrame()) {
					endOfStream = true;
					break;
				}
				if (framesToDiscard > 0L) {
					int discard = (int) Math.min(framesToDiscard, decodedFrames);
					decodedOffset = discard;
					framesToDiscard -= discard;
				}
			}
			int available = decodedFrames - decodedOffset;
			if (available <= 0) {
				decodedSamples = null;
				continue;
			}
			int copyFrames = Math.min(available, maximum - written);
			copyFrames = (int) Math.min(copyFrames, totalFrames - currentFrame);
			System.arraycopy(decodedSamples, decodedOffset * channels, outInterleaved, written * channels,
					copyFrames * channels);
			decodedOffset += copyFrames;
			written += copyFrames;
			currentFrame += copyFrames;
		}
		return written;
	}

	@Override
	public void close() {
		decodedSamples = null;
		if (input != null) {
			RandomFileInputStream oldInput = input;
			input = null;
			decoder = null;
			try {
				oldInput.close();
			} catch (IOException exception) {
				CustomTunes.LOGGER.warn("Could not close FLAC input {}", path, exception);
			}
		}
	}

	private boolean decodeNextFrame() throws IOException {
		Frame frame = decoder.readNextFrame();
		if (frame == null) {
			return false;
		}
		ByteData pcm = decoder.decodeFrame(frame, null);
		int frameBytes = channels * bytesPerSample;
		decodedFrames = pcm.getLen() / frameBytes;
		if (decodedFrames <= 0) {
			decodedSamples = null;
			return true;
		}
		byte[] source = pcm.getData();
		decodedSamples = new short[decodedFrames * channels];
		int sampleIndex = 0;
		int byteIndex = 0;
		for (int frameIndex = 0; frameIndex < decodedFrames; frameIndex++) {
			for (int channelIndex = 0; channelIndex < channels; channelIndex++) {
				decodedSamples[sampleIndex++] = switch (bitsPerSample) {
					case 8 -> (short) (((source[byteIndex++] & 0xff) - 128) << 8);
					case 16 -> {
						int sample = (source[byteIndex++] & 0xff) | (source[byteIndex++] << 8);
						yield (short) sample;
					}
					case 24 -> {
						int sample = (source[byteIndex++] & 0xff)
								| ((source[byteIndex++] & 0xff) << 8)
								| ((source[byteIndex++] & 0xff) << 16);
						if ((sample & 0x800000) != 0) {
							sample |= 0xff000000;
						}
						yield (short) (sample >> 8);
					}
					default -> throw new IOException("Unsupported FLAC sample depth");
				};
			}
		}
		decodedOffset = 0;
		return true;
	}

	private void openDecoder() throws IOException {
		close();
		RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
		RandomFileInputStream newInput = new RandomFileInputStream(file);
		try {
			FLACDecoder newDecoder = new FLACDecoder(newInput);
			StreamInfo info = newDecoder.readStreamInfo();
			newDecoder.readMetadata(info);
			int newSampleRate = info.getSampleRate();
			int newChannels = info.getChannels();
			int newBitsPerSample = info.getBitsPerSample();
			if (sampleRate != 0 && (sampleRate != newSampleRate || channels != newChannels || bitsPerSample != newBitsPerSample)) {
				throw new IOException("FLAC stream format changed while reopening");
			}
			sampleRate = newSampleRate;
			channels = newChannels;
			bitsPerSample = newBitsPerSample;
			bytesPerSample = (bitsPerSample + 7) / 8;
			totalFrames = info.getTotalSamples();
			input = newInput;
			decoder = newDecoder;
			currentFrame = 0L;
			endOfStream = false;
		} catch (IOException | RuntimeException exception) {
			try {
				newInput.close();
			} catch (IOException closeException) {
				exception.addSuppressed(closeException);
			}
			throw exception;
		}
	}
}
