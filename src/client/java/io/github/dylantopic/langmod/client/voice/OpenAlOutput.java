package io.github.dylantopic.langmod.client.voice;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.EXTThreadLocalContext;
import org.lwjgl.openal.EnumerateAllExt;
import org.lwjgl.system.MemoryUtil;

import io.github.dylantopic.langmod.core.audio.Wav;

/**
 * The voice through OpenAL Soft, on Linux through PipeWire or PulseAudio, so it follows the output
 * device and volume routing chosen there.
 *
 * <p>It opens its own device and context and never touches Minecraft's. Minecraft makes its
 * context current for the whole process ({@code alcMakeContextCurrent}) and calls OpenAL from its
 * sound thread; switching that from here would move the game's sound onto our context. So this
 * context is made current only on the calling thread with {@code ALC_EXT_thread_local_context},
 * and the AL capabilities are registered for that thread only ({@code AL.createCapabilities}
 * does that when a thread context is set; other threads still find Minecraft's). Every method
 * must therefore be called on the thread that opened it: {@link Pronouncer}'s voice thread.
 */
final class OpenAlOutput implements VoiceOutput {
	private final long device;
	private final long context;
	private final String name;
	private final Thread owner = Thread.currentThread();
	private int source;
	private int buffer;

	private OpenAlOutput(long device, long context, String name) {
		this.device = device;
		this.context = context;
		this.name = name;
	}

	/**
	 * Opens the output on this thread.
	 *
	 * @param preferred Minecraft's output device, or null for the system default; when it can't
	 *        be opened the default is used
	 */
	static OpenAlOutput open(String preferred) throws IOException {
		long device = preferred == null ? 0 : ALC10.alcOpenDevice(preferred);

		if (device == 0) {
			device = ALC10.alcOpenDevice((CharSequence) null);
		}

		if (device == 0) {
			throw new IOException("OpenAL found no sound output");
		}

		ALCCapabilities caps = ALC.createCapabilities(device);

		if (!caps.ALC_EXT_thread_local_context) {
			ALC10.alcCloseDevice(device);
			throw new IOException("OpenAL can't keep a context to one thread (no ALC_EXT_thread_local_context)");
		}

		long context = ALC10.alcCreateContext(device, (IntBuffer) null);

		if (context == 0 || !EXTThreadLocalContext.alcSetThreadContext(context)) {
			if (context != 0) {
				ALC10.alcDestroyContext(context);
			}

			ALC10.alcCloseDevice(device);
			throw new IOException("OpenAL could not make a context for the voice");
		}

		AL.createCapabilities(caps);
		String name = caps.ALC_ENUMERATE_ALL_EXT ? ALC10.alcGetString(device, EnumerateAllExt.ALC_ALL_DEVICES_SPECIFIER)
				: ALC10.alcGetString(device, ALC10.ALC_DEVICE_SPECIFIER);
		return new OpenAlOutput(device, context, name == null || name.isEmpty() ? "default output" : name);
	}

	@Override
	public String name() {
		return name;
	}

	@Override
	public void play(Wav.Audio audio, float volume) throws IOException {
		checkThread();
		stop();
		Wav.Audio pcm = Wav.toPcm16(audio);
		// AL wants samples in the machine's byte order; the WAV is little endian.
		ShortBuffer file = ByteBuffer.wrap(pcm.data()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
		ShortBuffer samples = MemoryUtil.memAllocShort(file.remaining());

		try {
			samples.put(file).flip();
			buffer = AL10.alGenBuffers();
			AL10.alBufferData(buffer, pcm.channels() == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16, samples, pcm.sampleRate());
		} finally {
			MemoryUtil.memFree(samples);
		}

		source = AL10.alGenSources();
		AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
		// Right at the listener, so a mono voice comes from straight ahead.
		AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
		AL10.alSourcef(source, AL10.AL_GAIN, volume);
		AL10.alSourcePlay(source);
		int error = AL10.alGetError();

		if (error != AL10.AL_NO_ERROR) {
			stop();
			throw new IOException("OpenAL could not play the voice (error " + error + ")");
		}
	}

	@Override
	public void stop() {
		checkThread();

		if (source != 0) {
			AL10.alSourceStop(source);
			AL10.alDeleteSources(source);
			source = 0;
		}

		if (buffer != 0) {
			AL10.alDeleteBuffers(buffer);
			buffer = 0;
		}
	}

	@Override
	public boolean playing() {
		checkThread();
		return source != 0 && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING;
	}

	@Override
	public void close() {
		stop();
		EXTThreadLocalContext.alcSetThreadContext(0);
		AL.setCurrentThread(null);
		ALC10.alcDestroyContext(context);
		ALC10.alcCloseDevice(device);
	}

	private void checkThread() {
		if (Thread.currentThread() != owner) {
			throw new IllegalStateException("OpenAL voice used from " + Thread.currentThread().getName() + ", opened on " + owner.getName());
		}
	}
}
