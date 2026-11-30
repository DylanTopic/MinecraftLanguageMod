package io.github.dylantopic.langmod.core.audio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Picking a sound device by the name the player typed or chose. The rule has always been "part of
 * the name, any case"; accents are ignored too, so "bjorn" finds "Bjørn Studio Mic Mono".
 */
public final class AudioDevices {
	private AudioDevices() {
	}

	/**
	 * Whether a capture device only records what another device plays. PipeWire and PulseAudio
	 * offer one "Monitor of ..." source per output; they are no use as a microphone and would let
	 * the game hear itself. The name is the sound server's description, which can be translated,
	 * so on some systems a monitor still shows up: an extra entry, nothing worse.
	 */
	public static boolean isMonitor(String name) {
		return name.regionMatches(true, 0, "Monitor of ", 0, "Monitor of ".length());
	}

	/** The names worth offering as a microphone, in the order given. */
	public static List<String> microphones(List<String> names) {
		List<String> result = new ArrayList<>();

		for (String name : names) {
			if (!isMonitor(name)) {
				result.add(name);
			}
		}

		return result;
	}

	/** Whether {@code text} contains {@code wanted}, ignoring case and accents. */
	public static boolean matches(String wanted, String text) {
		String key = fold(wanted);
		return !key.isEmpty() && fold(text).contains(key);
	}

	/**
	 * The device {@code preferred} names, from {@code names}. Empty when nothing is asked for (use
	 * the default) or nothing matches. Microphones win over monitors, so "Bjørn" means the
	 * microphone, not "Monitor of Bjørn Studio Mic Analog Stereo"; a monitor is only chosen when
	 * nothing else matches.
	 */
	public static Optional<String> find(String preferred, List<String> names) {
		if (preferred == null || fold(preferred).isEmpty()) {
			return Optional.empty();
		}

		String monitor = null;

		for (String name : names) {
			if (matches(preferred, name)) {
				if (!isMonitor(name)) {
					return Optional.of(name);
				}

				if (monitor == null) {
					monitor = name;
				}
			}
		}

		return Optional.ofNullable(monitor);
	}

	/** Lower case without accents; letters that don't decompose (ø, æ, ß, ł, đ) are spelled out. */
	static String fold(String text) {
		String plain = Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
		StringBuilder out = new StringBuilder(plain.length());

		for (int i = 0; i < plain.length(); i++) {
			char c = plain.charAt(i);

			switch (c) {
				case 'ø' -> out.append('o');
				case 'æ' -> out.append("ae");
				case 'ß' -> out.append("ss");
				case 'ł' -> out.append('l');
				case 'đ' -> out.append('d');
				default -> out.append(c);
			}
		}

		return out.toString();
	}
}
