package com.velleagle.ctsonnet.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jdmmc.kurumamod.client.race.RaceClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * AI の出走リスト（どの車を何色で出すか）と、設定画面の選択。<b>手元のファイルに保存する</b>ので、
 * ゲームを閉じても、別のコースで開いても、前と同じメンバーで始められる（{@code config/ctsonnet_lineup.json}）。
 */
public final class Lineup {

    /** 出せる台数の上限（コマンドの {@code /ctsonnet race add} と同じ）。 */
    public static final int MAX = 31;

    /** 1 台。{@code paint} は塗装の id（塗装の無い車は空）。 */
    public record Slot(String car, String paint) {
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(Lineup.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Lineup current;

    /** 並び順＝グリッドの前から。 */
    public final List<Slot> slots = new ArrayList<>();
    /** AI の強さ（0〜1）。 */
    public double strength = 0.8;
    /** レースを開いたら、すぐにエントリーさせるか。 */
    public boolean autoEnter;
    /** 自動で選ぶ台数。 */
    public int count = 7;
    /** 車の絞り込み（{@link SonnetSetupScreen} が読む）。 */
    public String filter = "all";

    private Lineup() {
    }

    public static Lineup get() {
        if (current == null) {
            current = load(file());
        }
        return current;
    }

    private static Path file() {
        return RaceClient.get().configDir().resolve("ctsonnet_lineup.json");
    }

    private static Lineup load(Path path) {
        Lineup out = new Lineup();
        if (!Files.exists(path)) {
            return out;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement element : root.getAsJsonArray("cars")) {
                JsonObject car = element.getAsJsonObject();
                if (out.slots.size() < MAX) {
                    out.slots.add(new Slot(car.get("car").getAsString(), car.get("paint").getAsString()));
                }
            }
            out.strength = Math.max(0.0, Math.min(1.0, root.get("strength").getAsDouble()));
            out.autoEnter = root.get("autoEnter").getAsBoolean();
            out.count = Math.max(1, Math.min(MAX, root.get("count").getAsInt()));
            out.filter = root.get("filter").getAsString();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CT Sonnet: could not read {}", path, e);
        }
        return out;
    }

    public void save() {
        JsonObject root = new JsonObject();
        JsonArray cars = new JsonArray();
        for (Slot slot : slots) {
            JsonObject car = new JsonObject();
            car.addProperty("car", slot.car());
            car.addProperty("paint", slot.paint());
            cars.add(car);
        }
        root.add("cars", cars);
        root.addProperty("strength", strength);
        root.addProperty("autoEnter", autoEnter);
        root.addProperty("count", count);
        root.addProperty("filter", filter);
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CT Sonnet: could not save {}", path, e);
        }
    }
}
