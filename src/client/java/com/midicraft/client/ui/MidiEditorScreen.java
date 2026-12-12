package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.ClientSongPlayer;
import com.midicraft.client.audio.DirectAudioPlayer;
import com.midicraft.client.audio.MidiParser;
import com.midicraft.client.audio.ParsedNote;
import com.midicraft.client.editor.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

public class MidiEditorScreen extends Screen {

    // ── Layout ────────────────────────────────────────────────────────────────
    private static final int TOOLBAR_H  = 22;
    private static final int NAME_H      = 12; // slim bar under the toolbar for the song name
    private static final int TRACK_ROW  = 18;
    private static final int TRACKS_VISIBLE = 4; // track panel shows at most this many rows; rest scroll
    private static final int TIMELINE_H = 14;
    private static final int VEL_PCT    = 18;
    private static final int PIANO_W    = 56;
    private static final int MIN_KEYS   = 5;
    private static final int MAX_KEYS   = 48;
    private static final int MAX_BARS   = 10;

    // ── Colors ────────────────────────────────────────────────────────────────
    private static final int BG         = 0xFF0D0D1A;
    private static final int TOOLBAR_BG = 0xFF111122;
    private static final int ACCENT     = 0xFF9966FF;
    private static final int WHITE      = 0xFFFFFFFF;
    private static final int GRAY       = 0xFFAAAAAA;
    private static final int RED        = 0xFFFF5555;
    private static final int GREEN      = 0xFF55FF55;

    // ── Instruments ───────────────────────────────────────────────────────────
    private static final String[] INSTRUMENTS = {
        "HARP","BASS","BASS_DRUM","SNARE","HAT","BELL","FLUTE","CHIME",
        "GUITAR","XYLOPHONE","IRON_XYL","COW_BELL","DIDGERIDOO","BIT","BANJO","PLING"
    };
    private static final String[] INST_LABELS = {
        "Harp","Bass","Bass Drum","Snare","Hi-Hat","Bell","Flute","Chime",
        "Guitar","Xylophone","Iron Xyl","Cow Bell","Didgeridoo","Bit","Banjo","Pling"
    };

    // ── Core state ────────────────────────────────────────────────────────────
    private final Screen      parent;
    private final EditorSong  song;
    private final UndoHistory history;
    private String            localName;  // mutable for rename

    // Track / instrument
    private int     activeTrack       = 0;
    private int     trackScroll       = 0;   // index of first visible track row
    private boolean editAll           = false; // when true, select/move/delete span ALL tracks
    private Button  editAllBtn;
    private boolean showHelp          = false; // controls reference overlay (toggle with H)
    private boolean metronome         = false; // click on each beat during playback (M)
    private int     metroLastBeat     = -1;
    private boolean scaleSnap         = false; // snap placed notes to the chosen scale (K)
    private int     scaleRoot         = 0;     // 0=C .. 11=B
    private int     scaleType         = 0;     // index into SCALE_STEPS / SCALE_NAMES
    private int     toolbarLeftEnd    = 560;   // x where toolbar left-group ends (set in init)
    private boolean instDropdownOpen  = false;
    private int     instDropdownHov   = -1;

    // Viewport
    private double viewTickOffset  = 0;
    private int    viewTopNote     = 84;
    private int    keysVisible     = 24;
    private double ticksPerPixel   = 4.0;

    // Snap
    private boolean snapEnabled  = true;
    private int     subdivisions = 4;
    private static final int[] SUBDIV_OPTIONS = {1, 2, 4, 8, 16};

    // Playback
    private boolean playing        = false;
    private double  playCursor     = 0;   // always visible
    private long    playStartWall  = 0;
    private double  playStartTick  = 0;
    private int     playedBpm      = -1;   // BPM the currently-playing audio was built with

    // Loop region (-1 = not set)
    private double loopStart = -1;
    private double loopEnd   = -1;

    // Selection
    private final Set<EditorNote> selected = new HashSet<>();
    private boolean rubberBand = false;
    private double  rbTick0, rbNote0, rbTick1, rbNote1;

    // Note drag / place
    private final Map<EditorNote, long[]> dragOrigins = new HashMap<>(); // note→[startTick,pitch]
    private EditorNote dragNote    = null;
    private boolean painting       = false; // paint-by-drag in Draw mode
    private boolean erasing        = false; // erase-by-drag in Erase mode
    private long    paintLastTick  = -1;
    private int     paintLastPitch = -1;
    private boolean    resizing    = false;  // true = resizing right edge, false = moving
    private double     dragTick0   = 0;      // note startTick at drag start
    private int        dragPitch0  = 0;      // note pitch at drag start
    private double     dragMX0     = 0;
    private double     dragMY0     = 0;
    private long       dragOrigDur  = 0;     // note duration at resize drag start
    private long       lastNoteDur;

    // Velocity drag
    private boolean velDrag      = false;
    private int     volDragTrack  = -1;
    private int     deletePending = -1;  // track index awaiting delete confirm
    private long    deleteAt      = 0;   // wall time when confirmation expires

    // Tool mode
    private enum Tool { SELECT, DRAW, ERASE }
    private Tool tool = Tool.DRAW;

    // Copy/paste
    private final List<EditorNote> clipboard = new ArrayList<>();
    private double clipTickOfs = 0;
    private int    clipNoteOfs = 0;

    // BPM / name editing
    private EditBox bpmBox;
    private EditBox nameBox;
    private boolean editingName   = false;
    private int     renamingTrack = -1;   // index of track being renamed inline, or -1
    private EditBox trackNameBox;
    private String  nameError     = null;

    // Time sig edit
    private EditBox tsNumBox, tsDenBox;

    // Submit dialog
    private boolean submitOpen = false;
    private EditBox authorBox;

    // Modifier tracking
    private boolean ctrlDown  = false;
    private boolean shiftDown = false;

    // Current mouse pos (for F key)
    private int curMX = 0, curMY = 0;

    // Derived layout (recalc each render)
    private int tpY, tpH, tlY, rollY, rollH, rollW, velY, velH;

    // ── Constructor ───────────────────────────────────────────────────────────

    public MidiEditorScreen(Screen parent, EditorSong song, UndoHistory history, String localName) {
        super(Component.literal("MIDI Editor"));
        this.parent    = parent;
        this.song      = song;
        this.history   = history;
        this.localName = localName;
        this.lastNoteDur = song.ticksPerBeat();
    }

    // ── Geometry ──────────────────────────────────────────────────────────────

    private void recalc() {
        tpH  = Math.min(song.tracks.size(), TRACKS_VISIBLE) * TRACK_ROW;
        tpY  = TOOLBAR_H + NAME_H;
        tlY  = tpY + tpH;
        velH = Math.max(40, height * VEL_PCT / 100);
        rollH = height - (tlY + TIMELINE_H) - velH;
        rollY = tlY + TIMELINE_H;
        rollW = width - PIANO_W;
        velY  = rollY + rollH;
    }

    private int noteH()        { return Math.max(2, rollH / keysVisible); }
    private int noteToY(int n) { return rollY + (viewTopNote - n) * noteH(); }
    private int yToNote(double y) { return viewTopNote - (int)((y - rollY) / noteH()); }
    private double tickToX(double t)  { return PIANO_W + (t - viewTickOffset) / ticksPerPixel; }
    private double xToTick(double x)  { return (x - PIANO_W) * ticksPerPixel + viewTickOffset; }

    private int maxTrackScroll() { return Math.max(0, song.tracks.size() - TRACKS_VISIBLE); }
    private void clampTrackScroll() {
        trackScroll = Math.max(0, Math.min(trackScroll, maxTrackScroll()));
    }
    /** Scroll just enough to bring the active track into view (called when it changes, not every frame). */
    private void ensureActiveVisible() {
        if (activeTrack < trackScroll) trackScroll = activeTrack;
        else if (activeTrack >= trackScroll + TRACKS_VISIBLE) trackScroll = activeTrack - TRACKS_VISIBLE + 1;
        clampTrackScroll();
    }

    private double snap(double tick) {
        if (!snapEnabled) return tick;
        double step = (double) song.ticksPerBeat() / subdivisions;
        return Math.round(tick / step) * step;
    }

    /** Snap to the grid regardless of the snap toggle (used by Quantize). */
    private long gridSnap(long tick) {
        double step = (double) song.ticksPerBeat() / subdivisions;
        return Math.round(Math.round(tick / step) * step);
    }

    // Scale definitions (semitone offsets from the root)
    private static final int[][]   SCALE_STEPS = {
        {0,2,4,5,7,9,11},   // Major
        {0,2,3,5,7,8,10},   // Natural minor
        {0,2,4,7,9},        // Major pentatonic
        {0,3,5,7,10},       // Minor pentatonic
        {0,2,3,5,7,8,11},   // Harmonic minor
        {0,3,5,6,7,10},     // Blues
        {0,1,2,3,4,5,6,7,8,9,10,11} // Chromatic (no snap)
    };
    private static final String[]  SCALE_NAMES = {"maj","min","pent","mPent","harm","blues","chr"};

    private boolean inScale(int pitch) {
        int rel = ((pitch - scaleRoot) % 12 + 12) % 12;
        for (int s : SCALE_STEPS[scaleType]) if (s == rel) return true;
        return false;
    }
    /** Nearest pitch that belongs to the current scale. */
    private int snapToScale(int pitch) {
        if (inScale(pitch)) return pitch;
        for (int d = 1; d <= 6; d++) {
            if (pitch - d >= 0  && inScale(pitch - d)) return pitch - d;
            if (pitch + d <= 127 && inScale(pitch + d)) return pitch + d;
        }
        return pitch;
    }

    /** True if the note's start lands exactly on a 50 ms server tick (so it reproduces cleanly). */
    private boolean noteOnGrid(EditorNote n) {
        long denom = (long) EditorSong.PPQ * song.bpm;
        return denom != 0 && (n.startTick * 1200L) % denom == 0;
    }
    private int offGridCount() {
        int c = 0;
        for (EditorNote n : song.tracks.get(activeTrack).notes) if (!noteOnGrid(n)) c++;
        return c;
    }

    // ── Init ──────────────────────────────────────────────────────────────────

    @Override
    protected void init() {
        recalc();
        clearWidgets();
        renamingTrack = -1; // any in-progress inline rename is dropped when widgets rebuild

        // ── Toolbar row ───────────────────────────────────────────────────────
        int tx = 2;

        // Back button
        addRenderableWidget(Button.builder(Component.literal("← Back"), b -> onClose())
            .pos(tx, 4).size(48, 14).build());
        tx += 51;

        // BPM
        bpmBox = new EditBox(font, tx + 28, 4, 34, 14, Component.literal("BPM"));
        bpmBox.setValue(String.valueOf(song.bpm));
        bpmBox.setMaxLength(4);
        bpmBox.setResponder(v -> { try { int b=Integer.parseInt(v.trim()); if(b>0&&b<=600) song.bpm=b; } catch(Exception ignored){} });
        addRenderableWidget(bpmBox);
        tx += 66;

        // Time sig
        tsNumBox = new EditBox(font, tx + 8, 4, 18, 14, Component.literal("Num"));
        tsNumBox.setValue(String.valueOf(song.timeSigNum));
        tsNumBox.setMaxLength(2);
        tsNumBox.setResponder(v -> { try { int n=Integer.parseInt(v.trim()); if(n>0&&n<=16) song.timeSigNum=n; } catch(Exception ignored){} });
        addRenderableWidget(tsNumBox);

        tsDenBox = new EditBox(font, tx + 30, 4, 18, 14, Component.literal("Den"));
        tsDenBox.setValue(String.valueOf(song.timeSigDen));
        tsDenBox.setMaxLength(2);
        tsDenBox.setResponder(v -> { try { int d=Integer.parseInt(v.trim()); if(d==1||d==2||d==4||d==8||d==16) song.timeSigDen=d; } catch(Exception ignored){} });
        addRenderableWidget(tsDenBox);
        tx += 52;

        // Snap toggle
        addRenderableWidget(Button.builder(Component.literal(snapEnabled ? "Snap: ON" : "Snap: OFF"),
            b -> { snapEnabled = !snapEnabled; b.setMessage(Component.literal(snapEnabled ? "Snap: ON" : "Snap: OFF")); })
            .pos(tx, 4).size(58, 14).build());
        tx += 61;

        // Tool buttons
        addRenderableWidget(Button.builder(Component.literal("✏ Draw"),
            b -> tool = Tool.DRAW).pos(tx, 4).size(44, 14).build()); tx += 47;
        addRenderableWidget(Button.builder(Component.literal("◻ Select"),
            b -> tool = Tool.SELECT).pos(tx, 4).size(54, 14).build()); tx += 57;
        addRenderableWidget(Button.builder(Component.literal("✕ Erase"),
            b -> tool = Tool.ERASE).pos(tx, 4).size(50, 14).build()); tx += 53;

        // Add track
        addRenderableWidget(Button.builder(Component.literal("+ Track"), b -> addTrack())
            .pos(tx, 4).size(50, 14).build());
        tx += 53;

        // Edit-scope toggle: one track vs all tracks (for selecting/moving notes together)
        editAllBtn = Button.builder(Component.literal(editAll ? "Edit: All" : "Edit: 1 trk"),
            b -> { editAll = !editAll;
                   editAllBtn.setMessage(Component.literal(editAll ? "Edit: All" : "Edit: 1 trk")); })
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "Off: edit only the selected track. On: select, move and delete notes "
              + "across every track at once. (Press H for all controls.)")))
            .pos(tx, 4).size(60, 14).build();
        addRenderableWidget(editAllBtn);
        tx += 63;
        toolbarLeftEnd = tx; // subdivision readout is drawn here so nothing overlaps it

        // Right side: undo/redo, play/stop, save, submit
        int rx = width - 2;
        addRenderableWidget(Button.builder(Component.literal("Submit"), b -> openSubmit())
            .pos(rx - 50, 4).size(48, 14).build()); rx -= 53;
        addRenderableWidget(Button.builder(Component.literal("Save"), b -> saveToDisk())
            .pos(rx - 38, 4).size(36, 14).build()); rx -= 41;
        addRenderableWidget(Button.builder(Component.literal("■"), b -> stopPlayback())
            .pos(rx - 14, 4).size(12, 14).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> togglePlay())
            .pos(rx - 28, 4).size(12, 14).build()); rx -= 31;
        addRenderableWidget(Button.builder(Component.literal("Redo"), b -> history.redo(song))
            .pos(rx - 34, 4).size(32, 14).build()); rx -= 37;
        addRenderableWidget(Button.builder(Component.literal("Undo"), b -> history.undo(song))
            .pos(rx - 34, 4).size(32, 14).build());

        // Song name box (hidden until user clicks name)
        nameBox = new EditBox(font, width / 2 - 100, TOOLBAR_H + 1, 200, 10, Component.literal("Name"));
        nameBox.setValue(song.name);
        nameBox.setMaxLength(64);
        nameBox.setVisible(false);
        addRenderableWidget(nameBox);

        // Inline track-rename box (hidden until a track name is clicked)
        trackNameBox = new EditBox(font, 7, tpY + 3, 150, 11, Component.literal("Track name"));
        trackNameBox.setMaxLength(24);
        trackNameBox.setVisible(false);
        addRenderableWidget(trackNameBox);

        // Author box for submit
        authorBox = new EditBox(font, width / 2 - 90, height / 2, 180, 14, Component.literal("Author"));
        authorBox.setValue(minecraft.player != null ? minecraft.player.getName().getString() : "");
        authorBox.setMaxLength(32);
        authorBox.setVisible(false);
        addRenderableWidget(authorBox);
    }

    // ── Render ────────────────────────────────────────────────────────────────

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        recalc();
        curMX = mx; curMY = my;
        // Expire pending track delete
        if (deletePending >= 0 && System.currentTimeMillis() > deleteAt) { deletePending = -1; }
        g.fill(0, 0, width, height, BG);

        renderToolbar(g);
        renderTrackPanel(g, mx, my);
        renderTimeline(g, mx, my);
        renderPiano(g, mx, my);
        renderRoll(g, mx, my);
        renderVelocity(g, mx, my);
        renderRubberBand(g);
        renderInstDropdown(g, mx, my);
        if (submitOpen) renderSubmitDialog(g, mx, my);

        super.extractRenderState(g, mx, my, delta);

        // Controls reference: hint + toggle-able overlay
        String hint = "\u00a78[H] Controls";
        g.text(font, hint, width - font.width(hint) - 4, height - 10, GRAY, false);
        if (showHelp) renderHelpOverlay(g);

        // Status line: active toggles + warnings
        StringBuilder st = new StringBuilder();
        if (ClientSongPlayer.octaveShift) st.append("\u00a7bOct-fold  ");
        if (metronome)                    st.append("\u00a7eMetro  ");
        if (scaleSnap) st.append("\u00a7aScale ").append(NOTE_NAMES[scaleRoot]).append(' ')
                         .append(SCALE_NAMES[scaleType]).append("  ");
        int sx = 4;
        String toggles = st.toString();
        if (!toggles.isEmpty()) { g.text(font, toggles.trim(), sx, height - 10, WHITE, false); sx += font.width(toggles); }
        int og = offGridCount();
        if (og > 0) {
            String warn = "\u00a76\u26a0 " + og + " note" + (og == 1 ? "" : "s") + " won't play exactly";
            g.text(font, warn, sx, height - 10, 0xFFFFCC00, false);
            // Hover the warning for an explanation
            if (curMX >= sx && curMX <= sx + font.width(warn) && curMY >= height - 11 && curMY <= height - 1)
                renderOffGridTooltip(g);
        }

        // Advance playback cursor
        if (playing) {
            // Apply a BPM change made during playback — once you've finished typing it.
            if (song.bpm != playedBpm
                    && !bpmBox.isFocused() && !tsNumBox.isFocused() && !tsDenBox.isFocused()) {
                restartPlayFromTick(playCursor); // re-export at the new tempo, resync from here
            }
            double elapsed = (System.currentTimeMillis() - playStartWall)
                * song.bpm * EditorSong.PPQ / 60000.0;
            playCursor = playStartTick + elapsed;

            // Metronome — click once per beat (stronger on the downbeat)
            if (metronome && playCursor >= 0) {
                int beat = (int) Math.floor(playCursor / EditorSong.PPQ);
                if (beat != metroLastBeat) {
                    metroLastBeat = beat;
                    boolean down = (beat % Math.max(1, song.timeSigNum)) == 0;
                    DirectAudioPlayer.play("minecraft:block.note_block.hat",
                        down ? 1.6f : 1.1f, down ? 0.6f : 0.32f);
                }
            }
            double endT = loopEnd >= 0 ? loopEnd : song.lastNoteTick();
            if (playCursor >= endT) {
                double startT = loopStart >= 0 ? loopStart : 0;
                playCursor = startT;
                restartPlayFromTick(startT);
            }
        }
    }

    private void renderOffGridTooltip(GuiGraphicsExtractor g) {
        String[] lines = {
            "\u00a7e\u26a0 Notes that won't play exactly",
            "\u00a77Minecraft plays sounds on a 50ms (1/20 s) tick.",
            "\u00a77At this tempo these notes start \u00a7fbetween\u00a77 ticks,",
            "\u00a77so the server shifts them to the nearest tick",
            "\u00a77(usually a tiny, barely-audible nudge).",
            "\u00a77To clear it: use a coarser snap (press \u00a7f[\u00a77) or a",
            "\u00a77tempo where your note lengths line up with 50ms.",
        };
        int w = 0;
        for (String s : lines) w = Math.max(w, font.width(s));
        w += 12;
        int h = lines.length * 11 + 10;
        int x = Math.min(curMX + 10, width - w - 4);
        int y = Math.max(4, curMY - h - 4);
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFFFFCC00);
        g.fill(x, y, x + w, y + h, 0xF012120A);
        int ty = y + 5;
        for (String s : lines) { g.text(font, s, x + 6, ty, WHITE, false); ty += 11; }
    }

    // ── Toolbar ───────────────────────────────────────────────────────────────

    private void renderHelpOverlay(GuiGraphicsExtractor g) {
        String[] lines = {
            "\u00a7e\u00a7lEditor Controls\u00a7r   \u00a78(press H to close)",
            "",
            "\u00a7fTools\u00a77 — choose Draw / Select / Erase on the toolbar",
            "\u00a7fLeft-click\u00a77 — place a note (Draw), select (Select), or erase (Erase)",
            "\u00a7fRight-click\u00a77 — erase a note",
            "\u00a7fDrag note\u00a77 — move it    \u00a7fDrag its right edge\u00a77 — change length",
            "",
            "\u00a7fDelete\u00a77 — remove selected notes    \u00a7fCtrl+A\u00a77 — select all",
            "\u00a7fCtrl+C / Ctrl+V\u00a77 — copy / paste",
            "\u00a7fShift+W / S\u00a77 — move selected up / down a semitone",
            "\u00a7fShift+A / D\u00a77 — move selected earlier / later",
            "\u00a7f\u201cEdit: All\u201d button\u00a77 — select & move notes across every track at once",
            "\u00a7fClick a track's name\u00a77 (when it's the active track) — rename it",
            "",
            "\u00a7fSpace\u00a77 — play / stop    \u00a7fF\u00a77 — set playhead at the mouse",
            "\u00a7f[ and ]\u00a77 — finer / coarser snap    \u00a7fCtrl+T\u00a77 — add a track",
            "\u00a7fQ\u00a77 — quantize selected to grid    \u00a7fM\u00a77 — metronome on/off",
            "\u00a7fO\u00a77 — hear it folded into the note-block range (octave-fold)",
            "\u00a7fK\u00a77 — scale-snap on/off    \u00a7fShift+K\u00a77 — next scale    \u00a7fCtrl+K\u00a77 — next root",
            "\u00a7fDraw + drag\u00a77 — paint a run of notes    \u00a76amber tab\u00a77 = note won't play cleanly",
            "\u00a7fScroll\u00a77 — pan pitch    \u00a7fShift+Scroll\u00a77 — pan time",
            "\u00a7fCtrl+Scroll\u00a77 — zoom vertical    \u00a7fCtrl+Shift+Scroll\u00a77 — zoom horizontal",
            "\u00a7fScroll over track list\u00a77 — scroll tracks",
            "",
            "\u00a7fVelocity strip (bottom)\u00a77 — drag to set note loudness",
            "\u00a7fTimeline (top of roll)\u00a77 — left-click = loop start, right-click = loop end",
        };
        int w = 470, lh = 11;
        int h = lines.length * lh + 16;
        int x = (width - w) / 2, y = (height - h) / 2;
        g.fill(0, 0, width, height, 0xAA000000);          // dim background
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF5544AA);
        g.fill(x, y, x + w, y + h, 0xFF12121E);
        int ty = y + 8;
        for (String s : lines) { g.text(font, s, x + 10, ty, WHITE, false); ty += lh; }
    }

    private void renderToolbar(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, TOOLBAR_H, TOOLBAR_BG);
        g.fill(0, TOOLBAR_H - 1, width, TOOLBAR_H, ACCENT);

        // BPM label
        g.text(font, "\u00a77BPM:", 53, 7, GRAY, false);

        // Time sig label (between the two small boxes)
        g.text(font, "/", 145, 7, GRAY, false);

        // Snap / subdiv info — placed after the toolbar buttons so nothing covers it
        g.text(font, "§7[ " + (snapEnabled ? "1/" + subdivisions : "Off") + " ]", toolbarLeftEnd + 4, 7, 0xFFAAAAAA, false);

        // ── Name bar (below the toolbar) ──────────────────────────────────────
        g.fill(0, TOOLBAR_H, width, TOOLBAR_H + NAME_H, 0xFF0C0C18);
        // Song name (centered, click to rename)
        if (!editingName) {
            String display = "\u00a7f" + song.name + (nameError != null ? "  \u00a7c" + nameError : "")
                + " \u00a78(click to rename)";
            g.centeredText(font, display, width / 2, TOOLBAR_H + 2, WHITE);
        }
        // BPM warning (left side of the name bar)
        if (!EditorSong.isBpmValid(song.bpm)) {
            int[] near = EditorSong.nearestValidBpms(song.bpm);
            g.text(font, "\u00a7e\u26a0 " + song.bpm + " — try "
                + near[0] + "/" + near[1], 4, TOOLBAR_H + 2, 0xFFFFAA00, false);
        }
    }

    // ── Track panel ───────────────────────────────────────────────────────────

    private void renderTrackPanel(GuiGraphicsExtractor g, int mx, int my) {
        clampTrackScroll();
        g.fill(0, tpY, width, tpY + tpH, 0xFF0A0A1A);
        int end = Math.min(song.tracks.size(), trackScroll + TRACKS_VISIBLE);
        for (int i = trackScroll; i < end; i++) {
            EditorTrack t = song.tracks.get(i);
            int ry = tpY + (i - trackScroll) * TRACK_ROW;
            boolean act = i == activeTrack;
            g.fill(0, ry, width, ry + TRACK_ROW, act ? 0xFF1A1A3E : (i%2==0 ? 0xFF0D0D22 : 0xFF0A0A1A));
            g.fill(0, ry + 2, 5, ry + TRACK_ROW - 2, t.colorArgb);

            int ty = ry + (TRACK_ROW - 7) / 2;
            if (i == renamingTrack) {
                trackNameBox.setX(7);
                trackNameBox.setY(ry + 3);
            } else {
                g.text(font, "\u00a7f" + trunc(t.name, 13), 7, ty, act ? WHITE : GRAY, false);
            }

            // Instrument button (right side)
            int instIdx = instIndex(t.instrument);
            String iLabel = instIdx >= 0 ? INST_LABELS[instIdx] : t.instrument;
            int ibx = width - 290;
            g.fill(ibx, ry + 1, ibx + 74, ry + TRACK_ROW - 1, 0xFF1A1A3A);
            g.text(font, "\u00a7b" + trunc(iLabel, 9) + (act ? " \u25bc" : ""), ibx + 2, ty, WHITE, false);

            // Volume bar
            int vx = ibx + 78;
            g.fill(vx, ry + 3, vx + 30, ry + TRACK_ROW - 3, 0xFF222233);
            g.fill(vx, ry + 3, vx + (int)(30 * t.volume), ry + TRACK_ROW - 3, 0xFF6644AA);

            // Mute / Solo / Ghost buttons with full labels
            int bx = vx + 34;
            drawTrackBtn(g, bx,       ry, "Mute",  t.muted,     t.muted    ? 0xFF883333 : 0xFF222233);
            drawTrackBtn(g, bx + 34,  ry, "Solo",  t.solo,      t.solo     ? 0xFF887733 : 0xFF222233);
            drawTrackBtn(g, bx + 68,  ry, "Ghost", t.showGhost, t.showGhost? 0xFF226622 : 0xFF222233);
            // Delete button
            if (song.tracks.size() > 1) {
                boolean pendingDel = (deletePending == i);
                long timeLeft = pendingDel ? Math.max(0, deleteAt - System.currentTimeMillis()) : 0;
                String delLabel = pendingDel ? "§cConfirm? (" + (timeLeft/1000+1) + "s)" : "§8Del";
                g.fill(bx + 104, ry + 2, bx + 140, ry + TRACK_ROW - 2, pendingDel ? 0xFF661111 : 0xFF221111);
                g.text(font, delLabel, bx + 106, ry + (TRACK_ROW-7)/2, WHITE, false);
            }
        }

        // Scrollbar + arrows when there are more tracks than fit
        if (song.tracks.size() > TRACKS_VISIBLE) {
            int sbX = width - 9;
            // up / down arrows
            g.fill(sbX, tpY, sbX + 7, tpY + 7, trackScroll > 0 ? 0xFF333355 : 0xFF1A1A2A);
            g.text(font, "\u25b2", sbX, tpY, trackScroll > 0 ? WHITE : 0xFF555566, false);
            g.fill(sbX, tpY + tpH - 7, sbX + 7, tpY + tpH, trackScroll < maxTrackScroll() ? 0xFF333355 : 0xFF1A1A2A);
            g.text(font, "\u25bc", sbX, tpY + tpH - 7, trackScroll < maxTrackScroll() ? WHITE : 0xFF555566, false);
            // thumb
            int trackH = tpH - 16;
            int thumbH = Math.max(8, trackH * TRACKS_VISIBLE / song.tracks.size());
            int thumbY = tpY + 8 + (maxTrackScroll() == 0 ? 0 : (trackH - thumbH) * trackScroll / maxTrackScroll());
            g.fill(sbX + 2, tpY + 8, sbX + 5, tpY + 8 + trackH, 0xFF222233);
            g.fill(sbX + 2, thumbY, sbX + 5, thumbY + thumbH, 0xFF6655AA);
        }
    }

    private void drawTrackBtn(GuiGraphicsExtractor g, int bx, int ry, String label, boolean active, int bg) {
        g.fill(bx, ry + 2, bx + 32, ry + TRACK_ROW - 2, bg);
        g.text(font, (active ? "\u00a7a" : "\u00a78") + label, bx + 2, ry + (TRACK_ROW-7)/2, WHITE, false);
    }

    // ── Timeline ──────────────────────────────────────────────────────────────

    private void renderTimeline(GuiGraphicsExtractor g, int mx, int my) {
        g.fill(PIANO_W, tlY, width, tlY + TIMELINE_H, 0xFF1A1A2E);
        long bar  = song.ticksPerBar();

        double firstBar = Math.floor(viewTickOffset / bar) * bar;
        for (double t = firstBar; t < viewTickOffset + rollW * ticksPerPixel + bar; t += bar) {
            int x = (int) tickToX(t);
            if (x < PIANO_W || x > width) continue;
            g.fill(x, tlY, x + 1, tlY + TIMELINE_H, 0x88FFFFFF);
            g.text(font, String.valueOf((int)(t / bar) + 1), x + 2, tlY + 3, GRAY, false);
        }

        // Loop region
        if (loopStart >= 0 || loopEnd >= 0) {
            int lxs = (int) tickToX(loopStart >= 0 ? loopStart : 0);
            int lxe = (int) tickToX(loopEnd   >= 0 ? loopEnd   : song.lastNoteTick());
            g.fill(Math.max(lxs, PIANO_W), tlY, Math.min(lxe, width), tlY + TIMELINE_H, 0x339966FF);
            if (loopStart >= 0) g.fill(lxs, tlY, lxs + 2, tlY + TIMELINE_H, ACCENT);
            if (loopEnd   >= 0) g.fill(lxe - 1, tlY, lxe + 1, tlY + TIMELINE_H, 0xFFFF9966);
        }

        // Playback cursor
        int cx = (int) tickToX(playCursor);
        if (cx >= PIANO_W && cx < width)
            g.fill(cx, tlY, cx + 1, tlY + TIMELINE_H, WHITE);
    }

    // ── Piano ─────────────────────────────────────────────────────────────────

    private void renderPiano(GuiGraphicsExtractor g, int mx, int my) {
        g.fill(0, rollY, PIANO_W, rollY + rollH, 0xFF111111);
        int kh = noteH();
        for (int s = 0; s < keysVisible; s++) {
            int note = viewTopNote - s;
            if (note < 0 || note > 127) continue;
            int ky = rollY + s * kh;
            boolean black = isBlack(note);
            boolean hov   = mx >= 0 && mx < PIANO_W && my >= ky && my < ky + kh;
            int bg = black ? 0xFF222222 : 0xFFEEEEEE;
            if (hov) bg = ACCENT;
            g.fill(0, ky, black ? PIANO_W - 20 : PIANO_W - 4, ky + kh - 1, bg);
            if (!black && kh >= 8) {
                String nm = NOTE_NAMES[note % 12];
                if (!nm.contains("#"))
                    g.text(font, "\u00a78" + nm + (note/12-1), PIANO_W - 22, ky + (kh-7)/2, 0xFF444444, false);
            }
        }
        g.fill(PIANO_W - 1, rollY, PIANO_W, rollY + rollH, 0xFF444466);
    }

    private static final String[] NOTE_NAMES = {"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};

    // ── Roll ──────────────────────────────────────────────────────────────────

    private void renderRoll(GuiGraphicsExtractor g, int mx, int my) {
        g.fill(PIANO_W, rollY, width, rollY + rollH, 0xFF111122);
        int kh   = noteH();
        long bar = song.ticksPerBar();
        long beat= song.ticksPerBeat();
        double step = (double) beat / subdivisions;

        // Key row stripes
        for (int s = 0; s < keysVisible; s++) {
            int note = viewTopNote - s;
            if (note < 0) continue;
            int ky = rollY + s * kh;
            if (isBlack(note)) g.fill(PIANO_W, ky, width, ky + kh, 0xFF1A1424); // darker purple-black
            else g.fill(PIANO_W, ky, width, ky + kh, 0xFF191930); // slightly lighter for white keys
            if (scaleSnap && inScale(note)) g.fill(PIANO_W, ky, width, ky + kh, 0x2200FF88); // in-key tint
            if (note % 12 == 0) g.fill(PIANO_W, ky, width, ky + 1, 0x66FFFFFF); // C line brighter
        }

        // Grid
        double first = Math.floor(viewTickOffset / step) * step;
        for (double t = first; t < viewTickOffset + rollW * ticksPerPixel + step; t += step) {
            int x = (int) tickToX(t);
            if (x < PIANO_W || x >= width) continue;
            boolean isBar  = Math.abs(t % bar) < 0.5;
            boolean isBeat = !isBar && Math.abs(t % beat) < 0.5;
            g.fill(x, rollY, x + 1, rollY + rollH,
                isBar ? 0x88FFFFFF : isBeat ? 0x44FFFFFF : 0x22FFFFFF);
        }

        // Notes
        if (editAll) {
            // All-tracks mode: every track is selectable, drawn in its own colour, active on top
            for (int ti = 0; ti < song.tracks.size(); ti++) {
                if (ti == activeTrack) continue;
                drawNotes(g, song.tracks.get(ti), song.tracks.get(ti).colorArgb, kh);
            }
            drawNotes(g, song.tracks.get(activeTrack), song.tracks.get(activeTrack).colorArgb, kh);
        } else {
            // Ghost notes for inactive tracks
            for (int ti = 0; ti < song.tracks.size(); ti++) {
                if (ti == activeTrack) continue;
                EditorTrack t = song.tracks.get(ti);
                if (!t.showGhost) continue;
                drawNotes(g, t, (t.colorArgb & 0x00FFFFFF) | 0x33000000, kh);
            }
            // Active track notes
            EditorTrack at = song.tracks.get(activeTrack);
            drawNotes(g, at, at.colorArgb, kh);
        }

        // Playback cursor
        int cx = (int) tickToX(playCursor);
        if (cx >= PIANO_W && cx < width)
            g.fill(cx, rollY, cx + 1, rollY + rollH, 0xCCFFFFFF);
    }

    private void drawNotes(GuiGraphicsExtractor g, EditorTrack track, int col, int kh) {
        double vs = viewTickOffset, ve = vs + rollW * ticksPerPixel;
        for (EditorNote n : track.notes) {
            if (n.startTick + n.durationTicks < vs || n.startTick > ve) continue;
            int s = viewTopNote - n.pitch;
            if (s < 0 || s >= keysVisible) continue;
            int nx = (int) tickToX(n.startTick);
            int nw = Math.max(2, (int)(n.durationTicks / ticksPerPixel));
            int ny = rollY + s * kh + 1;
            int nh = kh - 2;
            int bg = selected.contains(n) ? bright(col) : col;
            g.fill(nx, ny, nx + nw, ny + nh, bg);
            g.fill(nx, ny, nx + nw, ny + 1, bright(bg));
            g.fill(nx + Math.max(0, nw - 3), ny, nx + nw, ny + nh, dark(bg)); // resize zone indicator
            // Off-grid warning: a small amber tab if this note won't land on a 50ms server tick
            if (!noteOnGrid(n)) g.fill(nx, ny, nx + Math.min(nw, 3), ny + 3, 0xFFFFCC00);
        }
    }

    // ── Velocity ──────────────────────────────────────────────────────────────

    private void renderVelocity(GuiGraphicsExtractor g, int mx, int my) {
        g.fill(0, velY, width, velY + velH, 0xFF0A0A16);
        g.fill(0, velY, width, velY + 1, ACCENT);
        g.text(font, "\u00a77Velocity  (drag up/down on bars)", 4, velY + 4, GRAY, false);

        EditorTrack track = song.tracks.get(activeTrack);
        boolean hasSelection = !selected.isEmpty();
        double vs = viewTickOffset, ve = vs + rollW * ticksPerPixel;
        for (EditorNote n : track.notes) {
            if (n.startTick + n.durationTicks < vs || n.startTick > ve) continue;
            // Only show velocity for selected notes (or all if nothing selected)
            if (hasSelection && !selected.contains(n)) continue;
            int s = viewTopNote - n.pitch;
            if (s < 0 || s >= keysVisible) continue;
            int nx = (int) tickToX(n.startTick);
            int nw = Math.max(3, (int)(n.durationTicks / ticksPerPixel));
            int bh = (int)((n.velocity / 127.0) * (velH - 14));
            int by = velY + velH - bh;
            int col = selected.contains(n) ? bright(track.colorArgb) : track.colorArgb;
            // Thin bar: 2px wide at note start
            g.fill(nx, by, nx + 2, velY + velH, col);
            // Velocity cap line
            g.fill(nx - 1, by, nx + 4, by + 1, WHITE);
            boolean hov = mx >= nx - 2 && mx < nx + nw && my >= velY && my < velY + velH;
            if (hov) g.fill(nx - 1, by - 1, nx + 3, by + 2, ACCENT);
        }
    }

    // ── Rubber band ───────────────────────────────────────────────────────────

    private void renderRubberBand(GuiGraphicsExtractor g) {
        if (!rubberBand) return;
        int x1 = (int) tickToX(Math.min(rbTick0, rbTick1));
        int x2 = (int) tickToX(Math.max(rbTick0, rbTick1));
        int y1 = noteToY((int) Math.max(rbNote0, rbNote1));
        int y2 = noteToY((int) Math.min(rbNote0, rbNote1)) + noteH();
        g.fill(x1, y1, x2, y2, 0x449966FF);
        g.fill(x1, y1, x2, y1+1, ACCENT); g.fill(x1,y2-1,x2,y2, ACCENT);
        g.fill(x1, y1, x1+1, y2, ACCENT); g.fill(x2-1,y1,x2,y2, ACCENT);
    }

    // ── Instrument dropdown ───────────────────────────────────────────────────

    private void renderInstDropdown(GuiGraphicsExtractor g, int mx, int my) {
        if (!instDropdownOpen) return;
        int dX = width - 290;
        int dY = tpY + (activeTrack - trackScroll + 1) * TRACK_ROW;
        int dW = 110, itemH = 11;
        int dH = INSTRUMENTS.length * itemH + 4;
        g.fill(dX - 1, dY - 1, dX + dW + 1, dY + dH + 1, ACCENT);
        g.fill(dX, dY, dX + dW, dY + dH, 0xFF0D0D22);
        instDropdownHov = -1;
        for (int i = 0; i < INSTRUMENTS.length; i++) {
            int iy = dY + 2 + i * itemH;
            boolean hov = mx >= dX && mx < dX + dW && my >= iy && my < iy + itemH;
            if (hov) { instDropdownHov = i; g.fill(dX, iy, dX + dW, iy + itemH, 0xFF2A2A5E); }
            g.text(font, "\u00a77" + INST_LABELS[i], dX + 3, iy + 2, WHITE, false);
        }
    }

    // ── Submit dialog ─────────────────────────────────────────────────────────

    private void renderSubmitDialog(GuiGraphicsExtractor g, int mx, int my) {
        int cx = width/2, cy = height/2;
        g.fill(cx-120, cy-30, cx+120, cy+30, 0xFF0D0D22);
        g.fill(cx-121, cy-31, cx+121, cy+31, ACCENT);
        g.fill(cx-120, cy-30, cx+120, cy+30, 0xFF0D0D22);
        g.centeredText(font, "\u00a7dSubmit to Server", cx, cy - 22, WHITE);
        g.text(font, "\u00a77Author:", cx - 110, cy - 7, GRAY, false);
        g.centeredText(font, "\u00a77Enter = submit  \u00a78\u00b7  Esc = cancel", cx, cy + 18, GRAY);
    }

    // ── Playback ──────────────────────────────────────────────────────────────

    /** Push editor track settings into ModChannel so ClientSongPlayer uses them. */
    private void applyEditorInstruments() {
        com.midicraft.client.network.ModChannel chan = MidiCraftClientClient.channel;
        if (chan == null) return;
        chan.channelInstruments.clear();
        chan.channelVolumes.clear();
        chan.channelMuted.clear();
        chan.channelTranspose.clear();
        boolean anySolo = song.tracks.stream().anyMatch(t -> t.solo);
        for (int i = 0; i < song.tracks.size(); i++) {
            EditorTrack t = song.tracks.get(i);
            int midiCh = EditorTrack.midiChannel(i);
            chan.channelInstruments.put(midiCh, t.instrument);
            chan.channelVolumes.put(midiCh, t.volume);
            // mute if muted, or if another track is soloed and this one isn't
            chan.channelMuted.put(midiCh, t.muted || (anySolo && !t.solo));
            chan.channelTranspose.put(midiCh, t.transposeOffset);
        }
    }

    /** Unfocus the BPM/time-sig boxes. (Live BPM changes are picked up by the play loop.) */
    private void commitToolbarBoxes() {
        bpmBox.setFocused(false); tsNumBox.setFocused(false); tsDenBox.setFocused(false);
        setFocused(null);
    }

    private void startTrackRename(int idx) {
        renamingTrack = idx;
        ensureActiveVisible();
        trackNameBox.setValue(song.tracks.get(idx).name);
        trackNameBox.setVisible(true);
        setFocused(trackNameBox);
    }
    private void confirmTrackRename() {
        if (renamingTrack >= 0 && renamingTrack < song.tracks.size()) {
            String v = trackNameBox.getValue().trim();
            if (!v.isEmpty()) { song.tracks.get(renamingTrack).name = v; history.push(song); }
        }
        cancelTrackRename();
    }
    private void cancelTrackRename() {
        renamingTrack = -1;
        trackNameBox.setVisible(false);
        setFocused(null);
    }

    private void restartPlayFromTick(double tick) {
        ClientSongPlayer.stop();
        applyEditorInstruments();
        try {
            byte[] bytes = MidiExporter.export(song); // export without mute mangling; mute handled via channel map
            List<ParsedNote> notes = MidiParser.parse(bytes);
            long dur = notes.isEmpty() ? 2000 : notes.get(notes.size()-1).tickMs() + 500;
            long startMs = (long)(tick / EditorSong.PPQ * (60000.0 / song.bpm));
            new ClientSongPlayer(song.id, notes, dur, startMs).start();
            playStartTick = tick;
            playStartWall = System.currentTimeMillis();
            playedBpm     = song.bpm;
        } catch (Exception ignored) {}
    }

    private void togglePlay() {
        if (playing) { stopPlayback(); return; }
        applyEditorInstruments();
        try {
            byte[] bytes = MidiExporter.export(song);
            List<ParsedNote> notes = MidiParser.parse(bytes);
            long dur = notes.isEmpty() ? 2000 : notes.get(notes.size()-1).tickMs() + 500;
            double startTick = loopStart >= 0 ? loopStart : playCursor;
            playCursor    = startTick;
            long startMs  = (long)(startTick / EditorSong.PPQ * (60000.0 / song.bpm));
            new ClientSongPlayer(song.id, notes, dur, startMs).start();
            playing       = true;
            playStartTick = startTick;
            playStartWall = System.currentTimeMillis();
            playedBpm     = song.bpm;
            metroLastBeat = -1;
        } catch (Exception e) {
            if (minecraft.player != null)
                minecraft.player.sendSystemMessage(
                    Component.literal("\u00a7cPlay error: " + e.getMessage()));
        }
    }

    private void stopPlayback() {
        ClientSongPlayer.stop();
        playing   = false;
        playCursor = loopStart >= 0 ? loopStart : 0;  // reset to loop start or 0
    }

    // ── Input ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        int ex = (int)event.x(), ey = (int)event.y();

        // A click that didn't land on the rename box commits the track rename
        if (renamingTrack >= 0) confirmTrackRename();

        // Clicking below the toolbar commits & unfocuses the BPM / time-sig boxes
        if (ey >= TOOLBAR_H && (bpmBox.isFocused() || tsNumBox.isFocused() || tsDenBox.isFocused())) {
            commitToolbarBoxes();
        }

        // Submit dialog absorbs all clicks
        if (submitOpen) {
            if (event.button() == 0) doSubmit();
            return true;
        }

        // Instrument dropdown selection
        if (instDropdownOpen) {
            if (instDropdownHov >= 0) {
                song.tracks.get(activeTrack).instrument = INSTRUMENTS[instDropdownHov];
                history.push(song);
            }
            instDropdownOpen = false;
            return true;
        }

        // Click song name (in the name bar) to rename
        if (event.button() == 0 && ey >= TOOLBAR_H && ey < TOOLBAR_H + NAME_H && !editingName
                && ex >= width/2 - 110 && ex <= width/2 + 110) {
            editingName = true;
            nameError   = null;
            nameBox.setVisible(true);
            nameBox.setValue(song.name);
            setFocused(nameBox);
            return true;
        }

        // Track panel
        if (ey >= tpY && ey < tpY + tpH) {
            // Scrollbar arrows (when more tracks than fit)
            if (song.tracks.size() > TRACKS_VISIBLE && ex >= width - 9) {
                if (ey < tpY + 8)            trackScroll = Math.max(0, trackScroll - 1);
                else if (ey > tpY + tpH - 8) trackScroll = Math.min(maxTrackScroll(), trackScroll + 1);
                instDropdownOpen = false;
                if (renamingTrack >= 0) cancelTrackRename();
                return true;
            }
            int ti = trackScroll + (ey - tpY) / TRACK_ROW;
            if (ti < song.tracks.size() && event.button() == 0) {
                EditorTrack t = song.tracks.get(ti);
                int ibx = width - 290;
                // Instrument button
                if (ex >= ibx && ex < ibx + 74) {
                    if (ti == activeTrack) instDropdownOpen = true;
                    else activeTrack = ti;
                    return true;
                }
                // Volume
                int vx = ibx + 78;
                if (ex >= vx && ex < vx + 30) {
                    t.volume = Math.max(0, Math.min(1, (float)(ex - vx) / 30f));
                    volDragTrack = ti; return true;
                }
                // Mute / Solo / Ghost
                int bx = vx + 34;
                if (ex >= bx      && ex < bx + 32)  { t.muted     = !t.muted;     history.push(song); return true; }
                if (ex >= bx + 34 && ex < bx + 66)  { t.solo      = !t.solo;      history.push(song); return true; }
                if (ex >= bx + 68  && ex < bx + 100) { t.showGhost = !t.showGhost; return true; }
                // Delete track
                if (song.tracks.size() > 1 && ex >= bx + 104 && ex < bx + 140) {
                    if (deletePending == ti) {
                        // Confirmed
                        song.tracks.remove(ti);
                        if (activeTrack >= song.tracks.size()) activeTrack = song.tracks.size() - 1;
                        deletePending = -1;
                        history.push(song);
                        init();
                    } else {
                        deletePending = ti;
                        deleteAt = System.currentTimeMillis() + 3000;
                    }
                    return true;
                }
                // Name area: click activates; clicking the already-active track's name renames it
                if (ti == activeTrack && ex >= 7 && ex < ibx) startTrackRename(ti);
                else activeTrack = ti;
            }
            return true;
        }

        // Timeline: loop start/end or move playhead
        if (ey >= tlY && ey < tlY + TIMELINE_H) {
            double tick = snap(xToTick(ex));
            int tol = 6;
            if (event.button() == 0) {
                if (loopStart >= 0 && Math.abs(tickToX(loopStart) - ex) < tol) loopStart = -1;
                else { loopStart = tick; }
            } else if (event.button() == 1) {
                if (loopEnd >= 0 && Math.abs(tickToX(loopEnd) - ex) < tol) loopEnd = -1;
                else loopEnd = tick;
            }
            return true;
        }

        // Velocity drag start
        if (ey >= velY && ey < velY + velH && event.button() == 0) {
            velDrag = true;
            applyVelDrag(ex, ey);
            return true;
        }

        // Click empty roll area to deselect all
        if (ey >= rollY && ey < rollY + rollH && event.button() == 0
                && hitScope(xToTick(ex), yToNote(ey)) == null
                && tool == Tool.SELECT) {
            selected.clear();
        }

        // Piano: preview note
        if (ex < PIANO_W && ey >= rollY && ey < rollY + rollH) {
            int note = yToNote(ey);
            if (note >= 0 && note <= 127)
                DirectAudioPlayer.play(soundPath(song.tracks.get(activeTrack).instrument),
                    (float) Math.pow(2.0, (note - 66) / 12.0), 0.8f);
            return true;
        }

        // Roll
        if (ex >= PIANO_W && ey >= rollY && ey < rollY + rollH) {
            double tick = xToTick(ex);
            int    note = yToNote(ey);
            EditorTrack track = song.tracks.get(activeTrack);

            if (event.button() == 1) {
                EditorNote hit = hitTest(track, tick, note);
                if (hit != null) { track.notes.remove(hit); selected.remove(hit); history.push(song); }
                return true;
            }

            if (event.button() == 0) {
                EditorNote hit = hitScope(tick, note);

                // ERASE tool: delete on click, and start erase-by-drag
                if (tool == Tool.ERASE) {
                    eraseAt(tick, note);
                    erasing = true;
                    return true;
                }

                // SELECT tool: rubber-band always (no place)
                if (tool == Tool.SELECT) {
                    if (hit != null) {
                        // Click existing note = select it and allow move
                        if (!selected.contains(hit)) { selected.clear(); selected.add(hit); }
                        dragNote    = hit; dragTick0 = hit.startTick; dragPitch0 = hit.pitch;
                        dragOrigDur = hit.durationTicks; dragMX0 = ex; dragMY0 = ey; resizing = false;
                        dragOrigins.clear();
                        for (EditorNote dn : selected) dragOrigins.put(dn, new long[]{dn.startTick, dn.pitch});
                    } else {
                        // Click empty = rubber-band
                        selected.clear();
                        rubberBand = true; rbTick0 = rbTick1 = tick; rbNote0 = rbNote1 = note;
                    }
                    return true;
                }

                // DRAW tool (default)
                if (hit != null) {
                    int nx = (int) tickToX(hit.startTick);
                    int nw = Math.max(2, (int)(hit.durationTicks / ticksPerPixel));
                    boolean onResizeEdge = ex >= nx + nw - 3;
                    dragNote    = hit; dragTick0 = hit.startTick; dragPitch0 = hit.pitch;
                    dragOrigDur = hit.durationTicks; dragMX0 = ex; dragMY0 = ey; resizing = onResizeEdge;
                    if (!selected.contains(hit)) { selected.clear(); selected.add(hit); }
                    dragOrigins.clear();
                    for (EditorNote dn : selected) dragOrigins.put(dn, new long[]{dn.startTick, dn.pitch});
                } else if (note >= 0 && note <= 127) {
                    int pitch = scaleSnap ? snapToScale(note) : note;
                    long startT = Math.max(0, (long) snap(tick));
                    addNoteIfEmpty(track, pitch, startT);
                    painting = true; paintLastTick = startT; paintLastPitch = pitch;
                } else {
                    rubberBand = true; rbTick0 = rbTick1 = tick; rbNote0 = rbNote1 = note; selected.clear();
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        int ex = (int)event.x(), ey = (int)event.y();

        if (velDrag) { applyVelDrag(ex, ey); return true; }

        if (volDragTrack >= 0 && volDragTrack < song.tracks.size()) {
            int ibx = width - 290;
            int vx  = ibx + 78;
            EditorTrack vt = song.tracks.get(volDragTrack);
            vt.volume = Math.max(0, Math.min(1, (float)(ex - vx) / 30f));
            return true;
        }

        if (rubberBand) {
            rbTick1 = xToTick(ex); rbNote1 = yToNote(ey);
            double ts = Math.min(rbTick0, rbTick1), te = Math.max(rbTick0, rbTick1);
            int    ns = (int) Math.min(rbNote0, rbNote1), ne = (int) Math.max(rbNote0, rbNote1);
            selected.clear();
            for (int ti = 0; ti < song.tracks.size(); ti++) {
                if (!editAll && ti != activeTrack) continue;
                for (EditorNote n : song.tracks.get(ti).notes)
                    if (n.startTick <= te && n.startTick + n.durationTicks >= ts
                            && n.pitch >= ns && n.pitch <= ne)
                        selected.add(n);
            }
            return true;
        }

        if (erasing) {
            eraseAt(xToTick(ex), yToNote(ey));
            return true;
        }

        if (painting) {
            int note = yToNote(ey);
            if (note >= 0 && note <= 127) {
                int pitch = scaleSnap ? snapToScale(note) : note;
                long startT = Math.max(0, (long) snap(xToTick(ex)));
                if (startT != paintLastTick || pitch != paintLastPitch) {
                    addNoteIfEmpty(song.tracks.get(activeTrack), pitch, startT);
                    paintLastTick = startT; paintLastPitch = pitch;
                }
            }
            return true;
        }

        if (dragNote != null) {
            if (resizing) {
                double rawDur = dragOrigDur + (ex - dragMX0) * ticksPerPixel;
                dragNote.durationTicks = Math.max(1, (long) snap(rawDur > 0 ? rawDur : 1));
            } else {
                // Move: compute delta from ORIGINAL positions to avoid drift
                long   tickDelta  = (long) snap(dragTick0  + (ex - dragMX0) * ticksPerPixel) - (long) dragTick0;
                int    pitchDelta = dragPitch0 + yToNote(ey) - yToNote((int)dragMY0) - dragPitch0;
                // Recompute as absolute pitch delta from start
                int    pitchOfs   = yToNote(ey) - yToNote((int)dragMY0);
                for (EditorNote n : selected) {
                    long[] orig = dragOrigins.getOrDefault(n, new long[]{n.startTick, n.pitch});
                    n.startTick = Math.max(0, (long) snap(orig[0] + tickDelta));
                    n.pitch     = Math.max(0, Math.min(127, (int)(orig[1] + pitchOfs)));
                }
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if (velDrag)      { velDrag = false; history.push(song); }
        if (volDragTrack >= 0) { volDragTrack = -1; history.push(song); }
        if (rubberBand) { rubberBand = false; }
        if (painting)   { painting = false; history.push(song); }
        if (erasing)    { erasing = false; history.push(song); }
        if (dragNote != null) {
            lastNoteDur = dragNote.durationTicks; // remember for next placed note
            dragNote    = null;
            history.push(song);
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmt, double vAmt) {
        // Over the track panel: scroll the track list
        if (my >= tpY && my < tpY + tpH && song.tracks.size() > TRACKS_VISIBLE) {
            trackScroll = Math.max(0, Math.min(maxTrackScroll(), trackScroll + (vAmt > 0 ? -1 : 1)));
            instDropdownOpen = false;
            if (renamingTrack >= 0) cancelTrackRename();
            return true;
        }
        if (ctrlDown && shiftDown) {
            // Horizontal zoom
            double f = vAmt > 0 ? 0.8 : 1.25;
            double maxTpp = song.ticksPerBar() * MAX_BARS / (double) rollW;
            ticksPerPixel = Math.max(0.25, Math.min(maxTpp, ticksPerPixel * f));
        } else if (ctrlDown) {
            keysVisible = Math.max(MIN_KEYS, Math.min(MAX_KEYS, keysVisible + (vAmt > 0 ? -2 : 2)));
        } else if (shiftDown) {
            viewTickOffset = Math.max(0, viewTickOffset - vAmt * song.ticksPerBeat());
        } else {
            viewTopNote = Math.max(keysVisible, Math.min(127, viewTopNote + (vAmt > 0 ? -1 : 1)));
        }
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int kc  = event.key();
        int mod = event.modifiers();
        ctrlDown  = (mod & 0x2) != 0;
        shiftDown = (mod & 0x1) != 0;

        if (submitOpen) {
            if (kc == 257 || kc == 335) { doSubmit(); return true; }
            if (kc == 256) { closeSubmit(); return true; }
            return super.keyPressed(event);
        }

        if (editingName) {
            if (kc == 257 || kc == 335) { confirmRename(); return true; }
            if (kc == 256) { cancelRename(); return true; }
            return super.keyPressed(event);
        }

        if (renamingTrack >= 0) {
            if (kc == 257 || kc == 335) { confirmTrackRename(); return true; }
            if (kc == 256) { cancelTrackRename(); return true; }
            return super.keyPressed(event);
        }

        // If any text box is focused pass through (Enter/Esc commit & unfocus)
        if (bpmBox.isFocused() || tsNumBox.isFocused() || tsDenBox.isFocused()) {
            if (kc == 257 || kc == 335 || kc == 256) { commitToolbarBoxes(); return true; }
            return super.keyPressed(event);
        }

        if (kc == 256) { onClose(); return true; } // Esc
        if (kc == 32)  { togglePlay(); return true; }  // Space
        if (kc == 72)  { showHelp = !showHelp; return true; } // H — controls overlay
        if (kc == 91)  { cycleSubdiv(-1); return true; } // [ decrease subdiv
        if (kc == 93)  { cycleSubdiv( 1); return true; } // ] increase subdiv

        // O — toggle octave-fold preview (hear the song squeezed into the note-block range)
        if (kc == 79) {
            ClientSongPlayer.octaveShift = !ClientSongPlayer.octaveShift;
            if (playing) restartPlayFromTick(playCursor);
            return true;
        }
        // M — metronome on/off
        if (kc == 77) { metronome = !metronome; metroLastBeat = -1; return true; }
        // K — scale: tap = snap on/off, Shift+K = next scale, Ctrl+K = next root
        if (kc == 75) {
            if (shiftDown)     scaleType = (scaleType + 1) % SCALE_NAMES.length;
            else if (ctrlDown) scaleRoot = (scaleRoot + 1) % 12;
            else               scaleSnap = !scaleSnap;
            return true;
        }
        // Q — quantize selected notes onto the grid
        if (kc == 81 && !selected.isEmpty()) {
            for (EditorNote n : selected) n.startTick = gridSnap(n.startTick);
            history.push(song); return true;
        }

        // Undo/Redo
        if (ctrlDown && kc == 90) { history.undo(song); return true; }
        if (ctrlDown && (kc == 89 || (shiftDown && kc == 90))) { history.redo(song); return true; }

        // Select all
        if (ctrlDown && kc == 65) {
            selected.clear();
            if (editAll) for (EditorTrack tk : song.tracks) selected.addAll(tk.notes);
            else selected.addAll(song.tracks.get(activeTrack).notes);
            return true;
        }

        // Copy / Paste
        if (ctrlDown && kc == 67) {
            clipboard.clear();
            for (EditorNote n : selected) clipboard.add(n.clone());
            clipTickOfs = viewTickOffset; clipNoteOfs = viewTopNote;
            return true;
        }
        if (ctrlDown && kc == 86) { pasteNotes(); return true; }

        // Delete
        if ((kc == 261 || kc == 259) && !selected.isEmpty()) {
            for (EditorTrack tk : song.tracks) tk.notes.removeAll(selected);
            selected.clear(); history.push(song); return true;
        }

        // Shift+WASD move
        if (shiftDown && !selected.isEmpty()) {
            long tStep = Math.max(1, (long)(song.ticksPerBeat() / subdivisions));
            if (kc == 65) { for (EditorNote n : selected) n.startTick = Math.max(0, n.startTick - tStep); history.push(song); return true; }
            if (kc == 68) { for (EditorNote n : selected) n.startTick += tStep;                            history.push(song); return true; }
            if (kc == 87) { for (EditorNote n : selected) n.pitch = Math.min(127, n.pitch + 1);            history.push(song); return true; }
            if (kc == 83) { for (EditorNote n : selected) n.pitch = Math.max(0,   n.pitch - 1);            history.push(song); return true; }
        }

        // F = set playhead to current mouse position
        if (kc == 70) {
            playCursor = Math.max(0, xToTick(curMX));
            if (playing) restartPlayFromTick(playCursor); // restart audio at the new position, not just the line
            return true;
        }

        // Add track Ctrl+T
        if (ctrlDown && kc == 84 && song.tracks.size() < EditorSong.MAX_TRACKS) { addTrack(); return true; }

        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(net.minecraft.client.input.KeyEvent event) {
        int kc = event.key();
        if (kc == 341 || kc == 345) ctrlDown  = false;
        if (kc == 340 || kc == 344) shiftDown = false;
        return super.keyReleased(event);
    }

    // ── Actions ───────────────────────────────────────────────────────────────

    private void addTrack() {
        if (song.tracks.size() >= EditorSong.MAX_TRACKS) return;
        int idx = song.tracks.size() + 1;
        song.addTrack("Ch " + idx + " \u2013 Harp", "HARP");
        activeTrack = song.tracks.size() - 1;
        ensureActiveVisible();
        history.push(song);
        init(); // rebuild widgets for new track row
    }

    private void confirmRename() {
        String n = nameBox.getValue().trim();
        if (n.isEmpty()) { cancelRename(); return; }
        if (!n.equals(song.name)) {
            if (LocalMidiManager.nameExistsLocally(n)) { nameError = "Name taken locally"; return; }
            if (MidiCraftClientClient.channel.songList.stream().anyMatch(s -> s.getName().equalsIgnoreCase(n))) {
                nameError = "Name exists on server"; return;
            }
            try { LocalMidiManager.rename(localName, n); localName = n; song.name = n; }
            catch (Exception e) { nameError = "Rename failed"; return; }
        }
        cancelRename();
    }

    private void cancelRename() { editingName = false; nameError = null; nameBox.setVisible(false); }

    private void openSubmit() {
        submitOpen = true;
        authorBox.setValue(minecraft.player != null ? minecraft.player.getName().getString() : "");
        authorBox.setVisible(true);
        setFocused(authorBox);
    }

    private void doSubmit() {
        String author = authorBox.getValue().trim();
        if (author.isEmpty()) return;
        try {
            saveToDisk();
            MidiCraftClientClient.channel.submitSong(song.name, author, MidiExporter.export(song));
        } catch (Exception e) {
            if (minecraft.player != null)
                minecraft.player.sendSystemMessage(Component.literal("\u00a7cSubmit failed: " + e.getMessage()));
        }
        closeSubmit();
    }

    private void closeSubmit() { submitOpen = false; authorBox.setVisible(false); }

    private void saveToDisk() {
        try { LocalMidiManager.save(localName, MidiExporter.export(song)); }
        catch (Exception e) {
            if (minecraft.player != null)
                minecraft.player.sendSystemMessage(Component.literal("\u00a7cSave failed: " + e.getMessage()));
        }
    }

    private void pasteNotes() {
        if (clipboard.isEmpty()) return;
        double tOfs = viewTickOffset - clipTickOfs;
        int    pOfs = viewTopNote   - clipNoteOfs;
        List<EditorNote> pasted = new ArrayList<>();
        for (EditorNote n : clipboard) {
            EditorNote c = n.clone();
            c.startTick = Math.max(0, (long)(n.startTick + tOfs));
            c.pitch     = Math.max(0, Math.min(127, n.pitch + pOfs));
            pasted.add(c);
        }
        song.tracks.get(activeTrack).notes.addAll(pasted);
        selected.clear(); selected.addAll(pasted);
        history.push(song);
    }

    private void applyVelDrag(int ex, int ey) {
        EditorTrack track = song.tracks.get(activeTrack);
        boolean hasSelection = !selected.isEmpty();
        double vs = viewTickOffset, ve = vs + rollW * ticksPerPixel;
        // The bars are drawn in the band [velY+14 .. velY+velH] (top 14px is the label),
        // so map the click into that same band — the level lands at the pointer, not below it.
        int newVel = Math.round(127f * (velY + velH - ey) / (float)(velH - 14));
        newVel = Math.max(1, Math.min(127, newVel));
        for (EditorNote n : track.notes) {
            if (n.startTick + n.durationTicks < vs || n.startTick > ve) continue;
            if (hasSelection && !selected.contains(n)) continue;
            int nx = (int) tickToX(n.startTick);
            int nw = Math.max(3, (int)(n.durationTicks / ticksPerPixel));
            // Hit if mouse is within the note's x span (generous for thin bars)
            if (ex >= nx - 3 && ex < nx + nw) {
                n.velocity = Math.max(1, Math.min(127, newVel));
            }
        }
    }

    private void cycleSubdiv(int dir) {
        int idx = 2;
        for (int i = 0; i < SUBDIV_OPTIONS.length; i++) if (SUBDIV_OPTIONS[i] == subdivisions) { idx = i; break; }
        subdivisions = SUBDIV_OPTIONS[Math.max(0, Math.min(SUBDIV_OPTIONS.length-1, idx + dir))];
    }

    private EditorNote hitTest(EditorTrack track, double tick, int note) {
        for (EditorNote n : track.notes)
            if (n.pitch == note && tick >= n.startTick && tick < n.startTick + n.durationTicks)
                return n;
        return null;
    }

    /** Hit-test the active track, or (in All mode) every track, preferring the active one. */
    private EditorNote hitScope(double tick, int note) {
        EditorNote h = hitTest(song.tracks.get(activeTrack), tick, note);
        if (h != null || !editAll) return h;
        for (int ti = song.tracks.size() - 1; ti >= 0; ti--) {
            if (ti == activeTrack) continue;
            h = hitTest(song.tracks.get(ti), tick, note);
            if (h != null) return h;
        }
        return null;
    }

    /** Track that owns a note (for cross-track operations); null if none. */
    private EditorTrack ownerOf(EditorNote n) {
        for (EditorTrack t : song.tracks) if (t.notes.contains(n)) return t;
        return null;
    }

    /** Add a note at (pitch,start) unless one already covers that cell. */
    private void addNoteIfEmpty(EditorTrack t, int pitch, long startT) {
        for (EditorNote n : t.notes)
            if (n.pitch == pitch && startT >= n.startTick && startT < n.startTick + n.durationTicks) return;
        EditorNote n = new EditorNote(pitch, startT, lastNoteDur, 80);
        t.notes.add(n);
        selected.clear(); selected.add(n);
    }

    /** Erase any note under (tick,pitch) on the active track (or any track in All mode). */
    private void eraseAt(double tick, int note) {
        EditorNote h = hitScope(tick, note);
        if (h != null) {
            EditorTrack o = ownerOf(h);
            if (o != null) o.notes.remove(h);
            selected.remove(h);
        }
    }

    @Override
    public void onClose() { stopPlayback(); saveToDisk(); minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static boolean isBlack(int note) {
        int s = note % 12;
        return s==1||s==3||s==6||s==8||s==10;
    }

    private static int bright(int c) {
        return (c & 0xFF000000) | (Math.min(255,((c>>16)&0xFF)+50)<<16)
            | (Math.min(255,((c>>8)&0xFF)+50)<<8) | Math.min(255,(c&0xFF)+50);
    }
    private static int dark(int c) {
        return (c & 0xFF000000) | (Math.max(0,((c>>16)&0xFF)-40)<<16)
            | (Math.max(0,((c>>8)&0xFF)-40)<<8) | Math.max(0,(c&0xFF)-40);
    }

    private static int instIndex(String inst) {
        for (int i = 0; i < INSTRUMENTS.length; i++) if (INSTRUMENTS[i].equals(inst)) return i;
        return -1;
    }

    private static String soundPath(String inst) {
        return com.midicraft.client.audio.Instruments.mcToSoundPath(inst);
    }

    private static String trunc(String s, int max) {
        return s.length() > max ? s.substring(0, max-1) + "\u2026" : s;
    }
}
