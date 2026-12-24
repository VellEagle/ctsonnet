package com.velleagle.ctsonnet.mixin;

import com.jdmmc.kurumamod.platform.McRaceServer;
import com.jdmmc.kurumamod.race.RacePlayer;
import com.velleagle.ctsonnet.race.AiRacePlayer;
import com.velleagle.ctsonnet.race.KurumaLink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Kuruma のレースが「サーバーにいるプレイヤー」を引くところに、CT Sonnet の AI を混ぜる。
 *
 * <ul>
 *   <li>{@code player(UUID)} … 名簿の UUID から人を引く。AI の UUID なら AI を返す</li>
 *   <li>{@code players()} … サーバー全員。AI も加える</li>
 *   <li>{@code isSingleplayerOwner(RacePlayer)} … シングルプレイの本人か。Kuruma はここで本物のプレイヤーだと
 *       決めつけて中身を取り出すので、AI のときは先に「違う」と答える（でないとクラッシュする）</li>
 * </ul>
 * <p>Kuruma 自身のメソッド（Minecraft のメソッドではない）なので、名前の読み替えはしない（remap = false）。</p>
 */
@Mixin(value = McRaceServer.class, remap = false)
public abstract class McRaceServerMixin {

    @Inject(method = "player(Ljava/util/UUID;)Lcom/jdmmc/kurumamod/race/RacePlayer;", at = @At("HEAD"), cancellable = true)
    private void ctsonnet$findAi(UUID id, CallbackInfoReturnable<RacePlayer> cir) {
        RacePlayer ai = KurumaLink.find(id);
        if (ai != null) {
            cir.setReturnValue(ai);
        }
    }

    @Inject(method = "players()Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void ctsonnet$addAis(CallbackInfoReturnable<List<? extends RacePlayer>> cir) {
        List<RacePlayer> ais = KurumaLink.all();
        if (ais.isEmpty()) {
            return;
        }
        List<RacePlayer> out = new ArrayList<>(cir.getReturnValue());
        out.addAll(ais);
        cir.setReturnValue(out);
    }

    @Inject(method = "isSingleplayerOwner(Lcom/jdmmc/kurumamod/race/RacePlayer;)Z", at = @At("HEAD"), cancellable = true)
    private void ctsonnet$aiIsNotOwner(RacePlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (player instanceof AiRacePlayer) {
            cir.setReturnValue(false);
        }
    }
}
