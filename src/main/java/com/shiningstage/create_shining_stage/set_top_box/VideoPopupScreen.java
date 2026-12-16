package com.shiningstage.create_shining_stage.set_top_box;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shared non-pausing panel for the set-top-box controls. */
abstract class VideoPopupScreen extends Screen {
    protected static final int WIDTH = 304;
    protected static final int WHITE = 0xFFFFFF, GRAY = 0xAAAAAA, YELLOW = 0xFFFF55, RED = 0xFF5555;
    private final int panelHeight;
    protected int left, top;

    protected VideoPopupScreen(Component title, int panelHeight) {
        super(title.copy().withStyle(ChatFormatting.BOLD));
        this.panelHeight = panelHeight;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - panelHeight) / 2;
    }

    @Override public void renderBackground(GuiGraphics g) {
        super.renderBackground(g);
        g.fill(left, top, left + WIDTH, top + panelHeight, 0xE0101018);
        g.fill(left, top, left + WIDTH, top + 1, 0xFF707080);
        g.fill(left, top + panelHeight - 1, left + WIDTH, top + panelHeight, 0xFF707080);
        g.fill(left, top, left + 1, top + panelHeight, 0xFF707080);
        g.fill(left + WIDTH - 1, top, left + WIDTH, top + panelHeight, 0xFF707080);
        g.drawCenteredString(font, title, left + WIDTH / 2, top + 13, WHITE);
    }
}
