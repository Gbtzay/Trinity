package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Fabric API {@code PlayerLookup} shim backed by NeoForge / Mojmap server player queries.
 */
public final class PlayerLookup {
    private PlayerLookup() {}

    public static Collection<ServerPlayer> all(MinecraftServer server) {
        Objects.requireNonNull(server, "The server cannot be null");
        if (server.getPlayerList() == null) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableCollection(server.getPlayerList().getPlayers());
    }

    public static Collection<ServerPlayer> world(ServerLevel world) {
        Objects.requireNonNull(world, "The world cannot be null");
        return Collections.unmodifiableCollection(world.players());
    }

    public static Collection<ServerPlayer> tracking(ServerLevel world, ChunkPos pos) {
        Objects.requireNonNull(world, "The world cannot be null");
        Objects.requireNonNull(pos, "The chunk pos cannot be null");
        ServerChunkCache chunkSource = world.getChunkSource();
        return Collections.unmodifiableCollection(chunkSource.chunkMap.getPlayers(pos, false));
    }

    public static Collection<ServerPlayer> tracking(ServerLevel world, BlockPos pos) {
        Objects.requireNonNull(pos, "BlockPos cannot be null");
        return tracking(world, new ChunkPos(pos));
    }

    public static Collection<ServerPlayer> tracking(BlockEntity blockEntity) {
        Objects.requireNonNull(blockEntity, "BlockEntity cannot be null");
        if (!blockEntity.hasLevel() || !(blockEntity.getLevel() instanceof ServerLevel serverLevel)) {
            throw new IllegalArgumentException("Only supported on server worlds!");
        }
        return tracking(serverLevel, blockEntity.getBlockPos());
    }

    public static Collection<ServerPlayer> tracking(Entity entity) {
        Objects.requireNonNull(entity, "Entity cannot be null");
        if (!(entity.level() instanceof ServerLevel serverLevel)) {
            throw new IllegalArgumentException("Only supported on server worlds!");
        }
        return tracking(serverLevel, entity.chunkPosition());
    }

    public static Collection<ServerPlayer> around(ServerLevel world, Vec3 pos, double radius) {
        Objects.requireNonNull(world, "The world cannot be null");
        Objects.requireNonNull(pos, "The position cannot be null");
        double radiusSq = radius * radius;
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : world.players()) {
            if (player.distanceToSqr(pos) <= radiusSq) {
                result.add(player);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static Collection<ServerPlayer> around(ServerLevel world, Vec3i pos, double radius) {
        Objects.requireNonNull(pos, "The position cannot be null");
        return around(world, Vec3.atCenterOf(pos), radius);
    }
}
