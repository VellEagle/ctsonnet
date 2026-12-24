package com.velleagle.ctsonnet.world;

import com.jdmmc.kurumamod.platform.McRaceServer;
import com.jdmmc.kurumamod.race.Course;
import com.jdmmc.kurumamod.race.CourseLine;
import com.jdmmc.kurumamod.race.RaceData;
import com.jdmmc.kurumamod.race.RaceManager;
import com.jdmmc.kurumamod.race.RaceRecords;
import com.velleagle.ctsonnet.ai.Gate;
import com.velleagle.ctsonnet.ai.RoadGraph;
import com.velleagle.ctsonnet.race.KurumaLink;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * Kuruma のコースのチェックポイントを書き換える。
 *
 * <p>後始末（走行中のタイムアタックを止める・記録を消す・全員に配り直す）は、Kuruma の
 * {@code /kuruma-admin course checkpoint} と同じにしてある。</p>
 */
public final class CourseEditor {

    /** 線の判定に使う高さの幅。Kuruma のコマンドで引いた線と同じ。 */
    private static final double HEIGHT = 6.0;

    private CourseEditor() {
    }

    /** そのコースのレースが受付中・走行中なら、線を変えさせない（Kuruma と同じ決まり）。 */
    public static void refuseWhileRacing(ServerLevel level, String name) {
        if (RaceManager.raceOnCourse(level, name)) {
            throw new RoadGraph.BuildException("ctsonnet.error.course_in_use", name);
        }
    }

    /**
     * チェックポイントを全部置き換える。
     *
     * @param checkpoints 新しいチェックポイント（スタートラインは含めない。空なら全部消すだけ）
     * @return Kuruma に残っていたタイムの記録を消したか（線が変わると、前のタイムとは比べられない）
     */
    public static boolean replaceCheckpoints(ServerLevel level, String name, List<Gate> checkpoints) {
        refuseWhileRacing(level, name);
        RaceRecords data = RaceData.get(level);
        Course course = data.course(name)
                .orElseThrow(() -> new RoadGraph.BuildException("ctsonnet.error.no_course", name));
        course.clearCheckpoints();
        for (Gate gate : checkpoints) {
            if (course.checkpointCount() >= Course.MAX_CHECKPOINTS) {
                break;
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-gate.forwardX(), gate.forwardZ()));
            course.addCheckpoint(CourseLine.between(gate.ax(), gate.az(), gate.bx(), gate.bz(), gate.y(), HEIGHT, yaw));
        }
        data.setDirty();
        RaceManager.onCourseChanged(level, name);
        KurumaLink.engine().syncAll(McRaceServer.of(level.getServer()));
        if (data.clearCourseBests(name) > 0) {
            RaceManager.notifyCourseBestsCleared(level, name);
            RaceManager.classesToAll(level.getServer());
            return true;
        }
        return false;
    }
}
