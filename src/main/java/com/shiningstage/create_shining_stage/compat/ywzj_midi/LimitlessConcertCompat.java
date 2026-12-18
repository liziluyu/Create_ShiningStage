package com.shiningstage.create_shining_stage.compat.ywzj_midi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.sound.SoundRelayHandler;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import net.minecraftforge.network.PacketDistributor;

/** Optional reflection bridge to Limitless Concert's live-note protocol. */
public final class LimitlessConcertCompat {
    private static final String BASE = "org.ywzj.midi.network.message.";
    private static final long DEFAULT_TTL = 600L;
    private static final Map<SourceKey, RelayedNote> ACTIVE = new HashMap<>();
    private static boolean warned;
    private static Protocol protocol;

    private LimitlessConcertCompat() {}

    public static void onNote(LivingEntity sender, Object message) {
        if (sender == null || message == null || sender.level().isClientSide || sender.getServer() == null) return;
        sender.getServer().execute(() -> {
            try {
                Protocol p = protocol();
                if (!p.noteClass.isInstance(message)) return;
                UUID sourceId = (UUID) p.noteUuid.get(message);
                if (sourceId == null) return;
                SourceKey key = new SourceKey(sender.getUUID(), sourceId);
                boolean on = p.noteOn.getBoolean(message);
                if (!on) {
                    stop(key);
                    return;
                }
                double x = p.noteX.getDouble(message), y = p.noteY.getDouble(message), z = p.noteZ.getDouble(message);
                int instrument = p.noteInstrument.getInt(message), variant = p.noteVariant.getInt(message);
                int note = p.noteNumber.getInt(message), delay = p.noteDelay.getInt(message);
                float velocity = p.noteVelocity.getFloat(message);
                if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(velocity)
                    || instrument < 0 || variant < 0 || note < 0 || delay < 0) return;
                stop(key);
                Level level = sender.level();
                List<SoundRelayHandler.RelayOutput> outputs = SoundRelayHandler.collectOutputs(level, new Vec3(x, y, z), velocity);
                if (outputs.isEmpty()) return;
                Map<UUID, Set<UUID>> recipientsByRelay = new HashMap<>();
                RelayedNote relayed = new RelayedNote(level, recipientsByRelay,
                    sender.getServer().getTickCount() + DEFAULT_TTL + (Math.max(0L, (long) delay) + 49L) / 50L);
                ACTIVE.put(key, relayed);
                for (SoundRelayHandler.RelayOutput output : outputs) {
                    if (output == null || output.position() == null || !Float.isFinite(output.volume()) || output.volume() < 0) continue;
                    UUID relayId = UUID.randomUUID();
                    Set<UUID> recipients = new HashSet<>();
                    recipientsByRelay.put(relayId, recipients);
                    Object cNote = p.noteCtor.newInstance(output.position(), instrument, variant, note,
                        output.volume(), delay, relayId);
                    Object sNote = p.sNoteCtor.newInstance(cNote);
                    for (ServerPlayer player : sender.getServer().getPlayerList().getPlayers()) {
                        if (player.level() != level || player.position().distanceToSqr(output.position()) >= 4096.0) continue;
                        p.send(player, sNote);
                        recipients.add(player.getUUID());
                    }
                }
                recipientsByRelay.entrySet().removeIf(entry -> entry.getValue().isEmpty());
                if (recipientsByRelay.isEmpty()) ACTIVE.remove(key);
            } catch (ReflectiveOperationException | RuntimeException e) { warn(e); }
        });
    }

    public static void onVolume(LivingEntity sender, Object message) {
        if (sender == null || message == null || sender.level().isClientSide || sender.getServer() == null) return;
        sender.getServer().execute(() -> {
            try {
                Protocol p = protocol();
                if (!p.changeClass.isInstance(message)) return;
                UUID sourceId = (UUID) p.changeUuid.get(message);
                float scale = p.changeScale.getFloat(message);
                if (sourceId == null || !Float.isFinite(scale) || scale < 0) return;
                SourceKey key = new SourceKey(sender.getUUID(), sourceId);
                RelayedNote note = ACTIVE.get(key);
                if (note == null) return;
                // Rebuild per relay ID so each independent client-side note receives its own update.
                for (Map.Entry<UUID, Set<UUID>> relay : note.recipientsByRelay.entrySet()) {
                    UUID id = relay.getKey();
                    Object relayChange = p.changeCtor.newInstance(scale, id);
                    Object sChange = p.sChangeCtor.newInstance(relayChange);
                    sendToRecipients(p, sender.getServer(), note.level, relay.getValue(), sChange, false);
                }
            } catch (ReflectiveOperationException | RuntimeException e) { warn(e); }
        });
    }

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        long now = server.getTickCount();
        List<SourceKey> expired = new ArrayList<>();
        for (Map.Entry<SourceKey, RelayedNote> entry : ACTIVE.entrySet()) {
            if (entry.getValue().expiresAt <= now) expired.add(entry.getKey());
        }
        for (SourceKey key : expired) stop(key);
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        if (dimension == null) return;
        List<SourceKey> remove = new ArrayList<>();
        for (Map.Entry<SourceKey, RelayedNote> entry : ACTIVE.entrySet()) {
            if (entry.getValue().level.dimension().equals(dimension)) remove.add(entry.getKey());
        }
        for (SourceKey key : remove) stop(key);
    }

    public static void clearAll() {
        for (SourceKey key : new ArrayList<>(ACTIVE.keySet())) stop(key);
        ACTIVE.clear();
    }

    private static void stop(SourceKey key) {
        RelayedNote note = ACTIVE.remove(key);
        if (note == null) return;
        try {
            Protocol p = protocol();
            for (Map.Entry<UUID, Set<UUID>> relay : note.recipientsByRelay.entrySet()) {
                UUID id = relay.getKey();
                Object cNote = p.noteStopCtor.newInstance(id);
                Object sNote = p.sNoteCtor.newInstance(cNote);
                sendToRecipients(p, note.level.getServer(), note.level, relay.getValue(), sNote, true);
            }
        } catch (ReflectiveOperationException | RuntimeException e) { warn(e); }
    }

    private static void sendToRecipients(Protocol p, MinecraftServer server, Level level, Set<UUID> recipients,
                                         Object packet, boolean includeDeparted) {
        if (server == null) return;
        for (UUID recipient : recipients) {
            ServerPlayer player = server.getPlayerList().getPlayer(recipient);
            if (player != null && (includeDeparted || player.level() == level)) p.send(player, packet);
        }
    }

    private static Protocol protocol() throws ReflectiveOperationException {
        if (protocol != null) return protocol;
        ClassLoader loader = LimitlessConcertCompat.class.getClassLoader();
        Class<?> note = Class.forName(BASE + "CPlayNote", false, loader);
        Class<?> sNote = Class.forName(BASE + "SPlayNote", false, loader);
        Class<?> change = Class.forName(BASE + "CChangeNote", false, loader);
        Class<?> sChange = Class.forName(BASE + "SChangeNote", false, loader);
        Class<?> channelClass = Class.forName("org.ywzj.midi.network.Channel", false, loader);
        Field channel = channelClass.getField("CHANNEL");
        protocol = new Protocol(note, sNote, change, sChange,
            (net.minecraftforge.network.simple.SimpleChannel) channel.get(null));
        return protocol;
    }

    private static void warn(Throwable e) {
        if (warned) return;
        warned = true;
        CreateShiningStage.LOGGER.warn("Limitless Concert compatibility bridge encountered an error", e);
    }

    private record SourceKey(UUID sender, UUID source) {}

    private static final class RelayedNote {
        final Level level;
        final Map<UUID, Set<UUID>> recipientsByRelay;
        final long expiresAt;
        RelayedNote(Level level, Map<UUID, Set<UUID>> recipientsByRelay, long expiresAt) {
            this.level = level; this.recipientsByRelay = recipientsByRelay; this.expiresAt = expiresAt;
        }
    }

    private static final class Protocol {
        final Class<?> noteClass, changeClass;
        final Field noteX, noteY, noteZ, noteInstrument, noteVariant, noteNumber, noteVelocity, noteDelay, noteOn, noteUuid;
        final Field changeScale, changeUuid;
        final Constructor<?> noteCtor, noteStopCtor, sNoteCtor, changeCtor, sChangeCtor;
        final net.minecraftforge.network.simple.SimpleChannel channel;
        Protocol(Class<?> note, Class<?> sNote, Class<?> change, Class<?> sChange,
                 net.minecraftforge.network.simple.SimpleChannel channel) throws ReflectiveOperationException {
            noteClass = note; changeClass = change;
            noteX = note.getField("x"); noteY = note.getField("y"); noteZ = note.getField("z");
            noteInstrument = note.getField("instrumentId"); noteVariant = note.getField("variantId");
            noteNumber = note.getField("note"); noteVelocity = note.getField("velocity"); noteDelay = note.getField("delay");
            noteOn = note.getField("on"); noteUuid = note.getField("uuid");
            changeScale = change.getField("velScale"); changeUuid = change.getField("uuid");
            noteCtor = note.getConstructor(Vec3.class, int.class, int.class, int.class, float.class, int.class, UUID.class);
            noteStopCtor = note.getConstructor(UUID.class); sNoteCtor = sNote.getConstructor(note);
            changeCtor = change.getConstructor(float.class, UUID.class); sChangeCtor = sChange.getConstructor(change);
            this.channel = channel;
        }
        void send(ServerPlayer player, Object packet) {
            channel.send(PacketDistributor.PLAYER.with(() -> player), packet);
        }
    }
}
