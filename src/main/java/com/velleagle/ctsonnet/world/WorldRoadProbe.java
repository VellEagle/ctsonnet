package com.velleagle.ctsonnet.world;

import com.velleagle.ctsonnet.ai.BlockReader;
import com.velleagle.ctsonnet.platform.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.VoxelShape;

/** ワールドのブロックを読む。 */
public final class WorldRoadProbe implements BlockReader<Block> {

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    /** 直前に読んだチャンク（同じチャンクを続けて読むことが多いので覚えておく）。 */
    private LevelChunk lastChunk;
    private int lastChunkX = Integer.MIN_VALUE;
    private int lastChunkZ = Integer.MIN_VALUE;

    public WorldRoadProbe(ServerLevel level) {
        this.level = level;
    }

    @Override
    public Cell<Block> firstSolid(int x, int z, int fromY, int toY) {
        for (int y = fromY; y >= toY; y--) {
            cursor.set(x, y, z);
            BlockState state = blockAt(x, z);
            if (state.isAir()) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(level, cursor);
            if (shape.isEmpty()) {
                // 草花・雪の層・看板など、通り抜けられるものは飛ばす
                continue;
            }
            return new Cell<>(state.getBlock(), y + shape.max(Direction.Axis.Y), isGround(state));
        }
        return null;
    }

    /** 芝生・土・砂・砂利・雪など、自然の地面のブロックか。 */
    private static boolean isGround(BlockState state) {
        return Mc.isGround(state) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY);
    }

    /**
     * cursor の位置のブロック。
     *
     * <p><b>読み込まれていないチャンクは、その場で読み込んでから読む。</b>コースはプレイヤーの
     * 読み込み範囲より大きいことが多く、遠い側の路面を「無い」と見なすとラインが作れない。</p>
     */
    private BlockState blockAt(int x, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (cx != lastChunkX || cz != lastChunkZ || lastChunk == null) {
            lastChunk = level.getChunk(cx, cz);
            lastChunkX = cx;
            lastChunkZ = cz;
        }
        return lastChunk.getBlockState(cursor);
    }
}
