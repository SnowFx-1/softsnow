package com.softsnow;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod("softsnow")
public class SoftSnow {
    private static final int FLAKES_PER_TICK = 8;   // меньше - выше FPS
    private static final int SNOW_EVERY_TICKS = 20; // больше - снег ложится медленнее
    private static volatile boolean enabled = false;

    // Команда и накопление снега (одиночный мир или хост по LAN)
    @Mod.EventBusSubscriber(modid = "softsnow")
    public static class World {
        @SubscribeEvent
        public static void onCommands(RegisterCommandsEvent event) {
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
        public static void onStop(ServerStoppingEvent event) {
            enabled = false;
        }

        @SubscribeEvent
        public static void onTick(TickEvent.LevelTickEvent event) {
            if (!enabled || event.phase != TickEvent.Phase.END) return;
            if (!(event.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
            if (level.getGameTime() % SNOW_EVERY_TICKS != 0) return;
            RandomSource random = level.random;
            BlockState snow = Blocks.SNOW.defaultBlockState();
            for (ServerPlayer player : level.players()) {
                for (int i = 0; i < 3; i++) {
                    BlockPos around = player.blockPosition().offset(random.nextInt(49) - 24, 0, random.nextInt(49) - 24);
                    if (!level.hasChunkAt(around)) continue;
                    BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, around);
                    if (level.getBlockState(top).isAir() && snow.canSurvive(level, top)) {
                        level.setBlockAndUpdate(top, snow);
                    }
                }
            }
        }
    }

    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT)
    public static class Flakes {
        private static boolean wasEnabled = false;

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            if (level == null || mc.player == null || mc.isPaused()) return;

            if (!enabled) {
                if (wasEnabled) {
                    level.setRainLevel(0);
                    level.setThunderLevel(0);
                    wasEnabled = false;
                }
                return;
            }
            wasEnabled = true;
            level.setRainLevel(1.0F);    // тучи
            level.setThunderLevel(0.5F); // насколько тёмные

            RandomSource random = level.random;
            double wind = 0.05 + 0.04 * Math.sin(level.getGameTime() / 90.0);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < FLAKES_PER_TICK; i++) {
                double x = mc.player.getX() + random.nextDouble() * 32 - 16;
                double y = mc.player.getY() + 10 + random.nextDouble() * 8;
                double z = mc.player.getZ() + random.nextDouble() * 32 - 16;
                pos.set(x, y, z);
                if (!level.canSeeSky(pos)) continue;
                Particle flake = mc.particleEngine.createParticle(ParticleTypes.SNOWFLAKE, x, y, z, wind, -0.08, 0);
                if (flake != null) {
                    flake.setLifetime(220); // чтобы долетала до земли
                    flake.scale(0.8F);
                }
            }
        }
    }

    // Отключает обычный дождь, пока идёт наш снег
    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Sky {
        @SubscribeEvent
        public static void onEffects(RegisterDimensionSpecialEffectsEvent event) {
            event.register(new ResourceLocation("overworld"), new DimensionSpecialEffects.OverworldEffects() {
                @Override
                public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick,
                        LightTexture light, double x, double y, double z) {
                    return enabled;
                }

                @Override
                public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
                    return enabled;
                }
            });
        }
    }
}
