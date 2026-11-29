package net.marblock.customtunes.audio;

import net.marblock.customtunes.CustomTunes;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class WavDecoder implements AudioDecoder {
	private static final int BUFFER_FRAMES = 8192;
	private final FileChannel channel;
	private final long dataOffset;
	private final long dataSize;
	private final int format;
	private final int bitsPerSample;
	private final int bytesPerSample;
	private final int blockAlign;
	private final int channels;
	private final int sampleRate;
	private final long totalFrames;
	private final ByteBuffer inputBuffer;
	private long currentFrame;

	WavDecoder(Path path) throws IOException {
		channel = FileChannel.open(path, StandardOpenOption.READ);
		try {
			long fileSize = channel.size();
			ByteBuffer header = readAt(0L, 12);
			if (!matches(header, "RIFF") || !matchesAt(header, 8, "WAVE")) {
				throw new IOException("Not a RIFF/WAVE file");
			}
			long riffEnd = Math.min(fileSize, 8L + Integer.toUnsignedLong(header.getInt(4)));
			long position = 12L;
			long foundDataOffset = -1L;
			long foundDataSize = -1L;
			int foundFormat = -1;
			int foundChannels = -1;
			int foundSampleRate = -1;
			int foundBits = -1;
			int foundValidBits = -1;
			int foundBlockAlign = -1;
			while (position + 8L <= riffEnd) {
				ByteBuffer chunkHeader = readAt(position, 8);
				String chunk = ascii(chunkHeader, 0, 4);
				long chunkSize = Integer.toUnsignedLong(chunkHeader.getInt(4));
				long chunkData = position + 8L;
				if (chunkData + chunkSize > fileSize || chunkData + chunkSize > riffEnd) {
					throw new IOException("WAVE chunk exceeds file bounds");
				}
				if (chunk.equals("fmt ")) {
					if (chunkSize < 16L || chunkSize > 1_048_576L) {
						throw new IOException("Invalid WAVE format chunk");
					}
					ByteBuffer fmt = readAt(chunkData, (int) chunkSize);
					foundFormat = Short.toUnsignedInt(fmt.getShort(0));
					foundChannels = Short.toUnsignedInt(fmt.getShort(2));
					foundSampleRate = fmt.getInt(4);
					foundBlockAlign = Short.toUnsignedInt(fmt.getShort(12));
					foundBits = Short.toUnsignedInt(fmt.getShort(14));
					foundValidBits = foundBits;
					if (foundFormat == 0xfffe) {
						if (chunkSize < 40L || Short.toUnsignedInt(fmt.getShort(16)) < 22) {
							throw new IOException("Invalid extensible WAVE format chunk");
						}
						foundValidBits = Short.toUnsignedInt(fmt.getShort(18));
						int subtype = fmt.getInt(24);
						if ((subtype != 1 && subtype != 3)
								|| Short.toUnsignedInt(fmt.getShort(28)) != 0
								|| Short.toUnsignedInt(fmt.getShort(30)) != 0x0010
								|| !matchesAt(fmt, 32, new byte[]{(byte) 0x80, 0, 0, (byte) 0xaa, 0, 0x38, (byte) 0x9b, 0x71})) {
							throw new IOException("Unsupported extensible WAVE subformat");
						}
						foundFormat = subtype;
					}
				} else if (chunk.equals("data") && foundDataOffset < 0L) {
					foundDataOffset = chunkData;
					foundDataSize = chunkSize;
				}
				position = chunkData + chunkSize + (chunkSize & 1L);
			}
			if (foundFormat == -1 || foundDataOffset < 0L) {
				throw new IOException("WAVE file is missing a format or data chunk");
			}
			if ((foundChannels != 1 && foundChannels != 2) || foundSampleRate <= 0
					|| foundBlockAlign <= 0 || foundBits <= 0) {
				throw new IOException("Unsupported WAVE channel count or format");
			}
			if (foundValidBits <= 0 || foundValidBits > foundBits) {
				throw new IOException("Invalid WAVE valid-bit depth");
			}
			if (!((foundFormat == 1 && (foundBits == 8 || foundBits == 16 || foundBits == 24 || foundBits == 32))
					|| (foundFormat == 3 && foundBits == 32))) {
				throw new IOException("Unsupported WAVE encoding");
			}
			int foundBytesPerSample = (foundBits + 7) / 8;
			if (foundBlockAlign != foundChannels * foundBytesPerSample) {
				throw new IOException("Invalid WAVE block alignment");
			}
			format = foundFormat;
			channels = foundChannels;
			sampleRate = foundSampleRate;
			bitsPerSample = foundBits;
			bytesPerSample = foundBytesPerSample;
			blockAlign = foundBlockAlign;
			dataOffset = foundDataOffset;
			dataSize = foundDataSize;
			totalFrames = dataSize / blockAlign;
			if (totalFrames <= 0L) {
				throw new IOException("WAVE data chunk contains no samples");
			}
			inputBuffer = ByteBuffer.allocate(Math.multiplyExact(BUFFER_FRAMES, blockAlign)).order(ByteOrder.LITTLE_ENDIAN);
			inputBuffer.limit(0);
			channel.position(dataOffset);
		} catch (IOException | RuntimeException exception) {
			try {
				channel.close();
			} catch (IOException closeException) {
				exception.addSuppressed(closeException);
			}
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
		currentFrame = targetFrame;
		channel.position(dataOffset + targetFrame * blockAlign);
		inputBuffer.clear();
		inputBuffer.limit(0);
	}

	@Override
	public int readFrames(short[] outInterleaved, int maxFrames) throws IOException {
		int capacityFrames = Math.min(maxFrames, outInterleaved.length / channels);
		int framesWanted = (int) Math.min(capacityFrames, totalFrames - currentFrame);
		if (framesWanted <= 0) {
			return 0;
		}
		int framesRead = 0;
		while (framesRead < framesWanted) {
			if (!inputBuffer.hasRemaining()) {
				inputBuffer.clear();
				int framesToBuffer = Math.min(BUFFER_FRAMES, framesWanted - framesRead);
				inputBuffer.limit(framesToBuffer * blockAlign);
				int bytesRead = 0;
				while (inputBuffer.hasRemaining()) {
					int count = channel.read(inputBuffer);
					if (count < 0) {
						break;
					}
					if (count == 0) {
						throw new IOException("Could not read WAVE file data");
					}
					bytesRead += count;
				}
				inputBuffer.flip();
				if (bytesRead < blockAlign) {
					break;
				}
			}
			if (inputBuffer.remaining() < blockAlign) {
				break;
			}
			for (int channelIndex = 0; channelIndex < channels; channelIndex++) {
				short sample = readSample(inputBuffer);
				outInterleaved[framesRead * channels + channelIndex] = sample;
			}
			int padding = blockAlign - channels * bytesPerSample;
			inputBuffer.position(inputBuffer.position() + padding);
			framesRead++;
		}
		currentFrame += framesRead;
		return framesRead;
	}

	private short readSample(ByteBuffer input) {
		if (format == 3) {
			float value = input.getFloat();
			if (!Float.isFinite(value)) {
				return 0;
			}
			float clipped = Math.max(-1.0f, Math.min(1.0f, value));
			return (short) Math.round(clipped * (clipped <= -1.0f ? 32768.0f : 32767.0f));
		}
		return switch (bitsPerSample) {
			case 8 -> (short) (((input.get() & 0xff) - 128) << 8);
			case 16 -> input.getShort();
			case 24 -> {
				int sample = (input.get() & 0xff) | ((input.get() & 0xff) << 8) | ((input.get() & 0xff) << 16);
				if ((sample & 0x800000) != 0) {
					sample |= 0xff000000;
				}
				yield (short) (sample >> 8);
			}
			case 32 -> (short) (input.getInt() >> 16);
			default -> 0;
		};
	}

	private ByteBuffer readAt(long offset, int size) throws IOException {
		ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
		channel.position(offset);
		while (buffer.hasRemaining()) {
			int count = channel.read(buffer);
			if (count < 0) {
				throw new IOException("Unexpected end of WAVE file");
			}
			if (count == 0) {
				throw new IOException("Could not read WAVE file data");
			}
		}
		buffer.flip();
		return buffer;
	}

	private static boolean matches(ByteBuffer buffer, String expected) {
		return matchesAt(buffer, 0, expected);
	}

	private static boolean matchesAt(ByteBuffer buffer, int offset, String expected) {
		return ascii(buffer, offset, expected.length()).equals(expected);
	}

	private static boolean matchesAt(ByteBuffer buffer, int offset, byte[] expected) {
		for (int index = 0; index < expected.length; index++) {
			if (buffer.get(offset + index) != expected[index]) {
				return false;
			}
		}
		return true;
	}

	private static String ascii(ByteBuffer buffer, int offset, int length) {
		StringBuilder value = new StringBuilder(length);
		for (int index = 0; index < length; index++) {
			value.append((char) buffer.get(offset + index));
		}
		return value.toString();
	}

	@Override
	public void close() {
		try {
			channel.close();
		} catch (IOException exception) {
			CustomTunes.LOGGER.warn("Could not close WAVE input", exception);
		}
	}
}
