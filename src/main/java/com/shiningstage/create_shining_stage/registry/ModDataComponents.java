package com.shiningstage.create_shining_stage.registry;

import java.util.function.Supplier;
import java.util.UUID;
import java.util.List;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.monitor.MonitorSelections;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModDataComponents {
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
        DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, CreateShiningStage.MOD_ID);

    /** Microphone a speaker item was bound to by right-clicking it. Consumed by SpeakerBlock.setPlacedBy. */
    public static final Supplier<DataComponentType<GlobalPos>> BOUND_MIC =
        COMPONENTS.register("bound_mic", () -> DataComponentType.<GlobalPos>builder()
            .persistent(GlobalPos.CODEC)
            .networkSynchronized(GlobalPos.STREAM_CODEC)
            .build());

    /** The position is only an outline hint. A replacement box must not inherit this binding. */
    public record VideoBinding(GlobalPos hint, UUID id) {}
    public static final Supplier<DataComponentType<VideoBinding>> BOUND_VIDEO =
        COMPONENTS.register("bound_video", () -> DataComponentType.<VideoBinding>builder()
            .persistent(RecordCodecBuilder.create(instance -> instance.group(
                GlobalPos.CODEC.fieldOf("hint").forGetter(VideoBinding::hint),
                UUIDUtil.CODEC.fieldOf("id").forGetter(VideoBinding::id)
            ).apply(instance, VideoBinding::new)))
            .networkSynchronized(StreamCodec.of((b, binding) -> {
                GlobalPos.STREAM_CODEC.encode(b, binding.hint());
                b.writeUUID(binding.id());
            }, b -> new VideoBinding(GlobalPos.STREAM_CODEC.decode(b), b.readUUID())))
            .build());

    /** Legacy component retained for old monitor items; camera targets now use BOUND_MONITOR. */
    public static final Supplier<DataComponentType<GlobalPos>> BOUND_CAMERA =
        COMPONENTS.register("bound_camera", () -> DataComponentType.<GlobalPos>builder()
            .persistent(GlobalPos.CODEC)
            .networkSynchronized(GlobalPos.STREAM_CODEC)
            .build());

    /** Monitor selected as a camera's target before placing that camera. */
    public static final Supplier<DataComponentType<GlobalPos>> BOUND_MONITOR =
        COMPONENTS.register("bound_monitor", () -> DataComponentType.<GlobalPos>builder()
            .persistent(GlobalPos.CODEC)
            .networkSynchronized(GlobalPos.STREAM_CODEC)
            .build());

    /** Stable selected monitor identity; BOUND_MONITOR remains as a legacy/static position hint. */
    public static final Supplier<DataComponentType<UUID>> BOUND_MONITOR_ID =
        COMPONENTS.register("bound_monitor_id", () -> DataComponentType.<UUID>builder()
            .persistent(com.mojang.serialization.Codec.STRING.xmap(UUID::fromString, UUID::toString))
            .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8.map(UUID::fromString, UUID::toString))
            .build());

    /** All monitor walls selected by a camera item before the camera is placed. */
    public static final Supplier<DataComponentType<List<MonitorSelections.Selection>>> MONITOR_SELECTIONS =
        COMPONENTS.register("monitor_selections", () -> DataComponentType.<List<MonitorSelections.Selection>>builder()
            .persistent(MonitorSelections.CODEC)
            .networkSynchronized(MonitorSelections.STREAM_CODEC)
            .build());
}
