package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;

import org.jcodec.containers.mp4.MP4Packet;

final class DashVideo extends Mp4Video {
    private final DashTrack track;

    DashVideo(VideoChannel channel) throws IOException {
        this(new DashTrack(channel, false), channel.dashFrameRate());
    }

    private DashVideo(DashTrack track, double fps) throws IOException {
        super(track.config(), track.durationMs(), fps);
        this.track = track;
    }

    @Override void seek(long timeMs) { track.seek(timeMs); }
    @Override boolean canSkipTo(long timeMs) { return track.canSkipTo(timeMs); }
    @Override MP4Packet next() throws IOException { return track.next(); }
}
