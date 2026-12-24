package com.velleagle.ctsonnet.ai;

import com.jdmmc.kurumamod.physics.CarInput;
import com.jdmmc.kurumamod.physics.CarPhysics;
import com.jdmmc.kurumamod.physics.CarSpec;
import com.jdmmc.kurumamod.physics.CarState;
import com.jdmmc.kurumamod.physics.GroundContact;
import com.jdmmc.kurumamod.physics.Wheel;

/**
 * 平らな地面の上で、Kuruma の物理をマイクラ抜きで回す。
 *
 * <p>車の性能を測るときに使う。1 ティック（0.05 秒）を Kuruma と同じく 4 刻みで解く。
 * 車同士やブロックとの当たりは解かない。</p>
 */
public final class FlatSim {
    public static final double TICK = 0.05;
    public static final int SUBSTEPS = 4;

    public final CarSpec spec;
    public final CarState state = new CarState();
    private final GroundContact contact = new GroundContact();
    public double x;
    public double z;
    /** 路面の外（芝生など）でのグリップの倍率。null なら常に舗装路。 */
    public SurfaceAt surface;

    public interface SurfaceAt {
        /** その位置のグリップの倍率。 */
        double grip(double x, double z);
    }

    public FlatSim(CarSpec spec) {
        this.spec = spec;
        state.height = spec.staticRideHeight();
    }

    /** 1 ティック進める。 */
    public void tick(CarInput input) {
        double dt = TICK / SUBSTEPS;
        for (int i = 0; i < SUBSTEPS; i++) {
            for (Wheel wheel : Wheel.VALUES) {
                double grip = 1.0;
                double rolling = 1.0;
                if (surface != null) {
                    double wx = x + state.forwardX() * spec.wheelForwardOffset(wheel);
                    double wz = z + state.forwardZ() * spec.wheelForwardOffset(wheel);
                    grip = surface.grip(wx, wz);
                    rolling = grip < 0.8 ? 4.0 : 1.0;
                }
                contact.set(wheel, 0.0, grip, rolling);
            }
            CarPhysics.step(spec, state, contact, dt, i == 0 ? input : input.withoutShift());
            x += state.velocityX() * dt;
            z += state.velocityZ() * dt;
        }
    }

    public double speed() {
        return Math.hypot(state.forwardSpeed, state.lateralSpeed);
    }
}
