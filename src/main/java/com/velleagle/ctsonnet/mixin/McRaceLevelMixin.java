package com.velleagle.ctsonnet.mixin;

import com.jdmmc.kurumamod.race.RaceLevel;
import com.jdmmc.kurumamod.race.RacePlayer;
import com.velleagle.ctsonnet.race.KurumaLink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Kuruma のレースが「そのワールドにいるプレイヤー」を引くところ（毎ティックの計測・順位）に、
 * そのワールドでレースに出ている CT Sonnet の AI を混ぜる。
 */
@Mixin(targets = "com.jdmmc.kurumamod.platform.McRaceServer$McLevel", remap = false)
public abstract class McRaceLevelMixin {

    @Inject(method = "players()Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void ctsonnet$addAis(CallbackInfoReturnable<List<? extends RacePlayer>> cir) {
        String dimension = ((RaceLevel) (Object) this).dimension();
        List<RacePlayer> ais = KurumaLink.inDimension(dimension);
        if (ais.isEmpty()) {
            return;
        }
        List<RacePlayer> out = new ArrayList<>(cir.getReturnValue());
        out.addAll(ais);
        cir.setReturnValue(out);
    }
}
