package com.midicraft.client.keybinds;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.ClientSongPlayer;
import com.midicraft.client.data.ClientSong;
import com.midicraft.client.network.ModProtocol;
import com.midicraft.client.ui.SongBrowserScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Random;
import java.util.UUID;

public class KeyBinds {

    public static KeyMapping openBrowser;
    public static KeyMapping openEditor;
    public static KeyMapping likeSong;
    public static KeyMapping pauseResume;
    public static KeyMapping stop;
    public static KeyMapping skip;
    public static KeyMapping livePlay;

    private static final Random RANDOM = new Random();

    public static void register() {
        // Category key must exactly match the translation key in en_us.json
        KeyMapping.Category category = KeyMapping.Category.register(
            net.minecraft.resources.Identifier.fromNamespaceAndPath("midicraft", "keybindings"));

        openBrowser  = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.open_browser", InputConstants.UNKNOWN.getValue(), category));

        openEditor   = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.open_editor",  InputConstants.UNKNOWN.getValue(), category));
        likeSong     = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.like", InputConstants.UNKNOWN.getValue(), category));
        pauseResume  = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.pause", InputConstants.UNKNOWN.getValue(), category));
        stop         = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.stop", InputConstants.UNKNOWN.getValue(), category));
        skip         = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.skip", InputConstants.UNKNOWN.getValue(), category));
        livePlay     = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.midicraft.live_play", InputConstants.UNKNOWN.getValue(), category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {

            // Open browser
            if (openBrowser.consumeClick())
                client.gui.setScreen(new SongBrowserScreen());

            // Open the MIDI editor (local files list)
            if (openEditor.consumeClick()) {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                mc.gui.setScreen(new com.midicraft.client.ui.MidiEditorListScreen(mc.gui.screen()));
            }

            // Open the Live Play (MIDI keyboard) menu
            if (livePlay.consumeClick()) {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                mc.gui.setScreen(new com.midicraft.client.ui.LivePlayScreen(mc.gui.screen()));
            }

            if (likeSong.consumeClick() && MidiCraftClientClient.channel != null) {
                UUID playing = ClientSongPlayer.currentSongId();
                if (playing != null) {
                    MidiCraftClientClient.channel.likeSong(playing);
                }
            }

            // Pause/resume
            if (pauseResume.consumeClick()) {
                if (ClientSongPlayer.isPlaying() || ClientSongPlayer.isPaused()) {
                    ClientSongPlayer.togglePause();
                } else if (MidiCraftClientClient.channel != null) {
                    MidiCraftClientClient.channel.sendAction(ModProtocol.ACTION_PAUSE);
                }
            }

            // Stop
            if (stop.consumeClick()) {
                ClientSongPlayer.stop();
                if (MidiCraftClientClient.hud != null)
                    MidiCraftClientClient.hud.clearNowPlaying();
                if (MidiCraftClientClient.channel != null) {
                    MidiCraftClientClient.channel.sendAction(ModProtocol.ACTION_STOP);
                    MidiCraftClientClient.channel.currentPlaylistId = null;
                }
            }

            // Skip
            if (skip.consumeClick() && MidiCraftClientClient.channel != null) {
                UUID playlistId = MidiCraftClientClient.channel.currentPlaylistId;

                if (ClientSongPlayer.isPlaying() || ClientSongPlayer.isPaused()) {
                    ClientSongPlayer.stop();
                    if (MidiCraftClientClient.hud != null)
                        MidiCraftClientClient.hud.clearNowPlaying();

                    if (playlistId != null) {
                        // Playing from a playlist — tell server to advance
                        MidiCraftClientClient.channel.sendAction(ModProtocol.ACTION_SKIP);
                    } else {
                        // Playing from global list — pick a random song client-side
                        playRandomSong();
                    }
                } else {
                    // Nothing playing client-side, send to server
                    MidiCraftClientClient.channel.sendAction(ModProtocol.ACTION_SKIP);
                }
            }
        });
    }

    private static void playRandomSong() {
        List<ClientSong> songs = MidiCraftClientClient.channel.songList;
        if (songs.isEmpty()) return;
        UUID currentId = ClientSongPlayer.currentSongId();
        // Exclude current song from random pick if possible
        List<ClientSong> candidates = songs.stream()
            .filter(s -> !s.getId().equals(currentId))
            .toList();
        if (candidates.isEmpty()) candidates = songs;
        ClientSong next = candidates.get(RANDOM.nextInt(candidates.size()));
        MidiCraftClientClient.channel.requestClientSidePlay(next.getId());
        if (MidiCraftClientClient.hud != null)
            MidiCraftClientClient.hud.setNowPlaying(
                next.getId(), next.getName(), next.getAuthor(), System.currentTimeMillis());
    }
}
