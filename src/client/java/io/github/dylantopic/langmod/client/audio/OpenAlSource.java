package io.github.dylantopic.langmod.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sound.sampled.LineUnavailableException;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;
import org.lwjgl.openal.EXTDisconnect;

import io.github.dylantopic.langmod.LangMod;
import io.github.dylantopic.langmod.core.audio.AudioDevices;
import io.github.dylantopic.langmod.core.audio.Vad;

/**
 * A microphone through OpenAL Soft, the library Minecraft already uses for its own sound. On Linux
 * it goes through PipeWire or PulseAudio, so it lists the sound server's sources by the names
 * the player knows and, with no name given, records from the default source chosen there.
 *
 * <p>Capture devices are separate from Minecraft's playback device and need no OpenAL context,
 * so this never touches the game's sound. OpenAL Soft resamples and mixes down to 16 kHz mono
 * itself, which is what the speech recogniser wants.
 */
final class OpenAlSource implements MicSource {
	private static final int RATE = Vad.SAMPLE_RATE;
	/** One second of audio buffered by OpenAL, far more than the capture thread ever falls behind. */
	private static final int BUFFER_SAMPLES = RATE;
	/** How long to wait when less than a read's worth has arrived. */
	private static final long POLL_MILLIS = 10;

	private final Object lock = new Object();
	private final String name;
	/** Whether OpenAL can tell us the microphone was unplugged (it then just stops sending audio). */
	private final boolean canTellDisconnect;
	private ByteBuffer samples = ByteBuffer.allocateDirect(0);
	/** 0 once closed. Only used while holding {@link #lock}, so closing can't race a read. */
	private long device;

	private OpenAlSource(long device, String name) {
		this.device = device;
		this.name = name;
		this.canTellDisconnect = ALC10.alcIsExtensionPresent(device, "ALC_EXT_disconnect");
	}

	/** @param preferred part of a device name, or empty for the sound server's default source */
	static OpenAlSource open(String preferred) throws LineUnavailableException {
		List<String> names = allDeviceNames();
		Optional<String> wanted = AudioDevices.find(preferred, names);

		if (preferred != null && !preferred.isBlank() && wanted.isEmpty()) {
			LangMod.LOGGER.warn("No microphone matching '{}' (have: {}); using the default", preferred, AudioDevices.microphones(names));
		}

		List<String> tries = new ArrayList<>();
		wanted.ifPresent(tries::add);
		tries.add(null); // the default source

		for (String name : tries) {
			long device = ALC11.alcCaptureOpenDevice(name, RATE, AL10.AL_FORMAT_MONO16, BUFFER_SAMPLES);

			if (device == 0) {
				LangMod.LOGGER.debug("OpenAL could not open {}", name == null ? "the default microphone" : name);
				continue;
			}

			ALC11.alcCaptureStart(device);
			int error = ALC10.alcGetError(device);

			if (error != ALC10.ALC_NO_ERROR) {
				ALC11.alcCaptureCloseDevice(device);
				LangMod.LOGGER.debug("OpenAL could not start {} (error {})", name == null ? "the default microphone" : name, error);
				continue;
			}

			String opened = ALC10.alcGetString(device, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
			return new OpenAlSource(device, opened == null || opened.isEmpty() ? (name == null ? "default" : name) : opened);
		}

		throw new LineUnavailableException("No microphone found");
	}

	/** The microphones OpenAL can record from, without the sound server's "Monitor of ..." sources. */
	static List<String> deviceNames() {
		return AudioDevices.microphones(allDeviceNames());
	}

	private static List<String> allDeviceNames() {
		List<String> names = ALUtil.getStringList(0, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
		return names == null ? List.of() : names;
	}

	@Override
	public String name() {
		return name;
	}

	@Override
	public int sampleRate() {
		return RATE;
	}

	@Override
	public int channels() {
		return 1;
	}

	@Override
	public int read(byte[] buffer) {
		int wanted = buffer.length / 2;

		while (true) {
			synchronized (lock) {
				if (device == 0) {
					return -1;
				}

				if (ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES) >= wanted) {
					if (samples.capacity() < wanted * 2) {
						samples = ByteBuffer.allocateDirect(wanted * 2);
					}

					ALC11.alcCaptureSamples(device, samples, wanted);
					samples.get(0, buffer, 0, wanted * 2);

					if (ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN) {
						swapBytes(buffer, wanted * 2);
					}

					return wanted * 2;
				}

				if (canTellDisconnect && ALC10.alcGetInteger(device, EXTDisconnect.ALC_CONNECTED) == 0) {
					throw new IllegalStateException("The microphone was disconnected");
				}
			}

			try {
				Thread.sleep(POLL_MILLIS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return 0;
			}
		}
	}

	@Override
	public void close() {
		synchronized (lock) {
			if (device != 0) {
				ALC11.alcCaptureStop(device);
				ALC11.alcCaptureCloseDevice(device);
				device = 0;
			}
		}
	}

	/** OpenAL gives samples in the machine's byte order; the rest of the mod reads little endian. */
	private static void swapBytes(byte[] data, int length) {
		for (int i = 0; i + 1 < length; i += 2) {
			byte b = data[i];
			data[i] = data[i + 1];
			data[i + 1] = b;
		}
	}
}
