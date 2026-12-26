package com.softsnow;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.commands.CommandSourceStack;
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
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

@Mod("softsnow")
public class SoftSnow {
    // сила: 0 выкл, 1 слабый, 2 обычный, 3 буран
    private static final int[] FLAKES = {0, 3, 8, 20};        // меньше - выше FPS
    private static final int[] SNOW_TRIES = {0, 2, 6, 16};    // скорость накопления
    private static final double[] WIND = {0, 0.04, 0.12, 0.5};
    private static final float[] FOG_DISTANCE = {0, 96, 64, 32};
    private static volatile int strength = 0;
    private static volatile boolean melting = false;
    private static volatile boolean fog = false;

    private static int say(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    // Команда и накопление снега (одиночный мир или хост по LAN)
    @Mod.EventBusSubscriber(modid = "softsnow")
    public static class World {
        @SubscribeEvent
        public static void onCommands(RegisterCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("softsnow")
                .then(Commands.literal("light").executes(c -> snow(c.getSource(), 1, "Лёгкий снег")))
                .then(Commands.literal("on").executes(c -> snow(c.getSource(), 2, "Снег включён")))
                .then(Commands.literal("storm").executes(c -> snow(c.getSource(), 3, "Буран!")))
                .then(Commands.literal("off").executes(c -> snow(c.getSource(), 0, "Снег выключен")))
                .then(Commands.literal("melt").executes(c -> {
                    strength = 0;
                    melting = true;
                    return say(c.getSource(), "Снег тает");
                }))
                .then(Commands.literal("fog")
                    .then(Commands.literal("on").executes(c -> {
                        fog = true;
                        return say(c.getSource(), "Туман включён");
                    }))
                    .then(Commands.literal("off").executes(c -> {
                        fog = false;
                        return say(c.getSource(), "Туман выключен");
                    }))));
        }

        private static int snow(CommandSourceStack source, int value, String text) {
            strength = value;
            melting = false;
            return say(source, text);
        }

        @SubscribeEvent
        public static void onStop(ServerStoppingEvent event) {
            strength = 0;
            melting = false;
            fog = false;
        }

        @SubscribeEvent
        public static void onTick(TickEvent.LevelTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            if (!(event.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
            int tries;
            if (melting) {
                if (level.getGameTime() % 2 != 0) return;
                tries = 4;
            } else {
                if (strength == 0 || level.getGameTime() % 20 != 0) return;
                tries = SNOW_TRIES[strength];
            }
            RandomSource random = level.random;
            for (ServerPlayer player : level.players()) {
                for (int i = 0; i < tries; i++) {
                    BlockPos around = player.blockPosition().offset(random.nextInt(49) - 24, 0, random.nextInt(49) - 24);
                    if (!level.hasChunkAt(around)) continue;
                    BlockPos air = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, around);
                    if (melting) melt(level, air.below());
                    else pile(level, air);
                }
            }
        }

        private static void pile(ServerLevel level, BlockPos air) {
            BlockState below = level.getBlockState(air.below());
            if (below.is(Blocks.SNOW)) {
                // неровные сугробы высотой от 1 до 4 слоёв
                int max = 2 + (int) Math.round(1.8 * Math.sin(air.getX() * 0.35) * Math.cos(air.getZ() * 0.3));
                max = Math.max(1, Math.min(4, max));
                int layers = below.getValue(SnowLayerBlock.LAYERS);
                if (layers < max) {
                    level.setBlockAndUpdate(air.below(), below.setValue(SnowLayerBlock.LAYERS, layers + 1));
                }
            } else if (level.getBlockState(air).isAir() && Blocks.SNOW.defaultBlockState().canSurvive(level, air)) {
                level.setBlockAndUpdate(air, Blocks.SNOW.defaultBlockState());
            }
        }

        private static void melt(ServerLevel level, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.SNOW)) return;
            int layers = state.getValue(SnowLayerBlock.LAYERS);
            level.setBlockAndUpdate(pos, layers > 1
                    ? state.setValue(SnowLayerBlock.LAYERS, layers - 1)
                    : Blocks.AIR.defaultBlockState());
        }
    }

    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT)
    public static class Flakes {
        private static boolean wasEnabled = false;
        private static final List<Particle> flakes = new ArrayList<>();
        private static final List<Float> sizes = new ArrayList<>();

        // размер на экране не растёт: чем ближе снежинка, тем меньше она делается
        private static void resize(Vec3 eye) {
            for (int i = flakes.size() - 1; i >= 0; i--) {
                Particle flake = flakes.get(i);
                if (!flake.isAlive()) {
                    flakes.remove(i);
                    sizes.remove(i);
                    continue;
                }
                double distance = flake.getBoundingBox().getCenter().distanceTo(eye);
                float target = (float) Math.max(0.05, Math.min(0.8, distance / 20));
                flake.scale(target / sizes.get(i));
                sizes.set(i, target);
            }
        }

        @SubscribeEvent
        public static void onFog(ViewportEvent.RenderFog event) {
            int s = strength;
            if (!fog || s == 0 || event.getType() != FogType.NONE) return;
            if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
            event.setNearPlaneDistance(2);
            event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), FOG_DISTANCE[s]));
            event.setCanceled(true);
        }

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            if (level == null || mc.player == null || mc.isPaused()) return;

            resize(mc.player.getEyePosition());
            int s = strength;
            if (s == 0) {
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
            double wind = WIND[s] * (1 + 0.5 * Math.sin(level.getGameTime() / 90.0));
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < FLAKES[s]; i++) {
                double x = mc.player.getX() + random.nextDouble() * 32 - 16 - wind * 15;
                double y = mc.player.getY() + 14 + random.nextDouble() * 8;
                double z = mc.player.getZ() + random.nextDouble() * 32 - 16;
                pos.set(x, y, z);
                if (!level.canSeeSky(pos)) continue;
                Particle flake = mc.particleEngine.createParticle(ParticleTypes.SNOWFLAKE, x, y, z, wind, -0.08, 0);
                if (flake != null) {
                    flake.setLifetime(320); // чтобы долетала до земли
                    flake.scale(0.8F);
                    flakes.add(flake);
                    sizes.add(0.8F);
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
                    return strength > 0;
                }

                @Override
                public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
                    return strength > 0;
                }
            });
        }
    }
}
