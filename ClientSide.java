package com.softsnow;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

public class ClientSide {
    private static boolean winter, fog;
    private static int strength;
    private static final KeyMapping MENU_KEY =
            new KeyMapping("Меню снега", GLFW.GLFW_KEY_V, "Soft Snow");

    static void accept(SoftSnow.State state) {
        winter = state.winter();
        strength = state.strength();
        fog = state.fog();
    }

    static void openWinterMenu() {
        Minecraft.getInstance().setScreen(new Menu(true));
    }

    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT)
    public static class Events {
        private static final int[] AMOUNT = {0, 500, 1200, 2500}; // меньше - выше FPS
        private static final double[] WIND = {0, 0.04, 0.12, 0.5};
        private static final List<Particle> flakes = new ArrayList<>();
        private static final List<Float> sizes = new ArrayList<>();
        private static ClientLevel lastLevel;
        private static boolean clouds;

        @SubscribeEvent
        public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            winter = false;
            fog = false;
            strength = 0;
        }

        @SubscribeEvent
        public static void onFog(ViewportEvent.RenderFog event) {
            if (!fog || strength == 0 || event.getType() != FogType.NONE) return;
            if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
            float[] far = {0, 96, 64, 32};
            event.setNearPlaneDistance(2);
            event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), far[strength]));
            event.setCanceled(true);
        }

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            if (level == null || mc.player == null || mc.isPaused()) return;
            while (MENU_KEY.consumeClick()) {
                if (mc.screen == null) mc.setScreen(new Menu(false));
            }
            if (level != lastLevel) {
                flakes.clear();
                sizes.clear();
                lastLevel = level;
            }
            boolean snowing = strength > 0 && level.dimension() == Level.OVERWORLD;
            if (snowing) {
                level.setRainLevel(1.0F);
                level.setThunderLevel(0.5F);
                clouds = true;
            } else if (clouds) {
                level.setRainLevel(0);
                level.setThunderLevel(0);
                clouds = false;
            }
            follow(mc, level, snowing);
        }

        // снег всегда вокруг игрока: ушедшие далеко снежинки переносятся на другую сторону
        private static void follow(Minecraft mc, ClientLevel level, boolean snowing) {
            Vec3 eye = mc.player.getEyePosition();
            for (int i = flakes.size() - 1; i >= 0; i--) {
                Particle flake = flakes.get(i);
                Vec3 p = flake.getBoundingBox().getCenter();
                double dx = p.x - eye.x, dz = p.z - eye.z;
                boolean far = Math.abs(dx) > 16 || Math.abs(dz) > 16 || Math.abs(p.y - eye.y) > 24;
                if (!flake.isAlive() || far || !snowing) {
                    flake.remove();
                    flakes.remove(i);
                    sizes.remove(i);
                    if (far && snowing && Math.abs(p.y - eye.y) <= 24) {
                        spawn(mc, level, eye.x + wrap(dx), p.y, eye.z + wrap(dz));
                    }
                    continue;
                }
                float target = (float) (0.7 * Math.max(0.25, Math.min(1.0, p.distanceTo(eye) / 3)));
                flake.scale(target / sizes.get(i));
                sizes.set(i, target);
            }
            if (!snowing) return;
            RandomSource random = level.random;
            boolean fill = flakes.size() < AMOUNT[strength] / 3;
            int missing = Math.min(AMOUNT[strength] - flakes.size(), fill ? 100 : 10);
            for (int i = 0; i < missing; i++) {
                double y = eye.y + (fill ? random.nextDouble() * 18 - 2 : 12 + random.nextDouble() * 6);
                spawn(mc, level, eye.x + random.nextDouble() * 32 - 16, y,
                        eye.z + random.nextDouble() * 32 - 16);
            }
        }

        private static double wrap(double d) {
            return ((d + 16) % 32 + 32) % 32 - 16;
        }

        private static void spawn(Minecraft mc, ClientLevel level, double x, double y, double z) {
            if (!level.canSeeSky(BlockPos.containing(x, y, z))) return;
            Particle flake = mc.particleEngine.createParticle(ParticleTypes.SNOWFLAKE,
                    x, y, z, WIND[strength], -0.08, 0);
            if (flake == null) return;
            flake.setLifetime(320);
            flake.scale(0.7F);
            flakes.add(flake);
            sizes.add(0.7F);
        }
    }

    @Mod.EventBusSubscriber(modid = "softsnow", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Setup {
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
                    return winter || strength > 0;
                }

                @Override
                public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
                    return winter || strength > 0;
                }
            });
        }
    }

    // Кнопка Майнкрафта, у включённой белая рамка
    private static class Flat extends AbstractButton {
        private final Runnable action;
        private final BooleanSupplier selected;

        Flat(int x, int y, int w, String text, BooleanSupplier selected, Runnable action) {
            super(x, y, w, 20, Component.literal(text));
            this.selected = selected;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            if (selected.getAsBoolean()) g.renderOutline(getX(), getY(), width, height, 0xFFFFFFFF);
        }

        @Override
        public void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private static class Menu extends Screen {
        private static final int WIDTH = 280;
        private final boolean globe;

        Menu(boolean globe) {
            super(Component.literal("Soft Snow"));
            this.globe = globe;
        }

        private int tall() { return globe ? 114 : 184; }
        private int left() { return (width - WIDTH) / 2; }
        private int top() { return Math.max(2, (height - tall()) / 2); }

        @Override
        protected void init() {
            if (globe) {
                // вкладка
                addRenderableWidget(new Flat(left() + 8, top() + 22, 87, "Зима", () -> true, () -> {}));
                button(8, 62, 131, "Включить зиму", () -> winter, "winter on");
                button(141, 62, 131, "Выключить зиму", () -> !winter, "winter off");
                close(8, 88, 264);
                return;
            }
            button(8, 22, 64, "Утро", () -> false, "time morning");
            button(74, 22, 64, "Полдень", () -> false, "time noon");
            button(140, 22, 64, "Вечер", () -> false, "time evening");
            button(206, 22, 66, "Ночь", () -> false, "time night");
            button(8, 58, 131, "Ясно", () -> strength == 0, "off");
            button(141, 58, 131, "Снегопад", () -> strength > 0, "on");
            button(8, 80, 131, "Туман включить", () -> fog, "fog on");
            button(141, 80, 131, "Туман убрать", () -> !fog, "fog off");
            button(8, 116, 87, "Слабый", () -> strength == 1, "light");
            button(97, 116, 86, "Обычный", () -> strength == 2, "on");
            button(185, 116, 87, "Буран", () -> strength == 3, "storm");
            button(8, 156, 87, "\u00a7aРастопить", () -> false, "melt");
            button(97, 156, 86, "\u00a7cСнег выкл", () -> false, "off");
            close(185, 156, 87);
        }

        private void close(int x, int y, int w) {
            addRenderableWidget(new Flat(left() + x, top() + y, w, "Закрыть (Esc)", () -> false, this::onClose));
        }

        private void button(int x, int y, int w, String text, BooleanSupplier selected, String command) {
            addRenderableWidget(new Flat(left() + x, top() + y, w, text, selected, () -> {
                if (minecraft.player != null) minecraft.player.connection.sendCommand("softsnow " + command);
            }));
        }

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
            g.fill(x, y, x + WIDTH, y + tall(), 0xE0181C24);
            g.fill(x, y, x + WIDTH, y + 1, 0xFFC8A860);
            g.renderItem(new ItemStack(SoftSnow.GLOBE.get()), x + 8, y + 3);
            g.drawString(font, globe ? "SoftSnow - Времена года" : "Soft Snow \u00b7 Меню", x + 28, y + 8, 0xFFFFFF);
            if (globe) {
                g.drawCenteredString(font, winter ? "Сейчас: зима включена" : "Сейчас: зима выключена",
                        width / 2, y + 49, winter ? 0x80FF80 : 0xFF8080);
            } else {
                if (minecraft.level != null) {
                    long t = minecraft.level.getDayTime();
                    String clock = String.format("День %d   %02d:%02d",
                            t / 24000 + 1, (t / 1000 + 6) % 24, (t % 1000) * 60 / 1000);
                    g.drawString(font, clock, x + WIDTH - 8 - font.width(clock), y + 8, 0xFFE0A0);
                }
                header(g, y + 47, Items.SNOW_BLOCK, "Погода");
                header(g, y + 105, Items.SNOWBALL, "Интенсивность снегопада");
                header(g, y + 143, Items.SNOW, "Управление снегом");
            }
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
}
