package dev.cybersans.brainmeth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Fucking Sun (legendary bounty reward, tagged torch). Vanilla light
 * cannot go above 15 or reach past 15 blocks, so once placed it fills the
 * air within 3 chunks (48 blocks) with invisible light blocks every 4 blocks
 * (nudged up or down to the nearest air if the grid point is solid), so every
 * spot in range is at light level 9 or more. Breaking it removes those light
 * blocks and drops The Fucking Sun again, never a plain torch.
 * Suns and their light blocks are saved in brainmeth-suns.json.
 */
@EventBusSubscriber(modid = BrainmethCore.MOD_ID)
public final class BrainmethSun {
    private static final String KIND = "the_fucking_sun";
    private static final int RADIUS = 48;
    private static final int SPACING = 4;
    private static final int PLACEMENTS_PER_TICK = 96;

    private record Pending(String dimension, long tick) {}

    /** dimension -> sun position -> light block positions it placed. */
    private static final Map<String, Map<Long, List<Long>>> suns = new HashMap<>();
    private static final Map<UUID, Pending> pending = new HashMap<>();
    private static final Deque<long[]> fillQueue = new ArrayDeque<>(); // {sun, light} pairs; dimension in fillDims
    private static final Deque<String> fillDims = new ArrayDeque<>();
    private static MinecraftServer loadedServer;
    private static boolean dirty;

    private BrainmethSun() {}

    static boolean isSun(ItemStack stack) {
        return stack.is(Items.TORCH) && BrainmethLegendaries.kind(stack).equals(KIND);
    }

    private static boolean isTorch(BlockState state) {
        return state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH);
    }

    private static String dim(Level level) {
        return level.dimension().location().toString();
    }

    static ItemStack makeSun() {
        ItemStack sun = new ItemStack(Items.TORCH);
        CompoundTag tag = new CompoundTag();
        tag.putString("brainmeth_reward", KIND);
        sun.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        sun.set(DataComponents.ITEM_NAME, Component.literal("The Fucking Sun")
            .withStyle(style -> style.withColor(ChatFormatting.GOLD).withItalic(false)));
        sun.set(DataComponents.LORE, new ItemLore(List.of(
            Component.literal("A sun contained at the tip of a torch.")
                .withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)),
            Component.literal("Lights everything for 3 chunks around it.")
                .withStyle(style -> style.withColor(ChatFormatting.DARK_GRAY).withItalic(false)))));
        sun.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        sun.set(DataComponents.MAX_STACK_SIZE, 1);
        return sun;
    }

    @SubscribeEvent
    public static void onUseOnBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)
            || !isSun(event.getItemStack())) return;
        pending.put(player.getUUID(), new Pending(dim(level), level.getGameTime()));
        // Do not cancel: vanilla places the torch normally.
    }

    @SubscribeEvent
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
            || !(event.getLevel() instanceof ServerLevel level)
            || !isTorch(event.getPlacedBlock())) return;
        Pending placed = pending.remove(player.getUUID());
        if (placed == null || placed.tick() != level.getGameTime() || !placed.dimension().equals(dim(level))) return;
        load(level.getServer());
        BlockPos pos = event.getPos().immutable();
        suns.computeIfAbsent(dim(level), k -> new HashMap<>()).put(pos.asLong(), new ArrayList<>());
        dirty = true;
        queueFill(level, pos);
    }

    private static void queueFill(ServerLevel level, BlockPos centre) {
        String dimension = dim(level);
        for (int dx = -RADIUS; dx <= RADIUS; dx += SPACING) {
            for (int dy = -RADIUS; dy <= RADIUS; dy += SPACING) {
                for (int dz = -RADIUS; dz <= RADIUS; dz += SPACING) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
                    fillQueue.add(new long[]{centre.asLong(), centre.offset(dx, dy, dz).asLong()});
                    fillDims.add(dimension);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onBroken(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isTorch(event.getState())) return;
        // Creative breaks drop nothing, so clean up here; survival breaks are handled with the drops.
        if (!event.getPlayer().getAbilities().instabuild) return;
        load(level.getServer());
        extinguish(level, event.getPos().asLong());
    }

    @SubscribeEvent
    public static void onDrops(BlockDropsEvent event) {
        if (!isTorch(event.getState())) return;
        ServerLevel level = event.getLevel();
        load(level.getServer());
        if (!extinguish(level, event.getPos().asLong())) return;
        for (ItemEntity drop : event.getDrops()) {
            if (drop.getItem().is(Items.TORCH)) {
                drop.setItem(makeSun());
                return;
            }
        }
    }

    /** Removes the sun at this position and all its light blocks. Returns false if there was none. */
    private static boolean extinguish(ServerLevel level, long sunPos) {
        Map<Long, List<Long>> inDim = suns.get(dim(level));
        if (inDim == null) return false;
        List<Long> lights = inDim.remove(sunPos);
        if (lights == null) return false;
        for (long packed : lights) {
            BlockPos pos = BlockPos.of(packed);
            if (level.getBlockState(pos).is(Blocks.LIGHT)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
        dirty = true;
        return true;
    }

    /** The grid point itself, or the closest air within 2 blocks above or below it. */
    private static BlockPos nearestAir(ServerLevel level, BlockPos grid) {
        for (int dy : new int[]{0, 1, -1, 2, -2}) {
            BlockPos pos = grid.above(dy);
            if (level.isInWorldBounds(pos) && level.hasChunkAt(pos) && level.getBlockState(pos).isAir()) return pos;
        }
        return null;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        load(server);
        int budget = PLACEMENTS_PER_TICK;
        while (budget > 0 && !fillQueue.isEmpty()) {
            long[] job = fillQueue.poll();
            String dimension = fillDims.poll();
            ServerLevel level = level(server, dimension);
            if (level == null) continue;
            Map<Long, List<Long>> inDim = suns.get(dimension);
            List<Long> lights = inDim == null ? null : inDim.get(job[0]);
            if (lights == null) continue; // sun already gone
            BlockPos pos = nearestAir(level, BlockPos.of(job[1]));
            if (pos == null) continue;
            if (level.setBlock(pos, Blocks.LIGHT.defaultBlockState(), 2)) {
                lights.add(pos.asLong());
                dirty = true;
            }
            budget--;
        }

        if (server.getTickCount() % 10 == 0) {
            for (Map.Entry<String, Map<Long, List<Long>>> entry : suns.entrySet()) {
                ServerLevel level = level(server, entry.getKey());
                if (level == null) continue;
                for (Long packed : List.copyOf(entry.getValue().keySet())) {
                    BlockPos pos = BlockPos.of(packed);
                    if (!level.hasChunkAt(pos)) continue;
                    if (!isTorch(level.getBlockState(pos))) {
                        extinguish(level, packed); // destroyed without drops (explosion, etc.)
                        continue;
                    }
                    level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5,
                        2, 0.15, 0.15, 0.15, 0.02);
                }
            }
        }
        if (dirty && server.getTickCount() % 100 == 0) save(server);
    }

    private static ServerLevel level(MinecraftServer server, String dimension) {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("brainmeth-suns.json");
    }

    private static void load(MinecraftServer server) {
        if (loadedServer == server) return;
        loadedServer = server;
        suns.clear();
        pending.clear();
        fillQueue.clear();
        fillDims.clear();
        dirty = false;
        Path path = file(server);
        if (!Files.exists(path)) return;
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            for (String dimension : root.keySet()) {
                Map<Long, List<Long>> inDim = new HashMap<>();
                JsonObject byPos = root.getAsJsonObject(dimension);
                for (String key : byPos.keySet()) {
                    List<Long> lights = new ArrayList<>();
                    for (var light : byPos.getAsJsonArray(key)) lights.add(light.getAsLong());
                    inDim.put(Long.parseLong(key), lights);
                }
                suns.put(dimension, inDim);
            }
        } catch (Exception ex) {
            org.slf4j.LoggerFactory.getLogger(BrainmethCore.MOD_ID).warn("Cannot load suns: " + ex);
        }
    }

    private static void save(MinecraftServer server) {
        JsonObject root = new JsonObject();
        suns.forEach((dimension, inDim) -> {
            JsonObject byPos = new JsonObject();
            inDim.forEach((pos, lights) -> {
                JsonArray array = new JsonArray();
                for (long light : lights) array.add(light);
                byPos.add(Long.toString(pos), array);
            });
            root.add(dimension, byPos);
        });
        Path path = file(server);
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, root + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException ex) {
            org.slf4j.LoggerFactory.getLogger(BrainmethCore.MOD_ID).warn("Cannot save suns: " + ex);
        }
    }
}
