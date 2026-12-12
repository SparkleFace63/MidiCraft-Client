package com.midicraft.client.audio;

import com.midicraft.client.MidiCraftClientClient;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Transmitter;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures notes from a connected MIDI input device (e.g. a MIDI keyboard) and:
 *   - plays the chosen instrument locally with no delay (the performer hears it instantly), and
 *   - streams each note to the server so nearby players hear it too.
 * Stays active after the menu closes, so the player can perform while moving around in-game.
 */
public class LiveMidiInput {

    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");

    private static volatile boolean active = false;
    private static MidiDevice device = null;
    private static String deviceName = "";

    private static volatile String instrument = "HARP";
    private static volatile int    distance   = 48;
    private static volatile float  volume     = 1.0f;

    public static boolean isActive()   { return active; }
    public static String  deviceName() { return deviceName; }
    public static String  instrument() { return instrument; }
    public static int     distance()   { return distance; }
    public static float   volume()     { return volume; }

    public static void setInstrument(String i) { if (i != null) instrument = i; }
    public static void setDistance(int d)      { distance = Math.max(1, Math.min(96, d)); }
    public static void setVolume(float v)      { volume = Math.max(0.05f, Math.min(1.0f, v)); }

    /** Names of MIDI devices that can send notes (inputs). */
    public static List<String> listInputDevices() {
        List<String> out = new ArrayList<>();
        try {
            for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
                try {
                    MidiDevice d = MidiSystem.getMidiDevice(info);
                    if (d.getMaxTransmitters() != 0) {
                        String name = info.getName();
                        if (!out.contains(name)) out.add(name);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft] MIDI device scan failed: " + e));
        }
        return out;
    }

    /** Open the named device and begin capturing. Returns false if it couldn't be opened. */
    public static boolean start(String name, String inst, int dist, float vol) {
        stop();
        setInstrument(inst);
        setDistance(dist);
        setVolume(vol);
        try {
            MidiDevice.Info chosen = null;
            for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
                MidiDevice d = MidiSystem.getMidiDevice(info);
                if (d.getMaxTransmitters() != 0 && info.getName().equals(name)) { chosen = info; break; }
            }
            if (chosen == null) return false;
            device = MidiSystem.getMidiDevice(chosen);
            device.open();
            Transmitter trans = device.getTransmitter();
            trans.setReceiver(new Receiver() {
                @Override public void send(MidiMessage msg, long timeStamp) {
                    if (!active) return;
                    if (msg instanceof ShortMessage sm) {
                        int cmd = sm.getCommand();
                        if (cmd == ShortMessage.NOTE_ON && sm.getData2() > 0)
                            onNoteOn(sm.getData1(), sm.getData2());
                    }
                }
                @Override public void close() {}
            });
            deviceName = name;
            active = true;
            LOG.info(String.valueOf("[MidiCraft] Live MIDI input started: " + name));
            return true;
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft] Failed to open MIDI device '" + name + "': " + e));
            stop();
            return false;
        }
    }

    public static void stop() {
        active = false;
        deviceName = "";
        if (device != null) {
            try { device.close(); } catch (Exception ignored) {}
            device = null;
        }
    }

    private static void onNoteOn(int midiNote, int velocity) {
        float vol = volume * (velocity / 127.0f);
        // Local playback — call directly for lowest latency (audio already runs off the render thread).
        try { ClientSongPlayer.playLiveNote(instrument, midiNote, vol); } catch (Exception ignored) {}
        // Stream to the server (network send must run on the client thread).
        final int n = midiNote, v = velocity, dist = distance;
        final String inst = instrument;
        com.midicraft.client.network.ModChannel ch = MidiCraftClientClient.channel;
        if (ch != null) {
            try { Minecraft.getInstance().execute(() -> ch.sendLiveNote(n, v, dist, inst)); }
            catch (Exception ignored) {}
        }
    }
}
