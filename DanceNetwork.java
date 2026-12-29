package ru.npcemotedance;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;
import noppes.npcs.entity.EntityNPCInterface;
import java.util.Arrays;
import java.util.function.Supplier;

public final class DanceNetwork {
    private static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(NPCEmoteDance.MODID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);
    private static boolean registered;
    private DanceNetwork() {}

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        CHANNEL.messageBuilder(DanceRequest.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DanceRequest::encode).decoder(DanceRequest::decode).consumerMainThread(DanceRequest::handle).add();
        CHANNEL.messageBuilder(DanceSync.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DanceSync::encode).decoder(DanceSync::decode).consumerMainThread(DanceSync::handle).add();
        SkinNetwork.register(CHANNEL);
    }

    public record DanceRequest(int[] entityIds, int animationId, boolean stop) {
        static void encode(DanceRequest msg, FriendlyByteBuf buf) { buf.writeVarIntArray(msg.entityIds); buf.writeVarInt(msg.animationId); buf.writeBoolean(msg.stop); }
        static DanceRequest decode(FriendlyByteBuf buf) { return new DanceRequest(buf.readVarIntArray(), buf.readVarInt(), buf.readBoolean()); }
        static void handle(DanceRequest msg, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context ctx = supplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender(); if (sender == null) return;
                int[] valid = Arrays.stream(msg.entityIds).filter(id -> {
                    Entity e = sender.serverLevel().getEntity(id);
                    return e instanceof EntityNPCInterface && e.distanceToSqr(sender) < 48 * 48;
                }).toArray();
                for (int id : valid) {
                    Entity e = sender.serverLevel().getEntity(id);
                    if (e instanceof EntityNPCInterface npc) {
                        npc.setCurrentAnimation(msg.stop ? 0 : msg.animationId);
                        npc.animationStart = npc.tickCount;
                    }
                }
                CHANNEL.send(PacketDistributor.ALL.noArg(), new DanceSync(valid, msg.animationId, msg.stop));
            });
            ctx.setPacketHandled(true);
        }
    }
    public record DanceSync(int[] entityIds, int animationId, boolean stop) {
        static void encode(DanceSync msg, FriendlyByteBuf buf) { buf.writeVarIntArray(msg.entityIds); buf.writeVarInt(msg.animationId); buf.writeBoolean(msg.stop); }
        static DanceSync decode(FriendlyByteBuf buf) { return new DanceSync(buf.readVarIntArray(), buf.readVarInt(), buf.readBoolean()); }
        static void handle(DanceSync msg, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context ctx = supplier.get();
            ctx.enqueueWork(() -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> DanceClientPacketHandler.apply(msg.entityIds, msg.animationId, msg.stop)));
            ctx.setPacketHandled(true);
        }
    }
}
