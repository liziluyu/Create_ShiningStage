package com.shiningstage.create_shining_stage.set_top_box;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.shiningstage.create_shining_stage.CreateShiningStage;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

final class SetTopBoxScreen extends VideoPopupScreen {
    final UUID id;
    private final BlockPos pos;
    private final boolean editable;
    private EditBox address;
    private Button parse, pause, restart, repeat, trust;
    private CompletableFuture<Long> probe;
    private Component status = Component.empty();
    private Timeline timeline;
    private String shownUrl = "";

    SetTopBoxScreen(BlockPos pos, UUID id, boolean editable) {
        super(Component.translatable("block.create_shining_stage.set_top_box"), 188);
        this.pos = pos;
        this.id = id;
        this.editable = editable;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("gui.create_shining_stage.video." + key, args);
    }

    @Override protected void init() {
        super.init();
        VideoState state = VideoClient.state(id);
        String url = address != null ? address.getValue() : state == null ? "" : state.url();
        address = new EditBox(font, left + 12, top + 42, 218, 20, label("address"));
        // The pasted page may have a long tracking query. Only its canonical URL goes on the wire.
        address.setMaxLength(8192);
        address.setValue(url);
        address.setHint(Component.literal("https://…"));
        address.setCursorPosition(0);
        address.setHighlightPos(editable ? url.length() : 0);
        addRenderableWidget(address);
        parse = button("parse", 236, 42, 56, this::parse);
        timeline = addRenderableWidget(new Timeline(left + 12, top + 109));
        pause = button("pause", 12, 135, 80, () -> {
            VideoState current = VideoClient.state(id);
            if (current != null) send(running(current) ? VideoNetwork.Action.PAUSE : VideoNetwork.Action.PLAY, 0);
        });
        restart = button("restart", 98, 135, 92, () -> send(VideoNetwork.Action.RESTART, 0));
        repeat = button("once", 196, 135, 96, () -> {
            VideoState current = VideoClient.state(id);
            if (current != null) send(VideoNetwork.Action.LOOP, current.loop() ? 0 : 1);
        });
        trust = button("trust", 196, 79, 96, () -> {
            VideoClient.trust(shownUrl);
            refresh();
        });
        if (editable) setInitialFocus(address);
        refresh();
    }

    private Button button(String key, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label(key), b -> action.run())
            .bounds(left + x, top + y, w, 20).build());
    }

    private void parse() {
        VideoState current = VideoClient.state(id);
        if (current == null || probe != null || !editable) return;
        String entered = address.getValue().strip();
        boolean bilibili = BilibiliPage.isSite(entered);
        BilibiliPage page = bilibili ? BilibiliPage.parse(entered) : null;
        if (bilibili && page == null) {
            status = label("bili_invalid");
            return;
        }
        String url = page == null ? entered : page.url();
        if (VideoState.host(url).isEmpty()) {
            status = label("invalid");
            return;
        }
        status = label(bilibili ? "bili_parsing" : "parsing");
        probe = VideoClient.probe(url);
        refresh();
        var client = minecraft;
        probe.whenComplete((duration, failure) -> client.execute(() -> {
            if (client.screen != this) return;
            probe = null;
            VideoState state = VideoClient.state(id);
            if (failure != null) status = probeError(failure, bilibili);
            else if (state == null || state.revision() != current.revision()) status = label("changed");
            else {
                if (bilibili) address.setValue(url);
                VideoClient.trust(url);
                VideoClient.control(pos, id, state.revision(), VideoNetwork.Action.LOAD, url, duration);
                status = Component.empty();
            }
            refresh();
        }));
    }

    private static Component probeError(Throwable failure, boolean bilibili) {
        // Exception messages can contain signed CDN URLs. Only log the failure type and call site.
        Throwable root = failure;
        while (root.getCause() != null) root = root.getCause();
        StackTraceElement[] trace = root.getStackTrace();
        CreateShiningStage.LOGGER.warn("Stage media probe failed ({}): {} at {}",
            bilibili ? "Bilibili" : "MP4", root.getClass().getName(), trace.length == 0 ? "unknown" : trace[0]);
        Component message = label(bilibili ? "bili_error" : "error");
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof LinkageError) {
                String detail = cause.getMessage();
                if (detail != null && detail.replace('/', '.').contains("org.jcodec.")) return label("jcodec_error");
                return label("library_error");
            }
            if (!bilibili) continue;
            if (cause instanceof BilibiliVideo.Failure problem) message = label("bili_" + problem.reason, problem.detail);
            if (cause instanceof java.net.UnknownHostException) return label("bili_dns");
            if (cause instanceof java.net.SocketException || cause instanceof java.io.InterruptedIOException
                    || cause instanceof javax.net.ssl.SSLException) return label("bili_network");
        }
        return message;
    }

    private void send(VideoNetwork.Action action, long value) {
        VideoState state = VideoClient.state(id);
        if (editable && state != null && state.durationMs() > 0 && probe == null)
            VideoClient.control(pos, id, state.revision(), action, "", value);
    }

    private static boolean running(VideoState state) {
        return state.playing() && VideoClient.position(state) < state.durationMs();
    }

    private void refresh() {
        VideoState state = VideoClient.state(id);
        boolean ready = state != null && state.durationMs() > 0;
        boolean enabled = editable && state != null && probe == null;
        address.setEditable(enabled);
        parse.active = enabled;
        timeline.visible = pause.visible = restart.visible = repeat.visible = ready;
        timeline.active = pause.active = restart.active = repeat.active = enabled && ready;
        trust.visible = ready && !VideoClient.trusted(state.url());
        if (ready) {
            if (!shownUrl.equals(state.url())) {
                if (!editable || address.getValue().equals(shownUrl)) address.setValue(state.url());
                shownUrl = state.url();
                timeline.dragging = false;
            }
            timeline.sync(state);
            pause.setMessage(label(running(state) ? "pause" : "play"));
            repeat.setMessage(label(state.loop() ? "loop" : "once"));
        }
    }

    @Override public void tick() {
        address.tick();
        refresh();
    }
    @Override public void removed() {
        if (probe != null) probe.cancel(true);
        super.removed();
    }

    @Override public void renderBackground(GuiGraphics g) {
        super.renderBackground(g);
        g.drawString(font, label("address"), left + 12, top + 30, WHITE, false);
        Component mode = label(editable ? "shared" : "readonly");
        g.drawString(font, mode, left + WIDTH - 12 - font.width(mode), top + 30, GRAY, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        renderBackground(g);
        super.render(g, mx, my, delta);
        boolean bilibili = BilibiliPage.isSite(trust.visible ? shownUrl : address.getValue().strip());
        if (trust.visible) {
            g.drawString(font, font.plainSubstrByWidth(VideoState.host(shownUrl), 280),
                left + 12, top + 68, YELLOW, false);
            drawWrapped(g, label(bilibili ? "bili_privacy" : "privacy"), left + 12, top + 80, 180, YELLOW);
        } else {
            String hint = !editable ? "viewer" : bilibili ? "bili_hint" : "hint";
            drawWrapped(g, label(hint), left + 12, top + 69, 280, GRAY);
        }
        if (!timeline.visible) g.drawCenteredString(font, label("empty"), left + WIDTH / 2, top + 124, GRAY);
        drawWrapped(g, status, left + 12, top + 162, 280, probe == null ? RED : WHITE);
    }

    private void drawWrapped(GuiGraphics g, Component text, int x, int y, int width, int color) {
        int lineY = y;
        for (var line : font.split(text, width)) {
            g.drawString(font, line, x, lineY, color, false);
            lineY += font.lineHeight;
        }
    }

    private static String format(long ms) {
        long sec = ms / 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60);
    }

    /** Vanilla mouse/keyboard handling, with a single seek when a pointer drag ends. */
    private final class Timeline extends AbstractSliderButton {
        private long duration;
        private long shownSecond = -1;
        private boolean dragging;

        Timeline(int x, int y) {
            super(x, y, 280, 20, Component.empty(), 0);
        }

        void sync(VideoState state) {
            if (!active || duration != state.durationMs()) dragging = false;
            if (duration != state.durationMs()) shownSecond = -1;
            duration = state.durationMs();
            if (!dragging) {
                value = (double) VideoClient.position(state) / duration;
                updateMessage();
            }
        }

        private long position() { return Math.round(value * duration); }

        @Override protected void updateMessage() {
            long current = position();
            if (current / 1000 == shownSecond) return;
            shownSecond = current / 1000;
            setMessage(Component.literal(format(current) + " / " + format(duration)));
        }

        @Override public void onClick(double mouseX, double mouseY) {
            dragging = true;
            super.onClick(mouseX, mouseY);
        }

        @Override protected void applyValue() {
            if (!dragging && active && visible) send(VideoNetwork.Action.SEEK, position());
        }

        @Override public void onRelease(double mouseX, double mouseY) {
            if (!dragging) return;
            super.onRelease(mouseX, mouseY);
            dragging = false;
            if (active && visible) send(VideoNetwork.Action.SEEK, position());
        }
    }
}
