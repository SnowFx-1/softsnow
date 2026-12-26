package com.softsnow;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod("softsnow")
public class SoftSnow {
    // Меньше число - выше FPS
    private static final int FLAKES_PER_TICK = 30;
    private static boolean enabled = false;

    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT)
    public static class Wind {
        @SubscribeEvent
        public static void onCommands(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("softsnow")
                .then(Commands.literal("on").executes(ctx -> {
                    enabled = true;
                    ctx.getSource().sendSuccess(() -> Component.literal("Снег включён"), false);
                    return 1;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    enabled = false;
                    ctx.getSource().sendSuccess(() -> Component.literal("Снег выключен"), false);
                    return 1;
                })));
        }

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            if (level == null || mc.player == null || mc.isPaused()) return;
            if (!enabled) return;

            RandomSource random = level.random;
            double time = level.getGameTime();
            double windX = 0.12 + 0.10 * Math.sin(time / 90.0);
            double windZ = 0.06 * Math.sin(time / 140.0);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

            for (int i = 0; i < FLAKES_PER_TICK; i++) {
                double x = mc.player.getX() + random.nextDouble() * 24 - 12;
                double y = mc.player.getY() + random.nextDouble() * 8;
                double z = mc.player.getZ() + random.nextDouble() * 24 - 12;
                pos.set(x, y, z);
                if (!level.canSeeSky(pos)) continue;
                level.addParticle(ParticleTypes.SNOWFLAKE, x, y, z, windX, -0.05, windZ);
            }
        }
    }
}
