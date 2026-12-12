package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.CustomSoundManager;
import com.midicraft.client.audio.DirectAudioPlayer;
import com.midicraft.client.audio.SoundFontPlayer;
import com.midicraft.client.network.ModChannel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Track editor — instrument, volume, mute, transpose per track.
 * Matches the server-side TrackEditorGui feature set.
 *
 * Layout per row (LIST_W = 600):
 *   [Track Name 0-119][Instrument 121-261][▶ 263-281][- 285-303][Vol 305-333][+ 335-353]
 *   [Mute 357-417][- 421-439][Trans 441-469][+ 471-489][Notes 493-540]
 */
public class TrackEditScreen extends Screen {

    // Column x positions (relative to lx)
    private static final int C_NAME    = 0;    // track name
    private static final int C_INST    = 121;  // instrument button start
    private static final int C_INST_E  = 231;  // instrument button end
    private static final int C_PREV    = 233;  // preview button
    private static final int C_PREV_E  = 251;
    private static final int C_VOLD    = 255;  // volume -
    private static final int C_VOLD_E  = 273;
    private static final int C_VOLV    = 275;  // volume value
    private static final int C_VOLV_E  = 303;
    private static final int C_VOLU    = 305;  // volume +
    private static final int C_VOLU_E  = 323;
    private static final int C_MUTE    = 327;  // mute toggle
    private static final int C_MUTE_E  = 387;
    private static final int C_OCTD    = 391;  // octave down
    private static final int C_OCTD_E  = 409;
    private static final int C_TRAND   = 411;  // transpose - (1 semitone)
    private static final int C_TRAND_E = 429;
    private static final int C_TRANV   = 431;  // transpose value
    private static final int C_TRANV_E = 463;
    private static final int C_TRANU   = 465;  // transpose + (1 semitone)
    private static final int C_TRANU_E = 483;
    private static final int C_OCTU    = 485;  // octave up
    private static final int C_OCTU_E  = 503;
    private static final int C_NOTES   = 509;  // note count
    /** Furthest a track can be shifted: 3 octaves either way. */
    private static final int MAX_SHIFT = 36;

    private static final int LIST_W_MAX = 550;
    /** Actual list width: shrinks to fit narrow screens (large GUI scale). Set in init(). */
    private int LIST_W = 550;
    private static final int ROWS_VIS  = 6;
    private static final int ROW_H     = 18;
    private static final int LIST_Y    = 34;

    // Instruments — must match McInstrument enum order on server
    private static final String[] INSTRUMENTS = {
        "HARP","BASS","BASS_DRUM","SNARE","HAT",
        "BELL","FLUTE","CHIME","GUITAR","XYLOPHONE",
        "IRON_XYL","COW_BELL","DIDGERIDOO","BIT","BANJO","PLING"
    };
    private static final String[] DISPLAY = {
        "Harp","Bass","Bass Drum","Snare","Hi-Hat",
        "Bell","Flute","Chime","Guitar","Xylophone",
        "Iron Xyl.","Cow Bell","Didgeridoo","Bit","Banjo","Pling"
    };
    private static final String[] SOUND_PATHS = {
        "minecraft:block.note_block.harp","minecraft:block.note_block.bass",
        "minecraft:block.note_block.basedrum","minecraft:block.note_block.snare",
        "minecraft:block.note_block.hat","minecraft:block.note_block.bell",
        "minecraft:block.note_block.flute","minecraft:block.note_block.chime",
        "minecraft:block.note_block.guitar","minecraft:block.note_block.xylophone",
        "minecraft:block.note_block.iron_xylophone","minecraft:block.note_block.cow_bell",
        "minecraft:block.note_block.didgeridoo","minecraft:block.note_block.bit",
        "minecraft:block.note_block.banjo","minecraft:block.note_block.pling"
    };

    private static final int BG      = 0xCC000000;
    private static final int ROW_E   = 0xFF1A1A2E;
    private static final int ROW_O   = 0xFF16162A;
    private static final int ROW_HOV = 0xFF2A2A4E;
    private static final int ACCENT  = 0xFF9966FF;
    private static final int WHITE   = 0xFFFFFFFF;
    private static final int GRAY    = 0xFFAAAAAA;
    private static final int GREEN   = 0xFF55FF55;
    private static final int RED     = 0xFFFF5555;
    private static final int GOLD    = 0xFFFFAA00;
    private static final int MUTED_C = 0xFF331A1A;

    private final Screen  parent;
    private final UUID    songId;
    private final String  songName;
    private final boolean isAdmin; // if true, changes persist to server; otherwise client-side only
    private boolean loading = true;
    private List<TrackRow> tracks = new ArrayList<>();
    private int scroll    = 0;
    private int hovRow    = -1;
    private int pickerRow = -1;

    private static class TrackRow {
        UUID id; String name, instrument; float volume; boolean muted; int transpose, noteCount;
        boolean virtual;
        int midiChannel; // actual MIDI channel this track maps to — used as channelInstruments key

        TrackRow(ModChannel.TrackInfo t, int idx) {
            id=t.id(); name=t.name(); instrument=t.instrument();
            volume=t.volume(); muted=t.muted(); transpose=t.transposeOffset(); noteCount=t.noteCount();
            virtual=false;
            midiChannel = resolveMidiChannel(t.name(), idx);
        }
        TrackRow(int ch, String defaultInstrument, int noteCount) {
            // ch may be CATCH_ALL_CH (-1) for the catch-all track
            id = new java.util.UUID(0xFFFF_FFFFL, (long)(ch & 0xFFFFFFFFL));
            name = ch < 0 ? "Other Channels" : "Ch " + (ch+1) + " †";
            instrument = defaultInstrument;
            volume = 1f; muted = false; transpose = 0;
            this.noteCount = noteCount; virtual = true;
            midiChannel = ch;
        }
    }

    /** Parse the MIDI channel (0-based) from a server track name like "Ch 3 – Piano". */
    private static int resolveMidiChannel(String name, int fallback) {
        if (name.startsWith("Drums")) return 9;
        if (name.startsWith("Ch ")) {
            try {
                int end = name.indexOf(' ', 3);
                String num = name.substring(3, end > 3 ? end : name.length()).trim();
                int ch = Integer.parseInt(num) - 1;
                if (ch >= 0 && ch <= 15) return ch;
            } catch (Exception ignored) {}
        }
        return fallback;
    }

    public TrackEditScreen(Screen parent, UUID songId, String songName, boolean isAdmin) {
        super(Component.literal("Tracks"));
        this.parent=parent; this.songId=songId; this.songName=songName; this.isAdmin=isAdmin;
    }
    /** Non-admin convenience constructor. */
    public TrackEditScreen(Screen parent, UUID songId, String songName) {
        this(parent, songId, songName, false);
    }

    @Override
    protected void init() {
        LIST_W = Math.min(LIST_W_MAX, width - 52); // room for the scroll arrows on the right
        int lx = (width - LIST_W) / 2;

        addRenderableWidget(Button.builder(Component.literal("▲"),
            b -> { if (scroll > 0) { scroll--; pickerRow=-1; } })
            .pos(width/2 + LIST_W/2 + 6, LIST_Y).size(16,14).build());
        addRenderableWidget(Button.builder(Component.literal("▼"),
            b -> { if (scroll+ROWS_VIS < tracks.size()) { scroll++; pickerRow=-1; } })
            .pos(width/2 + LIST_W/2 + 6, LIST_Y+16).size(16,14).build());
        addRenderableWidget(Button.builder(Component.literal("← Back"), b -> onClose())
            .pos(width-60,2).size(57,14).build());
        addRenderableWidget(Button.builder(Component.literal("Rescan"), b -> {
            CustomSoundManager.scan();
            if (minecraft.player!=null)
                minecraft.player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                        "\u00a7a[MidiCraft] Rescanned sounds."));
        }).pos(width-122,2).size(58,14).build());
        addRenderableWidget(Button.builder(Component.literal("Open Folder"), b -> {
            java.nio.file.Path dir = CustomSoundManager.getSoundfontsDir().getParent();
            // Try multiple methods to open the folder
            try {
                if (java.awt.Desktop.isDesktopSupported()
                        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                    java.awt.Desktop.getDesktop().open(dir.toFile());
                    return;
                }
            } catch (Exception ignored) {}
            // Fallback: Windows explorer
            try {
                new ProcessBuilder("explorer.exe", dir.toAbsolutePath().toString()).start();
                return;
            } catch (Exception ignored) {}
            // Fallback: show path in chat
            if (minecraft.player != null)
                minecraft.player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                        "\u00a77Sounds folder: \u00a7f" + dir.toAbsolutePath()));
        }).pos(width-190,2).size(65,14).build());

        loadTracks();
    }

    private void loadTracks() {
        loading=true;
        MidiCraftClientClient.channel.requestSongTracks(songId, () -> {
            tracks = new ArrayList<>();
            java.util.List<ModChannel.TrackInfo> infos = MidiCraftClientClient.channel.lastSongTracks;
            for (int i = 0; i < infos.size(); i++)
                tracks.add(new TrackRow(infos.get(i), i));
            // Virtual tracks (unmapped MIDI channels) are client-only — skip in admin mode
            if (!isAdmin) addVirtualTracks();
            loading=false;
        });
    }

    private void addVirtualTracks() {
        byte[] midi = com.midicraft.client.data.SongCache.get(songId);
        if (midi == null) return;
        try {
            // Count notes per MIDI channel
            int[] notesPerChannel = new int[16];
            int[] programPerChannel = new int[16];
            javax.sound.midi.Sequence seq = javax.sound.midi.MidiSystem.getSequence(
                new java.io.ByteArrayInputStream(midi));
            for (javax.sound.midi.Track t : seq.getTracks()) {
                for (int i = 0; i < t.size(); i++) {
                    javax.sound.midi.MidiEvent ev = t.get(i);
                    if (!(ev.getMessage() instanceof javax.sound.midi.ShortMessage sm)) continue;
                    if (sm.getCommand() == javax.sound.midi.ShortMessage.PROGRAM_CHANGE)
                        programPerChannel[sm.getChannel()] = sm.getData1();
                    if (sm.getCommand() == javax.sound.midi.ShortMessage.NOTE_ON && sm.getData2() > 0)
                        notesPerChannel[sm.getChannel()]++;
                }
            }
            // Find which channels the server knows about (by track index mapping)
            java.util.Set<Integer> serverChannels = new java.util.HashSet<>();
            // Server maps track index 0→ch0, 1→ch1 etc — check by note count similarity
            // Simpler: any channel with notes should appear; show virtual for those missing
            for (int ch = 0; ch < 16; ch++) {
                if (notesPerChannel[ch] == 0) continue;
                // Check if any server track covers this channel (by note count proximity)
                final int chFinal = ch;
                boolean covered = tracks.stream().anyMatch(tr ->
                    !tr.virtual && tr.midiChannel == chFinal);
                if (!covered) {
                    String defInst = ch == 9 ? "SNARE"
                        : mcInstForProgram(programPerChannel[ch]);
                    tracks.add(new TrackRow(ch, defInst, notesPerChannel[ch]));
                }
            }
        } catch (Exception ignored) {}
    }

    private static String mcInstForProgram(int program) {
        return com.midicraft.client.audio.Instruments.gmToMc(program);
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0,0,width,height,BG);
        int lx = (width-LIST_W)/2;

        g.centeredText(font,"\u00a7dTrack Editor \u00a78\u2014 \u00a7f"+songName+(isAdmin?"  \u00a7c[Admin Mode]":"  \u00a77[Client Only]"), width/2, 4, WHITE);

        if (loading) {
            g.centeredText(font,"\u00a77Loading\u2026",width/2,height/2,GRAY);
            super.extractRenderState(g,mouseX,mouseY,delta); return;
        }
        if (tracks.isEmpty()) {
            g.centeredText(font,"\u00a77No tracks.",width/2,height/2,GRAY);
            super.extractRenderState(g,mouseX,mouseY,delta); return;
        }

        // Column headers — aligned exactly with the columns below
        int cy = LIST_Y - 10;
        g.text(font,"\u00a77Track",    lx + sx(C_NAME),    cy, GRAY,false);
        g.text(font,"\u00a77Instrument",lx + sx(C_INST),   cy, GRAY,false);
        g.text(font,"\u00a77\u25b6",   lx + sx(C_PREV),    cy, GRAY,false);
        g.text(font,"\u00a77Vol",      lx + sx(C_VOLD),    cy, GRAY,false);
        g.text(font,"\u00a77Mute",     lx + sx(C_MUTE),    cy, GRAY,false);
        g.text(font,"\u00a77Octave / Pitch", lx + sx(C_OCTD), cy, GRAY,false);
        g.text(font,"\u00a77Notes",    lx + sx(C_NOTES),   cy, GRAY,false);
        g.fill(lx, LIST_Y-1, lx+LIST_W, LIST_Y, 0x44FFFFFF);

        hovRow = -1;
        for (int i=0; i<ROWS_VIS && scroll+i<tracks.size(); i++) {
            TrackRow t = tracks.get(scroll+i);
            int rowY = LIST_Y + i*ROW_H;
            boolean hov = mouseX>=lx && mouseX<lx+LIST_W && mouseY>=rowY && mouseY<rowY+ROW_H;
            if (hov) hovRow = scroll+i;

            int bg = t.muted ? MUTED_C : (hov ? ROW_HOV : (i%2==0 ? ROW_E : ROW_O));
            g.fill(lx, rowY, lx+LIST_W, rowY+ROW_H, bg);
            if (pickerRow==scroll+i) g.fill(lx + sx(C_INST), rowY, lx + sx(C_INST_E), rowY+ROW_H, 0xFF2A3A6E);

            int ty = rowY + (ROW_H-7)/2;
            String eff = CustomSoundManager.getEffective(t.id.toString(), t.instrument);
            boolean ov  = CustomSoundManager.hasOverride(t.id.toString());

            // Track name
            int nameColor = t.virtual ? 0xFFAA88FF : (t.muted ? GRAY : WHITE);
            g.text(font, trunc(t.name,18), lx + sx(C_NAME)+2, ty, nameColor, false);

            // Instrument
            String instLabel = CustomSoundManager.isCustom(eff)
                ? "\u00a7b"+trunc(CustomSoundManager.displayName(eff),14)
                : "\u00a7e"+trunc(instDisplay(eff),14);
            g.text(font, instLabel+(ov?"\u00a7b*":""), lx + sx(C_INST)+2, ty, WHITE, false);

            // Preview button
            g.fill(lx + sx(C_PREV), rowY+1, lx + sx(C_PREV_E), rowY+ROW_H-1, 0xFF1A2A1A);
            g.centeredText(font, "\u00a7a\u25b6", lx + sx(C_PREV)+(sx(C_PREV_E)-sx(C_PREV))/2, ty, GREEN);

            // Volume - [  %  ] +
            g.fill(lx + sx(C_VOLD), rowY+1, lx + sx(C_VOLD_E), rowY+ROW_H-1, 0xFF2A1A1A);
            g.centeredText(font,"\u00a7c\u2212",lx + sx(C_VOLD)+(sx(C_VOLD_E)-sx(C_VOLD))/2,ty,RED);
            g.centeredText(font,"\u00a7f"+Math.round(t.volume*100)+"%",
                lx + sx(C_VOLV)+(sx(C_VOLV_E)-sx(C_VOLV))/2, ty, WHITE);
            g.fill(lx + sx(C_VOLU), rowY+1, lx + sx(C_VOLU_E), rowY+ROW_H-1, 0xFF1A2A1A);
            g.centeredText(font,"\u00a7a+",lx + sx(C_VOLU)+(sx(C_VOLU_E)-sx(C_VOLU))/2,ty,GREEN);

            // Mute toggle
            g.fill(lx + sx(C_MUTE), rowY+1, lx + sx(C_MUTE_E), rowY+ROW_H-1,
                t.muted ? 0xFF3A1A1A : 0xFF1A3A1A);
            g.centeredText(font, t.muted?"\u00a7cMuted":"\u00a7aActive",
                lx + sx(C_MUTE)+(sx(C_MUTE_E)-sx(C_MUTE))/2, ty, WHITE);

            // Octave ▼ | Transpose - [value] + | Octave ▲
            g.fill(lx + sx(C_OCTD), rowY+1, lx + sx(C_OCTD_E), rowY+ROW_H-1, 0xFF3A1A1A);
            g.centeredText(font,"\u00a7c\u25bc",lx + sx(C_OCTD)+(sx(C_OCTD_E)-sx(C_OCTD))/2,ty,RED);
            g.fill(lx + sx(C_OCTU), rowY+1, lx + sx(C_OCTU_E), rowY+ROW_H-1, 0xFF1A3A1A);
            g.centeredText(font,"\u00a7a\u25b2",lx + sx(C_OCTU)+(sx(C_OCTU_E)-sx(C_OCTU))/2,ty,GREEN);
            g.fill(lx + sx(C_TRAND), rowY+1, lx + sx(C_TRAND_E), rowY+ROW_H-1, 0xFF2A1A1A);
            g.centeredText(font,"\u00a7c\u2212",lx + sx(C_TRAND)+(sx(C_TRAND_E)-sx(C_TRAND))/2,ty,RED);
            String ts = shiftLabel(t.transpose);
            g.centeredText(font,"\u00a77"+ts,lx + sx(C_TRANV)+(sx(C_TRANV_E)-sx(C_TRANV))/2,ty,WHITE);
            g.fill(lx + sx(C_TRANU), rowY+1, lx + sx(C_TRANU_E), rowY+ROW_H-1, 0xFF1A2A1A);
            g.centeredText(font,"\u00a7a+",lx + sx(C_TRANU)+(sx(C_TRANU_E)-sx(C_TRANU))/2,ty,GREEN);

            // Notes
            g.text(font, String.valueOf(t.noteCount), lx + sx(C_NOTES)+2, ty, GRAY, false);
        }

        // Scrollbar
        if (tracks.size()>ROWS_VIS) {
            int sbX=lx+LIST_W+2, sbH=ROWS_VIS*ROW_H;
            int thH=Math.max(12, sbH*ROWS_VIS/tracks.size());
            int thY=LIST_Y+(sbH-thH)*scroll/Math.max(1,tracks.size()-ROWS_VIS);
            g.fill(sbX,LIST_Y,sbX+3,LIST_Y+sbH,0xFF333333);
            g.fill(sbX,thY,sbX+3,thY+thH,ACCENT);
        }

        g.text(font,"\u00a77"+tracks.size()+" tracks  Left-click instrument to change  Right-click to reset",
            lx, LIST_Y+ROWS_VIS*ROW_H+2, GRAY, false);

        // Picker must render LAST so it draws on top of everything
        if (pickerRow>=scroll && pickerRow<scroll+ROWS_VIS && pickerRow<tracks.size()) {
            renderPicker(g, lx, mouseX, mouseY);
        }

        super.extractRenderState(g,mouseX,mouseY,delta);
    }

    private void renderPicker(GuiGraphicsExtractor g, int lx, int mx, int my) {
        TrackRow pt = tracks.get(pickerRow);
        String eff = CustomSoundManager.getEffective(pt.id.toString(), pt.instrument);
        int ri = pickerRow - scroll;
        int px = lx + sx(C_INST), py = LIST_Y+ri*ROW_H+ROW_H;
        int cols=4, iw=112, ih=13;
        java.util.List<String> sf2s = CustomSoundManager.getSf2Entries();
        java.util.List<String> oggs = CustomSoundManager.getCustomEntries();
        boolean hasOv = CustomSoundManager.hasOverride(pt.id.toString());
        int totalH = (hasOv?ih:0) + ih + (int)Math.ceil(INSTRUMENTS.length/(double)cols)*ih
            + (sf2s.isEmpty()?0: ih + (int)Math.ceil(sf2s.size()/(double)cols)*ih)
            + (oggs.isEmpty()?0: ih + (int)Math.ceil(oggs.size()/(double)cols)*ih);
        g.fill(px, py, px+cols*iw, py+totalH+2, 0xFF0D0D22);
        g.fill(px, py, px+cols*iw, py+1, ACCENT);

        int cy = py+1;
        if (hasOv) {
            boolean hi = mx>=px && mx<px+cols*iw && my>=cy && my<cy+ih;
            if (hi) g.fill(px,cy,px+cols*iw,cy+ih,0xFF3A1A1A);
            g.text(font,"\u00a7c\u00d7 Reset to server instrument: \u00a7e"+instDisplay(pt.instrument),
                px+2,cy+3,WHITE,false);
            cy+=ih;
        }
        // Built-in header
        g.text(font,"\u00a78\u2500\u2500 Note Blocks \u2500\u2500",px+2,cy+3,GRAY,false); cy+=ih;
        int rows2=(int)Math.ceil(INSTRUMENTS.length/(double)cols);
        for (int j=0;j<INSTRUMENTS.length;j++) {
            int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
            boolean hi=mx>=cx&&mx<cx+iw&&my>=iy&&my<iy+ih;
            if(hi) g.fill(cx,iy,cx+iw,iy+ih,0xFF2A2A6E);
            boolean sel=INSTRUMENTS[j].equals(eff);
            g.text(font,(sel?"\u00a7a":"\u00a77")+DISPLAY[j],cx+3,iy+3,sel?GREEN:WHITE,false);
        }
        cy+=rows2*ih;
        if (!sf2s.isEmpty()) {
            g.text(font,"\u00a7b\u2500\u2500 SoundFonts \u2500\u2500",px+2,cy+3,GRAY,false); cy+=ih;
            for (int j=0;j<sf2s.size();j++) {
                int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
                boolean hi=mx>=cx&&mx<cx+iw&&my>=iy&&my<iy+ih;
                if(hi) g.fill(cx,iy,cx+iw,iy+ih,0xFF2A2A6E);
                boolean sel=sf2s.get(j).equals(eff);
                g.text(font,(sel?"\u00a7a":"\u00a7b")+trunc(CustomSoundManager.displayName(sf2s.get(j)),14),
                    cx+3,iy+3,sel?GREEN:0xFFAADDFF,false);
            }
            cy+=(int)Math.ceil(sf2s.size()/(double)cols)*ih;
        }
        if (!oggs.isEmpty()) {
            g.text(font,"\u00a7e\u2500\u2500 Custom OGG \u2500\u2500",px+2,cy+3,GRAY,false); cy+=ih;
            for (int j=0;j<oggs.size();j++) {
                int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
                boolean hi=mx>=cx&&mx<cx+iw&&my>=iy&&my<iy+ih;
                if(hi) g.fill(cx,iy,cx+iw,iy+ih,0xFF2A2A6E);
                boolean sel=oggs.get(j).equals(eff);
                g.text(font,(sel?"\u00a7a":"\u00a7e")+trunc(CustomSoundManager.displayName(oggs.get(j)),14),
                    cx+3,iy+3,sel?GREEN:GOLD,false);
            }
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        int lx = (width-LIST_W)/2;
        double ex = event.x(), ey = event.y();

        // Picker click
        if (pickerRow>=0 && pickerRow<tracks.size()) {
            if (handlePickerClick(lx, ex, ey)) return true;
            pickerRow=-1;
        }

        if (hovRow<0 || hovRow>=tracks.size()) return false;
        TrackRow t = tracks.get(hovRow);

        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
            // Right-click instrument area = reset override
            if (ex>=lx + sx(C_INST) && ex<lx + sx(C_INST_E)) {
                CustomSoundManager.clearOverride(t.id.toString());
                updateChannelMap(t);
                return true;
            }
        }

        if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;

        // Preview
        if (ex>=lx + sx(C_PREV) && ex<lx + sx(C_PREV_E)) {
            previewTrack(t); return true;
        }
        // Instrument picker toggle
        if (ex>=lx + sx(C_INST) && ex<lx + sx(C_INST_E)) {
            pickerRow = pickerRow==hovRow ? -1 : hovRow; return true;
        }
        // Volume -
        if (ex>=lx + sx(C_VOLD) && ex<lx + sx(C_VOLD_E)) {
            t.volume=Math.max(0f, t.volume-0.1f);
            if (isAdmin && !t.virtual) MidiCraftClientClient.channel.setTrackVolume(t.id,t.volume);
            updateChannelMap(t); return true;
        }
        // Volume +
        if (ex>=lx + sx(C_VOLU) && ex<lx + sx(C_VOLU_E)) {
            t.volume=Math.min(1f, t.volume+0.1f);
            if (isAdmin && !t.virtual) MidiCraftClientClient.channel.setTrackVolume(t.id,t.volume);
            updateChannelMap(t); return true;
        }
        // Mute toggle
        if (ex>=lx + sx(C_MUTE) && ex<lx + sx(C_MUTE_E)) {
            t.muted=!t.muted;
            if (isAdmin && !t.virtual) MidiCraftClientClient.channel.setTrackMuted(t.id,t.muted);
            updateChannelMap(t); return true;
        }
        // Octave down / semitone down / semitone up / octave up
        int step = 0;
        if      (ex>=lx + sx(C_OCTD)  && ex<lx + sx(C_OCTD_E))  step = -12;
        else if (ex>=lx + sx(C_TRAND) && ex<lx + sx(C_TRAND_E)) step = -1;
        else if (ex>=lx + sx(C_TRANU) && ex<lx + sx(C_TRANU_E)) step = 1;
        else if (ex>=lx + sx(C_OCTU)  && ex<lx + sx(C_OCTU_E))  step = 12;
        if (step != 0) {
            t.transpose = Math.max(-MAX_SHIFT, Math.min(MAX_SHIFT, t.transpose + step));
            if (isAdmin && !t.virtual) MidiCraftClientClient.channel.setTrackTranspose(t.id,t.transpose);
            updateChannelMap(t); return true;
        }
        return false;
    }

    private boolean handlePickerClick(int lx, double ex, double ey) {
        TrackRow pt = tracks.get(pickerRow);
        int ri = pickerRow-scroll;
        int px=lx + sx(C_INST), py=LIST_Y+ri*ROW_H+ROW_H;
        int cols=4, iw=112, ih=13;
        java.util.List<String> sf2s=CustomSoundManager.getSf2Entries();
        java.util.List<String> oggs=CustomSoundManager.getCustomEntries();
        boolean hasOv=CustomSoundManager.hasOverride(pt.id.toString());
        int cy=py+1;

        if (hasOv) {
            if (ex>=px && ex<px+cols*iw && ey>=cy && ey<cy+ih) {
                CustomSoundManager.clearOverride(pt.id.toString());
                updateChannelMap(pt); pickerRow=-1; return true;
            }
            cy+=ih;
        }
        cy+=ih; // built-in header

        int rows2=(int)Math.ceil(INSTRUMENTS.length/(double)cols);
        for (int j=0;j<INSTRUMENTS.length;j++) {
            int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
            if (ex>=cx&&ex<cx+iw&&ey>=iy&&ey<iy+ih) {
                pt.instrument=INSTRUMENTS[j];
                CustomSoundManager.clearOverride(pt.id.toString());
                // Only persist to the server from the admin screen; the browser panel is preview-only.
                if (isAdmin && !pt.virtual)
                    MidiCraftClientClient.channel.setTrackInstrument(pt.id,INSTRUMENTS[j]);
                updateChannelMap(pt); pickerRow=-1; return true;
            }
        }
        cy+=rows2*ih;

        if (!sf2s.isEmpty()) {
            cy+=ih;
            int sr=(int)Math.ceil(sf2s.size()/(double)cols);
            for (int j=0;j<sf2s.size();j++) {
                int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
                if (ex>=cx&&ex<cx+iw&&ey>=iy&&ey<iy+ih) {
                    CustomSoundManager.setOverride(pt.id.toString(),sf2s.get(j));
                    updateChannelMap(pt);
                    previewCustom(sf2s.get(j)); pickerRow=-1; return true;
                }
            }
            cy+=sr*ih;
        }
        if (!oggs.isEmpty()) {
            cy+=ih;
            for (int j=0;j<oggs.size();j++) {
                int cx=px+(j%cols)*iw, iy=cy+(j/cols)*ih;
                if (ex>=cx&&ex<cx+iw&&ey>=iy&&ey<iy+ih) {
                    CustomSoundManager.setOverride(pt.id.toString(),oggs.get(j));
                    updateChannelMap(pt);
                    DirectAudioPlayer.playFile(CustomSoundManager.resolveOggFile(oggs.get(j)),1f,0.8f);
                    pickerRow=-1; return true;
                }
            }
        }
        return false;
    }

    private void previewTrack(TrackRow t) {
        String eff = CustomSoundManager.getEffective(t.id.toString(), t.instrument);
        previewCustom(eff);
    }

    private void previewCustom(String id) {
        if (id.startsWith(CustomSoundManager.SF2_PREFIX)) {
            SoundFontPlayer.play(CustomSoundManager.resolveSf2File(id),
                CustomSoundManager.getSf2Bank(id), CustomSoundManager.getSf2Program(id), 60, 0.8f);
        } else if (id.startsWith(CustomSoundManager.OGG_PREFIX)) {
            DirectAudioPlayer.playFile(CustomSoundManager.resolveOggFile(id),1f,0.8f);
        } else {
            DirectAudioPlayer.play(instSoundPath(id),1f,0.8f);
        }
    }

    private void updateChannelMap(TrackRow t) {
        if (MidiCraftClientClient.channel == null) return;
        // Always use the resolved MIDI channel — same key handleSongTracks uses
        int key = t.midiChannel;
        String eff = CustomSoundManager.getEffective(t.id.toString(), t.instrument);
        MidiCraftClientClient.channel.channelInstruments.put(key, eff);
        MidiCraftClientClient.channel.channelVolumes.put(key, t.volume);
        MidiCraftClientClient.channel.channelMuted.put(key, t.muted);
        MidiCraftClientClient.channel.channelTranspose.put(key, t.transpose);
    }

    @Override
    public boolean mouseScrolled(double mx,double my,double h,double v) {
        scroll=Math.max(0,Math.min(Math.max(0,tracks.size()-ROWS_VIS),scroll-(int)Math.signum(v)));
        pickerRow=-1; return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    private static String instDisplay(String inst) {
        for (int i=0;i<INSTRUMENTS.length;i++) if(INSTRUMENTS[i].equals(inst)) return DISPLAY[i];
        return inst;
    }
    private static String instSoundPath(String inst) {
        for (int i=0;i<INSTRUMENTS.length;i++) if(INSTRUMENTS[i].equals(inst)) return SOUND_PATHS[i];
        return "minecraft:block.note_block.harp";
    }
    private String trunc(String s, int max) {
        max = Math.max(4, max * LIST_W / LIST_W_MAX); // fewer characters on narrow screens
       
        return s.length()>max ? s.substring(0,max-1)+"\u2026" : s;
    }

    /** Scales a column position designed for the full-width list to the current list width. */
    /** "+5st", "+1oct", "-2oct+3st"... */
    private static String shiftLabel(int st) {
        if (st == 0) return "0st";
        int oct = st / 12, rest = st % 12;
        if (oct == 0) return (st > 0 ? "+" : "") + st + "st";
        String s = (oct > 0 ? "+" : "") + oct + "oct";
        return rest == 0 ? s : s + (rest > 0 ? "+" : "") + rest;
    }

    private int sx(int x) { return x * LIST_W / LIST_W_MAX; }
}
