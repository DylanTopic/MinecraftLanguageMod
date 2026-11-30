package io.github.dylantopic.langmod.client.audio;

import java.util.ArrayList;
import java.util.List;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

import io.github.dylantopic.langmod.LangMod;
import io.github.dylantopic.langmod.core.audio.AudioDevices;

/** A microphone through Java Sound: the system's devices on Windows and macOS, raw ALSA cards on Linux. */
final class JavaSoundSource implements MicSource {
	private static final AudioFormat[] FORMATS = {
			new AudioFormat(16_000f, 16, 1, true, false),
			new AudioFormat(48_000f, 16, 1, true, false),
			new AudioFormat(44_100f, 16, 1, true, false),
			new AudioFormat(48_000f, 16, 2, true, false),
			new AudioFormat(44_100f, 16, 2, true, false),
	};

	private final TargetDataLine line;
	private final String name;

	private JavaSoundSource(TargetDataLine line, String name) {
		this.line = line;
		this.name = name;
	}

	/** @param preferred part of a device name, or empty for the system default */
	static JavaSoundSource open(String preferred) throws LineUnavailableException {
		LineUnavailableException last = null;

		for (Mixer.Info mixer : candidateMixers(preferred)) {
			for (AudioFormat format : FORMATS) {
				DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);

				try {
					TargetDataLine line;
					String name;

					if (mixer == null) {
						if (!AudioSystem.isLineSupported(info)) {
							continue;
						}

						line = (TargetDataLine) AudioSystem.getLine(info);
						name = "system default";
					} else {
						Mixer m = AudioSystem.getMixer(mixer);

						if (!m.isLineSupported(info)) {
							continue;
						}

						line = (TargetDataLine) m.getLine(info);
						name = mixer.getName();
					}

					// About 100 ms of buffer; we read in 20 ms chunks.
					int frameBytes = format.getFrameSize();
					line.open(format, Math.max(frameBytes * (int) (format.getSampleRate() / 10), 4096));
					line.start();
					return new JavaSoundSource(line, name);
				} catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
					last = e instanceof LineUnavailableException lue ? lue : new LineUnavailableException(e.getMessage());
				}
			}
		}

		throw last != null ? last : new LineUnavailableException("No microphone found");
	}

	/** Names of all devices Java Sound can record from. */
	static List<String> deviceNames() {
		List<String> names = new ArrayList<>();

		for (Mixer.Info info : AudioSystem.getMixerInfo()) {
			if (supportsCapture(info)) {
				names.add(info.getName());
			}
		}

		return names;
	}

	@Override
	public String name() {
		return name;
	}

	@Override
	public int sampleRate() {
		return (int) line.getFormat().getSampleRate();
	}

	@Override
	public int channels() {
		return line.getFormat().getChannels();
	}

	@Override
	public int read(byte[] buffer) {
		return line.isOpen() ? line.read(buffer, 0, buffer.length) : -1;
	}

	@Override
	public void close() {
		line.stop();
		line.close();
	}

	private static List<Mixer.Info> candidateMixers(String preferred) {
		List<Mixer.Info> result = new ArrayList<>();

		if (preferred != null && !preferred.isBlank()) {
			for (Mixer.Info info : AudioSystem.getMixerInfo()) {
				if (AudioDevices.matches(preferred, info.getName() + " " + info.getDescription()) && supportsCapture(info)) {
					result.add(info);
				}
			}

			if (result.isEmpty()) {
				LangMod.LOGGER.warn("No microphone matching '{}' (have: {}); using the default", preferred, deviceNames());
			}
		}

		result.add(null); // system default
		return result;
	}

	private static boolean supportsCapture(Mixer.Info info) {
		try {
			return AudioSystem.getMixer(info).isLineSupported(new Line.Info(TargetDataLine.class));
		} catch (RuntimeException e) {
			return false;
		}
	}
}
