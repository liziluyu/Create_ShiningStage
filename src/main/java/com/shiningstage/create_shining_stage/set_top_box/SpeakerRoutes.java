package com.shiningstage.create_shining_stage.set_top_box;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.Config;
import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.compat.sable.SableCompat;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Send nearby speaker changes and a periodic refresh. Moving speakers use entity-local
 * coordinates, so their movement costs no extra packets or global block updates. */
public final class SpeakerRoutes {
    static final int RANGE = 16;
    private static final int PER_SOURCE = 16;
    private static final int SOURCES = 2;
    private static final Map<ServerLevel, List<Located>> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerPlayer, Routes> SENT = new WeakHashMap<>();

    record Speaker(UUID source, int entity, BlockPos pos) {
        Vec3 position(Level level) {
            if (entity == 0) return SableCompat.toWorldPosition(level, pos, Vec3.atCenterOf(pos));
            if (level.getEntity(entity) instanceof AbstractContraptionEntity structure && structure.isAlive())
                return structure.toGlobalVector(Vec3.atCenterOf(pos), 1);
            return null;
        }
    }
    private record Located(Speaker speaker, Vec3 point) {}

    public static void placed(ServerLevel level, BlockPos pos, UUID source) {
        if (level.getServer().getTickCount() % 4 != 0 || level.getBestNeighborSignal(pos) <= 0) return;
        Speaker speaker = new Speaker(source, 0, pos.immutable());
        ACTIVE.computeIfAbsent(level, l -> new ArrayList<>()).add(new Located(speaker, speaker.position(level)));
    }

    public static void mounted(MovementContext context) {
        if (!(context.world instanceof ServerLevel level) || level.getServer().getTickCount() % 4 != 0
                || context.blockEntityData == null || !context.blockEntityData.hasUUID("VideoSource")) return;
        var entity = context.contraption.entity;
        if (entity == null || !entity.isAlive()) return;
        Speaker speaker = new Speaker(context.blockEntityData.getUUID("VideoSource"), entity.getId(), context.localPos.immutable());
        ACTIVE.computeIfAbsent(level, l -> new ArrayList<>()).add(new Located(speaker,
            entity.toGlobalVector(Vec3.atCenterOf(context.localPos), 1)));
    }

    public static void publish(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getServer().getTickCount() % 4 != 0) return;
        var active = ACTIVE.remove(level);
        if (active != null) {
            // A removed, unloaded, paused or finished box must not displace an audible source.
            long now = VideoState.now();
            var playing = new HashMap<UUID, Boolean>();
            active.removeIf(item -> !playing.computeIfAbsent(item.speaker.source, id -> {
                VideoState state = VideoNetwork.sourceState(level, id);
                return state != null && state.playing() && state.position(now) < state.durationMs();
            }));
            if (active.isEmpty()) active = null;
        }
        for (ServerPlayer player : level.players()) {
            if (active == null && !SENT.containsKey(player)) continue;
            var nearby = new ArrayList<Located>();
            Vec3 listener = player.getEyePosition();
            if (active != null) for (Located item : active)
                if (item.point.distanceToSqr(listener) < RANGE * RANGE) nearby.add(item);
            nearby.sort(Comparator.comparingDouble(item -> item.point.distanceToSqr(listener)));
            var selected = new ArrayList<Speaker>();
            var counts = new HashMap<UUID, Integer>();
            for (Located item : nearby) {
                UUID id = item.speaker.source;
                if (!counts.containsKey(id) && counts.size() >= SOURCES) continue;
                if (counts.merge(id, 1, Integer::sum) <= PER_SOURCE) selected.add(item.speaker);
            }
            selected.sort(Comparator.comparing(Speaker::source).thenComparingInt(Speaker::entity).thenComparing(Speaker::pos));
            Routes next = new Routes(selected, Config.SPEAKER_CLUSTER_RADIUS.get());
            if (selected.isEmpty()) {
                if (SENT.remove(player) == null) continue;
            } else if (next.equals(SENT.put(player, next)) && level.getServer().getTickCount() % 100 != 0) continue;
            PacketDistributor.sendToPlayer(player, next);
        }
    }

    static boolean hears(ServerPlayer player, UUID id) {
        Routes routes = SENT.get(player);
        if (routes == null) return false;
        for (Speaker speaker : routes.speakers) {
            if (!speaker.source.equals(id)) continue;
            Vec3 point = speaker.position(player.serverLevel());
            if (point != null && point.distanceToSqr(player.getEyePosition()) <= RANGE * RANGE) return true;
        }
        return false;
    }

    record Routes(List<Speaker> speakers, double radius) implements CustomPacketPayload {
        static final Type<Routes> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CreateShiningStage.MOD_ID, "speaker_routes"));
        static final StreamCodec<RegistryFriendlyByteBuf, Routes> CODEC = StreamCodec.of((b, routes) -> {
            b.writeDouble(routes.radius);
            b.writeCollection(routes.speakers, (out, speaker) -> {
                out.writeUUID(speaker.source);
                out.writeVarInt(speaker.entity);
                out.writeBlockPos(speaker.pos);
            });
        }, b -> {
            double radius = b.readDouble();
            int size = b.readVarInt();
            if (size < 0 || size > PER_SOURCE * SOURCES) throw new IllegalArgumentException("Invalid speaker count");
            var speakers = new ArrayList<Speaker>(size);
            for (int i = 0; i < size; i++) speakers.add(new Speaker(b.readUUID(), b.readVarInt(), b.readBlockPos()));
            return new Routes(speakers, radius);
        });
        @Override public Type<Routes> type() { return TYPE; }
    }
}
