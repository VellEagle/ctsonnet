package com.velleagle.ctsonnet.world;

import com.jdmmc.kurumamod.race.Course;
import com.jdmmc.kurumamod.race.CourseLine;
import com.jdmmc.kurumamod.race.RaceData;
import com.velleagle.ctsonnet.ai.Gate;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Kuruma のコース（{@code /kuruma-admin course} で作ったもの）を読む。
 */
public final class CourseReader {

    private CourseReader() {
    }

    /** その次元にあるコースの名前。 */
    public static List<String> courseNames(ServerLevel level) {
        Collection<Course> courses = RaceData.get(level).courses();
        List<String> names = new ArrayList<>();
        for (Course course : courses) {
            names.add(course.name());
        }
        return names;
    }

    /** コースのライン（先頭がスタートライン）。コースが無い・スタートラインが無ければ空。 */
    public static Optional<List<Gate>> gates(ServerLevel level, String name) {
        Optional<Course> found = RaceData.get(level).course(name);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Course course = found.get();
        CourseLine start = course.start();
        if (start == null) {
            return Optional.empty();
        }
        List<Gate> gates = new ArrayList<>();
        gates.add(toGate(start));
        for (int i = 0; i < course.checkpointCount(); i++) {
            gates.add(toGate(course.checkpoint(i)));
        }
        return Optional.of(gates);
    }

    private static Gate toGate(CourseLine line) {
        // ラインの判定の下限は路面の 2m 下に置かれている（CourseLine.from）
        double y = line.yMin() + 2.0;
        return new Gate(line.ax(), line.az(), line.bx(), line.bz(), y, line.forwardX(), line.forwardZ());
    }

    /** ラインの置き方が変わったかを見分けるための値。 */
    public static int fingerprint(List<Gate> gates) {
        int hash = 1;
        for (Gate gate : gates) {
            hash = 31 * hash + gate.hashCode();
        }
        return hash;
    }
}
