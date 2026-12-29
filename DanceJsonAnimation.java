package ru.npcemotedance;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import noppes.npcs.client.model.animation.AnimationBase;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Entity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Basic keyframe adapter for the rotation channels in SPEmotes JSON files. */
public final class DanceJsonAnimation implements AnimationBase {
    private final List<Frame> frames;
    private final boolean loop;
    private final int endTick;
    private DanceJsonAnimation(List<Frame> frames, boolean loop, int endTick) {
        this.frames = frames; this.loop = loop; this.endTick = Math.max(1, endTick);
    }
    public static DanceJsonAnimation from(JsonObject emote) {
        List<Frame> frames = new ArrayList<>();
        JsonArray moves = emote.has("moves") && emote.get("moves").isJsonArray() ? emote.getAsJsonArray("moves") : new JsonArray();
        for (JsonElement element : moves) {
            if (!element.isJsonObject()) continue;
            JsonObject move = element.getAsJsonObject();
            int tick = move.has("tick") ? move.get("tick").getAsInt() : 0;
            frames.add(new Frame(tick, pose(move, "head"), pose(move, "torso"), pose(move, "leftArm"), pose(move, "rightArm"), pose(move, "leftLeg"), pose(move, "rightLeg")));
        }
        if (frames.isEmpty()) frames.add(new Frame(0, Pose.ZERO, Pose.ZERO, Pose.ZERO, Pose.ZERO, Pose.ZERO, Pose.ZERO));
        frames.sort(Comparator.comparingInt(Frame::tick));
        boolean loop = emote.has("isLoop") && emote.get("isLoop").getAsString().equalsIgnoreCase("true");
        int end = emote.has("endTick") ? emote.get("endTick").getAsInt() : frames.get(frames.size()-1).tick();
        return new DanceJsonAnimation(frames, loop, end);
    }
    private static Pose pose(JsonObject move, String key) {
        if (!move.has(key) || !move.get(key).isJsonObject()) return Pose.ZERO;
        JsonObject p = move.getAsJsonObject(key);
        return new Pose(value(p,"pitch"), value(p,"yaw"), value(p,"roll"));
    }
    private static float value(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsFloat() : 0f; }
    @Override public void animatePre(float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch, Entity entity, HumanoidModel model, int animationStart) { }
    @Override public void animatePost(float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch, Entity entity, HumanoidModel model, int animationStart) { apply(entity, model, animationStart); }
    private void apply(Entity entity, HumanoidModel model, int animationStart) {
        int tick = Math.max(0, entity.tickCount - animationStart);
        if (loop) tick %= endTick;
        Frame a = frames.get(0), b = frames.get(frames.size()-1);
        for (int i=0;i<frames.size();i++) {
            if (frames.get(i).tick() <= tick) a = frames.get(i);
            if (frames.get(i).tick() >= tick) { b = frames.get(i); break; }
        }
        float t = b.tick() == a.tick() ? 0f : Math.max(0f, Math.min(1f, (tick-a.tick())/(float)(b.tick()-a.tick())));
        model.head.xRot = lerp(a.head.pitch,b.head.pitch,t); model.head.yRot = lerp(a.head.yaw,b.head.yaw,t); model.head.zRot = lerp(a.head.roll,b.head.roll,t);
        model.body.xRot = lerp(a.body.pitch,b.body.pitch,t); model.body.yRot = lerp(a.body.yaw,b.body.yaw,t); model.body.zRot = lerp(a.body.roll,b.body.roll,t);
        set(model.leftArm, a.leftArm, b.leftArm, t); set(model.rightArm, a.rightArm, b.rightArm, t);
        set(model.leftLeg, a.leftLeg, b.leftLeg, t); set(model.rightLeg, a.rightLeg, b.rightLeg, t);
    }
    private static void set(ModelPart part, Pose a, Pose b, float t) { part.xRot=lerp(a.pitch,b.pitch,t); part.yRot=lerp(a.yaw,b.yaw,t); part.zRot=lerp(a.roll,b.roll,t); }
    private static float lerp(float a,float b,float t) { return a+(b-a)*t; }
    private record Pose(float pitch,float yaw,float roll) { static final Pose ZERO = new Pose(0,0,0); }
    private record Frame(int tick, Pose head, Pose body, Pose leftArm, Pose rightArm, Pose leftLeg, Pose rightLeg) {}
}
