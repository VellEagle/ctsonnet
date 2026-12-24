package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.entity.CarEntity;
import com.jdmmc.kurumamod.network.RaceEventPacket;
import com.jdmmc.kurumamod.network.RacePayload;
import com.jdmmc.kurumamod.network.RaceStandingsPacket;
import com.jdmmc.kurumamod.platform.McRaceServer;
import com.jdmmc.kurumamod.race.RaceCar;
import com.jdmmc.kurumamod.race.RaceLevel;
import com.jdmmc.kurumamod.race.RacePlayer;
import com.jdmmc.kurumamod.race.RaceServer;
import com.jdmmc.kurumamod.race.RaceText;
import com.velleagle.ctsonnet.ai.GateWatch;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/**
 * Kuruma のレースから見た AI ドライバー。
 *
 * <p>Kuruma のレースは「その場にいるプレイヤー」を名簿にして進む。AI をプレイヤーの 1 人として
 * 見せることで、ロビー・スタート信号・順位表・ラップ・リザルトのすべてを Kuruma のまま使う。</p>
 *
 * <p>Kuruma がプレイヤーへ送る知らせ（信号・ゴール）は、ここで受け取って AI の動きに変える:</p>
 * <ul>
 *   <li>信号が点いている間（車を止める合図）… その場で待つ</li>
 *   <li>消灯（スタート）… 走り出す</li>
 *   <li>ゴール … ペースを落としてクールダウン</li>
 *   <li>リザルト … レースは終わり。しばらくしたら {@link AiManager} が車を片付ける</li>
 * </ul>
 * <p>チャットや画面の表示は、見る人がいないので捨てる。</p>
 */
public final class AiRacePlayer implements RacePlayer {

    private final UUID id;
    private final String name;
    private final ServerLevel level;
    private final AiRacer racer;
    private boolean started;
    private boolean finished;
    /** 決まりに合わず、スタートの前に観戦へ回された。 */
    private boolean dropped;
    /** リザルトが出た（レースが終わった）。 */
    private boolean raceOver;
    /** レースが終わったと分かったティック。まだなら -1。 */
    private long overSince = -1L;

    AiRacePlayer(AiRacer racer, ServerLevel level) {
        // 車の UUID をそのまま使う（プレイヤーの UUID とぶつからない）
        this.id = racer.carId;
        this.name = racer.personality.name();
        this.level = level;
        this.racer = racer;
    }

    public AiRacer racer() {
        return racer;
    }

    public boolean started() {
        return started;
    }

    public boolean finished() {
        return finished;
    }

    public boolean dropped() {
        return dropped;
    }

    boolean raceOver() {
        return raceOver;
    }

    long overSince() {
        return overSince;
    }

    void markOver(long tick) {
        overSince = tick;
    }

    @Override
    public UUID getUUID() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public RaceText getDisplayName() {
        return RaceText.literal(name);
    }

    @Override
    public RaceLevel level() {
        return McRaceServer.level(level);
    }

    @Override
    public RaceServer getServer() {
        MinecraftServer server = level.getServer();
        return McRaceServer.of(server);
    }

    @Override
    public boolean hasGamemasterPermission() {
        return false;
    }

    @Override
    public RaceCar drivenCar() {
        Entity entity = level.getEntity(racer.carId);
        if (entity instanceof CarEntity car && car.isAlive() && car.getControllingPassenger() == null) {
            return McRaceServer.car(car);
        }
        return null;
    }

    @Override
    public void sendSystemMessage(RaceText message) {
        // 読む人はいないが、「決まりに合わないので観戦になった」だけは AI にも関係がある。
        // 車をグリッドに残すと、信号のあとも道をふさいでしまう（AiManager が片付ける）
        if (message.kind() == RaceText.Kind.TRANSLATABLE && "race.kurumamod.spectating".equals(message.text())) {
            dropped = true;
        }
    }

    @Override
    public void sendOverlay(RaceText message) {
        // 読む人がいない
    }

    @Override
    public void send(RacePayload payload) {
        if (payload instanceof RaceStandingsPacket standings
                && standings.phase() == RaceStandingsPacket.Phase.RESULT) {
            raceOver = true;
        }
        if (!(payload instanceof RaceEventPacket event)) {
            return;
        }
        switch (event.kind()) {
            case COUNTDOWN -> {
                if (event.frozen()) {
                    // 信号が点いている間は止まって待つ
                    racer.holding = true;
                } else {
                    // 消灯＝スタート
                    if (!started) {
                        racer.gates = new GateWatch(racer.track.track(), racer.track.gates());
                    }
                    racer.holding = false;
                    started = true;
                    KurumaLink.onStart(level);
                }
            }
            // 通ったチェックポイントを数えておく（取りこぼしの見張り）
            case SPLIT -> racer.gates.passed(event.sector());
            case LAP_COMPLETED -> racer.gates.lapDone();
            case FINISHED -> {
                finished = true;
                if (racer.driver != null) {
                    racer.driver.setPaceScale(KurumaLink.COOLDOWN_PACE);
                }
            }
            case CLEARED -> {
                // スタート前に取りやめになった（中止・信号の途中で全員抜けた）なら、その場で待ち続ける
                if (!started) {
                    racer.holding = true;
                }
            }
            default -> {
            }
        }
    }
}
