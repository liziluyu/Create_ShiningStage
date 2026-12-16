package com.shiningstage.create_shining_stage;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;

/** Version 2 channel for server settings and camera/monitor synchronization. */
public final class StageNetwork {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation(CreateShiningStage.MOD_ID, "settings"), () -> "2", "2"::equals, "2"::equals);

    private StageNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, StageLightingSettings.LightingSettingsPayload.class,
            StageLightingSettings.LightingSettingsPayload::encode,
            StageLightingSettings.LightingSettingsPayload::decode,
            StageLightingSettings::receiveSettings, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, PositionZeroItemPolicy.ItemPolicyPayload.class,
            PositionZeroItemPolicy.ItemPolicyPayload::encode,
            PositionZeroItemPolicy.ItemPolicyPayload::decode,
            PositionZeroItemPolicy::receivePolicy, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, CameraViewing.Request.class,
            CameraViewing.Request::encode, CameraViewing.Request::decode,
            CameraViewing::receiveRequest, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, CameraViewing.Snapshot.class,
            CameraViewing.Snapshot::encode, CameraViewing.Snapshot::decode,
            CameraViewing::receiveSnapshot, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, MonitorBinding.MonitorBlockDataPayload.class,
            MonitorBinding.MonitorBlockDataPayload::encode, MonitorBinding.MonitorBlockDataPayload::decode,
            MonitorBinding.MonitorBlockDataPayload::handle,
            Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
}
