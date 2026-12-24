package com.velleagle.ctsonnet.mixin;

import com.jdmmc.kurumamod.client.race.RaceClient;
import com.jdmmc.kurumamod.client.race.RaceLobby;
import com.jdmmc.kurumamod.client.screen.RaceOrganizerScreen;
import com.jdmmc.kurumamod.client.ui.UiButton;
import com.jdmmc.kurumamod.client.ui.UiScreen;
import com.jdmmc.kurumamod.client.ui.UiTooltip;
import com.jdmmc.kurumamod.network.RaceLobbyPacket;
import com.jdmmc.kurumamod.race.RaceText;
import com.velleagle.ctsonnet.client.CheckpointScreen;
import com.velleagle.ctsonnet.client.SonnetSetupScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Kuruma のレース主催画面の下に「AIドライバー」（{@link SonnetSetupScreen}）と、
 * 「コース自動設定」（{@link CheckpointScreen}）のボタンを足す。
 */
@Mixin(value = RaceOrganizerScreen.class, remap = false)
public abstract class RaceOrganizerScreenMixin extends UiScreen {

    @Shadow
    private int leftX;
    @Shadow
    private int frameRight;
    @Shadow
    @Final
    private boolean classMode;
    @Shadow
    private int courseIndex;

    private RaceOrganizerScreenMixin(RaceText title) {
        super(title);
    }

    /** チェックポイントの画面を開くボタン。レースが無いときだけ出す（開いている間は、コースを変えられない）。 */
    @Unique
    private UiButton ctsonnet$courseButton;

    @Inject(method = "init()V", at = @At("TAIL"))
    private void ctsonnet$addButton(CallbackInfo ci) {
        if (classMode) {
            // クラスのタブには出さない
            return;
        }
        // 左下の「参加する・観戦する」と、右下の「中止・スタート」の間
        int x = leftX + 192;
        int room = frameRight - 110 - 6 - 90 - 6 - x;
        int buttonWidth = Math.max(48, Math.min(100, room));
        addRenderableWidget(UiButton.builder(
                        // 小さい画面では短い名前にする
                        RaceText.translatable(buttonWidth < 76 ? "ctsonnet.screen.open_short" : "ctsonnet.screen.open"),
                        button -> RaceClient.get().setScreen(new SonnetSetupScreen()))
                .bounds(x, height - 28, buttonWidth, 20)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.screen.open_tip")))
                .build());
        // 「参加する・観戦する」は、レースが無いときは出ないので、その場所に置く
        ctsonnet$courseButton = addRenderableWidget(UiButton.builder(RaceText.translatable("ctsonnet.design.open"),
                        button -> RaceClient.get().setScreen(new CheckpointScreen(
                                RaceLobby.courses().stream().map(RaceLobbyPacket.CourseInfo::name).toList(),
                                ctsonnet$courseName())))
                .bounds(leftX, height - 28, 120, 20)
                .tooltip(UiTooltip.create(RaceText.translatable("ctsonnet.design.open_tip")))
                .build());
        ctsonnet$showCourseButton(ci);
    }

    /** 主催画面で選んでいるコース。 */
    @Unique
    private String ctsonnet$courseName() {
        List<RaceLobbyPacket.CourseInfo> courses = RaceLobby.courses();
        return courseIndex >= 0 && courseIndex < courses.size() ? courses.get(courseIndex).name() : null;
    }

    @Inject(method = "tick()V", at = @At("TAIL"))
    private void ctsonnet$showCourseButton(CallbackInfo ci) {
        if (ctsonnet$courseButton != null) {
            // コースを作れるのは OP だけ
            ctsonnet$courseButton.visible = RaceLobby.lobby() == null && RaceLobby.classAdmin();
        }
    }
}
