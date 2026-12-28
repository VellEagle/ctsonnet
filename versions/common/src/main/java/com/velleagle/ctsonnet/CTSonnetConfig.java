package com.velleagle.ctsonnet;

import com.jdmmc.kurumamod.config.ConfigSpec;

import java.nio.file.Path;

/**
 * 設定（{@code config/ctsonnet.toml}）。NeoForge 版と Fabric 版で同じ。
 *
 * <p>Fabric には設定の仕組みが無いので、Kuruma が使っている読み書き（{@link ConfigSpec}）をそのまま使う。
 * 名前を出す距離だけは見る人の手元の設定が、ほかはサーバー（シングルプレイなら自分）の設定が効く。
 * 書き換えたら、ゲームを起動し直すと反映される。</p>
 */
public final class CTSonnetConfig {

    public static final ConfigSpec SPEC;

    /** ゲートからどこまで離れた範囲まで路面を探すか [ブロック]。 */
    public static final ConfigSpec.IntValue SCAN_RADIUS;
    /** 路面として読むブロックの数の上限。 */
    public static final ConfigSpec.IntValue MAX_ROAD_BLOCKS;
    /** 止まったまま・コースから大きく外れたままこの秒数たったら、コースへ戻す。 */
    public static final ConfigSpec.DoubleValue RESPAWN_SECONDS;
    /** 雨のときのグリップの倍率。 */
    public static final ConfigSpec.DoubleValue WET_GRIP;
    /** AI の車の上に名前を出すか。 */
    public static final ConfigSpec.BooleanValue SHOW_NAMES;
    /** 名前を出す距離 [ブロック]。これより遠い AI の名前は隠す。 */
    public static final ConfigSpec.IntValue NAME_DISTANCE;
    /** レースで集団をまとめる強さ（0〜1）。 */
    public static final ConfigSpec.DoubleValue CATCH_UP;
    /** OP でない主催者も、設定画面から AI を出せるか。 */
    public static final ConfigSpec.BooleanValue HOST_CAN_ADD_AI;
    /** レースが終わってから、AI の車を自動で消すまでの秒数。0 なら消さない。 */
    public static final ConfigSpec.IntValue REMOVE_AFTER_RACE_SECONDS;

    /** AI の車のヘッドライト。 */
    public static final ConfigSpec.EnumValue<Headlights> HEADLIGHTS;

    /** ヘッドライトの点け方。 */
    public enum Headlights {
        /** 暗くなったら点け、明るくなったら消す */
        AUTO,
        /** いつも点ける */
        ON,
        /** 点けない */
        OFF
    }

    static {
        ConfigSpec.Builder b = new ConfigSpec.Builder();
        SCAN_RADIUS = b.comment("How far from the course lines (in blocks) to look for road blocks when building the racing line.",
                        "コースのラインから何ブロック離れた範囲まで路面を探すか。大きなコースで線が作れないときは大きくする。")
                .defineInRange("scanRadius", 320, 32, 4096);
        MAX_ROAD_BLOCKS = b.comment("Maximum number of road blocks to read. Stops runaway scans when the road block is everywhere.",
                        "路面として読むブロック数の上限。路面と同じブロックが一面に敷かれていると際限なく広がるのを止める。")
                .defineInRange("maxRoadBlocks", 800000, 10000, 10000000);
        RESPAWN_SECONDS = b.comment("Seconds an AI may stay stuck or far off the track before it is put back on the track.",
                        "AI が止まったまま・コースから大きく外れたまま、この秒数たったらコースへ戻す。")
                .defineInRange("respawnSeconds", 6.0, 1.0, 120.0);
        WET_GRIP = b.comment("Grip multiplier the AI plans with on a wet road at low speed. With Kuruma 2.4.0 or newer it drops further at high speed.",
                        "濡れた路面で AI が見込む、低速でのグリップの倍率。Kuruma 2.4.0 以上では、速いほどさらに下がる。")
                .defineInRange("wetGrip", 0.75, 0.3, 1.0);
        SHOW_NAMES = b.comment("Show the AI driver's name above its car.",
                        "AI の車の上に名前を出すか。")
                .define("showNames", true);
        NAME_DISTANCE = b.comment("Only show the name when the AI car is within this many blocks of you. 64 is as far as Minecraft shows names.",
                        "AI の名前を、この距離 [ブロック] より近い車だけに出す。64 がマイクラで名前が見えるいちばん遠い距離（＝いつも表示に近い）。")
                .defineInRange("nameDistance", 25, 1, 64);
        HEADLIGHTS = b.comment("Headlights of the AI cars. AUTO = on when it gets dark, ON = always on, OFF = always off.",
                        "AI の車のヘッドライト。AUTO で暗くなったら自動で点灯、ON でいつも点灯、OFF で点けない。")
                .defineEnum("headlights", Headlights.AUTO);
        CATCH_UP = b.comment("How strongly the race keeps the pack together (0 = off, 1 = full).",
                        "Cars that fall behind push a little harder, and a runaway leader eases off a little (at most about 3%).",
                        "レースで集団をまとめる強さ（0 で無し、1 で最大）。離された車は少し攻め、独走している先頭は少し控える（最大でも 3% ほど）。")
                .defineInRange("catchUp", 1.0, 0.0, 1.0);
        HOST_CAN_ADD_AI = b.comment("Let the player hosting a race add AI drivers from the setup screen even without operator permission.",
                        "OP 権限の無い人でも、自分が主催するレースには設定画面から AI を出せるようにするか。false なら OP だけ。")
                .define("hostCanAddAi", true);
        REMOVE_AFTER_RACE_SECONDS = b.comment("Seconds after a race ends before its AI cars are removed. 0 = never remove them automatically.",
                        "レースが終わってから、AI の車を自動で消すまでの秒数。0 なら自動では消さない。")
                .defineInRange("removeAfterRaceSeconds", 30, 0, 3600);
        SPEC = b.build();
    }

    private CTSonnetConfig() {
    }

    /** 起動のときに 1 度だけ呼ぶ。ファイルが無ければ、既定の値で作る。 */
    public static void load(Path configDir) {
        SPEC.load(configDir.resolve("ctsonnet.toml"));
    }
}
