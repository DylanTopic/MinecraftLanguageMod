package io.github.dylantopic.langmod.core.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class AudioDevicesTest {
	/** What OpenAL lists on a PipeWire system with a USB microphone, USB headphones and onboard sound. */
	private static final List<String> PIPEWIRE = List.of(
			"Monitor of Bjørn Studio Mic Analog Stereo",
			"Bjørn Studio Mic Mono",
			"Monitor of USB Headphones Analog Stereo",
			"Built-in Audio Analog Stereo",
			"Monitor of Built-in Audio Digital Stereo (IEC958)");

	@Test
	void hidesMonitors() {
		assertEquals(List.of("Bjørn Studio Mic Mono", "Built-in Audio Analog Stereo"), AudioDevices.microphones(PIPEWIRE));
		assertTrue(AudioDevices.isMonitor("monitor of something"));
		assertFalse(AudioDevices.isMonitor("Studio Monitor Mic"));
	}

	@Test
	void emptyMeansTheDefault() {
		assertEquals(Optional.empty(), AudioDevices.find("", PIPEWIRE));
		assertEquals(Optional.empty(), AudioDevices.find("   ", PIPEWIRE));
		assertEquals(Optional.empty(), AudioDevices.find(null, PIPEWIRE));
	}

	@Test
	void partOfTheNameInAnyCaseOrAccent() {
		assertEquals(Optional.of("Bjørn Studio Mic Mono"), AudioDevices.find("Bjørn", PIPEWIRE));
		assertEquals(Optional.of("Bjørn Studio Mic Mono"), AudioDevices.find("bjørn", PIPEWIRE));
		assertEquals(Optional.of("Bjørn Studio Mic Mono"), AudioDevices.find("bjorn studio", PIPEWIRE));
		assertEquals(Optional.of("Built-in Audio Analog Stereo"), AudioDevices.find(" built-in ", PIPEWIRE));
		assertTrue(AudioDevices.matches("Mikrofon", "Mikrofón (USB)"));
	}

	@Test
	void aMicrophoneWinsOverAMonitorButAMonitorCanBeAsked() {
		// "Monitor of Bjørn ..." comes first in the list, but the microphone is meant.
		assertEquals(Optional.of("Bjørn Studio Mic Mono"), AudioDevices.find("Studio Mic", PIPEWIRE));
		assertEquals(Optional.of("Monitor of USB Headphones Analog Stereo"), AudioDevices.find("Headphones", PIPEWIRE));
	}

	@Test
	void noMatchFallsBackToTheDefault() {
		// Names saved from Java Sound's ALSA list ("PCH", "plughw:1,0") don't name a PipeWire source.
		assertEquals(Optional.empty(), AudioDevices.find("PCH", PIPEWIRE));
		assertEquals(Optional.empty(), AudioDevices.find("plughw:1,0", PIPEWIRE));
		assertEquals(Optional.empty(), AudioDevices.find("Bjørn", List.of()));
	}

	@Test
	void backendOrder() {
		assertEquals(List.of(AudioBackend.OPENAL, AudioBackend.JAVA_SOUND), AudioBackend.order("Linux"));
		assertEquals(List.of(AudioBackend.JAVA_SOUND), AudioBackend.order("Windows 11"));
		assertEquals(List.of(AudioBackend.JAVA_SOUND), AudioBackend.order("Mac OS X"));
		assertEquals(List.of(AudioBackend.JAVA_SOUND), AudioBackend.order("FreeBSD"));
		assertEquals(List.of(AudioBackend.JAVA_SOUND), AudioBackend.order(null));
	}

	@Test
	void theFirstBackendThatOpensIsUsed() throws Exception {
		List<AudioBackend> failed = new ArrayList<>();
		AudioBackend.Opened<String> opened = AudioBackend.openFirst(AudioBackend.order("Linux"), backend -> backend.label() + " mic",
				(backend, e) -> failed.add(backend));
		assertEquals(AudioBackend.OPENAL, opened.backend());
		assertEquals("OpenAL mic", opened.value());
		assertEquals(List.of(), failed);
	}

	@Test
	void fallsBackWhenOpenAlFailsOrIsMissing() throws Exception {
		for (RuntimeException problem : List.of(new IllegalStateException("no device"), new RuntimeException(new UnsatisfiedLinkError("libopenal.so")))) {
			List<AudioBackend> failed = new ArrayList<>();
			AudioBackend.Opened<String> opened = AudioBackend.openFirst(AudioBackend.order("Linux"), backend -> {
				if (backend == AudioBackend.OPENAL) {
					throw problem;
				}

				return "line";
			}, (backend, e) -> failed.add(backend));
			assertEquals(AudioBackend.JAVA_SOUND, opened.backend());
			assertEquals(List.of(AudioBackend.OPENAL), failed);
		}

		// A missing native library is a LinkageError, not an Exception.
		AudioBackend.Opened<String> opened = AudioBackend.openFirst(AudioBackend.order("Linux"), backend -> {
			if (backend == AudioBackend.OPENAL) {
				throw new UnsatisfiedLinkError("libopenal.so");
			}

			return "line";
		}, (backend, e) -> assertTrue(e.getMessage().contains("OpenAL is not available"), e.getMessage()));
		assertEquals(AudioBackend.JAVA_SOUND, opened.backend());
	}

	@Test
	void whenEverythingFailsTheLastReasonIsThrown() {
		List<AudioBackend> failed = new ArrayList<>();
		Exception thrown = assertThrows(Exception.class, () -> AudioBackend.openFirst(AudioBackend.order("Linux"), backend -> {
			throw new Exception(backend.label() + ": no microphone");
		}, (backend, e) -> failed.add(backend)));
		assertEquals("Java Sound: no microphone", thrown.getMessage());
		assertEquals(List.of(AudioBackend.OPENAL), failed); // the last one isn't reported twice
	}
}
