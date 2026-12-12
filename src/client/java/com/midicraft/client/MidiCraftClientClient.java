package com.midicraft.client;

import com.midicraft.client.audio.CustomSoundManager;
import com.midicraft.client.editor.LocalMidiManager;
import com.midicraft.client.editor.UndoHistory;
import com.midicraft.client.data.SongCache;
import com.midicraft.client.keybinds.KeyBinds;
import com.midicraft.client.network.ModChannel;
import com.midicraft.client.ui.NowPlayingHud;
import net.fabricmc.api.ClientModInitializer;

/**
 * MidiCraft Client — client entry point.
 * All our logic runs here since this is a client-only mod.
 */
public class MidiCraftClientClient implements ClientModInitializer {

    /** Handles all plugin channel communication with the server. */
    public static ModChannel channel;

    /** Bottom-left Now Playing HUD overlay. */
    public static NowPlayingHud hud;

    @Override
    public void onInitializeClient() {
        SongCache.init();
        CustomSoundManager.init();
        LocalMidiManager.init();
        UndoHistory.init();

        channel = new ModChannel();
        hud     = new NowPlayingHud();

        channel.register();
        KeyBinds.register();
        NowPlayingHud.register();
    }
}
