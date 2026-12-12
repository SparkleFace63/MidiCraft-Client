package com.midicraft.client.ui;

import com.midicraft.client.audio.CustomSoundManager;
import com.midicraft.client.audio.Instruments;
import com.midicraft.client.audio.LiveMidiInput;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Live Play menu: pick a MIDI input device, instrument, how far others hear you, and volume,
 * then start performing. You hear your chosen sound instantly; nearby players hear it too
 * (modded players get the full sound, vanilla players hear note blocks).
 */
public class LivePlayScreen extends Screen {

    private static final int WHITE  = 0xFFFFFFFF;
    private static final int GRAY   = 0xFFAAAAAA;
    private static final int GREEN  = 0xFF55FF55;
    private static final int RED    = 0xFFFF5555;
    private static final int PANEL  = 0xFF111122;

    private final Screen parent;

    private List<String> devices = new ArrayList<>();
    private List<String> instIds = new ArrayList<>();   // instrument ids ("HARP", "sf2:...", "ogg:...")
    private List<String> instLbl = new ArrayList<>();   // display labels

    private int   deviceIdx = 0;
    private int   instIdx   = 0;
    private int   distance  = 48;
    private float volume     = 1.0f;

    private Button startBtn;

    private static final int PANEL_W = 320, PANEL_H = 210;

    public LivePlayScreen(Screen parent) {
        super(Component.literal("Live Play"));
        this.parent = parent;
    }

    private void buildInstrumentList() {
        instIds.clear(); instLbl.clear();
        for (int i = 0; i < Instruments.NAMES.length; i++) {
            instIds.add(Instruments.NAMES[i]);
            instLbl.add(Instruments.LABELS[i]);
        }
        for (String id : CustomSoundManager.getSf2Entries())    { instIds.add(id); instLbl.add(CustomSoundManager.displayName(id)); }
        for (String id : CustomSoundManager.getCustomEntries()) { instIds.add(id); instLbl.add(CustomSoundManager.displayName(id)); }
    }

    @Override
    protected void init() {
        clearWidgets();
        devices = LiveMidiInput.listInputDevices();
        buildInstrumentList();

        // Reflect any already-running session
        if (LiveMidiInput.isActive()) {
            distance = LiveMidiInput.distance();
            volume   = LiveMidiInput.volume();
            int di = devices.indexOf(LiveMidiInput.deviceName());
            if (di >= 0) deviceIdx = di;
            int ii = instIds.indexOf(LiveMidiInput.instrument());
            if (ii >= 0) instIdx = ii;
        }
        deviceIdx = clamp(deviceIdx, 0, Math.max(0, devices.size() - 1));
        instIdx   = clamp(instIdx,   0, Math.max(0, instIds.size() - 1));

        int px = (width - PANEL_W) / 2, py = (height - PANEL_H) / 2;
        int left = px + 16, right = px + PANEL_W - 16;

        int deviceY = py + 28, instY = py + 58, distY = py + 88, volY = py + 118;

        // Device  ◀ / ▶
        addRenderableWidget(Button.builder(Component.literal("\u25C0"), b -> cycleDevice(-1))
            .pos(left, deviceY).size(20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25B6"), b -> cycleDevice(1))
            .pos(right - 20, deviceY).size(20, 18).build());

        // Instrument  ◀ / ▶
        addRenderableWidget(Button.builder(Component.literal("\u25C0"), b -> cycleInstrument(-1))
            .pos(left, instY).size(20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25B6"), b -> cycleInstrument(1))
            .pos(right - 20, instY).size(20, 18).build());

        // Distance  − / +
        addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> { distance = clamp(distance - 4, 1, 96); pushLive(); })
            .pos(left, distY).size(20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> { distance = clamp(distance + 4, 1, 96); pushLive(); })
            .pos(right - 20, distY).size(20, 18).build());

        // Volume  − / +
        addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> { volume = clampF(volume - 0.1f); pushLive(); })
            .pos(left, volY).size(20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> { volume = clampF(volume + 0.1f); pushLive(); })
            .pos(right - 20, volY).size(20, 18).build());

        // Start / Stop
        startBtn = Button.builder(Component.literal(startLabel()), b -> toggle())
            .pos(left, py + 148).size(PANEL_W - 32, 20).build();
        startBtn.active = !devices.isEmpty();
        addRenderableWidget(startBtn);

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
            .pos(left, py + 174).size(PANEL_W - 32, 18).build());
    }

    private String startLabel() { return LiveMidiInput.isActive() ? "\u23F9 Stop Playing" : "\u25B6 Start Playing"; }

    private void cycleDevice(int dir) {
        if (devices.isEmpty()) return;
        deviceIdx = (deviceIdx + dir + devices.size()) % devices.size();
        if (LiveMidiInput.isActive()) startSession(); // restart capture on the new device
    }

    private void cycleInstrument(int dir) {
        if (instIds.isEmpty()) return;
        instIdx = (instIdx + dir + instIds.size()) % instIds.size();
        if (LiveMidiInput.isActive()) LiveMidiInput.setInstrument(instIds.get(instIdx));
    }

    private void pushLive() {
        if (LiveMidiInput.isActive()) {
            LiveMidiInput.setDistance(distance);
            LiveMidiInput.setVolume(volume);
        }
    }

    private void toggle() {
        if (LiveMidiInput.isActive()) {
            LiveMidiInput.stop();
        } else {
            startSession();
        }
        if (startBtn != null) startBtn.setMessage(Component.literal(startLabel()));
    }

    private void startSession() {
        if (devices.isEmpty() || instIds.isEmpty()) return;
        boolean ok = LiveMidiInput.start(devices.get(deviceIdx), instIds.get(instIdx), distance, volume);
        if (startBtn != null) startBtn.setMessage(Component.literal(startLabel()));
        if (!ok && minecraft != null && minecraft.player != null)
            minecraft.player.sendSystemMessage(
                Component.literal("\u00a7cCouldn't open that MIDI device."));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int px = (width - PANEL_W) / 2, py = (height - PANEL_H) / 2;
        g.fill(0, 0, width, height, 0x99000000);
        g.fill(px, py, px + PANEL_W, py + PANEL_H, PANEL);

        g.centeredText(font, "\u00a7d\u00a7lLive Play \u2014 MIDI Keyboard", width / 2, py + 8, WHITE);

        int cx = width / 2;
        int deviceY = py + 28, instY = py + 58, distY = py + 88, volY = py + 118;

        g.text(font, "\u00a77Device",     px + 16, py + 20, GRAY, false);
        String dev = devices.isEmpty() ? "\u00a7cNo MIDI device found" : "\u00a7f" + devices.get(deviceIdx);
        g.centeredText(font, dev, cx, deviceY + 5, WHITE);

        g.text(font, "\u00a77Instrument", px + 16, py + 50, GRAY, false);
        String inst = instIds.isEmpty() ? "\u2014" : "\u00a7f" + instLbl.get(instIdx);
        g.centeredText(font, inst, cx, instY + 5, WHITE);

        g.text(font, "\u00a77Others hear you within", px + 16, py + 80, GRAY, false);
        g.centeredText(font, "\u00a7f" + distance + " blocks", cx, distY + 5, WHITE);

        g.text(font, "\u00a77Volume", px + 16, py + 110, GRAY, false);
        g.centeredText(font, "\u00a7f" + Math.round(volume * 100) + "%", cx, volY + 5, WHITE);

        if (LiveMidiInput.isActive())
            g.centeredText(font, "\u00a7aPlaying \u2014 close this and play your keyboard", cx, py + 140, GREEN);
        else if (devices.isEmpty())
            g.centeredText(font, "\u00a78Plug in a MIDI keyboard, then reopen this menu", cx, py + 140, GRAY);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float clampF(float v) { return Math.max(0.05f, Math.min(1.0f, v)); }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }
}
