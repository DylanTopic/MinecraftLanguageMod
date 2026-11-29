package io.github.dylantopic.langmod.core.audio;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * How the mod reaches the sound hardware.
 *
 * <p>On Linux, Java Sound only talks to raw ALSA cards: it does not see PipeWire or PulseAudio,
 * so it ignores the default microphone chosen there and can only open a card the sound server is
 * not using at that moment (then holding it so nothing else can). OpenAL Soft, which Minecraft
 * ships for its own sound, goes through PipeWire or PulseAudio, so it is tried first there. On
 * Windows and macOS Java Sound already uses the system's devices and stays the only path.
 */
public enum AudioBackend {
	OPENAL("OpenAL"),
	JAVA_SOUND("Java Sound");

	private final String label;

	AudioBackend(String label) {
		this.label = label;
	}

	/** The name used in the log. */
	public String label() {
		return label;
	}

	/** The backends to try, in order, on the system called {@code osName} (as in {@code os.name}). */
	public static List<AudioBackend> order(String osName) {
		boolean linux = osName != null && osName.toLowerCase(Locale.ROOT).startsWith("linux");
		return linux ? List.of(OPENAL, JAVA_SOUND) : List.of(JAVA_SOUND);
	}

	/** The backends to try on this computer. */
	public static List<AudioBackend> order() {
		return order(System.getProperty("os.name"));
	}

	/** Opens a device with one backend. */
	public interface Opener<T> {
		T open(AudioBackend backend) throws Exception;
	}

	/** What {@link #openFirst} opened, and with which backend. */
	public record Opened<T>(AudioBackend backend, T value) {
	}

	/**
	 * Opens with the first backend in {@code order} that works. A backend whose native library is
	 * missing counts as one that failed. {@code onFailure} hears about each failure that has another
	 * backend after it; when they all fail, the last failure is thrown, so the player sees the
	 * reason the last resort gave (with one backend, the same message as before there was a choice).
	 */
	public static <T> Opened<T> openFirst(List<AudioBackend> order, Opener<T> opener, BiConsumer<AudioBackend, Exception> onFailure)
			throws Exception {
		Exception last = new IllegalStateException("No sound backend to try");

		for (int i = 0; i < order.size(); i++) {
			AudioBackend backend = order.get(i);

			try {
				return new Opened<>(backend, opener.open(backend));
			} catch (Exception e) {
				last = e;
			} catch (LinkageError e) {
				last = new IllegalStateException(backend.label() + " is not available: " + e, e);
			}

			if (i + 1 < order.size()) {
				onFailure.accept(backend, last);
			}
		}

		throw last;
	}
}
