package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.client.race.RaceClient;
import com.jdmmc.kurumamod.client.race.RaceLobby;
import com.jdmmc.kurumamod.client.ui.Slant;
import com.jdmmc.kurumamod.client.ui.UiButton;
import com.jdmmc.kurumamod.client.ui.UiFont;
import com.jdmmc.kurumamod.client.ui.UiGraphics;
import com.jdmmc.kurumamod.client.ui.UiKey;
import com.jdmmc.kurumamod.client.ui.UiScreen;
import com.jdmmc.kurumamod.client.ui.UiSlider;
import com.jdmmc.kurumamod.client.ui.UiTooltip;
import com.jdmmc.kurumamod.race.RaceText;
import com.velleagle.ctsonnet.ai.CourseSurvey;
import com.velleagle.ctsonnet.ai.Gate;
import com.velleagle.ctsonnet.ai.RouteList;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * チェックポイントを自動で作る画面。
 *
 * <p>左が上から見たコースの地図、右が見つかったルートの一覧。ルートを選ぶと地図の赤い線が変わる。
 * 地図の道を左クリックすると、そこを必ず通るルートだけに絞れる。</p>
 */
public final class CheckpointScreen extends UiScreen {

    private static final int TOP = 26;
    private static final int ROW = 26;
    private static final int POPUP_ROW = 16;
    /** 右の列の幅。 */
    private static final int SIDE = 156;
    /** 通ってほしい所の数の上限（パケットと同じ）。 */
    private static final int MAX_PINS = 8;
    /** 道の外を押したとき、これより近くに道があれば、そこを押したことにする [マス]。 */
    private static final int SNAP = 14;

    private static final int ROAD = 0xFF5E646C;
    private static final int OTHER_LINE = 0x80FFFFFF;
    private static final int GATE = 0xFFFFD23C;
    private static final int START = 0xFF38E05A;
    private static final int PIN = 0xFF35B6FF;

    private final List<String> courses;
    private String course;

    /** 届いたルート。まだなら null。 */
    private RouteList routes;
    /** ルートごとのチェックポイント（数を変えると入れ替わる）。 */
    private final List<List<Gate>> gates = new ArrayList<>();
    private int selected;
    private int listScroll;
    private final List<double[]> pins = new ArrayList<>();

    /** 返事を待っているか。 */
    private boolean waiting;
    private int waitTicks;
    private String notice = "";
    private boolean noticeError;
    /** スライダーで選んだ、まだ頼んでいない数。-1 なら無い。 */
    private int wantedCount = -1;
    private int settle;
    /** 「全部消す」をもう一度押すのを待っている残りのティック。 */
    private int armed;

    // 地図の見えている所（中心のワールド座標と、1 ブロックが何ピクセルか）
    private double viewX;
    private double viewZ;
    private double zoom;
    private double fitZoom;
    /** 路面を、横に長い四角にまとめたもの {x0, z0, x1, z1}（ワールド座標）。 */
    private float[] roadQuads = new float[0];

    private int left;
    private int right;
    private int mapRight;
    private int mapBottom;
    private boolean popup;
    private int popupScroll;

    private UiButton courseButton;
    private UiButton applyButton;
    private UiButton rescanButton;
    private UiButton clearButton;
    private UiButton unpinButton;
    private CountSlider slider;

    public CheckpointScreen(List<String> courses, String course) {
        super(RaceText.translatable("ctsonnet.design.title"));
        this.courses = List.copyOf(courses);
        this.course = course != null && this.courses.contains(course) ? course : courses.isEmpty() ? null : courses.get(0);
        if (this.course != null) {
            search(false);
        }
    }

    // ------------------------------------------------------------------
    // 並べる
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        popup = false;
        int frame = Math.min(width, (int) Math.floor(1920.0 / Math.max(1.0, RaceClient.get().guiScale())));
        left = (width - frame) / 2 + 12;
        right = (width + frame) / 2 - 12;
        mapRight = right - SIDE - 6;
        mapBottom = height - 50;

        int titleEnd = left + font.width(getTitle()) + 16;
        int courseX = Math.max(titleEnd + 6, mapRight + 6);
        courseButton = addRenderableWidget(new CourseButton(courseX, 5, right - courseX, 16));

        int x = mapRight + 6;
        slider = addRenderableWidget(new CountSlider(x, height - 74, SIDE, 18));
        applyButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.design.apply"), b -> apply())
                .bounds(x, height - 50, SIDE, 20)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.design.apply_tip"))).build());

        int y = height - 26;
        int gap = 4;
        int w = (mapRight - left - gap * 2) / 3;
        addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.screen.back"), b -> back())
                .bounds(x, y, SIDE, 18).build());
        unpinButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.design.unpin"), b -> {
            pins.clear();
            search(false);
        }).bounds(left, y, w, 18)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.design.unpin_tip"))).build());
        rescanButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.design.rescan"),
                        b -> search(true))
                .bounds(left + w + gap, y, w, 18)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.design.rescan_tip"))).build());
        clearButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.design.clear"), b -> {
            // 押し間違いで消えないように、2 回押してもらう
            if (armed <= 0) {
                armed = 60;
                refresh();
                return;
            }
            armed = 0;
            waitFor("");
            SetupBridge.get().clearCheckpoints(course);
        }).bounds(left + (w + gap) * 2, y, w, 18)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.design.clear_tip"))).build());
        fit();
        refresh();
    }

    @Override
    public void tick() {
        if (waiting) {
            waitTicks++;
        }
        if (armed > 0) {
            armed--;
        }
        // スライダーは、止まってから頼む（動かしている間ずっと頼まないように）
        if (wantedCount >= 0 && !waiting && --settle <= 0) {
            int count = wantedCount;
            wantedCount = -1;
            if (count != gates.get(selected).size()) {
                waitFor("");
                SetupBridge.get().changeCount(course, selected, count);
            }
        }
        refresh();
    }

    private void refresh() {
        boolean ready = routes != null && !waiting;
        courseButton.setMessage(RaceText.literal(course == null ? "-" : course));
        courseButton.active = courses.size() > 1 && !waiting;
        applyButton.active = ready && wantedCount < 0;
        slider.active = ready;
        rescanButton.active = course != null && !waiting;
        clearButton.active = course != null && !waiting;
        clearButton.setMessage(RaceText.translatable(armed > 0 ? "ctsonnet.design.clear_sure" : "ctsonnet.design.clear"));
        unpinButton.active = !pins.isEmpty() && !waiting;
    }

    // ------------------------------------------------------------------
    // サーバーとのやりとり
    // ------------------------------------------------------------------

    private void waitFor(String message) {
        waiting = true;
        waitTicks = 0;
        notice = message;
        noticeError = false;
    }

    private void search(boolean rescan) {
        waitFor("");
        wantedCount = -1;
        SetupBridge.get().searchRoutes(course, List.copyOf(pins), rescan);
    }

    private void apply() {
        if (routes == null || waiting) {
            return;
        }
        waitFor("");
        SetupBridge.get().applyRoute(course, selected);
    }

    /** ルートが届いた。 */
    public void accept(RouteList list) {
        if (!list.course().equals(course)) {
            return;
        }
        boolean first = routes == null || !routes.course().equals(list.course());
        waiting = false;
        notice = "";
        routes = list;
        gates.clear();
        for (RouteList.Option option : list.options()) {
            gates.add(option.gates());
        }
        selected = 0;
        listScroll = 0;
        roadQuads = quads(list.map());
        if (first) {
            fit();
        }
        if (slider != null) {
            slider.show();
            refresh();
        }
    }

    /** 数を変えたチェックポイントが届いた。 */
    public void accept(int index, List<Gate> changed) {
        waiting = false;
        notice = "";
        if (index >= 0 && index < gates.size()) {
            gates.set(index, changed);
        }
        slider.show();
        refresh();
    }

    /** お知らせが届いた。 */
    public void accept(String message, boolean error) {
        waiting = false;
        notice = message;
        noticeError = error;
        if (slider != null) {
            slider.show();
            refresh();
        }
    }

    private void back() {
        RaceLobby.openRaceTab();
    }

    @Override
    public void removed() {
        SetupBridge.get().closeDesigner();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 操作
    // ------------------------------------------------------------------

    private static void click() {
        RaceClient.get().playSound(RaceClient.Sound.UI_CLICK, 1.0F, 0.25F);
    }

    private boolean overMap(double mouseX, double mouseY) {
        return mouseX >= left && mouseX < mapRight && mouseY >= TOP && mouseY < mapBottom;
    }

    private int listBottom() {
        return height - 92;
    }

    private int listRows() {
        return Math.max(1, (listBottom() - (TOP + 16)) / ROW);
    }

    private int routeAt(double mouseX, double mouseY) {
        int top = TOP + 16;
        if (routes == null || mouseX < mapRight + 6 || mouseX >= right || mouseY < top) {
            return -1;
        }
        int row = (int) ((mouseY - top) / ROW);
        int index = listScroll + row;
        return row < listRows() && index < routes.options().size() ? index : -1;
    }

    private int popupX() {
        return courseButton.getX();
    }

    private int popupRows() {
        return Math.max(1, Math.min(courses.size(), (mapBottom - TOP) / POPUP_ROW));
    }

    private int popupAt(double mouseX, double mouseY) {
        if (mouseX < popupX() || mouseX >= right || mouseY < TOP - 4) {
            return -1;
        }
        int row = (int) ((mouseY - (TOP - 4)) / POPUP_ROW);
        return row < popupRows() ? popupScroll + row : -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (popup) {
            popup = false;
            int index = popupAt(mouseX, mouseY);
            if (index >= 0 && index < courses.size() && !courses.get(index).equals(course)) {
                click();
                course = courses.get(index);
                routes = null;
                gates.clear();
                pins.clear();
                search(false);
            }
            return true;
        }
        if (button == 0 && !waiting) {
            int index = routeAt(mouseX, mouseY);
            if (index >= 0) {
                click();
                select(index);
                return true;
            }
            if (overMap(mouseX, mouseY) && routes != null) {
                pin(mouseX, mouseY);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void select(int index) {
        selected = index;
        wantedCount = -1;
        slider.show();
        refresh();
    }

    /** 地図を押した。置いてある印の上なら消し、道の上なら「ここを通る」の印を置く。 */
    private void pin(double mouseX, double mouseY) {
        for (int i = 0; i < pins.size(); i++) {
            if (Math.hypot(screenX(pins.get(i)[0]) - mouseX, screenY(pins.get(i)[1]) - mouseY) < 6.0) {
                click();
                pins.remove(i);
                search(false);
                return;
            }
        }
        if (pins.size() >= MAX_PINS) {
            notice = RaceText.translatable("ctsonnet.design.pins_full", MAX_PINS).getString();
            noticeError = true;
            return;
        }
        double[] road = nearestRoad(worldX(mouseX), worldZ(mouseY));
        if (road == null) {
            notice = RaceText.translatable("ctsonnet.design.not_road").getString();
            noticeError = true;
            return;
        }
        click();
        pins.add(road);
        search(false);
    }

    private double[] nearestRoad(double x, double z) {
        CourseSurvey.RoadMap map = routes.map();
        int cx = (int) Math.floor((x - map.x()) / map.cell());
        int cz = (int) Math.floor((z - map.z()) / map.cell());
        double best = SNAP + 0.5;
        double[] found = null;
        for (int dx = -SNAP; dx <= SNAP; dx++) {
            for (int dz = -SNAP; dz <= SNAP; dz++) {
                double d = Math.hypot(dx, dz);
                if (d < best && map.at(cx + dx, cz + dz)) {
                    best = d;
                    found = new double[]{map.x() + (cx + dx + 0.5) * map.cell(), map.z() + (cz + dz + 0.5) * map.cell()};
                }
            }
        }
        return found;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button != 0 && !popup && overMap(mouseX, mouseY)) {
            viewX -= dragX / zoom;
            viewZ -= dragY / zoom;
            keepInView();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int by = -(int) Math.signum(scrollY);
        if (popup) {
            popupScroll = Math.max(0, Math.min(popupScroll + by, courses.size() - popupRows()));
            return true;
        }
        if (overMap(mouseX, mouseY) && routes != null) {
            // マウスの下の場所が動かないように拡大・縮小する
            double x = worldX(mouseX);
            double z = worldZ(mouseY);
            zoom = Math.max(fitZoom, Math.min(fitZoom * 16.0, zoom * (by < 0 ? 1.25 : 0.8)));
            viewX += x - worldX(mouseX);
            viewZ += z - worldZ(mouseY);
            keepInView();
            return true;
        }
        if (mouseX > mapRight && routes != null && mouseY < listBottom()) {
            listScroll = Math.max(0, Math.min(listScroll + by, routes.options().size() - listRows()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(UiKey key) {
        if (key.escape()) {
            if (popup) {
                popup = false;
            } else {
                onClose();
            }
            return true;
        }
        return key.driving() || super.keyPressed(key);
    }

    // ------------------------------------------------------------------
    // 地図
    // ------------------------------------------------------------------

    private void fit() {
        if (routes == null || mapRight <= left) {
            return;
        }
        CourseSurvey.RoadMap map = routes.map();
        double w = (double) map.width() * map.cell();
        double h = (double) map.height() * map.cell();
        fitZoom = Math.min((mapRight - left - 6) / w, (mapBottom - TOP - 6) / h);
        zoom = fitZoom;
        viewX = map.x() + w * 0.5;
        viewZ = map.z() + h * 0.5;
    }

    private void keepInView() {
        CourseSurvey.RoadMap map = routes == null ? null : routes.map();
        if (map != null) {
            viewX = Math.max(map.x(), Math.min(map.x() + (double) map.width() * map.cell(), viewX));
            viewZ = Math.max(map.z(), Math.min(map.z() + (double) map.height() * map.cell(), viewZ));
        }
    }

    private float screenX(double x) {
        return (float) ((left + mapRight) * 0.5 + (x - viewX) * zoom);
    }

    private float screenY(double z) {
        return (float) ((TOP + mapBottom) * 0.5 + (z - viewZ) * zoom);
    }

    private double worldX(double sx) {
        return viewX + (sx - (left + mapRight) * 0.5) / zoom;
    }

    private double worldZ(double sy) {
        return viewZ + (sy - (TOP + mapBottom) * 0.5) / zoom;
    }

    /** 路面のマスを、横にも縦にもつなげて、少ない四角にまとめる（毎フレーム描くので）。 */
    private static float[] quads(CourseSurvey.RoadMap map) {
        List<int[]> done = new ArrayList<>();
        List<int[]> open = new ArrayList<>();
        for (int z = 0; z <= map.height(); z++) {
            List<int[]> now = new ArrayList<>();
            int begin = -1;
            for (int x = 0; z < map.height() && x <= map.width(); x++) {
                boolean road = map.at(x, z);
                if (road && begin < 0) {
                    begin = x;
                } else if (!road && begin >= 0) {
                    now.add(new int[]{begin, z, x, z + 1});
                    begin = -1;
                }
            }
            // 上の行と同じ幅なら、下へ伸ばす
            for (int[] above : open) {
                boolean grown = false;
                for (int[] run : now) {
                    if (run[0] == above[0] && run[2] == above[2]) {
                        run[1] = above[1];
                        grown = true;
                        break;
                    }
                }
                if (!grown) {
                    done.add(above);
                }
            }
            open = now;
        }
        float[] out = new float[done.size() * 4];
        for (int i = 0; i < done.size(); i++) {
            int[] q = done.get(i);
            out[i * 4] = map.x() + q[0] * map.cell();
            out[i * 4 + 1] = map.z() + q[1] * map.cell();
            out[i * 4 + 2] = map.x() + q[2] * map.cell();
            out[i * 4 + 3] = map.z() + q[3] * map.cell();
        }
        return out;
    }

    private void renderMap(UiGraphics graphics) {
        graphics.fill(left, TOP, mapRight, mapBottom, 0xE0141A16);
        if (routes == null) {
            return;
        }
        graphics.enableScissor(left, TOP, mapRight, mapBottom);
        for (int i = 0; i < roadQuads.length; i += 4) {
            float x0 = screenX(roadQuads[i]);
            float y0 = screenY(roadQuads[i + 1]);
            float x1 = screenX(roadQuads[i + 2]);
            float y1 = screenY(roadQuads[i + 3]);
            if (x1 > left && x0 < mapRight && y1 > TOP && y0 < mapBottom) {
                graphics.fillQuad(ROAD, x0, y1, x1, y1, x1, y0, x0, y0);
            }
        }
        List<RouteList.Option> options = routes.options();
        for (int i = 0; i < options.size(); i++) {
            if (i != selected) {
                line(graphics, options.get(i).line(), 0.8F, OTHER_LINE);
            }
        }
        line(graphics, options.get(selected).line(), 1.8F, RaceLobby.ACCENT);
        for (Gate gate : gates.get(selected)) {
            bar(graphics, gate, 1.6F, GATE);
        }
        bar(graphics, routes.start(), 2.6F, START);
        arrow(graphics, routes.start());
        for (double[] pin : pins) {
            diamond(graphics, screenX(pin[0]), screenY(pin[1]), 5.0F, RaceLobby.WHITE);
            diamond(graphics, screenX(pin[0]), screenY(pin[1]), 3.6F, PIN);
        }
        graphics.flush();
        graphics.disableScissor();
    }

    private void line(UiGraphics graphics, float[] points, float thick, int color) {
        int n = points.length / 2;
        // 1 ピクセルより細かい点は飛ばす
        int step = Math.max(1, (int) Math.floor(1.5 / (3.0 * zoom)));
        for (int i = 0; i < n; i += step) {
            int j = i + step >= n ? 0 : i + step;
            segment(graphics, screenX(points[i * 2]), screenY(points[i * 2 + 1]),
                    screenX(points[j * 2]), screenY(points[j * 2 + 1]), thick, color);
        }
    }

    private void bar(UiGraphics graphics, Gate gate, float thick, int color) {
        float ax = screenX(gate.ax());
        float ay = screenY(gate.az());
        float bx = screenX(gate.bx());
        float by = screenY(gate.bz());
        // 引いて見ているときも見えるように、短すぎれば伸ばす
        float len = (float) Math.max(0.01, Math.hypot(bx - ax, by - ay));
        float grow = Math.max(0.0F, (8.0F - len) * 0.5F) / len;
        float dx = (bx - ax) * grow;
        float dy = (by - ay) * grow;
        segment(graphics, ax - dx, ay - dy, bx + dx, by + dy, thick, color);
    }

    /** スタートの向き。 */
    private void arrow(UiGraphics graphics, Gate gate) {
        double[] f = gate.forward();
        float x = screenX(gate.centerX()) + (float) f[0] * 5.0F;
        float y = screenY(gate.centerZ()) + (float) f[1] * 5.0F;
        float fx = (float) f[0];
        float fy = (float) f[1];
        graphics.fillQuad(START, x - fy * 4.0F, y + fx * 4.0F, x + fx * 7.0F, y + fy * 7.0F,
                x + fy * 4.0F, y - fx * 4.0F, x + fx * 1.5F, y + fy * 1.5F);
    }

    private static void segment(UiGraphics graphics, float ax, float ay, float bx, float by, float thick, int color) {
        float dx = bx - ax;
        float dy = by - ay;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1.0e-3F) {
            return;
        }
        float ux = dx / len * thick * 0.5F;
        float uy = dy / len * thick * 0.5F;
        // つなぎ目にすき間が出ないように、少しだけ長くする
        graphics.fillQuad(color, ax - ux * 0.6F - uy, ay - uy * 0.6F + ux, bx + ux * 0.6F - uy, by + uy * 0.6F + ux,
                bx + ux * 0.6F + uy, by + uy * 0.6F - ux, ax - ux * 0.6F + uy, ay - uy * 0.6F - ux);
    }

    private static void diamond(UiGraphics graphics, float x, float y, float r, int color) {
        graphics.fillQuad(color, x - r, y, x, y + r, x + r, y, x, y - r);
    }

    // ------------------------------------------------------------------
    // 描く
    // ------------------------------------------------------------------

    @Override
    public void renderBackground(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        RaceText title = getTitle();
        Slant.fill(graphics, left, 6, font.width(title) + 16, 15, RaceLobby.ACCENT);
        Slant.text(graphics, font, title, left + 8, 10, RaceLobby.WHITE);

        renderMap(graphics);
        int middle = (left + mapRight) / 2;
        if (course == null) {
            for (int i = 1; i <= 4; i++) {
                Slant.fit(graphics, font, RaceText.translatable("ctsonnet.design.no_course" + i), left + 12,
                        TOP + 4 + i * 14, mapRight - left - 24, i == 1 ? RaceLobby.WHITE : RaceLobby.GREY);
            }
        } else if (waiting && waitTicks >= 4) {
            String dots = ".".repeat(waitTicks / 8 % 4);
            RaceText text = RaceText.translatable(routes == null ? "ctsonnet.design.reading" : "ctsonnet.design.searching");
            int w = font.width(text);
            int y = routes == null ? (TOP + mapBottom) / 2 - 4 : TOP + 6;
            graphics.fill(middle - w / 2 - 6, y - 4, middle + w / 2 + 16, y + 12, 0xD0000000);
            graphics.drawString(font, text.getString() + dots, middle - w / 2, y, RaceLobby.WHITE, false);
        }
        renderFooter(graphics);
        renderRoutes(graphics, popup ? -1 : mouseX, mouseY);
    }

    /** 地図の下の 1 行。お知らせが無ければ、使い方。 */
    private void renderFooter(UiGraphics graphics) {
        int y = mapBottom + 4;
        if (!notice.isEmpty()) {
            graphics.fill(left, y - 1, mapRight, y + 12, noticeError ? 0xC0801818 : 0xC0185A28);
            graphics.renderScrollingString(font, RaceText.literal(notice), left + 4, y - 1, mapRight - 4, y + 12,
                    RaceLobby.WHITE);
        } else if (routes != null) {
            graphics.renderScrollingString(font, RaceText.translatable("ctsonnet.design.hint"), left + 4, y - 1,
                    mapRight - 4, y + 12, RaceLobby.GREY);
        }
    }

    private void renderRoutes(UiGraphics graphics, int mouseX, int mouseY) {
        int x = mapRight + 6;
        Slant.fill(graphics, x, TOP, SIDE, 14, RaceLobby.INK);
        Slant.fit(graphics, font, RaceText.translatable("ctsonnet.design.routes"), x + 7, TOP + 3, SIDE - 40,
                RaceLobby.WHITE);
        if (routes == null) {
            return;
        }
        List<RouteList.Option> options = routes.options();
        String count = String.valueOf(options.size());
        graphics.drawString(font, count, right - 8 - font.width(count), TOP + 3, RaceLobby.GREY, false);
        int hover = routeAt(mouseX, mouseY);
        int y = TOP + 16;
        for (int i = listScroll; i < options.size() && i < listScroll + listRows(); i++, y += ROW) {
            boolean current = i == selected;
            graphics.fill(x, y, right, y + ROW - 1, current ? 0xD0701410 : i == hover ? 0xE03A3A3A : RaceLobby.PANEL);
            if (current) {
                graphics.fill(x, y, x + 2, y + ROW - 1, RaceLobby.ACCENT);
            }
            Slant.fit(graphics, font, RaceText.translatable("ctsonnet.design.route", i + 1), x + 8, y + 4, SIDE - 70,
                    RaceLobby.WHITE);
            if (i == 0) {
                RaceText best = RaceText.translatable("ctsonnet.design.best");
                int w = font.width(best) + 6;
                graphics.fill(right - 4 - w, y + 2, right - 4, y + 13, RaceLobby.OK);
                graphics.drawString(font, best, right - 1 - w, y + 4, RaceLobby.WHITE, false);
            }
            Slant.fit(graphics, font, RaceText.translatable("ctsonnet.design.detail",
                            String.format(Locale.ROOT, "%,d", options.get(i).length()), gates.get(i).size()),
                    x + 8, y + 15, SIDE - 16, RaceLobby.GREY);
        }
        if (options.size() > listRows()) {
            int total = listRows() * ROW - 1;
            int bar = Math.max(10, total * listRows() / options.size());
            int at = TOP + 16 + (total - bar) * listScroll / (options.size() - listRows());
            graphics.fill(right + 1, at, right + 3, at + bar, RaceLobby.ACCENT);
        }
    }

    @Override
    public void render(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, popup ? -1 : mouseX, mouseY, partialTick);
        if (popup) {
            int x = popupX();
            int y = TOP - 4;
            int hover = popupAt(mouseX, mouseY);
            graphics.fill(x, y - 1, right, y + popupRows() * POPUP_ROW + 1, 0xFF111111);
            for (int i = popupScroll; i < courses.size() && i < popupScroll + popupRows(); i++, y += POPUP_ROW) {
                boolean current = courses.get(i).equals(course);
                graphics.fill(x + 1, y, right - 1, y + POPUP_ROW - 1,
                        current ? 0x90E1261C : i == hover ? 0x44FFFFFF : 0x18FFFFFF);
                Slant.fit(graphics, font, courses.get(i), x + 6, y + 4, right - x - 12, RaceLobby.WHITE);
            }
        }
    }

    // ------------------------------------------------------------------
    // 部品
    // ------------------------------------------------------------------

    /** コースを選ぶボタン。 */
    private final class CourseButton extends UiButton {
        CourseButton(int x, int y, int w, int h) {
            super(x, y, w, h, RaceText.empty(), b -> {
                popup = true;
                popupScroll = 0;
            });
        }

        @Override
        public boolean customLabel() {
            return true;
        }

        @Override
        public void renderLabel(UiGraphics graphics, UiFont uiFont, int color) {
            graphics.renderScrollingString(uiFont, getMessage(), getX() + 4, getY(), getX() + getWidth() - 14,
                    getY() + getHeight(), color);
            graphics.drawString(uiFont, "▼", getX() + getWidth() - 12, getY() + 4, color, false);
        }
    }

    /** チェックポイントの数。 */
    private final class CountSlider extends UiSlider {
        CountSlider(int x, int y, int w, int h) {
            super(x, y, w, h, RaceText.empty(), 0.0);
            show();
        }

        private int count() {
            return CourseSurvey.MIN_COUNT
                    + (int) Math.round(value * (CourseSurvey.MAX_COUNT - CourseSurvey.MIN_COUNT));
        }

        /** いま選んでいるルートの数に合わせる。 */
        void show() {
            int now = selected < gates.size() ? gates.get(selected).size() : CourseSurvey.MIN_COUNT;
            value = Math.max(0.0, Math.min(1.0, (now - CourseSurvey.MIN_COUNT)
                    / (double) (CourseSurvey.MAX_COUNT - CourseSurvey.MIN_COUNT)));
            setMessage(RaceText.translatable("ctsonnet.design.count", now));
        }

        @Override
        protected void updateMessage() {
            setMessage(RaceText.translatable("ctsonnet.design.count", count()));
        }

        @Override
        protected void applyValue() {
            wantedCount = count();
            settle = 8;
        }
    }
}
