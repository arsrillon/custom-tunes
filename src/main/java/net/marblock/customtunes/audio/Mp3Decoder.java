package net.marblock.customtunes.audio;

import net.marblock.customtunes.CustomTunes;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.BitstreamErrors;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.DecoderException;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.Obuffer;
import javazoom.jl.decoder.SampleBuffer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class Mp3Decoder implements AudioDecoder {
	private static final int SEEK_PREROLL_FRAMES = 32;
	private final Path path;
	private final List<FrameIndex> frameIndex = new ArrayList<>();
	private Bitstream bitstream;
	private Decoder decoder;
	private InputStream decoderInput;
	private short[] decodedSamples;
	private int decodedFrames;
	private int decodedOffset;
	private int sampleRate;
	private int channels;
	private long totalFrames;
	private long currentFrame;
	private long framesToDiscard;
	private boolean endOfStream;

	Mp3Decoder(Path path) throws IOException {
		this.path = path;
		scanFrames();
		openAtFrame(0);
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
		framesToDiscard = 0L;
		endOfStream = targetFrame >= totalFrames;
		if (endOfStream) {
			closeBitstream();
			return;
		}
		int targetIndex = findFrameIndex(targetFrame);
		int startIndex = Math.max(0, targetIndex - SEEK_PREROLL_FRAMES);
		openAtFrame(startIndex);
		framesToDiscard = targetFrame - frameIndex.get(startIndex).startFrame();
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
		closeBitstream();
		decodedSamples = null;
	}

	private void scanFrames() throws IOException {
		long offset;
		long fileSize = Files.size(path);
		try (InputStream input = new BufferedInputStream(Files.newInputStream(path))) {
			Bitstream scanner = new Bitstream(input);
			try {
				offset = Math.max(0, scanner.header_pos());
				while (true) {
					Header header;
					try {
						header = scanner.readFrame();
					} catch (BitstreamException exception) {
						if (isEndOfStream(exception)) {
							break;
						}
						if (frameIndex.isEmpty()) {
							throw new IOException("Invalid MP3 frame header", exception);
						}
						break;
					}
					if (header == null) {
						break;
					}
					int frameBytes = header.calculate_framesize();
					int frameSamples = samplesPerFrame(header);
					int frameRate = header.frequency();
					if (frameBytes <= 4 || frameRate <= 0 || frameSamples <= 0 || offset + frameBytes > fileSize) {
						break;
					}
					if (sampleRate == 0) {
						sampleRate = frameRate;
						channels = header.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
					} else if (sampleRate != frameRate) {
						throw new IOException("MP3 changes sample rate between frames");
					}
					frameIndex.add(new FrameIndex(offset, totalFrames));
					totalFrames += frameSamples;
					offset += frameBytes;
					scanner.closeFrame();
				}
			} finally {
				try {
					scanner.close();
				} catch (BitstreamException exception) {
					if (frameIndex.isEmpty()) {
						throw new IOException("Could not close MP3 frame scanner", exception);
					}
					CustomTunes.LOGGER.warn("Could not close MP3 frame scanner for {}", path, exception);
				}
			}
		}
		if (frameIndex.isEmpty() || totalFrames <= 0L || sampleRate <= 0 || (channels != 1 && channels != 2)) {
			throw new IOException("MP3 file contains no supported audio frames");
		}
	}

	private boolean decodeNextFrame() throws IOException {
		if (bitstream == null) {
			return false;
		}
		Header header;
		try {
			header = bitstream.readFrame();
		} catch (BitstreamException exception) {
			if (isEndOfStream(exception)) {
				return false;
			}
			throw new IOException("Could not read MP3 frame", exception);
		}
		if (header == null) {
			return false;
		}
		try {
			Obuffer output = decoder.decodeFrame(header, bitstream);
			if (!(output instanceof SampleBuffer samples)) {
				throw new IOException("JLayer returned an unsupported PCM buffer");
			}
			if (samples.getSampleFrequency() != sampleRate || samples.getChannelCount() != channels) {
				throw new IOException("MP3 output format changed between frames");
			}
			int sampleCount = samples.getBufferLength();
			decodedFrames = sampleCount / channels;
			if (decodedFrames <= 0) {
				decodedSamples = null;
				return true;
			}
			short[] source = samples.getBuffer();
			decodedSamples = new short[decodedFrames * channels];
			System.arraycopy(source, 0, decodedSamples, 0, decodedSamples.length);
			decodedOffset = 0;
			return true;
		} catch (DecoderException exception) {
			throw new IOException("Could not decode MP3 frame", exception);
		} finally {
			bitstream.closeFrame();
		}
	}

	private void openAtFrame(int index) throws IOException {
		closeBitstream();
		long offset = frameIndex.get(index).offset();
		InputStream input = new BufferedInputStream(Files.newInputStream(path));
		try {
			input.skipNBytes(offset);
			Bitstream newBitstream = new Bitstream(input);
			Decoder newDecoder = new Decoder();
			bitstream = newBitstream;
			decoder = newDecoder;
			decoderInput = input;
		} catch (IOException | RuntimeException exception) {
			try {
				input.close();
			} catch (IOException closeException) {
				exception.addSuppressed(closeException);
			}
			throw exception;
		}
	}

	private int findFrameIndex(long targetFrame) {
		int low = 0;
		int high = frameIndex.size() - 1;
		while (low <= high) {
			int middle = (low + high) >>> 1;
			if (frameIndex.get(middle).startFrame() <= targetFrame) {
				low = middle + 1;
			} else {
				high = middle - 1;
			}
		}
		return Math.max(0, high);
	}

	private static int samplesPerFrame(Header header) {
		return switch (header.layer()) {
			case 1 -> 384;
			case 2 -> 1152;
			case 3 -> header.version() == Header.MPEG1 ? 1152 : 576;
			default -> 0;
		};
	}

	private static boolean isEndOfStream(BitstreamException exception) {
		return exception.getErrorCode() == BitstreamErrors.STREAM_EOF
				|| exception.getErrorCode() == BitstreamErrors.UNEXPECTED_EOF;
	}

	private void closeBitstream() {
		Bitstream oldBitstream = bitstream;
		InputStream oldInput = decoderInput;
		bitstream = null;
		decoder = null;
		decoderInput = null;
		if (oldBitstream != null) {
			try {
				oldBitstream.close();
			} catch (BitstreamException exception) {
				CustomTunes.LOGGER.warn("Could not close MP3 input {}", path, exception);
			}
		}
		if (oldInput != null) {
			try {
				oldInput.close();
			} catch (IOException exception) {
				CustomTunes.LOGGER.warn("Could not close MP3 input stream {}", path, exception);
			}
		}
	}

	private record FrameIndex(long offset, long startFrame) {
	}
}
