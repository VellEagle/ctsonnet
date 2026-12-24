package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.car.CarType;
import com.jdmmc.kurumamod.part.CarPart;
import com.jdmmc.kurumamod.part.CarParts;
import com.jdmmc.kurumamod.part.PartFitment;
import com.jdmmc.kurumamod.part.PartSlot;
import com.jdmmc.kurumamod.physics.CarSpec;
import com.jdmmc.kurumamod.physics.PartAero;
import com.jdmmc.kurumamod.physics.Tire;
import com.jdmmc.kurumamod.physics.Turbo;
import com.jdmmc.kurumamod.tuning.Regulation;

/**
 * 設定画面に並べる車種 1 つ。性能の数字は、初期装備（純正のタイヤやエアロ）を付けた「新車」の値。
 *
 * @param points 速さの目安（{@link #points(CarSpec)}）
 */
public record CarInfo(CarId id, String name, CarSpec spec, CarSpec base, int points) {

    public static CarInfo of(CarType type) {
        CarSpec spec = stockSpec(type);
        return new CarInfo(type.id(), type.displayName().getString(), spec, type.spec(), points(spec));
    }

    /** 初期装備を付けた諸元（Kuruma の {@code CarCore#spec} と同じ組み立て方）。 */
    private static CarSpec stockSpec(CarType type) {
        PartFitment fitted = PartFitment.EMPTY.resolve(type.defaultPartIds());
        CarPart turbo = part(fitted, PartSlot.TURBO);
        CarPart tire = part(fitted, PartSlot.TIRE);
        PartAero aero = PartAero.NONE;
        for (PartSlot slot : PartSlot.values()) {
            CarPart part = slot.isBodyPart() ? part(fitted, slot) : null;
            if (part != null && part.aero() != null) {
                aero = aero.plus(part.aero().at(part.aero().defaultAngle()));
            }
        }
        return type.spec().toBuilder()
                .turbo(turbo == null || turbo.turbo() == null ? Turbo.NONE : turbo.turbo())
                .tire(tire == null || tire.tire() == null ? Tire.NORMAL : tire.tire())
                .partAero(aero)
                .build();
    }

    private static CarPart part(PartFitment fitted, PartSlot slot) {
        CarId id = fitted.getPart(slot);
        return id == null ? null : CarParts.get(id);
    }

    public double ps() {
        return Regulation.powerPs(spec);
    }

    /**
     * 決まりに合うか。TCS と ABS の禁止は見ない（AI の車では、出すときに自動で切るため）。
     */
    public boolean fits(Regulation regulation) {
        return regulation.withTractionControl(true).withAbs(true).check(spec, base).isEmpty();
    }

    /**
     * サーキットでの速さの目安。大きいほど速い。
     *
     * <p>実際に AI に筑波サーキットを走らせた 73 車種のラップタイムに合わせた式で、そのタイムを予想し、点数に直す
     * （予想の誤差はおよそ 0.5 秒）。50 点で 1 周 1 秒ぶんの差。</p>
     */
    public static int points(CarSpec spec) {
        double kg = Math.max(1.0, spec.mass());
        // 1 トンあたりの馬力。600 を超えると、パワーを足しても筑波ではもう速くならない
        double power = Math.log(Math.max(40.0, Math.min(600.0, Regulation.powerPs(spec) / kg * 1000.0)));
        double seconds = 180.5 - 33.33 * power + 2.607 * power * power
                + (spec.layout() == CarSpec.Layout.AWD ? -0.9 : spec.layout() == CarSpec.Layout.FF ? 0.65 : 0.0)
                - 7.33 * Math.min(1.5, Regulation.downforceKg(spec) / kg)
                - 5.16 * Math.log(Math.max(0.3, Regulation.grip(spec)))
                + 5.11 * spec.dragArea() / kg * 1000.0;
        return (int) Math.max(0, Math.round((90.0 - seconds) * 50.0));
    }

    /** 性能ランク。 */
    public Rank rank() {
        for (Rank rank : Rank.values()) {
            if (points >= rank.from) {
                return rank;
            }
        }
        return Rank.D;
    }

    /** 速さの目安で分けた、CT Sonnet のクラス。Kuruma のクラスを 1 つも作っていなくても使える。 */
    public enum Rank {
        S(680, 0xFFB91C9B),
        A(590, 0xFFDC2626),
        B(520, 0xFFD97706),
        C(440, 0xFF16A34A),
        D(0, 0xFF2563EB);

        final int from;
        public final int color;

        Rank(int from, int color) {
            this.from = from;
            this.color = color;
        }
    }
}
