package ru.npcemotedance;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import noppes.npcs.entity.EntityNPCInterface;
import java.util.ArrayList;
import java.util.List;

public final class DanceScreen extends Screen {
    private final List<Integer> selectedNpcIds = new ArrayList<>();
    private int danceIndex;
    private List<DanceRegistry.DanceInfo> dances = List.of();
    private List<EntityNPCInterface> nearby = List.of();
    private int page;
    private List<String> skinFiles = List.of();
    private int skinIndex;
    private static final int NPCS_PER_PAGE = 6;
    public DanceScreen() { super(Component.literal("Танцы NPC")); }

    @Override protected void init() {
        dances = DanceRegistry.all();
        try (var files = java.nio.file.Files.list(NPCEmoteDance.skinDirectory())) {
            skinFiles = files.filter(java.nio.file.Files::isRegularFile).map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".png")).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (java.io.IOException ignored) { skinFiles = List.of(); }
        List<EntityNPCInterface> found = new ArrayList<>();
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) {
            for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
                if (entity instanceof EntityNPCInterface npc && Minecraft.getInstance().player.distanceToSqr(npc) <= 48*48) found.add(npc);
            }
        }
        nearby = List.copyOf(found);
        int left = width / 2 - 190, top = height / 2 - 105;
        for (int i=0; i<NPCS_PER_PAGE; i++) {
            int idx = page * NPCS_PER_PAGE + i;
            if (idx >= nearby.size()) break;
            EntityNPCInterface npc = nearby.get(idx);
            boolean chosen = selectedNpcIds.contains(npc.getId());
            addRenderableWidget(Button.builder(Component.literal((chosen ? "[✓] " : "[ ] ") + npc.getName().getString()), b -> {
                if (!selectedNpcIds.remove(Integer.valueOf(npc.getId()))) selectedNpcIds.add(npc.getId());
                rebuildWidgets();
            }).bounds(left, top + i*25, 180, 22).build());
        }
        addRenderableWidget(Button.builder(Component.literal("‹ NPC"), b -> { page = Math.max(0,page-1); rebuildWidgets(); }).bounds(left, top+160, 85, 20).build());
        addRenderableWidget(Button.builder(Component.literal("NPC ›"), b -> { if ((page+1)*NPCS_PER_PAGE < nearby.size()) page++; rebuildWidgets(); }).bounds(left+95, top+160, 85, 20).build());
        addRenderableWidget(Button.builder(Component.literal("‹ Танец"), b -> { if (!dances.isEmpty()) danceIndex = (danceIndex-1+dances.size())%dances.size(); rebuildWidgets(); }).bounds(left+205, top+5, 85, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Танец ›"), b -> { if (!dances.isEmpty()) danceIndex = (danceIndex+1)%dances.size(); rebuildWidgets(); }).bounds(left+300, top+5, 85, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Включить"), b -> send(false)).bounds(left+205, top+45, 180, 24).build());
        addRenderableWidget(Button.builder(Component.literal("Выключить"), b -> send(true)).bounds(left+205, top+75, 180, 24).build());
        addRenderableWidget(Button.builder(Component.literal("‹ Скин"), b -> { if (!skinFiles.isEmpty()) skinIndex = (skinIndex-1+skinFiles.size())%skinFiles.size(); rebuildWidgets(); }).bounds(left+205, top+105, 85, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Скин ›"), b -> { if (!skinFiles.isEmpty()) skinIndex = (skinIndex+1)%skinFiles.size(); rebuildWidgets(); }).bounds(left+300, top+105, 85, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Применить PNG к выбранным NPC"), b -> applySkin()).bounds(left+205, top+132, 180, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Закрыть"), b -> onClose()).bounds(left+205, top+160, 180, 20).build());
    }
    private void applySkin() {
        if (selectedNpcIds.isEmpty() || skinFiles.isEmpty()) return;
        DanceNetwork.CHANNEL.sendToServer(new SkinNetwork.SkinRequest(selectedNpcIds.stream().mapToInt(Integer::intValue).toArray(), skinFiles.get(Math.max(0, Math.min(skinIndex, skinFiles.size()-1)))));
    }
    private void send(boolean stop) {
        if (selectedNpcIds.isEmpty()) return;
        if (!stop && dances.isEmpty()) return;
        int id = stop ? 0 : dances.get(Math.max(0, Math.min(danceIndex,dances.size()-1))).id();
        DanceNetwork.CHANNEL.sendToServer(new DanceNetwork.DanceRequest(selectedNpcIds.stream().mapToInt(Integer::intValue).toArray(), id, stop));
    }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g); super.render(g,mouseX,mouseY,partialTick);
        int left = width/2-190, top=height/2-105;
        g.drawCenteredString(font, title, width/2, top-20, 0xFFFFFF);
        g.drawString(font, "Выбери NPC слева (можно несколько):", left, top-12, 0xD0D0D0);
        g.drawString(font, "Текущий танец:", left+205, top+35, 0xD0D0D0);
        String name = dances.isEmpty() ? "Анимации не загружены" : dances.get(Math.max(0,Math.min(danceIndex,dances.size()-1))).name();
        g.drawWordWrap(font, Component.literal(name), left+205, top+55, 180, 0xFFFFFF);
        String skin = skinFiles.isEmpty() ? "Нет PNG — положи их в config/npcemotedance/skins" : skinFiles.get(Math.max(0,Math.min(skinIndex,skinFiles.size()-1)));
        g.drawWordWrap(font, Component.literal("Скин: " + skin), left+205, top+95, 180, 0xFFFFFF);
        g.drawString(font, "Выбрано NPC: " + selectedNpcIds.size(), left, top+185, 0xFFFFFF);
    }
    @Override public boolean isPauseScreen() { return false; }
}
