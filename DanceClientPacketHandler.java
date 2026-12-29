package ru.npcemotedance;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import noppes.npcs.entity.EntityNPCInterface;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

public final class DanceClientPacketHandler {
    private static final java.util.Map<String, ResourceLocation> SKINS = new java.util.HashMap<>();
    private DanceClientPacketHandler() {}
    public static void apply(int[] ids, int animationId, boolean stop) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        for (int id : ids) {
            Entity e = level.getEntity(id);
            if (e instanceof EntityNPCInterface npc) {
                npc.setCurrentAnimation(stop ? 0 : animationId);
                npc.animationStart = npc.tickCount;
            }
        }
    }
    public static void applySkin(int[] ids, String fileName, byte[] bytes) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || bytes == null || bytes.length == 0 || bytes.length > 2_000_000) return;
        NativeImage image = null;
        try {
            image = NativeImage.read(new ByteArrayInputStream(bytes));
            if (image.getWidth() != 64 || image.getHeight() != 64) { image.close(); return; }
            String key = fileName + "-" + Integer.toUnsignedString(java.util.Arrays.hashCode(bytes), 16);
            ResourceLocation texture = SKINS.get(key);
            if (texture == null) {
                texture = new ResourceLocation(NPCEmoteDance.MODID, "npc_skin_" + Integer.toUnsignedString(key.hashCode(), 16));
                mc.getTextureManager().register(texture, new DynamicTexture(image));
                SKINS.put(key, texture);
                image = null; // DynamicTexture now owns the image.
            }
            for (int id : ids) {
                Entity entity = mc.level.getEntity(id);
                if (entity instanceof EntityNPCInterface npc) npc.textureLocation = texture;
            }
        } catch (IOException | RuntimeException ignored) {
            if (image != null) image.close();
        } finally {
            if (image != null) image.close();
        }
    }
}
