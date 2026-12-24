package com.velleagle.ctsonnet.mixin;

import com.jdmmc.kurumamod.race.RaceRecords;
import com.velleagle.ctsonnet.race.KurumaLink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * AI の周回タイムは、Kuruma のコースの記録（ランキング）に残さない。
 * レースの順位・リザルトにはそのまま出る。
 */
@Mixin(value = RaceRecords.class, remap = false)
public abstract class RaceRecordsMixin {

    @Inject(method = "recordLap", at = @At("HEAD"), cancellable = true)
    private void ctsonnet$skipAi(UUID player, String playerName, String course, String raceClass,
                                 long millis, long[] splits, CallbackInfoReturnable<RaceRecords.LapRecord> cir) {
        if (KurumaLink.isAi(player)) {
            cir.setReturnValue(new RaceRecords.LapRecord(false, false));
        }
    }
}
