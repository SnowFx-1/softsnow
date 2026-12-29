package ru.npcemotedance;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = NPCEmoteDance.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientHooks {
    private ClientHooks() {}
    @SubscribeEvent public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        while (KeyRegistration.OPEN.consumeClick()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null) mc.setScreen(new DanceScreen());
        }
    }
}
