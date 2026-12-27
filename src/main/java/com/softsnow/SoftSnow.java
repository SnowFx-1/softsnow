package com.softsnow;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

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

        // снежинки не исчезают: ближе 3 блоков лишь уменьшаются, чтобы не закрывать экран
        private static void cleanup(Vec3 eye) {
            for (int i = flakes.size() - 1; i >= 0; i--) {
                Particle flake = flakes.get(i);
                if (!flake.isAlive()) {
                    flakes.remove(i);
                    sizes.remove(i);
                    continue;
                }
                double distance = flake.getBoundingBox().getCenter().distanceTo(eye);
                float target = (float) (0.7 * Math.max(0.25, Math.min(1.0, distance / 3)));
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

            cleanup(mc.player.getEyePosition());
            while (MENU_KEY.consumeClick()) {
                if (mc.screen == null) mc.setScreen(new Menu());
            }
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
                    flake.scale(0.7F);
                    flakes.add(flake);
                    sizes.add(0.7F);
                }
            }
        }
    }

    private static final KeyMapping MENU_KEY =
            new KeyMapping("Меню снега", GLFW.GLFW_KEY_V, "Soft Snow");

    // Кнопка Майнкрафта с белой рамкой у включённой
    private static class Flat extends AbstractButton {
        private final Runnable action;
        private final BooleanSupplier selected;

        Flat(int x, int y, int w, int h, String text, BooleanSupplier selected, Runnable action) {
            super(x, y, w, h, Component.literal(text));
            this.selected = selected;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick); // обычная кнопка Майнкрафта
            if (selected.getAsBoolean()) { // белая рамка, как при наведении
                g.renderOutline(getX(), getY(), width, height, 0xFFFFFFFF);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    // Панель поверх игры: разделы, по две кнопки в ряд
    private static class Menu extends Screen {
        private static final int WIDTH = 280, HEIGHT = 184;
        private static int time = -1;

        Menu() {
            super(Component.literal("Soft Snow"));
        }

        private int left() { return (width - WIDTH) / 2; }
        private int top() { return Math.max(2, (height - HEIGHT) / 2); }

        @Override
        protected void init() {
            clock(0, "Утро", 1000);
            clock(1, "Полдень", 6000);
            clock(2, "Вечер", 12500);
            clock(3, "Ночь", 18000);

            button(8, 58, 131, "Ясно", () -> strength == 0 && !melting, "softsnow off");
            button(141, 58, 131, "Снегопад", () -> strength > 0, "softsnow on");
            button(8, 80, 131, "Туман включить", () -> fog, "softsnow fog on");
            button(141, 80, 131, "Туман убрать", () -> !fog, "softsnow fog off");

            button(8, 116, 87, "Слабый", () -> strength == 1, "softsnow light");
            button(97, 116, 86, "Обычный", () -> strength == 2, "softsnow on");
            button(185, 116, 87, "Буран", () -> strength == 3, "softsnow storm");

            button(8, 156, 87, "\u00a7aРастопить", () -> melting, "softsnow melt");
            button(97, 156, 86, "\u00a7cСнег выкл", () -> false, "softsnow off");
            addRenderableWidget(new Flat(left() + 185, top() + 156, 87, 20, "Закрыть (Esc)",
                    () -> false, this::onClose));
        }

        private void button(int x, int y, int w, String text, BooleanSupplier selected, String command) {
            addRenderableWidget(new Flat(left() + x, top() + y, w, 20, text, selected, () -> {
                if (minecraft.player != null) minecraft.player.connection.sendCommand(command);
            }));
        }

        // время меняется без читов (одиночный мир или хост)
        private void clock(int place, String text, int ticks) {
            addRenderableWidget(new Flat(left() + 8 + place * 66, top() + 22, 64, 20, text,
                    () -> time == ticks, () -> {
                MinecraftServer server = minecraft.getSingleplayerServer();
                if (server == null) return;
                time = ticks;
                server.execute(() -> server.overworld().setDayTime(ticks));
            }));
        }

        // заголовок раздела: значок, текст и линии по бокам
        private void header(GuiGraphics g, int y, Item icon, String text) {
            int w = font.width(text) + 20;
            int x = left() + (WIDTH - w) / 2;
            g.renderItem(new ItemStack(icon), x, y - 4);
            g.drawString(font, text, x + 20, y, 0xFFE0A0);
            g.fill(left() + 8, y + 3, x - 6, y + 4, 0x80FFFFFF);
            g.fill(x + w + 6, y + 3, left() + WIDTH - 8, y + 4, 0x80FFFFFF);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = left(), y = top();
            g.fill(x, y, x + WIDTH, y + HEIGHT, 0xE0181C24);
            g.fill(x, y, x + WIDTH, y + 1, 0xFFC8A860);
            g.renderItem(new ItemStack(Items.SNOWBALL), x + 8, y + 3);
            g.drawString(font, "Soft Snow \u00b7 Меню", x + 28, y + 8, 0xFFFFFF);
            if (minecraft.level != null) {
                long t = minecraft.level.getDayTime();
                String clock = String.format("День %d   %02d:%02d",
                        t / 24000 + 1, (t / 1000 + 6) % 24, (t % 1000) * 60 / 1000);
                int cx = x + WIDTH - 8 - font.width(clock);
                g.drawString(font, clock, cx, y + 8, 0xFFE0A0);
                g.renderItem(new ItemStack(Items.CLOCK), cx - 20, y + 3);
            }
            header(g, y + 47, Items.SNOW_BLOCK, "Погода");
            header(g, y + 105, Items.SNOWBALL, "Интенсивность снегопада");
            header(g, y + 143, Items.SNOW, "Управление снегом");
            super.render(g, mouseX, mouseY, partialTick);
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (MENU_KEY.matches(key, scanCode)) {
                onClose();
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    // Отключает обычный дождь, пока идёт наш снег
    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Sky {
        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            event.register(MENU_KEY);
        }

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
