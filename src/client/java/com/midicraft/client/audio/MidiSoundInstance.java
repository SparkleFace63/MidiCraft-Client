package com.midicraft.client.audio;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * A non-positional sound instance that supports arbitrary pitch values
 * beyond Minecraft's default 0.5–2.0 range.
 *
 * OpenAL (the audio backend) natively supports pitches from near-zero to ~infinity.
 * We bypass vanilla clamping by setting the pitch field directly and overriding
 * getPitch() without any range checks.
 *
 * This gives us full 8-octave MIDI range without a resource pack.
 */
public class MidiSoundInstance extends AbstractSoundInstance {

    public MidiSoundInstance(SoundEvent event, float pitch, float volume) {
        super(event.location(), SoundSource.RECORDS, RandomSource.create());
        this.pitch  = pitch;   // set directly — no clamping
        this.volume = volume;
        this.looping  = false;
        this.attenuation = Attenuation.NONE; // play at full volume regardless of distance
        this.x = 0; this.y = 0; this.z = 0;
        this.relative = true; // relative to listener = always at player
    }

    @Override public float getPitch()  { return pitch; }  // return raw pitch, no clamp
    @Override public float getVolume() { return volume; }
    @Override public boolean canStartSilent() { return true; }
    @Override public boolean canPlaySound() { return true; }
}
