package com.shiningstage.create_shining_stage.set_top_box;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Use the same nine-slice panel as vanilla PopupScreen, including resource pack overrides. */
abstract class VideoPopupScreen extends Screen {
    private static final ResourceLocation BACKGROUND = ResourceLocation.withDefaultNamespace("popup/background");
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

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.renderBackground(g, mouseX, mouseY, delta);
        g.blitSprite(BACKGROUND, left, top, WIDTH, panelHeight);
        g.drawCenteredString(font, title, left + WIDTH / 2, top + 13, WHITE);
    }
}
