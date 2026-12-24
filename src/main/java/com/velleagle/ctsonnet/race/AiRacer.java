package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.physics.CarSpec;
import com.velleagle.ctsonnet.ai.AiDriver;
import com.velleagle.ctsonnet.ai.CarCapability;
import com.velleagle.ctsonnet.ai.GateWatch;
import com.velleagle.ctsonnet.ai.Personality;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * AI が運転している車 1 台ぶんの記録。
 */
public final class AiRacer {
    public final UUID carId;
    public final ResourceKey<Level> dimension;
    public final String course;
    public final Personality personality;
    public CarSpec spec;
    public CompletableFuture<CarCapability> capability;
    public final RaceTrack track;
    /** チェックポイントの取りこぼしの見張り。レースのスタートで作り直す。 */
    public GateWatch gates;

    /** 性能の測定が終わるまでは null。 */
    public AiDriver driver;
    /** スタートの合図待ち（ブレーキを踏んで止まっている）。 */
    public boolean holding = true;
    /** 止まっている・コースから大きく外れているティック数。 */
    public int troubleTicks;
    /** ヘッドライトを切り替えるまでの残りティック。切り替える予定が無ければ -1。 */
    public int headlightWait = -1;

    public AiRacer(UUID carId, ResourceKey<Level> dimension, String course, Personality personality,
                   CarSpec spec, CompletableFuture<CarCapability> capability, RaceTrack track) {
        this.carId = carId;
        this.dimension = dimension;
        this.course = course;
        this.personality = personality;
        this.spec = spec;
        this.capability = capability;
        this.track = track;
        this.gates = new GateWatch(track.track(), track.gates());
    }

    /** 車の諸元が変わった。性能を測り直す（終わるまでは {@link #driver} が null になり、その場で待つ）。 */
    public void retune(CarSpec changed, CompletableFuture<CarCapability> measuring) {
        this.spec = changed;
        this.capability = measuring;
        this.driver = null;
    }
}
