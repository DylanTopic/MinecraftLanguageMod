package io.github.dylantopic.langmod.client.audio;

import java.util.List;

import javax.sound.sampled.LineUnavailableException;

import io.github.dylantopic.langmod.LangMod;
import io.github.dylantopic.langmod.core.audio.AudioBackend;
import io.github.dylantopic.langmod.core.audio.Resampler;
import io.github.dylantopic.langmod.core.audio.Vad;

/**
 * Records from a microphone on its own thread, converts to 16 kHz mono and runs voice activity
 * detection. The microphone is only open while an instance exists: create one when listening
 * starts and {@link #close()} it as soon as listening ends.
 *
 * <p>Listener methods are called on the capture thread.
 */
public final class MicCapture implements AutoCloseable {
	public interface Listener {
		/** Somebody started speaking. */
		void onSpeechStart();

		/** An utterance is complete (16 kHz mono). */
		void onClip(float[] samples);

		/** Something started but was too short to be speech (a click or bump). */
		default void onDiscarded() {
		}

		/** The microphone failed; it is closed. */
		void onError(String message);
	}

	private final MicSource source;
	private final String deviceName;
	private final Vad vad;
	private final Listener listener;
	private final Thread thread;
	private volatile boolean running = true;
	private volatile boolean paused;
	private volatile float levelDb = -100f;
	private volatile float thresholdDb = -50f;
	private volatile boolean inSpeech;

	private MicCapture(MicSource source, Vad.Config vadConfig, Listener listener) {
		this.source = source;
		this.deviceName = source.name() + " @ " + source.sampleRate() + " Hz";
		this.vad = new Vad(vadConfig);
		this.listener = listener;
		this.thread = new Thread(this::run, "LangMod-Mic");
		this.thread.setDaemon(true);
	}

	/**
	 * Opens the microphone and starts listening. On Linux this goes through OpenAL (PipeWire or
	 * PulseAudio) and falls back to Java Sound if that can't open anything; elsewhere it is Java
	 * Sound. See {@link AudioBackend}.
	 *
	 * @param preferredDevice part of a device name, or empty for the system default
	 */
	public static MicCapture open(String preferredDevice, Vad.Config vadConfig, Listener listener) throws LineUnavailableException {
		AudioBackend.Opened<MicSource> opened;

		try {
			opened = AudioBackend.openFirst(AudioBackend.order(), backend -> switch (backend) {
				case OPENAL -> OpenAlSource.open(preferredDevice);
				case JAVA_SOUND -> JavaSoundSource.open(preferredDevice);
			}, (backend, e) -> LangMod.LOGGER.warn("{} could not open a microphone ({}); trying the next way", backend.label(), e.getMessage()));
		} catch (LineUnavailableException e) {
			throw e;
		} catch (Exception e) {
			throw new LineUnavailableException(e.getMessage() == null ? e.toString() : e.getMessage());
		}

		MicCapture capture = new MicCapture(opened.value(), vadConfig, listener);
		capture.thread.start();
		LangMod.LOGGER.info("Microphone open: {} ({})", capture.deviceName, opened.backend().label());
		return capture;
	}

	/**
	 * Names of the devices that can be recorded from, for /langmod mics and the settings: the sound
	 * server's sources on Linux (Java Sound's list if OpenAL has none), Java Sound's list elsewhere.
	 */
	public static List<String> deviceNames() {
		for (AudioBackend backend : AudioBackend.order()) {
			try {
				List<String> names = switch (backend) {
					case OPENAL -> OpenAlSource.deviceNames();
					case JAVA_SOUND -> JavaSoundSource.deviceNames();
				};

				if (!names.isEmpty()) {
					return names;
				}
			} catch (RuntimeException | LinkageError e) {
				LangMod.LOGGER.debug("{} can't list microphones: {}", backend.label(), e.toString());
			}
		}

		return List.of();
	}

	/** While paused, audio is read and thrown away (the device stays open, nothing is recorded). */
	public void setPaused(boolean paused) {
		this.paused = paused;
	}

	public String deviceName() {
		return deviceName;
	}

	/** Current input level in dBFS, for meters. */
	public float levelDb() {
		return levelDb;
	}

	/** Level above which sound counts as speech. */
	public float thresholdDb() {
		return thresholdDb;
	}

	public boolean inSpeech() {
		return inSpeech;
	}

	@Override
	public void close() {
		running = false;
		source.close();
		LangMod.LOGGER.info("Microphone closed");
	}

	private void run() {
		Resampler resampler = new Resampler(source.sampleRate(), source.channels(), Vad.SAMPLE_RATE);
		// 20 ms of 16-bit audio.
		byte[] buffer = new byte[2 * source.channels() * (source.sampleRate() / 50)];
		float[] frame = new float[Vad.FRAME_SAMPLES];
		int filled = 0;
		boolean wasPaused = false;

		try {
			while (running) {
				int read = source.read(buffer);

				if (read < 0) {
					break; // closed
				}

				if (read == 0) {
					continue;
				}

				for (float sample : resampler.process(buffer, read)) {
					frame[filled++] = sample;

					if (filled < frame.length) {
						continue;
					}

					filled = 0;
					levelDb = Vad.levelDb(frame);

					if (paused) {
						wasPaused = true;
						inSpeech = false;
						continue;
					}

					if (wasPaused) {
						vad.reset();
						wasPaused = false;
					}

					Vad.Event event = vad.feed(frame);
					thresholdDb = vad.threshold();
					inSpeech = vad.inSpeech();

					switch (event) {
						case SPEECH_START -> listener.onSpeechStart();
						case CLIP_READY -> listener.onClip(vad.takeClip());
						case CLIP_DISCARDED -> listener.onDiscarded();
						case NONE -> {
						}
					}
				}
			}
		} catch (RuntimeException e) {
			if (running) {
				LangMod.LOGGER.error("Microphone failed", e);
				running = false;
				source.close();
				listener.onError(e.getMessage() == null ? e.toString() : e.getMessage());
			}
		}
	}
}
