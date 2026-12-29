package ru.npcemotedance;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import noppes.npcs.client.model.animation.AnimationHandler;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Registers custom dance IDs with CustomNPCs' existing animation hook. */
public final class DanceRegistry {
    public static final int FIRST_CUSTOM_ID = 2000;
    private static final List<DanceInfo> DANCES = new ArrayList<>();
    private DanceRegistry() {}

    public static void loadAndRegister() {
        DANCES.clear();
        try (InputStream archive = DanceRegistry.class.getResourceAsStream("/assets/npcemotedance/dances/spemotes-json.zip")) {
            if (archive == null) return;
            try (ZipInputStream zip = new ZipInputStream(archive, StandardCharsets.UTF_8)) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory() || !entry.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) continue;
                    try {
                        JsonObject root = JsonParser.parseReader(new InputStreamReader(zip, StandardCharsets.UTF_8)).getAsJsonObject();
                        JsonObject emote = root.has("emote") && root.get("emote").isJsonObject() ? root.getAsJsonObject("emote") : new JsonObject();
                        String name = root.has("name") ? root.get("name").getAsString() : entry.getName().replaceFirst("(?i)\\.json$", "");
                        DanceJsonAnimation animation = DanceJsonAnimation.from(emote);
                        int id = FIRST_CUSTOM_ID + DANCES.size();
                        AnimationHandler.addAnimation(id, animation);
                        DANCES.add(new DanceInfo(id, name, entry.getName(), ""));
                    } catch (Exception ignored) { }
                }
            }
        } catch (Exception ignored) { }
    }
    public static List<DanceInfo> all() { return Collections.unmodifiableList(DANCES); }
    public static DanceInfo byId(int id) { return DANCES.stream().filter(d -> d.id() == id).findFirst().orElse(null); }
    public record DanceInfo(int id, String name, String file, String preview) {}
}
