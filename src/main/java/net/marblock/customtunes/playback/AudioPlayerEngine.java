package net.marblock.customtunes.playback;

import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.audio.AudioDecoder;
import net.marblock.customtunes.audio.AudioDecoders;
import net.marblock.customtunes.library.TrackLibrary;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ShortBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

public final class AudioPlayerEngine implements AutoCloseable {
	private static final int BUFFER_COUNT = 4;
	private static final int CHUNK_FRAMES = 8192;

	private final ReentrantLock lock = new ReentrantLock();
	private final Thread audioThread;
	private final Map<Integer, Long> queuedFrames = new HashMap<>();
	private final short[] sampleData = new short[CHUNK_FRAMES * 2];
	private ShortBuffer openAlSampleData;
	private volatile State state = State.STOPPED;
	private volatile boolean running = true;
	private volatile boolean ended;
	private volatile boolean failed;
	private volatile boolean openAlReady;
	private volatile long generation;
	private long endedGeneration = -1L;
	private boolean playWhenReady;
	private boolean unavailableLogged;
	private TrackLibrary.Track track;
	private AudioDecoder decoder;
	private int source;
	private int[] buffers = new int[0];
	private int channels;
	private int sampleRate;
	private long totalFrames;
	private long playedFrames;
	private long stableFrames;
	private boolean endOfStream;
	private float gain = 0.7f;
	private State reloadState = State.STOPPED;
	private long reloadPositionFrames;
	private boolean reloadPending;

	public AudioPlayerEngine() {
		openAlSampleData = MemoryUtil.memAllocShort(CHUNK_FRAMES * 2);
		audioThread = new Thread(this::streamLoop, "AudioStreamThread");
		audioThread.setDaemon(true);
		audioThread.start();
	}

	public boolean load(TrackLibrary.Track nextTrack, boolean playImmediately) {
		lock.lock();
		try {
			generation++;
			state = State.STOPPED;
			playWhenReady = false;
			ended = false;
			endedGeneration = -1L;
			if (source != 0 && openAlReady) {
				clearAlErrors();
				AL10.alSourceStop(source);
				unqueueAll();
				checkAlError("stopping previous stream");
			} else if (!openAlReady && source != 0) {
				source = 0;
				buffers = new int[0];
				queuedFrames.clear();
			}
			releaseDecoder();
			track = nextTrack;
			failed = false;
			decoder = AudioDecoders.open(nextTrack.file());
			channels = decoder.getChannels();
			sampleRate = decoder.getSampleRate();
			totalFrames = decoder.getTotalFrames();
			if ((channels != 1 && channels != 2) || sampleRate <= 0 || totalFrames <= 0L) {
				throw new IOException("Unsupported or empty audio format for " + nextTrack.file());
			}
			playedFrames = 0L;
			stableFrames = 0L;
			endOfStream = false;
			if (!openAlReady) {
				state = State.PAUSED;
				playWhenReady = playImmediately;
				wakeStreamThread();
				return true;
			}
			ensureAlObjects();
			decoder.seekSeconds(0.0f);
			clearAlErrors();
			refillAllBuffers();
			if (playImmediately && !queuedFrames.isEmpty()) {
				AL10.alSourcePlay(source);
				checkAlError("starting playback");
				state = State.PLAYING;
			} else {
				state = State.PAUSED;
			}
			playWhenReady = false;
			wakeStreamThread();
			return true;
		} catch (IOException | RuntimeException exception) {
			CustomTunes.LOGGER.warn("Could not start audio track {}", nextTrack.file(), exception);
			failed = true;
			state = State.STOPPED;
			try {
				releaseDecoder();
			} finally {
				destroyAlObjects();
			}
			return false;
		} finally {
			lock.unlock();
		}
	}

	public void play() {
		lock.lock();
		try {
			if (track == null || decoder == null) {
				return;
			}
			if (!openAlReady || source == 0) {
				playWhenReady = true;
				state = State.PAUSED;
				wakeStreamThread();
				return;
			}
			playWhenReady = false;
			if (state == State.PAUSED) {
				AL10.alSourcePlay(source);
			} else if (state == State.STOPPED) {
				if (endOfStream || queuedFrames.isEmpty()) {
					restartAtZero();
				}
				if (!queuedFrames.isEmpty()) {
					AL10.alSourcePlay(source);
				}
			}
			checkAlError("starting playback");
			state = queuedFrames.isEmpty() ? State.STOPPED : State.PLAYING;
			wakeStreamThread();
		} catch (IOException | RuntimeException exception) {
			audioFailure("Could not resume playback", exception);
		} finally {
			lock.unlock();
		}
	}

	public void pause() {
		lock.lock();
		try {
			playWhenReady = false;
			if (state == State.PLAYING && source != 0 && openAlReady) {
				stableFrames = currentPositionFrames();
				AL10.alSourcePause(source);
				checkAlError("pausing playback");
				state = State.PAUSED;
			}
		} catch (RuntimeException exception) {
			audioFailure("Could not pause playback", exception);
		} finally {
			lock.unlock();
		}
	}

	public void togglePlayback() {
		if (state == State.PLAYING) {
			pause();
		} else {
			play();
		}
	}

	public void stop() {
		lock.lock();
		try {
			generation++;
			ended = false;
			endedGeneration = -1L;
			playWhenReady = false;
			if (source != 0 && openAlReady) {
				stableFrames = currentPositionFrames();
				clearAlErrors();
				AL10.alSourceStop(source);
				unqueueAll();
				checkAlError("stopping stream");
			}
			state = State.STOPPED;
			wakeStreamThread();
		} catch (RuntimeException exception) {
			audioFailure("Could not stop playback", exception);
		} finally {
			lock.unlock();
		}
	}

	public void clear() {
		lock.lock();
		try {
			generation++;
			playWhenReady = false;
			ended = false;
			endedGeneration = -1L;
			if (source != 0 && openAlReady) {
				clearAlErrors();
				AL10.alSourceStop(source);
				unqueueAll();
				checkAlError("clearing stream");
			}
			state = State.STOPPED;
			releaseDecoder();
			failed = false;
		} catch (RuntimeException exception) {
			audioFailure("Could not clear the current track", exception);
		} finally {
			lock.unlock();
		}
	}

	public boolean seek(float targetSeconds) {
		lock.lock();
		try {
			if (decoder == null || sampleRate <= 0) {
				return false;
			}
			State previousState = state;
			float safeTarget = Float.isFinite(targetSeconds) ? Math.max(0.0f, targetSeconds) : 0.0f;
			long targetFrame = Math.min(totalFrames, Math.round((double) safeTarget * sampleRate));
			if (source != 0 && openAlReady && (previousState == State.PLAYING || previousState == State.PAUSED)) {
				clearAlErrors();
				AL10.alSourceStop(source);
			}
			if (source != 0 && openAlReady) {
				unqueueAll();
				checkAlError("stopping stream for seek");
			}
			decoder.seekSeconds((float) targetFrame / sampleRate);
			generation++;
			ended = false;
			endedGeneration = -1L;
			stableFrames = targetFrame;
			playedFrames = targetFrame;
			endOfStream = targetFrame >= totalFrames;
			if (!openAlReady || source == 0) {
				wakeStreamThread();
				return true;
			}
			clearAlErrors();
			refillAllBuffers();
			if ((previousState == State.PLAYING || playWhenReady) && !queuedFrames.isEmpty()) {
				AL10.alSourcePlay(source);
				checkAlError("resuming playback after seek");
				state = State.PLAYING;
				playWhenReady = false;
			} else if (previousState == State.PAUSED) {
				if (!queuedFrames.isEmpty()) {
					AL10.alSourcePlay(source);
					AL10.alSourcePause(source);
					checkAlError("preserving paused playback after seek");
				}
				state = State.PAUSED;
			} else {
				state = State.STOPPED;
			}
			wakeStreamThread();
			return true;
		} catch (IOException | RuntimeException exception) {
			audioFailure("Could not seek in the current track", exception);
			return false;
		} finally {
			lock.unlock();
		}
	}

	public void setGain(float value) {
		float safeGain = Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
		lock.lock();
		try {
			gain = safeGain;
			if (source != 0 && openAlReady) {
				AL10.alSourcef(source, AL10.AL_GAIN, gain);
				checkAlError("updating playback volume");
			}
		} catch (RuntimeException exception) {
			audioFailure("Could not update playback volume", exception);
		} finally {
			lock.unlock();
		}
	}

	public State state() {
		return state;
	}

	public void onOpenAlAvailability(boolean soundEngineLoaded) {
		lock.lock();
		try {
			boolean ready = soundEngineLoaded && hasCurrentOpenAlContext();
			if (!ready) {
				if (openAlReady && state == State.PLAYING) {
					playWhenReady = true;
					state = State.PAUSED;
				}
				openAlReady = false;
				source = 0;
				buffers = new int[0];
				queuedFrames.clear();
				if (!unavailableLogged) {
					CustomTunes.LOGGER.warn("OpenAL is unavailable; music playback will remain paused until an audio device is ready");
					unavailableLogged = true;
				}
				return;
			}
			openAlReady = true;
			unavailableLogged = false;
			if (reloadPending || track == null || decoder == null || source != 0) {
				return;
			}
			ensureAlObjects();
			seekDecoder(stableFrames);
			refillAllBuffers();
			if (playWhenReady && !queuedFrames.isEmpty()) {
				AL10.alSourcePlay(source);
				checkAlError("starting playback after OpenAL became available");
				state = State.PLAYING;
				playWhenReady = false;
			}
		} catch (IOException | RuntimeException exception) {
			audioFailure("Could not initialize audio after OpenAL became available", exception);
		} finally {
			lock.unlock();
		}
	}

	public TrackLibrary.Track currentTrack() {
		lock.lock();
		try {
			return track;
		} finally {
			lock.unlock();
		}
	}

	public float positionSeconds() {
		lock.lock();
		try {
			return sampleRate > 0
					? (float) Math.max(0L, Math.min(totalFrames, currentPositionFrames())) / sampleRate
					: 0.0f;
		} finally {
			lock.unlock();
		}
	}

	public float durationSeconds() {
		lock.lock();
		try {
			return sampleRate > 0 ? (float) totalFrames / sampleRate : 0.0f;
		} finally {
			lock.unlock();
		}
	}

	public boolean consumeEnded() {
		lock.lock();
		try {
			if (!ended) {
				return false;
			}
			ended = false;
			return endedGeneration == generation;
		} finally {
			lock.unlock();
		}
	}

	public boolean consumeFailure() {
		lock.lock();
		try {
			if (!failed) {
				return false;
			}
			failed = false;
			return true;
		} finally {
			lock.unlock();
		}
	}

	public void beforeSoundEngineReload() {
		lock.lock();
		try {
			reloadState = state;
			reloadPositionFrames = currentPositionFrames();
			stableFrames = reloadPositionFrames;
			reloadPending = true;
			destroyAlObjects();
		} catch (RuntimeException exception) {
			audioFailure("Could not release playback before sound reload", exception);
			reloadPending = false;
		} finally {
			lock.unlock();
		}
	}

	public void onSoundEngineReload() {
		lock.lock();
		try {
			if (!reloadPending) {
				return;
			}
			if (!openAlReady) {
				reloadPending = false;
				return;
			}
			State previousState = reloadState;
			long position = reloadPositionFrames;
			reloadPending = false;
			if (track == null || decoder == null) {
				return;
			}
			ensureAlObjects();
			seekDecoder(position);
			playedFrames = position;
			stableFrames = position;
			endOfStream = position >= totalFrames;
			refillAllBuffers();
			if ((previousState == State.PLAYING || playWhenReady) && !queuedFrames.isEmpty()) {
				AL10.alSourcePlay(source);
				checkAlError("resuming playback after sound reload");
				state = State.PLAYING;
				playWhenReady = false;
			} else if (previousState == State.PAUSED && !queuedFrames.isEmpty()) {
				AL10.alSourcePlay(source);
				AL10.alSourcePause(source);
				checkAlError("preserving paused playback after sound reload");
				state = State.PAUSED;
			} else {
				state = State.STOPPED;
			}
			wakeStreamThread();
		} catch (IOException | RuntimeException exception) {
			audioFailure("Could not restore playback after sound reload", exception);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void close() {
		running = false;
		audioThread.interrupt();
		try {
			audioThread.join(1000L);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
		lock.lock();
		try {
			state = State.STOPPED;
			try {
				releaseDecoder();
			} finally {
				try {
					destroyAlObjects();
				} finally {
					if (openAlSampleData != null) {
						ShortBuffer oldBuffer = openAlSampleData;
						openAlSampleData = null;
						try {
							MemoryUtil.memFree(oldBuffer);
						} catch (RuntimeException exception) {
							CustomTunes.LOGGER.warn("Could not free OpenAL PCM staging buffer", exception);
						}
					}
				}
			}
		} finally {
			lock.unlock();
		}
	}

	private void streamLoop() {
		while (running) {
			try {
				long expectedGeneration = generation;
				lock.lock();
				try {
					if (expectedGeneration == generation && openAlReady && state == State.PLAYING && source != 0) {
						updateStream(expectedGeneration);
					}
				} finally {
					lock.unlock();
				}
				Thread.sleep(10L);
			} catch (InterruptedException exception) {
				if (!running) {
					return;
				}
			} catch (IOException | RuntimeException exception) {
				lock.lock();
				try {
					audioFailure("Audio streaming failed", exception);
				} finally {
					lock.unlock();
				}
			}
		}
	}

	private void updateStream(long streamGeneration) throws IOException {
		if (streamGeneration != generation) {
			return;
		}
		int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
		for (int index = 0; index < processed; index++) {
			if (streamGeneration != generation) {
				return;
			}
			int buffer = AL10.alSourceUnqueueBuffers(source);
			playedFrames += queuedFrames.getOrDefault(buffer, 0L);
			queuedFrames.remove(buffer);
			if (!endOfStream) {
				decodeAndQueue(buffer);
			}
		}
		int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
		if (queued == 0 && endOfStream) {
			stableFrames = totalFrames;
			state = State.STOPPED;
			ended = true;
			endedGeneration = streamGeneration;
			return;
		}
		int sourceState = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
		if (queued > 0 && sourceState != AL10.AL_PLAYING) {
			AL10.alSourcePlay(source);
			checkAlError("recovering audio stream");
		}
	}

	private void ensureAlObjects() {
		if (!openAlReady) {
			return;
		}
		if (source != 0 && buffers.length == BUFFER_COUNT) {
			return;
		}
		clearAlErrors();
		source = AL10.alGenSources();
		buffers = new int[BUFFER_COUNT];
		AL10.alGenBuffers(buffers);
		int error = AL10.alGetError();
		if (source == 0 || error != AL10.AL_NO_ERROR) {
			destroyAlObjects();
			throw new IllegalStateException("OpenAL could not allocate a source and four stream buffers (error " + error + ")");
		}
		AL10.alSourcei(source, AL10.AL_LOOPING, AL10.AL_FALSE);
		AL10.alSourcef(source, AL10.AL_GAIN, gain);
		checkAlError("configuring playback source");
	}

	private void refillAllBuffers() throws IOException {
		queuedFrames.clear();
		endOfStream = false;
		for (int buffer : buffers) {
			decodeAndQueue(buffer);
			if (endOfStream) {
				break;
			}
		}
	}

	private void decodeAndQueue(int buffer) throws IOException {
		if (decoder == null || endOfStream) {
			return;
		}
		int frames = decoder.readFrames(sampleData, CHUNK_FRAMES);
		if (frames <= 0) {
			endOfStream = true;
			return;
		}
		int sampleCount = frames * channels;
		openAlSampleData.clear();
		openAlSampleData.put(sampleData, 0, sampleCount);
		openAlSampleData.flip();
		int format = channels == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16;
		clearAlErrors();
		AL10.alBufferData(buffer, format, openAlSampleData, sampleRate);
		AL10.alSourceQueueBuffers(source, buffer);
		checkAlError("queuing decoded audio");
		queuedFrames.put(buffer, (long) frames);
	}

	private void seekDecoder(long frame) throws IOException {
		if (decoder == null || sampleRate <= 0) {
			throw new IOException("No audio decoder is loaded");
		}
		long safeFrame = Math.max(0L, Math.min(frame, totalFrames));
		decoder.seekSeconds((float) safeFrame / sampleRate);
		playedFrames = safeFrame;
		stableFrames = safeFrame;
		endOfStream = safeFrame >= totalFrames;
	}

	private void restartAtZero() throws IOException {
		seekDecoder(0L);
		unqueueAll();
		refillAllBuffers();
	}

	private long currentPositionFrames() {
		if (!openAlReady || state == State.STOPPED || source == 0) {
			return stableFrames;
		}
		int sampleOffset = AL10.alGetSourcei(source, AL11.AL_SAMPLE_OFFSET);
		return Math.max(0L, Math.min(totalFrames, playedFrames + Math.max(0, sampleOffset)));
	}

	private void unqueueAll() {
		if (!openAlReady || source == 0) {
			queuedFrames.clear();
			return;
		}
		int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
		for (int index = 0; index < queued; index++) {
			AL10.alSourceUnqueueBuffers(source);
		}
		queuedFrames.clear();
	}

	private void releaseDecoder() {
		AudioDecoder oldDecoder = decoder;
		decoder = null;
		if (oldDecoder != null) {
			try {
				oldDecoder.close();
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not close audio decoder", exception);
			}
		}
		track = null;
		channels = 0;
		sampleRate = 0;
		totalFrames = 0L;
		playedFrames = 0L;
		stableFrames = 0L;
		endOfStream = false;
		queuedFrames.clear();
	}

	private void destroyAlObjects() {
		if (!openAlReady) {
			source = 0;
			buffers = new int[0];
			queuedFrames.clear();
			return;
		}
		if (source != 0) {
			int oldSource = source;
			try {
				AL10.alSourceStop(oldSource);
				unqueueAll();
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not stop and unqueue OpenAL source {}", oldSource, exception);
			}
			source = 0;
			try {
				AL10.alDeleteSources(oldSource);
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not delete OpenAL source {}", oldSource, exception);
			}
		}
		int[] oldBuffers = buffers;
		buffers = new int[0];
		queuedFrames.clear();
		if (oldBuffers.length > 0) {
			try {
				AL10.alDeleteBuffers(oldBuffers);
			} catch (RuntimeException exception) {
				CustomTunes.LOGGER.warn("Could not delete OpenAL streaming buffers", exception);
			}
		}
	}

	private void audioFailure(String message, Exception exception) {
		CustomTunes.LOGGER.error(message, exception);
		failed = true;
		state = State.STOPPED;
		playWhenReady = false;
		ended = false;
		endedGeneration = -1L;
		if (source != 0 && openAlReady) {
			try {
				AL10.alSourceStop(source);
				unqueueAll();
			} catch (RuntimeException cleanupException) {
				CustomTunes.LOGGER.warn("Could not clear the failed OpenAL stream", cleanupException);
			}
		}
		try {
			releaseDecoder();
		} finally {
			destroyAlObjects();
		}
	}

	private void clearAlErrors() {
		for (int attempt = 0; attempt < 16; attempt++) {
			if (AL10.alGetError() == AL10.AL_NO_ERROR) {
				return;
			}
		}
		throw new IllegalStateException("Could not clear pending OpenAL errors");
	}

	private void checkAlError(String operation) {
		int error = AL10.alGetError();
		if (error != AL10.AL_NO_ERROR) {
			throw new IllegalStateException("OpenAL error " + error + " while " + operation);
		}
	}

	private void wakeStreamThread() {
		if (running) {
			audioThread.interrupt();
		}
	}

	private boolean hasCurrentOpenAlContext() {
		try {
			return AL.getCapabilities() != null && ALC10.alcGetCurrentContext() != 0L;
		} catch (IllegalStateException exception) {
			return false;
		}
	}

	public enum State {
		STOPPED,
		PLAYING,
		PAUSED
	}
}
