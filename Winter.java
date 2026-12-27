package com.softsnow;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

// Сохраняется вместе с миром
public class Winter extends SavedData {
    boolean winter;
    boolean fog;
    boolean thaw;
    int strength;
    private long day = -1;
    // только снег и лёд, которые поставил мод
    private final Set<Long> placed = new HashSet<>();

    static Winter get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(Winter::load, Winter::new, "softsnow");
    }

    private static Winter load(CompoundTag tag) {
        Winter data = new Winter();
        data.winter = tag.getBoolean("winter");
        data.fog = tag.getBoolean("fog");
        data.thaw = tag.getBoolean("thaw");
        data.strength = tag.getInt("strength");
        data.day = tag.getLong("day");
        for (long pos : tag.getLongArray("placed")) data.placed.add(pos);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("winter", winter);
        tag.putBoolean("fog", fog);
        tag.putBoolean("thaw", thaw);
        tag.putInt("strength", strength);
        tag.putLong("day", day);
        tag.putLongArray("placed", placed.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    void snow(int value) {
        strength = value;
        if (value > 0) thaw = false;
    }

    void winter(boolean on) {
        winter = on;
        thaw = !on;
        strength = on ? 2 : 0;
        day = -1;
        Ticker.reset();
    }

    @Mod.EventBusSubscriber(modid = "softsnow")
    public static class Ticker {
        private static final ArrayDeque<ChunkPos> chunks = new ArrayDeque<>();
        private static final Set<ChunkPos> seen = new HashSet<>();
        private static final ArrayDeque<Long> melting = new ArrayDeque<>();

        static void reset() {
            chunks.clear();
            seen.clear();
            melting.clear();
        }

        @SubscribeEvent
        public static void onStop(ServerStoppingEvent event) {
            reset();
        }

        // блок, изменённый игроком, больше не считается нашим
        @SubscribeEvent
        public static void onBreak(BlockEvent.BreakEvent event) {
            forget(event);
        }

        @SubscribeEvent
        public static void onPlace(BlockEvent.EntityPlaceEvent event) {
            forget(event);
        }

        private static void forget(BlockEvent event) {
            if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
                Winter data = get(level);
                if (data.placed.remove(event.getPos().asLong())) data.setDirty();
            }
        }

        @SubscribeEvent
        public static void onTick(TickEvent.LevelTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            if (!(event.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
            Winter data = get(level);
            long time = level.getGameTime();
            if (data.winter) {
                newDay(level, data);
                if (time % 200 == 0) level.setWeatherParameters(12000, 0, false, false);
                if (time % 20 == 0) findChunks(level);
                for (int i = 0; i < 3 && !chunks.isEmpty(); i++) cover(level, data, chunks.poll());
            }
            if (data.strength > 0 && time % 20 == 0) pile(level, data);
            if (data.thaw) thaw(level, data, time);
        }

        // каждый игровой день своя погода, не такая, как вчера
        private static void newDay(ServerLevel level, Winter data) {
            long today = level.getDayTime() / 24000;
            if (today == data.day) return;
            boolean first = data.day < 0;
            data.day = today;
            if (!first) {
                int next;
                do {
                    int roll = level.random.nextInt(100);
                    next = roll < 35 ? 0 : roll < 65 ? 1 : roll < 87 ? 2 : 3;
                } while (next == data.strength);
                data.strength = next;
                SoftSnow.sync(data);
            }
            data.setDirty();
        }

        private static void findChunks(ServerLevel level) {
            int radius = Math.min(level.getServer().getPlayerList().getViewDistance(), 10);
            for (ServerPlayer player : level.players()) {
                ChunkPos center = player.chunkPosition();
                for (int x = -radius; x <= radius; x++) {
                    for (int z = -radius; z <= radius; z++) {
                        ChunkPos chunk = new ChunkPos(center.x + x, center.z + z);
                        if (level.hasChunk(chunk.x, chunk.z) && seen.add(chunk)) chunks.add(chunk);
                    }
                }
            }
        }

        // только верхняя поверхность, поэтому внутри домов снега нет
        private static void cover(ServerLevel level, Winter data, ChunkPos chunk) {
            if (!level.hasChunk(chunk.x, chunk.z)) {
                seen.remove(chunk);
                return;
            }
            BlockState snow = Blocks.SNOW.defaultBlockState();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockPos air = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,
                            new BlockPos(chunk.getMinBlockX() + x, 0, chunk.getMinBlockZ() + z));
                    BlockPos below = air.below();
                    BlockState ground = level.getBlockState(below);
                    if (ground.is(Blocks.WATER) && ground.getValue(LiquidBlock.LEVEL) == 0) {
                        data.put(level, below, Blocks.ICE.defaultBlockState());
                    } else if (level.getBlockState(air).isAir() && snow.canSurvive(level, air)) {
                        data.put(level, air, snow);
                    }
                }
            }
        }

        private static void pile(ServerLevel level, Winter data) {
            RandomSource random = level.random;
            int[] tries = {0, 2, 6, 16};
            for (ServerPlayer player : level.players()) {
                for (int i = 0; i < tries[data.strength]; i++) {
                    BlockPos around = player.blockPosition().offset(random.nextInt(49) - 24, 0, random.nextInt(49) - 24);
                    if (!level.hasChunkAt(around)) continue;
                    BlockPos air = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, around);
                    BlockState below = level.getBlockState(air.below());
                    if (below.is(Blocks.SNOW)) {
                        int max = 2 + (int) Math.round(1.8 * Math.sin(air.getX() * 0.35) * Math.cos(air.getZ() * 0.3));
                        int layers = below.getValue(SnowLayerBlock.LAYERS);
                        // растим только свои сугробы
                        if (layers < Math.min(4, max) && data.placed.contains(air.below().asLong())) {
                            level.setBlock(air.below(), below.setValue(SnowLayerBlock.LAYERS, layers + 1), 3);
                        }
                    } else if (level.getBlockState(air).isAir() && Blocks.SNOW.defaultBlockState().canSurvive(level, air)) {
                        data.put(level, air, Blocks.SNOW.defaultBlockState());
                    }
                }
            }
        }

        private static void thaw(ServerLevel level, Winter data, long time) {
            if (melting.isEmpty()) {
                if (data.placed.isEmpty() || time % 100 != 0) return;
                melting.addAll(data.placed);
            }
            for (int i = 0; i < 300 && !melting.isEmpty(); i++) {
                long key = melting.poll();
                BlockPos pos = BlockPos.of(key);
                if (!level.hasChunkAt(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.SNOW)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                else if (state.is(Blocks.ICE)) level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
                data.placed.remove(key);
                data.setDirty();
            }
        }
    }

    private void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 3);
        placed.add(pos.asLong());
        setDirty();
    }
}
