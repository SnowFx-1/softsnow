package ru.npcemotedance;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import noppes.npcs.entity.EntityNPCInterface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Supplier;

public final class SkinNetwork {
    private SkinNetwork() {}
    public static void register(SimpleChannel channel) {
        channel.messageBuilder(SkinRequest.class, 2, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SkinRequest::encode).decoder(SkinRequest::decode).consumerMainThread(SkinRequest::handleServer).add();
        channel.messageBuilder(SkinSync.class, 3, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SkinSync::encode).decoder(SkinSync::decode).consumerMainThread(SkinSync::handleClient).add();
    }
    public record SkinRequest(int[] entityIds, String fileName) {
        static void encode(SkinRequest msg, FriendlyByteBuf buf) { buf.writeVarIntArray(msg.entityIds); buf.writeUtf(msg.fileName, 128); }
        static SkinRequest decode(FriendlyByteBuf buf) { return new SkinRequest(buf.readVarIntArray(), buf.readUtf(128)); }
        static void handleServer(SkinRequest msg, Supplier<NetworkEvent.Context> supplier) {
            var ctx = supplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender(); if (sender == null) return;
                String safe = Path.of(msg.fileName).getFileName().toString();
                if (!safe.equals(msg.fileName) || !safe.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) return;
                Path dir = NPCEmoteDance.skinDirectory();
                Path file = dir.resolve(safe).normalize();
                if (!file.startsWith(dir.normalize()) || !Files.isRegularFile(file)) return;
                try {
                    byte[] bytes = Files.readAllBytes(file);
                    if (bytes.length == 0 || bytes.length > 2_000_000) return;
                    int[] valid = Arrays.stream(msg.entityIds).filter(id -> {
                        Entity e = sender.serverLevel().getEntity(id);
                        return e instanceof EntityNPCInterface && e.distanceToSqr(sender) < 48*48;
                    }).toArray();
                    channelSend(new SkinSync(valid, safe, bytes));
                } catch (IOException ignored) { }
            });
            ctx.setPacketHandled(true);
        }
        private static void channelSend(SkinSync msg) { DanceNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), msg); }
    }
    public record SkinSync(int[] entityIds, String fileName, byte[] png) {
        static void encode(SkinSync msg, FriendlyByteBuf buf) { buf.writeVarIntArray(msg.entityIds); buf.writeUtf(msg.fileName, 128); buf.writeByteArray(msg.png); }
        static SkinSync decode(FriendlyByteBuf buf) { return new SkinSync(buf.readVarIntArray(), buf.readUtf(128), buf.readByteArray(2_000_000)); }
        static void handleClient(SkinSync msg, Supplier<NetworkEvent.Context> supplier) {
            var ctx = supplier.get();
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DanceClientPacketHandler.applySkin(msg.entityIds, msg.fileName, msg.png)));
            ctx.setPacketHandled(true);
        }
    }
}
