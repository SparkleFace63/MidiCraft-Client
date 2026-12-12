package com.midicraft.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A searchable list of Minecraft blocks/items shown with their icons. When the player picks one,
 * {@code onPick} is called with the chosen id (lowercase registry path, e.g. "jukebox").
 * Reusable anywhere an icon needs choosing (currently: playlist icons).
 */
public class BlockPickerScreen extends Screen {

    private final Screen parent;
    private final String current;            // currently-selected id (lowercase), may be null
    private final Consumer<String> onPick;

    private EditBox search;
    private String query = "";
    private int scroll = 0;
    private final List<String> all = new ArrayList<>();
    private List<String> filtered = new ArrayList<>();

    private static final int PANEL_W = 300;
    private static final int ROW_H = 18;

    public BlockPickerScreen(Screen parent, String title, String current, Consumer<String> onPick) {
        super(Component.literal(title));
        this.parent = parent;
        this.current = current == null ? "" : current.toLowerCase();
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        clearWidgets();
        if (all.isEmpty()) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (net.minecraft.resources.Identifier loc :
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet()) {
                String path = loc.getPath();
                if (seen.add(path)) all.add(path);
            }
            all.sort(String::compareTo);
        }
        int px = (width - PANEL_W) / 2;
        search = new EditBox(font, px + 4, 30, PANEL_W - 8, 16, Component.literal("Search"));
        search.setHint(Component.literal("Search blocks\u2026"));
        search.setMaxLength(64);
        search.setValue(query);
        search.setResponder(t -> { query = t; scroll = 0; refilter(); });
        addRenderableWidget(search);
        setFocused(search);

        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
            .pos(px + PANEL_W - 64, height - 26).size(60, 18).build());
        refilter();
    }

    private void refilter() {
        String q = query.toLowerCase().trim();
        filtered = new ArrayList<>();
        for (String s : all) if (q.isEmpty() || s.contains(q)) filtered.add(s);
    }

    private int listTop() { return 54; }
    private int rowsVisible() { return Math.max(1, (height - listTop() - 34) / ROW_H); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int px = (width - PANEL_W) / 2;
        g.fill(0, 0, width, height, 0x99000000);
        g.fill(px - 2, 6, px + PANEL_W + 2, height - 6, 0xFF111122);
        g.centeredText(font, "\u00a7d" + title.getString(), width / 2, 14, 0xFFFFFFFF);

        super.extractRenderState(g, mx, my, delta);

        int top = listTop();
        int end = Math.min(filtered.size(), scroll + rowsVisible());
        for (int i = scroll; i < end; i++) {
            String id = filtered.get(i);
            int y = top + (i - scroll) * ROW_H;
            boolean hov = mx >= px + 2 && mx < px + PANEL_W - 2 && my >= y && my < y + ROW_H;
            boolean sel = id.equals(current);
            if (hov || sel) g.fill(px + 2, y, px + PANEL_W - 2, y + ROW_H, hov ? 0xFF2A2A6E : 0xFF1E3A1E);
            g.item(SongBrowserScreen.blockToItem(id), px + 4, y + 1);
            g.text(font, id, px + 24, y + (ROW_H - 7) / 2, sel ? 0xFF55FF55 : 0xFFDDDDDD, false);
        }
        if (filtered.isEmpty())
            g.centeredText(font, "\u00a77No blocks match", width / 2, top + 10, 0xFFAAAAAA);
        g.text(font, "\u00a77" + filtered.size() + " blocks  \u00a78scroll for more",
            px + 4, height - 22, 0xFFAAAAAA, false);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        int px = (width - PANEL_W) / 2, top = listTop();
        int end = Math.min(filtered.size(), scroll + rowsVisible());
        for (int i = scroll; i < end; i++) {
            int y = top + (i - scroll) * ROW_H;
            if (event.x() >= px + 2 && event.x() < px + PANEL_W - 2 && event.y() >= y && event.y() < y + ROW_H) {
                onPick.accept(filtered.get(i));
                onClose();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int max = Math.max(0, filtered.size() - rowsVisible());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(dy)));
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }
}
