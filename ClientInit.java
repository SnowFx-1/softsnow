package ru.npcemotedance;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = NPCEmoteDance.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientInit {
    private ClientInit() {}
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) { event.enqueueWork(DanceRegistry::loadAndRegister); }
}
