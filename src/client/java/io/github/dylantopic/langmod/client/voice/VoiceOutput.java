package io.github.dylantopic.langmod.client.voice;

import io.github.dylantopic.langmod.core.audio.Wav;

/**
 * Where the voice is played. {@link Pronouncer} calls every method on its one voice thread, so an
 * output may keep state tied to that thread (the OpenAL one does).
 */
interface VoiceOutput {
	/** The device's name, for the log. */
	String name();

	/** Plays the sound at {@code volume} (0 to 1), replacing whatever was playing. */
	void play(Wav.Audio audio, float volume) throws Exception;

	/** Stops the sound; the device stays open. */
	void stop();

	boolean playing();

	/** Releases the device. */
	void close();
}
