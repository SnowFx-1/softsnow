package ru.npcemotedance;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(NPCEmoteDance.MODID)
public final class NPCEmoteDance {
    public static final String MODID = "npcemotedance";
    public static java.nio.file.Path skinDirectory() {
        java.nio.file.Path path = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("npcemotedance").resolve("skins");
        try { java.nio.file.Files.createDirectories(path); } catch (java.io.IOException ignored) { }
        return path;
    }
    public NPCEmoteDance() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        bus.addListener(this::commonSetup);
    }
    private void commonSetup(final net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent event) {
        event.enqueueWork(DanceNetwork::register);
    }
}
