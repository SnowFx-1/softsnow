package ru.npcemotedance;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.api.distmarker.Dist;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = NPCEmoteDance.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class KeyRegistration {
    public static final KeyMapping OPEN = new KeyMapping("key.npcemotedance.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, "key.categories.npcemotedance");
    private KeyRegistration() {}
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) { event.register(OPEN); }
}
