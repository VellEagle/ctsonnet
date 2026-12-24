package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.car.CarType;
import com.jdmmc.kurumamod.car.CarTypes;
import com.jdmmc.kurumamod.client.model.CarModel;
import com.jdmmc.kurumamod.client.race.RaceClient;
import com.jdmmc.kurumamod.client.race.RaceLobby;
import com.jdmmc.kurumamod.client.ui.Slant;
import com.jdmmc.kurumamod.client.ui.UiButton;
import com.jdmmc.kurumamod.client.ui.UiEditBox;
import com.jdmmc.kurumamod.client.ui.UiGraphics;
import com.jdmmc.kurumamod.client.ui.UiKey;
import com.jdmmc.kurumamod.client.ui.UiPressable;
import com.jdmmc.kurumamod.client.ui.UiScreen;
import com.jdmmc.kurumamod.client.ui.UiSlider;
import com.jdmmc.kurumamod.client.ui.UiTooltip;
import com.jdmmc.kurumamod.network.RaceLobbyPacket;
import com.jdmmc.kurumamod.race.RaceCar;
import com.jdmmc.kurumamod.race.RaceText;
import com.jdmmc.kurumamod.tuning.Regulation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * AI のレースセットアップ画面。Kuruma のレース主催画面の「AIドライバー」ボタンから開く。
 *
 * <p>左が車種の一覧（クラスで絞り込める）、右が出走リスト。左の車を押すと右に加わる。右の色の四角を押すと
 * 塗装を選べる。「自動で選ぶ」は、いま絞り込んでいるクラスの中から台数ぶんを選ぶ。</p>
 */
public final class SonnetSetupScreen extends UiScreen {

    private static final int ROW = 22;
    private static final int LIST_TOP = 46;
    private static final int POPUP_ROW = 16;

    private static final String ALL = "all";
    private static final String RULE = "rule";
    private static final String NEAR = "near";
    private static final String CLASS = "class:";
    private static final String RANK = "rank:";
    /** 「自分の車に近い車」に並べる数。 */
    private static final int NEAR_COUNT = 12;

    private static final Random RANDOM = new Random();

    private final Lineup lineup = Lineup.get();
    private final List<CarInfo> catalog = new ArrayList<>();
    private final Map<String, CarInfo> byId = new HashMap<>();
    /** いま左に出している車。 */
    private List<CarInfo> shown = List.of();
    private String search = "";

    private int left;
    private int right;
    private int split;
    private int listBottom;
    private int carScroll;
    private int slotScroll;

    /** 開いている一覧。null なら閉じている。 */
    private Popup popup;

    private UiButton filterButton;
    private UiEditBox searchBox;
    private UiButton fewer;
    private UiButton more;
    private UiButton clearButton;
    private UiButton enterButton;
    private UiButton removeButton;

    public SonnetSetupScreen() {
        super(RaceText.translatable("ctsonnet.screen.title"));
        for (CarType type : CarTypes.all()) {
            CarInfo info = CarInfo.of(type);
            catalog.add(info);
            byId.put(info.id().toString(), info);
        }
        // カーパックを外したなどで、もう無い車は外しておく
        lineup.slots.removeIf(slot -> !byId.containsKey(slot.car()));
    }

    // ------------------------------------------------------------------
    // 並べる
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        popup = null;
        // 幅はフル HD まで（Kuruma の画面と同じ）
        int frame = Math.min(width, (int) Math.floor(1920.0 / Math.max(1.0, RaceClient.get().guiScale())));
        left = (width - frame) / 2 + 12;
        right = (width + frame) / 2 - 12;
        split = left + (right - left) / 2;
        listBottom = height - 58;

        int half = split - 4 - left;
        int searchWidth = Math.min(110, half / 2 - 10);
        filterButton = addRenderableWidget(new FilterButton(left, 26, half - searchWidth - 4, 16));
        searchBox = new UiEditBox(font, split - 4 - searchWidth, 26, searchWidth, 16,
                RaceText.translatable("ctsonnet.screen.search"));
        searchBox.setHint(RaceText.translatable("ctsonnet.screen.search"));
        searchBox.setMaxLength(32);
        searchBox.setValue(search);
        searchBox.setResponder(text -> {
            search = text;
            carScroll = 0;
            refreshCars();
        });
        addRenderableWidget(searchBox);

        // 自動で選ぶ・強さ
        int y = height - 52;
        int x = left;
        fewer = addRenderableWidget(UiButton.builder(RaceText.literal("-"), b -> changeCount(-1))
                .bounds(x, y, 16, 18).build());
        more = addRenderableWidget(UiButton.builder(RaceText.literal("+"), b -> changeCount(1))
                .bounds(x + 52, y, 16, 18).build());
        x += 72;
        addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.screen.auto"), b -> autoPick())
                .bounds(x, y, 78, 18)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.screen.auto_tip"))).build());
        x += 82;
        clearButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.screen.clear"), b -> {
            lineup.slots.clear();
            changed();
        }).bounds(x, y, 58, 18).build());
        x += 62;
        addRenderableWidget(new StrengthSlider(x, y, 96, 18));
        x += 102;
        AutoEnterToggle toggle = new AutoEnterToggle(x, y, right - x, 18);
        toggle.setTooltip(UiTooltip.create(RaceText.translatable("ctsonnet.screen.auto_enter_tip")));
        addRenderableWidget(toggle);

        // 下のボタン
        int by = height - 28;
        addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.screen.back"), b -> back())
                .bounds(left, by, 80, 20).build());
        removeButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.screen.remove"),
                        b -> SetupBridge.get().removeAll())
                .bounds(left + 86, by, 90, 20)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.screen.remove_tip"))).build());
        enterButton = addRenderableWidget(UiButton.builder(RaceText.empty(), b -> enter())
                .bounds(right - 150, by, 150, 20).build());
        refreshCars();
        refreshWidgets();
    }

    @Override
    public void tick() {
        refreshWidgets();
    }

    private void refreshWidgets() {
        filterButton.setMessage(RaceText.literal(filterName(lineup.filter)));
        fewer.active = lineup.count > 1;
        more.active = lineup.count < Lineup.MAX;
        clearButton.active = !lineup.slots.isEmpty();
        boolean open = canEnter();
        removeButton.active = RaceLobby.lobby() != null || inWorld();
        enterButton.active = open && !lineup.slots.isEmpty();
        enterButton.setMessage(open || RaceLobby.lobby() != null
                ? RaceText.translatable("ctsonnet.screen.enter", lineup.slots.size())
                : RaceText.translatable("ctsonnet.screen.no_race"));
        // 隠れている入力欄がキーを吸わないように
        searchBox.active = popup == null;
    }

    /** いま AI をエントリーさせられるか（受付中で、主催者か OP）。 */
    static boolean canEnter() {
        RaceLobbyPacket lobby = RaceLobby.lobby();
        return lobby != null && lobby.phase() == RaceLobbyPacket.Phase.OPEN
                && (lobby.canManage() || lobby.classAdmin());
    }

    private void changeCount(int by) {
        lineup.count = Math.max(1, Math.min(Lineup.MAX, lineup.count + by));
        changed();
    }

    private void changed() {
        slotScroll = clampScroll(slotScroll, lineup.slots.size());
        refreshWidgets();
    }

    private void back() {
        lineup.save();
        RaceLobby.openRaceTab();
    }

    private void enter() {
        if (!canEnter() || lineup.slots.isEmpty()) {
            return;
        }
        lineup.save();
        SetupBridge.get().enter(List.copyOf(lineup.slots), lineup.strength);
        // 主催画面に戻ると、参加者の一覧に AI が並ぶ
        RaceLobby.openRaceTab();
    }

    @Override
    public void removed() {
        lineup.save();
    }

    @Override
    public void onClose() {
        lineup.save();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 絞り込みと自動
    // ------------------------------------------------------------------

    /** レースの決まり。レースが開かれていなければ null。 */
    private static Regulation raceRule() {
        RaceLobbyPacket lobby = RaceLobby.lobby();
        return lobby == null ? null : Regulation.fromArray(lobby.regulation());
    }

    /** その絞り込みに入る車（検索の文字は見ない）。 */
    private List<CarInfo> carsIn(String filter) {
        if (filter.equals(RULE)) {
            Regulation rule = raceRule();
            return rule == null ? catalog : catalog.stream().filter(car -> car.fits(rule)).toList();
        }
        if (filter.equals(NEAR)) {
            RaceCar mine = RaceClient.get().ridingCar();
            if (mine == null) {
                return catalog;
            }
            int points = CarInfo.points(mine.getSpec());
            return catalog.stream()
                    .sorted(Comparator.comparingInt(car -> Math.abs(car.points() - points)))
                    .limit(NEAR_COUNT).toList();
        }
        if (filter.startsWith(CLASS)) {
            for (RaceLobbyPacket.RaceClass raceClass : RaceLobby.classes()) {
                if (filter.equals(CLASS + raceClass.name())) {
                    Regulation rule = Regulation.fromArray(raceClass.regulation());
                    return catalog.stream().filter(car -> car.fits(rule)).toList();
                }
            }
            return catalog;
        }
        if (filter.startsWith(RANK)) {
            return catalog.stream().filter(car -> filter.equals(RANK + car.rank().name())).toList();
        }
        return catalog;
    }

    /** 選べる絞り込み。 */
    private List<String> filters() {
        List<String> out = new ArrayList<>();
        out.add(ALL);
        if (raceRule() != null) {
            out.add(RULE);
        }
        if (RaceClient.get().ridingCar() != null) {
            out.add(NEAR);
        }
        for (RaceLobbyPacket.RaceClass raceClass : RaceLobby.classes()) {
            out.add(CLASS + raceClass.name());
        }
        for (CarInfo.Rank rank : CarInfo.Rank.values()) {
            out.add(RANK + rank.name());
        }
        return out;
    }

    private static String filterName(String filter) {
        if (filter.startsWith(CLASS)) {
            return RaceText.translatable("ctsonnet.screen.filter.class", filter.substring(CLASS.length())).getString();
        }
        if (filter.startsWith(RANK)) {
            return RaceText.translatable("ctsonnet.screen.filter.rank", filter.substring(RANK.length())).getString();
        }
        return RaceText.translatable("ctsonnet.screen.filter." + filter).getString();
    }

    private void refreshCars() {
        if (!filters().contains(lineup.filter)) {
            // 前に選んだクラスが、このワールドには無い（または、もう車に乗っていない）
            lineup.filter = ALL;
        }
        String wanted = search.trim().toLowerCase(Locale.ROOT);
        shown = carsIn(lineup.filter).stream()
                .filter(car -> wanted.isEmpty() || car.name().toLowerCase(Locale.ROOT).contains(wanted)
                        || car.id().getPath().contains(wanted.replace(' ', '_')))
                .toList();
        carScroll = clampScroll(carScroll, shown.size());
    }

    /** いまのクラスの中から、台数ぶんを自動で選んで、出走リストを入れ替える。 */
    private void autoPick() {
        List<CarInfo> pool = new ArrayList<>(carsIn(lineup.filter));
        // レースの決まりに合わない車は信号の前に外されてしまうので、選ばない
        Regulation rule = raceRule();
        if (rule != null) {
            pool.removeIf(car -> !car.fits(rule));
        }
        if (pool.isEmpty()) {
            RaceClient.get().overlayMessage(RaceText.translatable("ctsonnet.screen.auto_empty"));
            return;
        }
        List<CarInfo> picked = new ArrayList<>();
        while (picked.size() < lineup.count) {
            // 同じ車は、全車種が 1 回ずつ出るまで出さない
            Collections.shuffle(pool, RANDOM);
            picked.addAll(pool.subList(0, Math.min(pool.size(), lineup.count - picked.size())));
        }
        // 前ほど遅く、後ろほど速く並べる（後ろから追い上げてくる形にすると、抜き合いが起きる）
        picked.sort(Comparator.comparingInt(CarInfo::points));
        lineup.slots.clear();
        for (CarInfo car : picked) {
            lineup.slots.add(new Lineup.Slot(car.id().toString(), freePaint(car, true)));
        }
        slotScroll = 0;
        changed();
    }

    private static List<CarModel.Paint> paints(CarId car) {
        return CarModel.get(car).paints();
    }

    /** まだ同じ車に使っていない色。全部使っていれば、どれか。塗装の無い車は空。 */
    private String freePaint(CarInfo car, boolean random) {
        List<CarModel.Paint> paints = new ArrayList<>(paints(car.id()));
        if (paints.isEmpty()) {
            return "";
        }
        if (random) {
            Collections.shuffle(paints, RANDOM);
        }
        for (CarModel.Paint paint : paints) {
            if (!lineup.slots.contains(new Lineup.Slot(car.id().toString(), paint.id()))) {
                return paint.id();
            }
        }
        return paints.get(RANDOM.nextInt(paints.size())).id();
    }

    private void add(CarInfo car) {
        if (lineup.slots.size() >= Lineup.MAX) {
            RaceClient.get().overlayMessage(RaceText.translatable("ctsonnet.screen.full", Lineup.MAX));
            return;
        }
        lineup.slots.add(new Lineup.Slot(car.id().toString(), freePaint(car, false)));
        slotScroll = lineup.slots.size();
        changed();
    }

    // ------------------------------------------------------------------
    // 操作
    // ------------------------------------------------------------------

    private int visibleRows() {
        return Math.max(1, (listBottom - LIST_TOP) / ROW);
    }

    private int clampScroll(int scroll, int size) {
        return Math.max(0, Math.min(scroll, size - visibleRows()));
    }

    /** そこにある行の番号。無ければ -1。 */
    private int rowAt(double mouseY, int scroll, int size) {
        if (mouseY < LIST_TOP) {
            return -1;
        }
        int row = (int) ((mouseY - LIST_TOP) / ROW);
        int index = scroll + row;
        return row < visibleRows() && index < size ? index : -1;
    }

    private boolean overCars(double mouseX) {
        return mouseX >= left && mouseX < split - 4;
    }

    private boolean overSlots(double mouseX) {
        return mouseX >= split + 4 && mouseX < right;
    }

    private int removeX() {
        return right - 22;
    }

    private int swatchX() {
        return right - 44;
    }

    private static void click() {
        RaceClient.get().playSound(RaceClient.Sound.UI_CLICK, 1.0F, 0.25F);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (popup != null) {
            // 開いている間は、外を押したら閉じるだけ（下のボタンには届けない）
            Popup open = popup;
            popup = null;
            int row = open.rowAt(mouseX, mouseY);
            if (row >= 0) {
                click();
                open.pick.accept(row);
            }
            refreshWidgets();
            return true;
        }
        if (button == 0) {
            if (overCars(mouseX)) {
                int index = rowAt(mouseY, carScroll, shown.size());
                if (index >= 0) {
                    click();
                    add(shown.get(index));
                    return true;
                }
            } else if (overSlots(mouseX)) {
                int index = rowAt(mouseY, slotScroll, lineup.slots.size());
                if (index >= 0) {
                    if (mouseX >= removeX()) {
                        click();
                        lineup.slots.remove(index);
                        changed();
                    } else {
                        openPaints(index);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int by = -(int) Math.signum(scrollY);
        if (popup != null) {
            popup.scrollBy(by);
            return true;
        }
        if (mouseY >= LIST_TOP && mouseY < listBottom) {
            if (overCars(mouseX)) {
                carScroll = clampScroll(carScroll + by, shown.size());
                return true;
            }
            if (overSlots(mouseX)) {
                slotScroll = clampScroll(slotScroll + by, lineup.slots.size());
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(UiKey key) {
        if (key.escape()) {
            if (popup != null) {
                popup = null;
            } else {
                back();
            }
            return true;
        }
        if (searchBox.isFocused()) {
            return super.keyPressed(key);
        }
        if (key.openRace()) {
            onClose();
            return true;
        }
        return key.driving() || super.keyPressed(key);
    }

    /** クラスの一覧を、左の車の一覧の上に開く。 */
    private void openFilters() {
        List<String> filters = filters();
        List<PopupItem> items = new ArrayList<>();
        for (String filter : filters) {
            int color = filter.startsWith(RANK) ? CarInfo.Rank.valueOf(filter.substring(RANK.length())).color : 0;
            items.add(new PopupItem(filterName(filter), color, String.valueOf(carsIn(filter).size()),
                    filter.equals(lineup.filter)));
        }
        popup = new Popup(RaceText.translatable("ctsonnet.screen.filter.title").getString(),
                left, split - 4 - left, items, row -> {
            lineup.filter = filters.get(row);
            carScroll = 0;
            refreshCars();
        });
        refreshWidgets();
    }

    /** 塗装の一覧を、出走リストの上に開く。 */
    private void openPaints(int index) {
        Lineup.Slot slot = lineup.slots.get(index);
        CarInfo car = byId.get(slot.car());
        List<CarModel.Paint> paints = paints(car.id());
        if (paints.size() < 2) {
            RaceClient.get().overlayMessage(RaceText.translatable("ctsonnet.screen.no_paint", car.name()));
            return;
        }
        click();
        List<PopupItem> items = new ArrayList<>();
        for (CarModel.Paint paint : paints) {
            items.add(new PopupItem(RaceText.translatable(paint.name()).getString(), color(paint), "",
                    paint.id().equals(slot.paint())));
        }
        popup = new Popup(RaceText.translatable("ctsonnet.screen.paint_title", car.name()).getString(),
                split + 4, right - split - 4, items, row -> {
            if (index < lineup.slots.size()) {
                lineup.slots.set(index, new Lineup.Slot(slot.car(), paints.get(row).id()));
            }
        });
        refreshWidgets();
    }

    private static int color(CarModel.Paint paint) {
        return paint.swatch() == null ? 0xFF6E6E6E : 0xFF000000 | paint.swatch();
    }

    // ------------------------------------------------------------------
    // 描く
    // ------------------------------------------------------------------

    @Override
    public void renderBackground(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        // 見出し
        RaceText title = getTitle();
        int titleWidth = font.width(title) + 16;
        Slant.fill(graphics, left, 6, titleWidth, 15, RaceLobby.ACCENT);
        Slant.text(graphics, font, title, left + 8, 10, RaceLobby.WHITE);
        RaceLobbyPacket lobby = RaceLobby.lobby();
        if (lobby != null) {
            RaceText course = RaceText.translatable("race.kurumamod.hud_course", lobby.course(), lobby.laps());
            int room = right - left - titleWidth - 16;
            Slant.fill(graphics, left + titleWidth, 6, Math.min(font.width(course), room) + 14, 15, RaceLobby.PANEL);
            Slant.fit(graphics, font, course, left + titleWidth + 7, 10, room, RaceLobby.WHITE);
        }
        // 出走リストの見出し
        int sx = split + 4;
        Slant.fill(graphics, sx, 27, right - sx, 14, RaceLobby.INK);
        Slant.fit(graphics, font, RaceText.translatable("ctsonnet.screen.lineup"), sx + 7, 30, right - sx - 60,
                RaceLobby.WHITE);
        String count = lineup.slots.size() + " / " + Lineup.MAX;
        graphics.drawString(font, count, right - 8 - font.width(count), 30, RaceLobby.GREY, false);

        if (popup == null || popup.x != left) {
            renderCars(graphics, popup == null ? mouseX : -1, mouseY);
        }
        if (popup == null || popup.x == left) {
            renderSlots(graphics, popup == null ? mouseX : -1, mouseY);
        }
        // 自動で選ぶ台数
        String number = RaceText.translatable("ctsonnet.screen.count", lineup.count).getString();
        graphics.drawString(font, number, left + 34 - font.width(number) / 2, height - 47, RaceLobby.WHITE, false);
    }

    @Override
    public void render(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (popup != null) {
            popup.render(graphics, mouseX, mouseY);
        }
    }

    private void renderCars(UiGraphics graphics, int mouseX, int mouseY) {
        int w = split - 4 - left;
        if (shown.isEmpty()) {
            graphics.fill(left, LIST_TOP, left + w, LIST_TOP + ROW - 1, RaceLobby.PANEL_LIGHT);
            Slant.fit(graphics, font, RaceText.translatable("ctsonnet.screen.no_cars"), left + 6, LIST_TOP + 7, w - 12,
                    RaceLobby.GREY);
            return;
        }
        int hover = overCars(mouseX) ? rowAt(mouseY, carScroll, shown.size()) : -1;
        Regulation rule = raceRule();
        int y = LIST_TOP;
        for (int i = carScroll; i < shown.size() && i < carScroll + visibleRows(); i++, y += ROW) {
            CarInfo car = shown.get(i);
            boolean fits = rule == null || car.fits(rule);
            row(graphics, left, y, w, i, i == hover);
            List<CarModel.Paint> paints = paints(car.id());
            SetupBridge.get().drawCar(graphics, car.id().toString(), paints.isEmpty() ? "" : paints.get(0).id(),
                    left + 3, y + 1, 19);
            int textX = left + 27;
            int end = left + w - 24;
            int times = 0;
            for (Lineup.Slot slot : lineup.slots) {
                if (slot.car().equals(car.id().toString())) {
                    times++;
                }
            }
            if (times > 0) {
                String text = "×" + times;
                end -= font.width(text) + 4;
                graphics.drawString(font, text, end + 2, y + 7, RaceLobby.WHITE, false);
            }
            Slant.fit(graphics, font, car.name(), textX, y + 2, end - textX, RaceLobby.WHITE);
            Slant.fit(graphics, font, detail(car, fits), textX, y + 12, end - textX, fits ? RaceLobby.GREY : 0xFFFF8A8A);
            rankBadge(graphics, car.rank(), left + w - 19, y + 4);
        }
        scrollBar(graphics, split - 4, carScroll, shown.size());
    }

    private void renderSlots(UiGraphics graphics, int mouseX, int mouseY) {
        int x = split + 4;
        int w = right - x;
        if (lineup.slots.isEmpty()) {
            graphics.fill(x, LIST_TOP, right, LIST_TOP + 34, RaceLobby.PANEL_LIGHT);
            Slant.fit(graphics, font, RaceText.translatable("ctsonnet.screen.empty1"), x + 6, LIST_TOP + 7, w - 12,
                    RaceLobby.GREY);
            Slant.fit(graphics, font, RaceText.translatable("ctsonnet.screen.empty2"), x + 6, LIST_TOP + 19, w - 12,
                    RaceLobby.GREY);
            return;
        }
        int hover = overSlots(mouseX) ? rowAt(mouseY, slotScroll, lineup.slots.size()) : -1;
        Regulation rule = raceRule();
        int y = LIST_TOP;
        for (int i = slotScroll; i < lineup.slots.size() && i < slotScroll + visibleRows(); i++, y += ROW) {
            Lineup.Slot slot = lineup.slots.get(i);
            CarInfo car = byId.get(slot.car());
            if (car == null) {
                continue;
            }
            boolean fits = rule == null || car.fits(rule);
            row(graphics, x, y, w, i, i == hover);
            if (!fits) {
                graphics.fill(x, y, x + 2, y + ROW - 1, RaceLobby.NG);
            }
            String number = String.valueOf(i + 1);
            graphics.drawString(font, number, x + 17 - font.width(number), y + 7, RaceLobby.GREY, false);
            SetupBridge.get().drawCar(graphics, slot.car(), slot.paint(), x + 20, y + 1, 19);
            int textX = x + 44;
            int room = swatchX() - 6 - textX;
            Slant.fit(graphics, font, car.name(), textX, y + 2, room, RaceLobby.WHITE);
            Slant.fit(graphics, font, detail(car, fits), textX, y + 12, room, fits ? RaceLobby.GREY : 0xFFFF8A8A);
            // 色の四角
            CarModel.Paint paint = paintOf(car.id(), slot.paint());
            if (paint != null) {
                boolean over = i == hover && mouseX < removeX();
                graphics.fill(swatchX(), y + 3, swatchX() + 15, y + 18, color(paint));
                graphics.renderOutline(swatchX(), y + 3, 15, 15, over ? RaceLobby.WHITE : 0x90FFFFFF);
            }
            // 外す
            boolean overRemove = i == hover && mouseX >= removeX();
            graphics.fill(removeX() + 2, y + 3, removeX() + 17, y + 18, overRemove ? RaceLobby.NG : 0x33FFFFFF);
            graphics.drawString(font, "x", removeX() + 7, y + 6, RaceLobby.WHITE, false);
        }
        scrollBar(graphics, right, slotScroll, lineup.slots.size());
    }

    private static CarModel.Paint paintOf(CarId car, String id) {
        List<CarModel.Paint> paints = paints(car);
        for (CarModel.Paint paint : paints) {
            if (paint.id().equals(id)) {
                return paint;
            }
        }
        return paints.isEmpty() ? null : paints.get(0);
    }

    private static String detail(CarInfo car, boolean fits) {
        if (!fits) {
            return RaceText.translatable("ctsonnet.screen.outside").getString();
        }
        String drive = switch (car.spec().layout()) {
            case FF -> "FF";
            case FR -> "FR";
            default -> "4WD";
        };
        return String.format(Locale.ROOT, "%.0fPS  %.0fkg  %s", car.ps(), car.spec().mass(), drive);
    }

    private static void row(UiGraphics graphics, int x, int y, int w, int index, boolean hover) {
        graphics.fill(x, y, x + w, y + ROW - 1, hover ? 0xE03A3A3A : (index & 1) == 0 ? RaceLobby.PANEL : RaceLobby.PANEL_LIGHT);
    }

    private void rankBadge(UiGraphics graphics, CarInfo.Rank rank, int x, int y) {
        graphics.fill(x, y, x + 14, y + 13, rank.color);
        graphics.drawString(font, rank.name(), x + 7 - font.width(rank.name()) / 2, y + 3, RaceLobby.WHITE, false);
    }

    private void scrollBar(UiGraphics graphics, int x, int scroll, int size) {
        int rows = visibleRows();
        if (size <= rows) {
            return;
        }
        int total = rows * ROW - 1;
        int bar = Math.max(10, total * rows / size);
        int at = LIST_TOP + (total - bar) * scroll / (size - rows);
        graphics.fill(x + 1, LIST_TOP, x + 3, LIST_TOP + total, 0x60000000);
        graphics.fill(x + 1, at, x + 3, at + bar, RaceLobby.ACCENT);
    }

    // ------------------------------------------------------------------
    // 部品
    // ------------------------------------------------------------------

    /** @param color 左の色の四角。0 なら出さない */
    private record PopupItem(String name, int color, String note, boolean current) {
    }

    /** 片側の一覧の上に重ねて開く、1 つ選ぶ一覧。 */
    private final class Popup {
        final String title;
        final int x;
        final int w;
        final List<PopupItem> items;
        final java.util.function.IntConsumer pick;
        int scroll;

        Popup(String title, int x, int w, List<PopupItem> items, java.util.function.IntConsumer pick) {
            this.title = title;
            this.x = x;
            this.w = w;
            this.items = items;
            this.pick = pick;
        }

        private int rows() {
            return Math.max(1, (listBottom - LIST_TOP - 16) / POPUP_ROW);
        }

        void scrollBy(int by) {
            scroll = Math.max(0, Math.min(scroll + by, items.size() - rows()));
        }

        int rowAt(double mouseX, double mouseY) {
            int top = LIST_TOP + 16;
            if (mouseX < x || mouseX >= x + w || mouseY < top) {
                return -1;
            }
            int row = (int) ((mouseY - top) / POPUP_ROW);
            return row < rows() && scroll + row < items.size() ? scroll + row : -1;
        }

        void render(UiGraphics graphics, int mouseX, int mouseY) {
            graphics.fill(x, LIST_TOP, x + w, listBottom, 0xF0111111);
            Slant.fill(graphics, x, LIST_TOP, w, 14, RaceLobby.ACCENT);
            Slant.fit(graphics, font, title, x + 7, LIST_TOP + 3, w - 14, RaceLobby.WHITE);
            int hover = rowAt(mouseX, mouseY);
            int y = LIST_TOP + 16;
            for (int i = scroll; i < items.size() && i < scroll + rows(); i++, y += POPUP_ROW) {
                PopupItem item = items.get(i);
                graphics.fill(x + 3, y, x + w - 3, y + POPUP_ROW - 1,
                        item.current() ? 0x55E1261C : i == hover ? 0x33FFFFFF : 0x18FFFFFF);
                int textX = x + 9;
                if (item.color() != 0) {
                    graphics.fill(textX, y + 2, textX + 11, y + 13, item.color());
                    graphics.renderOutline(textX, y + 2, 11, 11, 0x90FFFFFF);
                    textX += 17;
                }
                int noteWidth = font.width(item.note());
                Slant.fit(graphics, font, item.name(), textX, y + 4, x + w - 16 - noteWidth - textX, RaceLobby.WHITE);
                graphics.drawString(font, item.note(), x + w - 9 - noteWidth, y + 4, RaceLobby.GREY, false);
            }
            if (items.size() > rows()) {
                int total = rows() * POPUP_ROW;
                int bar = Math.max(10, total * rows() / items.size());
                int at = LIST_TOP + 16 + (total - bar) * scroll / (items.size() - rows());
                graphics.fill(x + w - 2, at, x + w, at + bar, RaceLobby.ACCENT);
            }
        }
    }

    /** 絞り込みを開くボタン。「▼」は右端に置く。 */
    private final class FilterButton extends UiButton {
        FilterButton(int x, int y, int w, int h) {
            super(x, y, w, h, RaceText.empty(), b -> openFilters());
        }

        @Override
        public boolean customLabel() {
            return true;
        }

        @Override
        public void renderLabel(UiGraphics graphics, com.jdmmc.kurumamod.client.ui.UiFont uiFont, int color) {
            graphics.renderScrollingString(uiFont, getMessage(), getX() + 4, getY(), getX() + getWidth() - 14,
                    getY() + getHeight(), color);
            graphics.drawString(uiFont, "▼", getX() + getWidth() - 12, getY() + 4, color, false);
        }
    }

    /** AI の強さ。 */
    private final class StrengthSlider extends UiSlider {
        StrengthSlider(int x, int y, int w, int h) {
            super(x, y, w, h, RaceText.empty(), lineup.strength);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(RaceText.translatable("ctsonnet.screen.strength", Math.round(value * 100.0)));
        }

        @Override
        protected void applyValue() {
            // 5% きざみ
            value = Math.round(value * 20.0) / 20.0;
            lineup.strength = value;
        }
    }

    /** 「レースを開いたら自動で参加」の入れ切り。 */
    private final class AutoEnterToggle extends UiPressable {
        AutoEnterToggle(int x, int y, int w, int h) {
            super(x, y, w, h, RaceText.translatable("ctsonnet.screen.auto_enter"));
        }

        @Override
        public void onPress() {
            lineup.autoEnter = !lineup.autoEnter;
        }

        @Override
        public void renderWidget(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int y = getY() + 4;
            graphics.fill(getX(), y, getX() + 10, y + 10, lineup.autoEnter ? RaceLobby.ACCENT : 0x66000000);
            graphics.renderOutline(getX(), y, 10, 10, isHovered() ? RaceLobby.WHITE : 0xB0FFFFFF);
            Slant.fit(graphics, SonnetSetupScreen.this.font, getMessage(), getX() + 14, getY() + 5, getWidth() - 14,
                    lineup.autoEnter ? RaceLobby.WHITE : RaceLobby.GREY);
        }
    }
}
