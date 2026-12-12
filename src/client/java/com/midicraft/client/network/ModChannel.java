package com.midicraft.client.network;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.ClientSongPlayer;
import com.midicraft.client.audio.MidiParser;
import com.midicraft.client.audio.ParsedNote;
import com.midicraft.client.data.ClientSong;
import com.midicraft.client.data.SongCache;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ModChannel {
    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");


    public boolean connectedToMidiServer = false;
    /** Duration cache: songId → ms, populated after .mid is downloaded and parsed. */
    public final java.util.Map<java.util.UUID, Long> durationCache = new ConcurrentHashMap<>();
    public boolean canCompose  = false;
    public boolean canAdmin   = false;
    /** Admin settings from the server (S_ADMIN_SETTINGS). */
    public volatile boolean adminSustained = false;
    public volatile int adminRadius = 16, adminMaxRadius = 64;
    /** True once the server told us its plugin speaks a different protocol version. */
    private boolean versionMismatchShown = false;

    // Skip context: track what playlist/source is active for smart skip
    public volatile java.util.UUID currentPlaylistId = null;  // null = playing from global list
    public volatile boolean autoplay = true;                  // after a browser song ends, play a random next one
    private volatile java.util.UUID lastPlayedSongId = null;

    // Incoming soundfont reassembly: sessionId -> partial download
    private final java.util.Map<UUID, SfDownload> sfDownloads = new java.util.concurrent.ConcurrentHashMap<>();
    // Filenames the server already has (learned as we download them) — used to skip duplicate uploads
    private final java.util.Set<String> serverSoundfonts = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static class SfDownload {
        final String filename; final boolean isOgg; final int totalChunks; final byte[][] chunks; int received = 0;
        SfDownload(String fn, boolean ogg, int tc) { filename = fn; isOgg = ogg; totalChunks = tc; chunks = new byte[tc][]; }
    }
    public final List<ClientSong> songList = new ArrayList<>();
    public final List<com.midicraft.client.data.ClientPlaylist> playlistList = new ArrayList<>();
    public final List<com.midicraft.client.data.ClientPlaylist> myPlaylistList = new ArrayList<>();
    /** Incremented every time any list data changes — UI polls this to auto-refresh. */
    public volatile long lastDataUpdate = 0;

    /** Call after any local mutation (like, playlist edit, etc.) to force UI refresh. */
    public void markDirty() { lastDataUpdate = System.currentTimeMillis(); }
    /** Most recently received playlist detail — set when S_PLAYLIST_DETAIL arrives. */
    public volatile com.midicraft.client.data.PlaylistDetail lastPlaylistDetail = null;
    public final java.util.List<AdminSubmission> pendingSubmissions = new java.util.ArrayList<>();
    /** Soundfonts awaiting admin approval (admin view). */
    public final java.util.List<PendingSoundfont> pendingSoundfonts = new java.util.ArrayList<>();
    private Runnable onPendingSoundfontsReceived = null;
    /** Local soundfonts we've submitted this session (so the Share button shows "Pending"). */
    private final java.util.Set<String> submittedSoundfonts = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public volatile Runnable onSubmissionsReceived = null;

    public record AdminSubmission(java.util.UUID id, String name, String author, String submitter) {}
    public record PendingSoundfont(String filename, String uploader, boolean isOgg) {}

    public record TrackInfo(java.util.UUID id, String name, String instrument,
                            float volume, boolean muted, int transposeOffset, int noteCount) {}
    public final java.util.List<TrackInfo> lastSongTracks = new java.util.ArrayList<>();
    public volatile java.util.UUID lastSongTracksId = null;
    public volatile Runnable onTracksReceived = null;

    /** Channel index (0-15) → effective instrument ID for playback.
     *  Built from S_SONG_TRACKS response. Used by ClientSongPlayer. */
    /** Special key used in channel maps for the "Other Channels" catch-all track. */
    public static final int CATCH_ALL_CH = -1;
    public final java.util.Map<Integer, String> channelInstruments = new java.util.concurrent.ConcurrentHashMap<>();
    public final java.util.Map<Integer, Float>   channelVolumes    = new java.util.concurrent.ConcurrentHashMap<>();
    public final java.util.Map<Integer, Boolean> channelMuted      = new java.util.concurrent.ConcurrentHashMap<>();
    public final java.util.Map<Integer, Integer> channelTranspose  = new java.util.concurrent.ConcurrentHashMap<>();
    public volatile byte[] lastSubmissionData = null;
    public volatile Runnable onSubmissionDataReceived = null;
    /** Callback to run when playlist detail arrives. */
    public volatile Runnable onPlaylistDetailReceived = null;

    private UUID    pendingSongId;
    private boolean songListInitialLoad = true; // suppress "Loaded X songs" after first load
    private boolean pendingAutoPlay;
    private long    pendingOffsetMs;
    private long    pendingRequestedAt; // when we asked the server for the song file

    // ── Registration ──────────────────────────────────────────────────────────

    public void register() {
        // Register C2S so we can send to the server
        PayloadTypeRegistry.serverboundPlay().register(MidiPayload.TYPE, MidiPayload.CODEC);
        // Register S2C as fallback for Fabric servers
        PayloadTypeRegistry.clientboundPlay().register(MidiPayload.TYPE, MidiPayload.CODEC);

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            connectedToMidiServer = false; canCompose = false; canAdmin = false;
            versionMismatchShown = false;
            currentPlaylistId = null;
            songList.clear();
            songListInitialLoad = true;
            // Send immediately (raw bypass) AND retry after 2 seconds as fallback
            sendHandshake();
            Thread retryThread = new Thread(() -> {
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { return; }
                if (!connectedToMidiServer) {
                    client.execute(this::sendHandshake);
                }
            }, "MidiCraft-HandshakeRetry");
            retryThread.setDaemon(true);
            retryThread.start();
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            connectedToMidiServer = false;
            ClientSongPlayer.stop();
            songList.clear();
        });

        // Fallback: works if server is Fabric-based
        ClientPlayNetworking.registerGlobalReceiver(MidiPayload.TYPE, (payload, context) ->
            context.client().execute(() -> handleIncoming(payload.data())));
    }

    // ── Extract raw bytes from any CustomPacketPayload via reflection ──────────

    public static byte[] extractBytes(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (payload instanceof MidiPayload m) return m.data();
        Class<?> cls = payload.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(payload);
                    if (val instanceof byte[] b) return b;
                    if (val instanceof io.netty.buffer.ByteBuf buf) {
                        byte[] bytes = new byte[buf.readableBytes()];
                        buf.getBytes(buf.readerIndex(), bytes);
                        return bytes;
                    }
                } catch (Exception ignored) {}
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    // ── Incoming dispatch ─────────────────────────────────────────────────────

    public void handleIncoming(byte[] data) {
        if (data == null || data.length == 0) return;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        try {
            byte type = in.readByte();
            switch (type) {
                case ModProtocol.S_HANDSHAKE_ACK -> handleHandshakeAck(in);
                case ModProtocol.S_NOW_PLAYING   -> handleNowPlaying(in);
                case ModProtocol.S_PLAYBACK_STOP -> {
                    ClientSongPlayer.stop();
                    MidiCraftClientClient.hud.clearNowPlaying();
                }
                case ModProtocol.S_SONG_DATA     -> handleSongData(in);
                case ModProtocol.S_SONG_LIST     -> handleSongList(in);
                case ModProtocol.S_SUBMIT_ACK    -> handleSubmitAck(in);
                case ModProtocol.S_ERROR         -> showMessage("\u00a7cMidiCraft: " + readUtf(in));
                case ModProtocol.S_PLAYLIST_LIST    -> handlePlaylistList(in);
                case ModProtocol.S_MY_PLAYLIST_LIST -> handleMyPlaylistList(in);
                case ModProtocol.S_PLAYLIST_DETAIL  -> handlePlaylistDetail(in);
                case ModProtocol.S_PLAYLIST_ACK     -> handlePlaylistAck(in);
                case ModProtocol.S_ADMIN_SUBMISSIONS -> handleAdminSubmissions(in);
                case ModProtocol.S_ADMIN_PENDING_SF  -> handleAdminPendingSf(in);
                case ModProtocol.S_SF_REJECTED       -> handleSoundfontRejected(in);
                case ModProtocol.S_ADMIN_ACK         -> handleAdminAck(in);
                case ModProtocol.S_ADMIN_SETTINGS    -> {
                    adminSustained = in.readBoolean();
                    adminRadius    = in.readInt();
                    adminMaxRadius = in.readInt();
                    markDirty();
                }
                case ModProtocol.S_SONG_TRACKS       -> handleSongTracks(in);
                case ModProtocol.S_SUBMISSION_DATA   -> handleSubmissionData(in);
                case ModProtocol.S_SF_START          -> handleSfStart(in);
                case ModProtocol.S_SF_CHUNK          -> handleSfChunk(in);
                case ModProtocol.S_LIVE_NOTE         -> handleLiveNote(in);
                default -> LOG.info(String.valueOf("[MidiCraft] Unknown packet type: 0x" + String.format("%02X", type)));
            }
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft] Packet error: " + e.getMessage()));
        }
    }

    private void handleHandshakeAck(DataInputStream in) throws IOException {
        byte serverVersion = in.readByte();
        if (serverVersion != ModProtocol.PROTOCOL_VERSION) {
            // Different packet layout: stay disconnected (music still plays as note blocks).
            if (!versionMismatchShown) {
                versionMismatchShown = true;
                String which = serverVersion < ModProtocol.PROTOCOL_VERSION ? "older" : "newer";
                showMessage("\u00a76[MidiCraft] This server's MidiCraft plugin is " + which
                    + " than your mod, so mod features are off here. Use the mod version that matches the server.");
            }
            return;
        }
        canCompose = in.readBoolean();
        canAdmin   = in.readBoolean();
        connectedToMidiServer = true;
        showMessage("\u00a7d[MidiCraft] \u00a7aConnected! \u00a77Fetching songs...");
        requestSongList();
        requestPlaylistList();
        requestMyPlaylists();
        requestSoundfonts(); // download any soundfonts shared on the server
    }

    public void requestSoundfonts() {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_REQUEST_SOUNDFONTS);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    /** Send a live note we just performed, so the server can play it for nearby players. */
    public void sendLiveNote(int midiNote, int velocity, int distance, String instrument) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_LIVE_NOTE);
            o.writeInt(midiNote);
            o.writeByte(velocity & 0xFF);
            o.writeInt(distance);
            byte[] ib = instrument.getBytes(StandardCharsets.UTF_8);
            o.writeShort(ib.length); o.write(ib);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    /** A nearby performer played a live note — play it locally with their chosen sound. */
    private void handleLiveNote(DataInputStream in) throws IOException {
        int midiNote = in.readInt();
        int velocity = in.readByte() & 0xFF;
        String instrument = readUtf(in);
        float vol = Math.max(0.05f, Math.min(1.0f, velocity / 127.0f));
        com.midicraft.client.audio.ClientSongPlayer.playLiveNote(instrument, midiNote, vol);
    }

    private void handleNowPlaying(DataInputStream in) throws IOException {
        UUID   songId       = new UUID(in.readLong(), in.readLong());
        String name         = readUtf(in);
        String author       = readUtf(in);
        long offsetMs = Math.max(0, in.readLong()); // ms into the song, by the server's count
        in.readBoolean(); in.readBoolean();
        long startEpochMs = System.currentTimeMillis() - offsetMs; // same moment, on our clock
        MidiCraftClientClient.hud.setNowPlaying(songId, name, author, startEpochMs);
        // Always request tracks so instrument/volume/mute/transpose settings apply
        requestSongTracks(songId, null);
        if (SongCache.has(songId)) {
            startPlayback(songId, offsetMs);
        } else {
            pendingSongId = songId; pendingAutoPlay = true; pendingOffsetMs = offsetMs;
            pendingRequestedAt = System.currentTimeMillis();
            sendRequestSong(songId);
        }
    }

    private void handleSongData(DataInputStream in) throws IOException {
        UUID songId = new UUID(in.readLong(), in.readLong());
        int  len    = in.readInt();
        byte[] data = new byte[len];
        in.readFully(data);
        SongCache.put(songId, data);

        // Parse duration immediately so browser can show it without waiting for playback
        try {
            List<ParsedNote> notes = MidiParser.parse(data);
            long duration = notes.isEmpty() ? 0 : notes.get(notes.size()-1).tickMs() + 500;
            durationCache.put(songId, duration);
        } catch (Exception ignored) {}

        if (songId.equals(pendingSongId) && pendingAutoPlay) {
            pendingAutoPlay = false; pendingSongId = null;
            // Joining a song already in progress (radio, broadcast): also skip the download time to stay
            // in sync. A song we just started ourselves plays from the beginning.
            long offset = pendingOffsetMs > 2000
                ? pendingOffsetMs + (System.currentTimeMillis() - pendingRequestedAt) : pendingOffsetMs;
            startPlayback(songId, offset);
        }
    }

    private void handleSongList(DataInputStream in) throws IOException {
        int count = in.readInt();
        songList.clear();
        for (int i = 0; i < count; i++) {
            UUID id       = new UUID(in.readLong(), in.readLong());
            String name   = readUtf(in);
            String author = readUtf(in);
            long   durMs  = in.readLong();
            int    likes  = in.readInt();
            int    plays  = in.readInt();
            String block  = readUtf(in);
            songList.add(new ClientSong(id, name, author, durMs, likes, plays, block));
        }
        lastDataUpdate = System.currentTimeMillis();
        if (songListInitialLoad) {
            showMessage("\u00a7d[MidiCraft] \u00a77Loaded " + count + " song" + (count != 1 ? "s" : "") + ".");
            songListInitialLoad = false;
        }

        // Pre-populate duration cache for any songs already on disk
        Thread preload = new Thread(() -> {
            for (ClientSong s : new ArrayList<>(songList)) {
                if (durationCache.containsKey(s.getId())) continue;
                byte[] cached = SongCache.get(s.getId());
                if (cached == null) continue;
                try {
                    List<ParsedNote> notes = MidiParser.parse(cached);
                    long dur = notes.isEmpty() ? 0 : notes.get(notes.size()-1).tickMs() + 500;
                    durationCache.put(s.getId(), dur);
                } catch (Exception ignored) {}
            }
        }, "MidiCraft-DurationPreload");
        preload.setDaemon(true);
        preload.start();
    }

    private void handleSubmitAck(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        String  message = readUtf(in);
        showMessage(success ? "\u00a7a" + message : "\u00a7c" + message);
        if (success) markDirty(); // admin will see it on next /midi admin review or panel refresh
    }

    private void handleMyPlaylistList(DataInputStream in) throws IOException {
        int count = in.readInt();
        myPlaylistList.clear();
        for (int i = 0; i < count; i++) {
            UUID   id         = new UUID(in.readLong(), in.readLong());
            String name       = readUtf(in);
            String creator    = readUtf(in);
            UUID   authorUuid = new UUID(in.readLong(), in.readLong());
            int    songCount  = in.readInt();
            int    likes      = in.readInt();
            String block      = readUtf(in);
            myPlaylistList.add(new com.midicraft.client.data.ClientPlaylist(
                id, name, creator, authorUuid, songCount, likes, block));
        }
    }

    private void handlePlaylistList(DataInputStream in) throws IOException {
        int count = in.readInt();
        playlistList.clear();
        for (int i = 0; i < count; i++) {
            UUID   id         = new UUID(in.readLong(), in.readLong());
            String name       = readUtf(in);
            String creator    = readUtf(in);
            UUID   authorUuid = new UUID(in.readLong(), in.readLong());
            int    songCount  = in.readInt();
            int    likes      = in.readInt();
            String block      = readUtf(in);
            playlistList.add(new com.midicraft.client.data.ClientPlaylist(
                id, name, creator, authorUuid, songCount, likes, block));
        }
    }

    private void handlePlaylistDetail(DataInputStream in) throws IOException {
        UUID plId = new UUID(in.readLong(), in.readLong());
        String name = readUtf(in);
        UUID authorUuid = new UUID(in.readLong(), in.readLong());
        boolean isSystem = in.readBoolean();
        int count = in.readInt();
        List<com.midicraft.client.data.PlaylistDetail.SongEntry> songs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID sid      = new UUID(in.readLong(), in.readLong());
            String sName  = readUtf(in);
            String sAuthor = readUtf(in);
            String sBlock = readUtf(in);
            int    likes  = in.readInt();
            int    plays  = in.readInt();
            songs.add(new com.midicraft.client.data.PlaylistDetail.SongEntry(
                sid, sName, sAuthor, sBlock, plays, likes));
        }
        lastPlaylistDetail = new com.midicraft.client.data.PlaylistDetail(
            plId, name, authorUuid, isSystem, songs);
        if (onPlaylistDetailReceived != null) {
            Runnable cb = onPlaylistDetailReceived;
            onPlaylistDetailReceived = null;
            cb.run();
        }
    }

    private void handlePlaylistAck(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        String  message = readUtf(in);
        showMessage(success ? "\u00a7a[Playlist] " + message : "\u00a7c[Playlist] " + message);
        if (success) {
            markDirty();
            requestPlaylistList();   // re-fetch so song counts / names update
            requestMyPlaylists();    // also refresh personal playlists
        }
    }

    private void handleSongTracks(DataInputStream in) throws IOException {
        UUID songId = new UUID(in.readLong(), in.readLong());
        int count = in.readInt();
        lastSongTracks.clear();
        lastSongTracksId = songId;
        channelInstruments.clear();
        channelVolumes.clear();
        channelMuted.clear();
        channelTranspose.clear();

        for (int i = 0; i < count; i++) {
            UUID id = new UUID(in.readLong(), in.readLong());
            String name       = readUtf(in);
            String instrument = readUtf(in);
            float volume      = in.readFloat();
            boolean muted     = in.readBoolean();
            int transpose     = in.readInt();
            int noteCount     = in.readInt();
            lastSongTracks.add(new TrackInfo(id, name, instrument, volume, muted, transpose, noteCount));

            // Resolve the MIDI channel from the track name.
            // MidiImporter names tracks "Ch N – Instrument" where N is 1-based MIDI channel.
            // Use that to map correctly; fall back to track index if name doesn't match.
            int midiCh = i; // default: track index
            if (name.startsWith("Ch ")) {
                try {
                    int spaceAfterNum = name.indexOf(' ', 3);
                    String numStr = name.substring(3, spaceAfterNum > 3 ? spaceAfterNum : name.length());
                    midiCh = Integer.parseInt(numStr.trim()) - 1; // convert 1-based to 0-based
                    if (midiCh < 0 || midiCh > 15) midiCh = i; // sanity check
                } catch (Exception ignored) { midiCh = i; }
            } else if (com.midicraft.client.audio.Instruments.drumKeyFromTrackName(name) >= 0) {
                // Drum tracks: one per drum sound (100+), or 9 for an old single "Drums" track
                midiCh = com.midicraft.client.audio.Instruments.drumKeyFromTrackName(name);
            }
            String effectiveInst = com.midicraft.client.audio.CustomSoundManager
                .getEffective(id.toString(), instrument);
            channelInstruments.put(midiCh, effectiveInst);
            channelVolumes.put(midiCh, volume);
            channelMuted.put(midiCh, muted);
            channelTranspose.put(midiCh, transpose);
        }
        if (onTracksReceived != null) { Runnable cb = onTracksReceived; onTracksReceived = null; cb.run(); }
    }

    private void handleSubmissionData(DataInputStream in) throws IOException {
        UUID subId = new UUID(in.readLong(), in.readLong());
        int len = in.readInt();
        byte[] data = new byte[len];
        in.readFully(data);
        lastSubmissionData = data;
        if (onSubmissionDataReceived != null) {
            Runnable cb = onSubmissionDataReceived; onSubmissionDataReceived = null; cb.run();
        }
    }

    private void handleAdminSubmissions(DataInputStream in) throws IOException {
        int count = in.readInt();
        pendingSubmissions.clear();
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(in.readLong(), in.readLong());
            String name      = readUtf(in);
            String author    = readUtf(in);
            String submitter = readUtf(in);
            pendingSubmissions.add(new AdminSubmission(id, name, author, submitter));
        }
        if (onSubmissionsReceived != null) {
            Runnable cb = onSubmissionsReceived; onSubmissionsReceived = null; cb.run();
        }
    }

    /** Our pending soundfont was rejected — clear the "Pending" mark so it can be re-shared. */
    private void handleSoundfontRejected(DataInputStream in) throws IOException {
        String filename = readUtf(in);
        submittedSoundfonts.remove(filename);
        showMessage("\u00a7e" + filename + " wasn't approved \u2014 you can edit and re-share it.");
    }

    private void handleAdminPendingSf(DataInputStream in) throws IOException {
        int count = in.readInt();
        pendingSoundfonts.clear();
        for (int i = 0; i < count; i++) {
            String filename = readUtf(in);
            String uploader = readUtf(in);
            boolean isOgg   = in.readBoolean();
            pendingSoundfonts.add(new PendingSoundfont(filename, uploader, isOgg));
        }
        if (onPendingSoundfontsReceived != null) {
            Runnable cb = onPendingSoundfontsReceived; onPendingSoundfontsReceived = null; cb.run();
        }
    }

    private void handleAdminAck(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        String  message = readUtf(in);
        // Only show chat message for significant actions (non-empty, non-track-setting messages)
        if (!message.isEmpty() && !message.startsWith("Track ") && !message.startsWith("Transpose")) {
            showMessage(success ? "\u00a7a[Admin] " + message : "\u00a7c[Admin] " + message);
        }
        if (success) {
            markDirty();
            // Only re-fetch lists for song-level changes, not per-note track changes
            if (message.contains("Approved") || message.contains("deleted") || message.contains("Rejected")) {
                requestSongList();
                requestPlaylistList();
                requestMyPlaylists();
            }
        }
    }

    // ── Outgoing ──────────────────────────────────────────────────────────────

    private void sendHandshake() {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_HANDSHAKE);
            o.writeByte(ModProtocol.PROTOCOL_VERSION);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestSongList() {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_REQUEST_SONG_LIST);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestClientSidePlay(UUID songId) {
        currentPlaylistId = null; // playing from global list
        startClientSidePlay(songId);
    }

    /** Send a client-side play for a song without changing the current playlist context. */
    private void startClientSidePlay(UUID songId) {
        if (!connectedToMidiServer) return;
        lastPlayedSongId = songId;
        for (ClientSong s : songList) if (s.getId().equals(songId)) { s.countPlay(); break; }
        markDirty();
        requestSongTracks(songId, null); // load track settings for playback
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAY_CLIENT_SIDE);
            o.writeLong(songId.getMostSignificantBits());
            o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    /** Pick a random song to auto-play next: from the current playlist if one is active, else all songs. */
    private UUID pickAutoplaySong() {
        List<UUID> pool = new ArrayList<>();
        if (currentPlaylistId != null && lastPlaylistDetail != null
                && currentPlaylistId.equals(lastPlaylistDetail.playlistId)) {
            for (com.midicraft.client.data.PlaylistDetail.SongEntry e : lastPlaylistDetail.songs) pool.add(e.id());
        } else {
            for (ClientSong s : songList) pool.add(s.getId());
        }
        if (pool.size() > 1 && lastPlayedSongId != null) pool.remove(lastPlayedSongId); // avoid immediate repeat
        if (pool.isEmpty()) return null;
        return pool.get(new java.util.Random().nextInt(pool.size()));
    }

    public void sendAction(byte action) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ACTION);
            o.writeByte(action);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    private void sendRequestSong(UUID songId) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_REQUEST_SONG);
            o.writeLong(songId.getMostSignificantBits());
            o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestMyPlaylists() {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_REQUEST_MY_PLAYLISTS);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestPlaylistList() {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_REQUEST_PLAYLIST_LIST);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void playPlaylist(java.util.UUID playlistId) {
        if (!connectedToMidiServer) return;
        currentPlaylistId = playlistId;
        com.midicraft.client.audio.ClientSongPlayer.stop();
        if (MidiCraftClientClient.hud != null) MidiCraftClientClient.hud.clearNowPlaying();
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAY_PLAYLIST);
            o.writeLong(playlistId.getMostSignificantBits());
            o.writeLong(playlistId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    private static final int CHUNK_SIZE = 28_000; // 28KB — safe under 32KB MC limit

    /**
     * Submit a MIDI file in chunks to avoid the 32KB vanilla custom payload limit.
     * Sends C_SUBMIT_START then N×C_SUBMIT_CHUNK packets.
     */
    public void submitSong(String name, String author, byte[] midiBytes) {
        if (!connectedToMidiServer) return;
        // Generate a session ID so the server can reassemble chunks
        java.util.UUID sessionId = java.util.UUID.randomUUID();
        int totalChunks = (int) Math.ceil((double) midiBytes.length / CHUNK_SIZE);

        Thread t = new Thread(() -> {
            try {
                // START packet
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream o = new DataOutputStream(b);
                o.writeByte(ModProtocol.C_SUBMIT_START);
                o.writeLong(sessionId.getMostSignificantBits());
                o.writeLong(sessionId.getLeastSignificantBits());
                byte[] nb = name.getBytes(StandardCharsets.UTF_8);
                o.writeShort(nb.length); o.write(nb);
                byte[] ab = author.getBytes(StandardCharsets.UTF_8);
                o.writeShort(ab.length); o.write(ab);
                o.writeInt(midiBytes.length);
                o.writeInt(totalChunks);
                net.minecraft.client.Minecraft.getInstance().execute(() -> send(b.toByteArray()));
                Thread.sleep(50); // small delay so server processes START first

                // CHUNK packets
                for (int i = 0; i < totalChunks; i++) {
                    int start = i * CHUNK_SIZE;
                    int end   = Math.min(start + CHUNK_SIZE, midiBytes.length);
                    byte[] chunk = java.util.Arrays.copyOfRange(midiBytes, start, end);

                    ByteArrayOutputStream cb = new ByteArrayOutputStream();
                    DataOutputStream co = new DataOutputStream(cb);
                    co.writeByte(ModProtocol.C_SUBMIT_CHUNK);
                    co.writeLong(sessionId.getMostSignificantBits());
                    co.writeLong(sessionId.getLeastSignificantBits());
                    co.writeInt(i);
                    co.writeInt(chunk.length);
                    co.write(chunk);
                    final byte[] pkt = cb.toByteArray();
                    net.minecraft.client.Minecraft.getInstance().execute(() -> send(pkt));
                    Thread.sleep(20); // avoid flooding
                }
                LOG.info(String.valueOf("[MidiCraft] Submitted " + totalChunks + " chunks for: " + name));
            } catch (Exception e) {
                LOG.warn(String.valueOf("[MidiCraft] Chunk upload failed: " + e));
            }
        }, "MidiCraft-Upload");
        t.setDaemon(true);
        t.start();
    }

    // ── Shared soundfonts ─────────────────────────────────────────────────────

    private void handleSfStart(DataInputStream in) throws IOException {
        UUID    session  = new UUID(in.readLong(), in.readLong());
        String  filename = readUtf(in);
        boolean isOgg    = in.readBoolean();
        in.readInt();                 // total bytes (unused; reassembled from chunks)
        int     chunks   = in.readInt();
        if (chunks <= 0 || chunks > 60000) return;   // ~1.6 GB sanity ceiling; real soundfonts are well under
        serverSoundfonts.add(filename);               // remember the server has this one
        sfDownloads.put(session, new SfDownload(filename, isOgg, chunks));
    }

    /** True if the server already has a soundfont with this filename. */
    public boolean isSoundfontShared(String filename) { return serverSoundfonts.contains(filename); }

    /** True if we submitted this soundfont and it's still awaiting approval. */
    public boolean isSoundfontPending(String filename) {
        return submittedSoundfonts.contains(filename) && !serverSoundfonts.contains(filename);
    }

    private void handleSfChunk(DataInputStream in) throws IOException {
        UUID session = new UUID(in.readLong(), in.readLong());
        int  idx     = in.readInt();
        int  len     = in.readInt();
        byte[] data  = new byte[len];
        in.readFully(data);
        SfDownload dl = sfDownloads.get(session);
        if (dl == null || idx < 0 || idx >= dl.totalChunks) return;
        if (dl.chunks[idx] == null) { dl.chunks[idx] = data; dl.received++; }
        if (dl.received >= dl.totalChunks) {
            sfDownloads.remove(session);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try { for (byte[] c : dl.chunks) if (c != null) bos.write(c); } catch (IOException ignored) {}
            com.midicraft.client.audio.CustomSoundManager.saveSharedSoundfont(dl.filename, dl.isOgg, bos.toByteArray());
        }
    }

    /** Upload a local soundfont/ogg to the server so other players receive it. */
    public void uploadSoundfont(String filename) {
        if (!connectedToMidiServer) return;
        if (serverSoundfonts.contains(filename)) {
            showMessage("\u00a7e" + filename + " is already on the server \u2014 skipped.");
            return;
        }
        if (submittedSoundfonts.contains(filename)) {
            showMessage("\u00a7e" + filename + " is already awaiting approval \u2014 skipped.");
            return;
        }
        final byte[] data;
        try { data = com.midicraft.client.audio.CustomSoundManager.readLocalSoundfont(filename); }
        catch (Exception e) { showMessage("\u00a7cCouldn't read " + filename); return; }

        boolean isOgg = filename.toLowerCase().endsWith(".ogg");
        UUID    session = java.util.UUID.randomUUID();
        int     totalChunks = Math.max(1, (int) Math.ceil(data.length / (double) CHUNK_SIZE));
        submittedSoundfonts.add(filename);   // mark pending so we don't double-submit
        showMessage("\u00a7d[MidiCraft] \u00a77Submitting " + filename + " for approval...");

        Thread t = new Thread(() -> {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream o = new DataOutputStream(b);
                o.writeByte(ModProtocol.C_SF_UPLOAD_START);
                o.writeLong(session.getMostSignificantBits());
                o.writeLong(session.getLeastSignificantBits());
                byte[] nb = filename.getBytes(StandardCharsets.UTF_8);
                o.writeShort(nb.length); o.write(nb);
                o.writeBoolean(isOgg);
                o.writeInt(data.length);
                o.writeInt(totalChunks);
                net.minecraft.client.Minecraft.getInstance().execute(() -> send(b.toByteArray()));
                Thread.sleep(20);

                for (int i = 0; i < totalChunks; i++) {
                    int start = i * CHUNK_SIZE, end = Math.min(start + CHUNK_SIZE, data.length);
                    byte[] chunk = java.util.Arrays.copyOfRange(data, start, end);
                    ByteArrayOutputStream cb = new ByteArrayOutputStream();
                    DataOutputStream co = new DataOutputStream(cb);
                    co.writeByte(ModProtocol.C_SF_UPLOAD_CHUNK);
                    co.writeLong(session.getMostSignificantBits());
                    co.writeLong(session.getLeastSignificantBits());
                    co.writeInt(i);
                    co.writeInt(chunk.length);
                    co.write(chunk);
                    final byte[] pkt = cb.toByteArray();
                    net.minecraft.client.Minecraft.getInstance().execute(() -> send(pkt));
                    Thread.sleep(5);
                }
                LOG.info(String.valueOf("[MidiCraft] Uploaded soundfont " + filename + " (" + totalChunks + " chunks)"));
            } catch (Exception e) {
                LOG.warn(String.valueOf("[MidiCraft] Soundfont upload failed: " + e));
            }
        }, "MidiCraft-SfUpload");
        t.setDaemon(true);
        t.start();
    }

    public void likeSong(java.util.UUID songId) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_LIKE_SONG);
            o.writeLong(songId.getMostSignificantBits());
            o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
            markDirty();
            // Delay refresh so server has time to process the like before we re-fetch
            Thread t = new Thread(() -> {
                try { Thread.sleep(600); } catch (InterruptedException ignored) {}
                net.minecraft.client.Minecraft.getInstance().execute(() -> {
                    requestSongList();
                    requestMyPlaylists();
                });
            }, "MidiCraft-LikeRefresh");
            t.setDaemon(true);
            t.start();
        } catch (IOException ignored) {}
    }

    public void requestPlaylistDetail(UUID playlistId, Runnable callback) {
        if (!connectedToMidiServer) return;
        onPlaylistDetailReceived = callback;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_REQUEST_PLAYLIST_DETAIL);
            o.writeLong(playlistId.getMostSignificantBits());
            o.writeLong(playlistId.getLeastSignificantBits());
            send(b.toByteArray());
            markDirty();
        } catch (IOException ignored) {}
    }

    public void playlistRename(UUID playlistId, String newName) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAYLIST_RENAME);
            o.writeLong(playlistId.getMostSignificantBits());
            o.writeLong(playlistId.getLeastSignificantBits());
            byte[] nb = newName.getBytes(StandardCharsets.UTF_8);
            o.writeShort(nb.length); o.write(nb);
            send(b.toByteArray());
            markDirty();
        } catch (IOException ignored) {}
    }

    /** Change a playlist's block icon (owner or admin), then refresh lists so it shows. */
    public void setPlaylistBlock(UUID playlistId, String material) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_SET_PLAYLIST_BLOCK);
            o.writeLong(playlistId.getMostSignificantBits());
            o.writeLong(playlistId.getLeastSignificantBits());
            byte[] mb = material.getBytes(StandardCharsets.UTF_8);
            o.writeShort(mb.length); o.write(mb);
            send(b.toByteArray());
        } catch (IOException ignored) {}
        requestPlaylistList();
        requestMyPlaylists();
    }

    /** Create a new playlist with the given name and icon, then refresh My Playlists. */
    public void createPlaylist(String name, String block) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAYLIST_CREATE);
            byte[] nb = name.getBytes(StandardCharsets.UTF_8);
            o.writeShort(nb.length); o.write(nb);
            byte[] bb = (block == null || block.isEmpty() ? "JUKEBOX" : block).getBytes(StandardCharsets.UTF_8);
            o.writeShort(bb.length); o.write(bb);
            send(b.toByteArray());
        } catch (IOException ignored) {}
        requestMyPlaylists();
    }

    public void playlistAddSong(UUID playlistId, UUID songId) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAYLIST_ADD_SONG);
            o.writeLong(playlistId.getMostSignificantBits()); o.writeLong(playlistId.getLeastSignificantBits());
            o.writeLong(songId.getMostSignificantBits());     o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
            markDirty();
        } catch (IOException ignored) {}
    }

    public void playlistRemoveSong(UUID playlistId, UUID songId) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAYLIST_REMOVE_SONG);
            o.writeLong(playlistId.getMostSignificantBits()); o.writeLong(playlistId.getLeastSignificantBits());
            o.writeLong(songId.getMostSignificantBits());     o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
            markDirty();
        } catch (IOException ignored) {}
    }

    public void playlistDelete(UUID playlistId) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_PLAYLIST_DELETE);
            o.writeLong(playlistId.getMostSignificantBits());
            o.writeLong(playlistId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestSongTracks(UUID songId, Runnable callback) {
        onTracksReceived = callback;
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_REQUEST_SONG_TRACKS);
            o.writeLong(songId.getMostSignificantBits());
            o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void setTrackVolume(UUID trackId, float volume) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_SET_TRACK_VOLUME);
            o.writeLong(trackId.getMostSignificantBits()); o.writeLong(trackId.getLeastSignificantBits());
            o.writeFloat(volume);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void setTrackMuted(UUID trackId, boolean muted) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_SET_TRACK_MUTED);
            o.writeLong(trackId.getMostSignificantBits()); o.writeLong(trackId.getLeastSignificantBits());
            o.writeBoolean(muted);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void setTrackTranspose(UUID trackId, int semitones) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_SET_TRACK_TRANSPOSE);
            o.writeLong(trackId.getMostSignificantBits()); o.writeLong(trackId.getLeastSignificantBits());
            o.writeInt(semitones);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void setTrackInstrument(UUID trackId, String instrument) {
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_SET_TRACK_INSTRUMENT);
            o.writeLong(trackId.getMostSignificantBits());
            o.writeLong(trackId.getLeastSignificantBits());
            byte[] ib = instrument.getBytes(StandardCharsets.UTF_8);
            o.writeShort(ib.length); o.write(ib);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void requestSubmissionData(UUID subId, Runnable callback) {
        onSubmissionDataReceived = callback;
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_REQUEST_SUBMISSION_DATA);
            o.writeLong(subId.getMostSignificantBits());
            o.writeLong(subId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminGetSubmissions(Runnable callback) {
        onSubmissionsReceived = callback;
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_ADMIN_GET_SUBMISSIONS);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminApprove(UUID subId) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_APPROVE);
            o.writeLong(subId.getMostSignificantBits()); o.writeLong(subId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminReject(UUID subId) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_REJECT);
            o.writeLong(subId.getMostSignificantBits()); o.writeLong(subId.getLeastSignificantBits());
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminDeleteSong(UUID songId) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_DELETE_SONG);
            o.writeLong(songId.getMostSignificantBits()); o.writeLong(songId.getLeastSignificantBits());
            send(b.toByteArray()); markDirty();
        } catch (IOException ignored) {}
    }

    public void adminGetPendingSoundfonts(Runnable callback) {
        onPendingSoundfontsReceived = callback;
        if (!connectedToMidiServer) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            new DataOutputStream(b).writeByte(ModProtocol.C_ADMIN_GET_PENDING_SF);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminApproveSoundfont(String filename) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_APPROVE_SF);
            byte[] fb = filename.getBytes(StandardCharsets.UTF_8);
            o.writeShort(fb.length); o.write(fb);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminRejectSoundfont(String filename) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_REJECT_SF);
            byte[] fb = filename.getBytes(StandardCharsets.UTF_8);
            o.writeShort(fb.length); o.write(fb);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    public void adminRenameSong(UUID songId, String newName) { sendSongText(ModProtocol.C_ADMIN_RENAME_SONG, songId, newName); }
    public void adminSetAuthor(UUID songId, String author)   { sendSongText(ModProtocol.C_ADMIN_SET_AUTHOR, songId, author); }
    public void adminToggleSustained() { sendSimple(ModProtocol.C_ADMIN_TOGGLE_SUSTAINED); }
    public void adminGetSettings()     { sendSimple(ModProtocol.C_ADMIN_GET_SETTINGS); }
    public void adminSetRadius(int blocks) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_SET_RADIUS);
            o.writeInt(blocks);
            send(b.toByteArray());
        } catch (IOException ignored) {}
    }

    private void sendSimple(byte type) {
        if (!connectedToMidiServer) return;
        send(new byte[] { type });
    }

    /** Sends [type][song uuid][utf text], then refreshes the song list once the server has applied it. */
    private void sendSongText(byte type, UUID songId, String text) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(type);
            o.writeLong(songId.getMostSignificantBits()); o.writeLong(songId.getLeastSignificantBits());
            byte[] tb = text.getBytes(StandardCharsets.UTF_8);
            o.writeShort(tb.length); o.write(tb);
            send(b.toByteArray());
            Thread t = new Thread(() -> {
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                net.minecraft.client.Minecraft.getInstance().execute(() -> { requestSongList(); markDirty(); });
            }, "MidiCraftAdminRefresh");
            t.setDaemon(true);
            t.start();
        } catch (IOException ignored) {}
    }

    public void adminSetBlock(UUID songId, String block) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(ModProtocol.C_ADMIN_SET_BLOCK);
            o.writeLong(songId.getMostSignificantBits()); o.writeLong(songId.getLeastSignificantBits());
            byte[] bb = block.getBytes(StandardCharsets.UTF_8);
            o.writeShort(bb.length); o.write(bb);
            send(b.toByteArray());
            // Refresh song list after delay so server processes the change first
            Thread t = new Thread(() -> {
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                net.minecraft.client.Minecraft.getInstance().execute(() -> {
                    requestSongList();
                    markDirty();
                });
            }, "MidiCraft-BlockRefresh");
            t.setDaemon(true);
            t.start();
        } catch (IOException ignored) {}
    }

    public void notifySongEnded() {
        MidiCraftClientClient.hud.clearNowPlaying();
        if (!connectedToMidiServer) return;
        // Auto-play: queue up a random next song (from the active playlist, or all songs)
        if (autoplay) {
            UUID next = pickAutoplaySong();
            if (next != null) {
                final UUID n = next;
                net.minecraft.client.Minecraft.getInstance().execute(() -> startClientSidePlay(n));
            }
        }
        // Refresh song list so play count updates (delay so server processes first)
        Thread t = new Thread(() -> {
            try { Thread.sleep(800); } catch (InterruptedException ignored) {}
            net.minecraft.client.Minecraft.getInstance().execute(this::requestSongList);
        }, "MidiCraft-PlayCountRefresh");
        t.setDaemon(true);
        t.start();
    }

    private void startPlayback(UUID songId, long offsetMs) {
        byte[] bytes = SongCache.get(songId);
        if (bytes == null) { showMessage("\u00a7cMidiCraft: Cached file missing."); return; }
        try {
            List<ParsedNote> notes = MidiParser.parse(bytes);
            long duration = notes.isEmpty() ? 0 : notes.get(notes.size()-1).tickMs() + 500;
            durationCache.put(songId, duration); // cache for browser display
            new ClientSongPlayer(songId, notes, duration, offsetMs).start();
        } catch (Exception e) { showMessage("\u00a7cMidiCraft: Parse failed — " + e.getMessage()); }
    }

    private void send(byte[] data) {
        // Use ClientPlayNetworking if channel is ready, otherwise send raw via connection
        // This bypasses the canSend() check which is false on Paper servers at JOIN time
        // because minecraft:register hasn't completed the exchange yet.
        if (ClientPlayNetworking.canSend(MidiPayload.TYPE)) {
            ClientPlayNetworking.send(new MidiPayload(data));
            return;
        }
        // Fallback: build and send a ServerboundCustomPayloadPacket directly
        try {
            net.minecraft.client.multiplayer.ClientPacketListener handler =
                net.minecraft.client.Minecraft.getInstance().getConnection();
            if (handler == null) return;
            // Get Connection via reflection
            Connection conn = findConnection(handler);
            if (conn == null) return;
            // Send raw bytes on our channel
            conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new MidiPayload(data)));
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft] Raw send failed: " + e));
        }
    }

    private static Connection findConnection(Object obj) {
        Class<?> cls = obj.getClass();
        while (cls != null && cls != Object.class) {
            for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                if (Connection.class.isAssignableFrom(f.getType())) {
                    try { f.setAccessible(true); return (Connection) f.get(obj); }
                    catch (Exception ignored) {}
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    private void showMessage(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null)
            mc.player.sendSystemMessage(Component.literal(text));
    }

    private static String readUtf(DataInputStream in) throws IOException {
        int len = in.readShort() & 0xFFFF;
        byte[] b = new byte[len]; in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }
}
