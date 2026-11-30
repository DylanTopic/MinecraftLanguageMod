package io.github.dylantopic.langmod.core.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class WavConversionTest {
	@Test
	void sixteenBitMonoAndStereoAreKept() {
		Wav.Audio mono = new Wav.Audio(22_050, 1, 16, false, new byte[] { 1, 2, 3, 4 });
		Wav.Audio stereo = new Wav.Audio(22_050, 2, 16, false, new byte[] { 1, 2, 3, 4 });
		assertSame(mono, Wav.toPcm16(mono));
		assertSame(stereo, Wav.toPcm16(stereo));
	}

	@Test
	void eightBitUnsigned() {
		// 128 is silence, 0 the bottom, 255 nearly the top.
		Wav.Audio audio = Wav.toPcm16(new Wav.Audio(8_000, 1, 8, false, new byte[] { (byte) 128, 0, (byte) 255 }));
		assertEquals(16, audio.bitsPerSample());
		assertArrayEquals(new short[] { 0, -32767, 32511 }, samples(audio));
	}

	@Test
	void twentyFourAndThirtyTwoBit() {
		ByteBuffer pcm24 = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN);
		pcm24.put(new byte[] { 0, 0, 0x40 }); // +0.5
		pcm24.put(new byte[] { 0, 0, (byte) 0xC0 }); // -0.5
		assertArrayEquals(new short[] { 16384, -16383 }, samples(Wav.toPcm16(new Wav.Audio(16_000, 1, 24, false, pcm24.array()))));

		ByteBuffer pcm32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(Integer.MAX_VALUE).putInt(Integer.MIN_VALUE);
		assertArrayEquals(new short[] { 32767, -32767 }, samples(Wav.toPcm16(new Wav.Audio(16_000, 1, 32, false, pcm32.array()))));
	}

	@Test
	void floatIsClipped() {
		ByteBuffer data = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f).putFloat(1.5f).putFloat(-2f);
		Wav.Audio audio = Wav.toPcm16(new Wav.Audio(24_000, 1, 32, true, data.array()));
		assertEquals(24_000, audio.sampleRate());
		assertArrayEquals(new short[] { 8192, 32767, -32767 }, samples(audio));
	}

	@Test
	void moreThanTwoChannelsAreMixedToMono() {
		// Two frames of four channels.
		Wav.Audio audio = Wav.toPcm16(new Wav.Audio(48_000, 4, 32, true, ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
				.putFloat(0.5f).putFloat(0.5f).putFloat(0f).putFloat(0f)
				.putFloat(1f).putFloat(1f).putFloat(1f).putFloat(1f).array()));
		assertEquals(1, audio.channels());
		assertArrayEquals(new short[] { 8192, 32767 }, samples(audio));
		assertEquals(audio.millis(), new Wav.Audio(48_000, 4, 32, true, new byte[32]).millis());
	}

	@Test
	void oddSampleSizesAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> Wav.toPcm16(new Wav.Audio(16_000, 1, 40, false, new byte[10])));
	}

	private static short[] samples(Wav.Audio audio) {
		ByteBuffer data = ByteBuffer.wrap(audio.data()).order(ByteOrder.LITTLE_ENDIAN);
		short[] out = new short[audio.data().length / 2];

		for (int i = 0; i < out.length; i++) {
			out[i] = data.getShort(i * 2);
		}

		return out;
	}
}
