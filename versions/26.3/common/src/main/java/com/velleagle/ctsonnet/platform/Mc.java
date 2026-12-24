package com.velleagle.ctsonnet.platform;

import com.jdmmc.kurumamod.Kurumamod;
import com.jdmmc.kurumamod.entity.CarEntity;
import com.velleagle.ctsonnet.race.AiManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/**
 * マイクラの版で書き方が変わるところ（26.3 版）。{@code src/forge} と {@code versions/1.21.1} にも、
 * 同じ名前・同じメソッドのこのクラスがある。<b>メソッドを足したら 3 つ全部に足すこと。</b>
 */
public final class Mc {

    /** 期限なし（0）。チャンクを読み込み、中を動かし、プレイヤーのいない次元も止めない。保存はしない。 */
    private static final TicketType COURSE = new TicketType(0L,
            TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);

    private Mc() {
    }

    // ---- プレイヤー・コマンド

    public static ServerLevel level(ServerPlayer player) {
        return player.level();
    }

    public static boolean isOp(ServerPlayer player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static boolean isOp(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /** 画面の下（アクションバー）に出す。 */
    public static void overlay(ServerPlayer player, Component message) {
        player.sendOverlayMessage(message);
    }

    public static void chat(ServerPlayer player, Component message) {
        player.sendSystemMessage(message);
    }

    // ---- 車

    /** 新しい車（まだワールドには足していない）。作れなければ null。 */
    public static CarEntity createCar(ServerLevel level) {
        return Kurumamod.CAR.get().create(level, EntitySpawnReason.COMMAND);
    }

    /** 位置と向きを、補間なしで置き直す。 */
    public static void place(Entity entity, double x, double y, double z, float yRot) {
        entity.snapTo(x, y, z, yRot, 0.0F);
    }

    /** AI の車の印を付ける（ワールドと一緒に保存される）。 */
    public static void markAi(Entity entity) {
        entity.addTag(AiManager.TAG);
    }

    public static boolean isMarkedAi(Entity entity) {
        return entity.entityTags().contains(AiManager.TAG);
    }

    /** 車のアイテムに Kuruma が書き込んでいるデータを書き換える。 */
    public static void editCarData(ItemStack stack, Consumer<CompoundTag> edit) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, edit);
    }

    // ---- ワールド

    /** 芝生・土・砂・雪など、自然の地面のブロックか。 */
    public static boolean isGround(BlockState state) {
        // 26.x では、芝生などが DIRT から外れて別のタグになった
        return state.is(BlockTags.SUBSTRATE_OVERWORLD) || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.SNOW)
                || state.is(BlockTags.LEAVES);
    }

    public static long chunkKey(int chunkX, int chunkZ) {
        return ChunkPos.pack(chunkX, chunkZ);
    }

    /** チャンクを、中の車が動く強さで読み込んだままにする（保存されない、その場限りのもの）。 */
    public static void holdChunk(ServerLevel level, long key, int distance) {
        level.getChunkSource().addTicketWithRadius(COURSE, ChunkPos.unpack(key), distance);
    }

    public static void releaseChunk(ServerLevel level, long key, int distance) {
        level.getChunkSource().removeTicketWithRadius(COURSE, ChunkPos.unpack(key), distance);
    }

    /** 色の付いた粉の粒。色は 0〜1。 */
    public static ParticleOptions dust(float red, float green, float blue, float size) {
        return new DustParticleOptions(channel(red) << 16 | channel(green) << 8 | channel(blue), size);
    }

    private static int channel(float value) {
        return Math.round(Math.max(0.0F, Math.min(1.0F, value)) * 255.0F);
    }

    /** そのプレイヤーにだけ、粒を 1 つ見せる。 */
    public static void particle(ServerLevel level, ServerPlayer player, ParticleOptions particle,
                                double x, double y, double z) {
        level.sendParticles(player, particle, true, true, x, y, z, 1, 0, 0, 0, 0);
    }

    // ---- 通信

    public static void writeText(FriendlyByteBuf buf, Component text) {
        ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buf, text);
    }

    public static Component readText(FriendlyByteBuf buf) {
        return ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buf);
    }

    // ---- 描画（クライアントだけ）

    /** 半透明の絵を描く前と後に呼ぶ。 */
    public static void blend(boolean on) {
        // 26.3 では、絵ごとの描き方（パイプライン）に半透明も含まれているので、何もしなくてよい
    }
}
