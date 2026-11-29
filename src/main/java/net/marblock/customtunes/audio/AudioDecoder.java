package net.marblock.customtunes.audio;

import java.io.IOException;

public interface AudioDecoder extends AutoCloseable {
	int getSampleRate();

	int getChannels();

	float getDurationSeconds();

	long getTotalFrames();

	long getCurrentFrame();

	void seekSeconds(float targetSeconds) throws IOException;

	int readFrames(short[] outInterleaved, int maxFrames) throws IOException;

	@Override
	void close();
}
