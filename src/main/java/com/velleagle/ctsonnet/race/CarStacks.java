package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.car.CarItemData;
import com.jdmmc.kurumamod.item.CarSpawnItem;
import com.jdmmc.kurumamod.part.PartFitment;
import com.jdmmc.kurumamod.race.NbtRaceTag;
import com.jdmmc.kurumamod.race.RaceTag;
import com.velleagle.ctsonnet.platform.Mc;
import net.minecraft.world.item.ItemStack;

/** 色を決めた新車のアイテムを作る。AI の車を出すとき（サーバー）と、設定画面の絵（クライアント）で使う。 */
public final class CarStacks {

    private CarStacks() {
    }

    /** @param paint 塗装の id。空や受け付けられない形なら、新車の色のまま */
    public static ItemStack painted(CarId car, String paint) {
        ItemStack stack = CarSpawnItem.stackFor(car);
        if (PartFitment.isValidPaint(paint)) {
            // 塗装は、Kuruma がアイテムに部品を保存するのと同じ場所に書く
            Mc.editCarData(stack, data -> {
                RaceTag tag = new NbtRaceTag(data);
                RaceTag parts = tag.child();
                PartFitment.EMPTY.withPaint(paint).save(parts);
                tag.put(CarItemData.PARTS, parts);
            });
        }
        return stack;
    }
}
