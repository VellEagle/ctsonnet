package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.car.CarType;
import com.jdmmc.kurumamod.car.CarTypes;
import com.jdmmc.kurumamod.item.CarSpawnItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * AI に乗せる車の選び方。
 *
 * <ul>
 *   <li>{@code hotbar} … ホットバー（1〜9 番）に入っている車のアイテムを、左から順番に 1 台ずつ配る。
 *       台数が多ければ最初に戻る。設定を保存した車（回収した車）なら、セッティングもそのまま渡る</li>
 *   <li>{@code random} … 読み込まれている車種（カーパックの車を含む）からランダムに選ぶ</li>
 * </ul>
 */
public enum CarChoice {
    HOTBAR("hotbar"),
    RANDOM("random");

    public final String id;

    CarChoice(String id) {
        this.id = id;
    }

    public static CarChoice byId(String id) {
        for (CarChoice choice : values()) {
            if (choice.id.equalsIgnoreCase(id)) {
                return choice;
            }
        }
        return null;
    }

    /**
     * 1 台ごとの車のアイテム（count 個）。空のアイテムは既定の車。
     */
    public List<ItemStack> pick(ServerPlayer player, int count, Random random) {
        List<ItemStack> out = new ArrayList<>();
        if (this == RANDOM) {
            List<CarType> types = CarTypes.all();
            for (int k = 0; k < count; k++) {
                if (types.isEmpty()) {
                    out.add(ItemStack.EMPTY);
                } else {
                    out.add(CarSpawnItem.stackFor(types.get(random.nextInt(types.size())).id()));
                }
            }
            return out;
        }
        List<ItemStack> cars = new ArrayList<>();
        if (player != null) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (!stack.isEmpty() && stack.getItem() instanceof CarSpawnItem) {
                    cars.add(stack.copy());
                }
            }
        }
        for (int k = 0; k < count; k++) {
            out.add(cars.isEmpty() ? ItemStack.EMPTY : cars.get(k % cars.size()));
        }
        return out;
    }
}
