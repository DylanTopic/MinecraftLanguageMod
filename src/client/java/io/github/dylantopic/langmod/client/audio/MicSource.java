package io.github.dylantopic.langmod.client.audio;

/**
 * An open microphone that gives 16-bit signed little-endian PCM, mono or interleaved stereo.
 * {@link MicCapture} reads it on its own thread and does the rest (resampling, voice detection), so
 * each way of reaching the hardware only has to open, read and close.
 */
interface MicSource {
	/** The device's name, as the player would recognise it. */
	String name();

	int sampleRate();

	int channels();

	/**
	 * Reads up to {@code buffer.length} bytes (whole frames). Waits for audio rather than spinning;
	 * may return 0 when nothing came, and returns -1 once closed. Throws a
	 * {@link RuntimeException} when the device fails (unplugged, say).
	 */
	int read(byte[] buffer);

	/** Releases the device. Safe to call from another thread while {@link #read} waits, and more than once. */
	void close();
}
