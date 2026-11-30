package io.github.dylantopic.langmod.client.voice;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineUnavailableException;

import io.github.dylantopic.langmod.core.audio.Wav;

/**
 * The voice through Java Sound's default output: the only way on Windows and macOS, and the
 * fallback on Linux (where it reaches a raw ALSA card, not PipeWire or PulseAudio).
 */
final class JavaSoundOutput implements VoiceOutput {
	private Clip clip;

	@Override
	public String name() {
		return "default output";
	}

	@Override
	public void play(Wav.Audio audio, float volume) throws LineUnavailableException {
		stop();
		AudioFormat.Encoding encoding = audio.floating() ? AudioFormat.Encoding.PCM_FLOAT
				: audio.bitsPerSample() == 8 ? AudioFormat.Encoding.PCM_UNSIGNED : AudioFormat.Encoding.PCM_SIGNED;
		int frameSize = audio.channels() * audio.bitsPerSample() / 8;
		AudioFormat format = new AudioFormat(encoding, audio.sampleRate(), audio.bitsPerSample(), audio.channels(), frameSize,
				audio.sampleRate(), false);
		byte[] data = audio.bitsPerSample() == 16 && !audio.floating() ? scaled(audio.data(), volume) : audio.data();
		Clip opened = AudioSystem.getClip();
		opened.open(format, data, 0, data.length);
		opened.addLineListener(event -> {
			if (event.getType() == LineEvent.Type.STOP) {
				event.getLine().close();
			}
		});
		opened.start();
		clip = opened;
	}

	@Override
	public void stop() {
		if (clip != null) {
			clip.stop();
			clip.close();
			clip = null;
		}
	}

	@Override
	public boolean playing() {
		return clip != null && clip.isOpen() && clip.isRunning();
	}

	@Override
	public void close() {
		stop();
	}

	/** 16-bit little-endian samples at a lower volume. */
	private static byte[] scaled(byte[] data, float volume) {
		if (volume >= 0.999f) {
			return data;
		}

		byte[] out = new byte[data.length];

		for (int i = 0; i + 1 < data.length; i += 2) {
			int sample = Math.round((short) ((data[i] & 0xFF) | (data[i + 1] << 8)) * volume);
			out[i] = (byte) sample;
			out[i + 1] = (byte) (sample >> 8);
		}

		return out;
	}
}
