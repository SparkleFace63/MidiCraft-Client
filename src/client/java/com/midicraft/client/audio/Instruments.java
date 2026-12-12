package com.midicraft.client.audio;

/**
 * Single source of truth for note-block instrument mapping on the client.
 *
 * The GM program numbers here are IDENTICAL to the server's McInstrument
 * (mcToGm / fromMidiProgram), so an instrument chosen in the editor survives
 * the full export -> submit -> server-import -> play round-trip exactly,
 * including the three drum instruments.
 *
 * Previously the client had four different, conflicting mapping tables
 * (MidiExporter, MidiImporter, TrackEditScreen, DirectAudioPlayer); they all
 * route through here now.
 */
public final class Instruments {
    private Instruments() {}

    /** All 16 note-block instruments, in server McInstrument enum order. */
    public static final String[] NAMES = {
        "HARP","BASS","BASS_DRUM","SNARE","HAT","BELL","FLUTE","CHIME",
        "GUITAR","XYLOPHONE","IRON_XYL","COW_BELL","DIDGERIDOO","BIT","BANJO","PLING"
    };

    /** Friendly labels, parallel to NAMES. */
    public static final String[] LABELS = {
        "Harp","Bass","Bass Drum","Snare","Hi-Hat","Bell","Flute","Chime",
        "Guitar","Xylophone","Iron Xylophone","Cow Bell","Didgeridoo","Bit","Banjo","Pling"
    };

    /** McInstrument enum name -> a UNIQUE General MIDI program number. */
    public static int mcToGm(String inst) {
        return switch (inst) {
            case "HARP"       ->   0; // Acoustic Grand Piano
            case "BASS"       ->  33; // Electric Bass (finger)
            case "BASS_DRUM"  -> 116; // Taiko Drum
            case "SNARE"      -> 115; // Woodblock
            case "HAT"        -> 114; // Steel Drums
            case "BELL"       ->   9; // Glockenspiel
            case "FLUTE"      ->  73; // Flute
            case "CHIME"      ->  14; // Tubular Bells
            case "GUITAR"     ->  24; // Acoustic Guitar (nylon)
            case "XYLOPHONE"  ->  13; // Xylophone
            case "IRON_XYL"   ->  11; // Vibraphone
            case "COW_BELL"   -> 112; // Tinkle Bell
            case "DIDGERIDOO" -> 109; // Bag pipe
            case "BIT"        ->  80; // Lead 1 (square)
            case "BANJO"      -> 105; // Banjo
            case "PLING"      ->   6; // Harpsichord
            default           ->   0;
        };
    }

    /**
     * General MIDI program -> McInstrument enum name.
     * Exact matches for our own 16 programs first (perfect round-trip), then
     * GM-family ranges for third-party MIDI files. Mirrors server fromMidiProgram.
     */
    public static String gmToMc(int p) {
        switch (p) {
            case   0: return "HARP";
            case  33: return "BASS";
            case 116: return "BASS_DRUM";
            case 115: return "SNARE";
            case 114: return "HAT";
            case   9: return "BELL";
            case  73: return "FLUTE";
            case  14: return "CHIME";
            case  24: return "GUITAR";
            case  13: return "XYLOPHONE";
            case  11: return "IRON_XYL";
            case 112: return "COW_BELL";
            case 109: return "DIDGERIDOO";
            case  80: return "BIT";
            case 105: return "BANJO";
            case   6: return "PLING";
            default:  break;
        }
        if (p <=  7) return "HARP";       // Piano
        if (p <= 15) return "XYLOPHONE";  // Chromatic percussion
        if (p <= 23) return "BELL";       // Organ
        if (p <= 31) return "GUITAR";     // Guitar
        if (p <= 39) return "BASS";       // Bass
        if (p <= 47) return "COW_BELL";   // Strings
        if (p <= 55) return "BANJO";      // Ensemble
        if (p <= 63) return "IRON_XYL";   // Brass
        if (p <= 71) return "FLUTE";      // Reed
        if (p <= 79) return "FLUTE";      // Pipe
        if (p <= 87) return "BIT";        // Synth lead
        if (p <= 95) return "DIDGERIDOO"; // Synth pad
        if (p <= 103) return "CHIME";     // Synth FX
        if (p <= 111) return "DIDGERIDOO";// Ethnic
        return "PLING";                   // Percussive / SFX
    }

    /** McInstrument enum name -> note-block sound event id. */
    public static String mcToSoundPath(String inst) {
        return "minecraft:block.note_block." + switch (inst) {
            case "HARP"       -> "harp";
            case "BASS"       -> "bass";
            case "BASS_DRUM"  -> "basedrum";
            case "SNARE"      -> "snare";
            case "HAT"        -> "hat";
            case "BELL"       -> "bell";
            case "FLUTE"      -> "flute";
            case "CHIME"      -> "chime";
            case "GUITAR"     -> "guitar";
            case "XYLOPHONE"  -> "xylophone";
            case "IRON_XYL"   -> "iron_xylophone";
            case "COW_BELL"   -> "cow_bell";
            case "DIDGERIDOO" -> "didgeridoo";
            case "BIT"        -> "bit";
            case "BANJO"      -> "banjo";
            case "PLING"      -> "pling";
            default           -> "harp";
        };
    }

    /** GM program -> note-block sound event id (melodic channels; drums use drumFor). */
    public static String gmToSoundPath(int program) {
        return mcToSoundPath(gmToMc(program));
    }

    /**
     * The MIDI note a note-block sound plays at its natural speed. Minecraft records the instruments
     * in different octaves (bass two below the harp, bells two above...), so a note's pitch has to be
     * worked out from the instrument's own starting note, not the harp's F#4 (66).
     */
    public static int referenceNote(String soundEventId) {
        String s = soundEventId.substring(soundEventId.lastIndexOf('.') + 1);
        return switch (s) {
            case "bass", "didgeridoo"           -> 42; // F#2
            case "guitar"                       -> 54; // F#3
            case "flute", "cow_bell"            -> 78; // F#5
            case "bell", "chime", "xylophone"   -> 90; // F#6
            default                             -> 66; // harp, pling, banjo, bit, iron xylophone: F#4
        };
    }

    /** Index into NAMES (same order as the server's McInstrument), or -1. */
    public static int indexOf(String inst) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(inst)) return i;
        return -1;
    }

    /**
     * General MIDI drum key (MIDI channel 10) -> note-block drum sound.
     * Must match the server's McInstrument.fromPercussion.
     */
    public static String drumFor(int midiNote) {
        return switch (midiNote) {
            case 35, 36, 41, 43, 45, 47 -> "BASS_DRUM";  // kicks, low/mid toms
            case 42, 44, 46, 49, 51, 52, 53, 54, 55, 57, 59, 69, 70, 82 -> "HAT"; // hats, cymbals, shakers
            case 56 -> "COW_BELL";
            default -> "SNARE";                           // snares, claps, high toms, others
        };
    }

    /** Settings key for a split drum track ("Drums: ..."): 100 + drum index. */
    public static int drumKey(String drumInst) { return 100 + indexOf(drumInst); }

    /** Settings key for a server track name: split drum tracks get 100+, old single "Drums" gets 9, else -1. */
    public static int drumKeyFromTrackName(String name) {
        if (name.equals("Drums")) return 9;
        if (!name.startsWith("Drums:")) return -1;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("kick"))    return drumKey("BASS_DRUM");
        if (n.contains("hi-hat"))  return drumKey("HAT");
        if (n.contains("cowbell")) return drumKey("COW_BELL");
        return drumKey("SNARE");
    }
}
