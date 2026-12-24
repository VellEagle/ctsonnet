package com.velleagle.ctsonnet.race;

import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.ai.CourseSurvey;
import com.velleagle.ctsonnet.ai.Gate;
import com.velleagle.ctsonnet.ai.RoadGraph;
import com.velleagle.ctsonnet.ai.RoadKinds;
import com.velleagle.ctsonnet.ai.RouteList;
import com.velleagle.ctsonnet.world.CourseEditor;
import com.velleagle.ctsonnet.world.CourseReader;
import com.velleagle.ctsonnet.world.WorldRoadProbe;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * チェックポイントの自動生成。ルートを探して覚えておき、選ばれたものを Kuruma のコースに置く。
 *
 * <p>ブロックを読むところだけサーバーのスレッドで行い、ルート探し（数秒かかることがある）は別のスレッドで行う。
 * 公開しているメソッドは、どれもサーバーのスレッドから呼ぶこと。受け取り口（Consumer）もサーバーのスレッドで呼ばれる。</p>
 */
public final class CourseDesigner {

    /** 出すルートの数。 */
    public static final int MAX_ROUTES = 8;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "CT Sonnet route finder");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    /** 1 人ぶんの作業。 */
    private static final class Session {
        ServerLevel level;
        String course;
        Gate start;
        CourseSurvey survey;
        List<CourseSurvey.Candidate> found = List.of();
        /** ルートの番号ごとの、数を変えたあとのチェックポイント。 */
        final Map<Integer, List<Gate>> changed = new HashMap<>();
        /** 頼みごとの番号。新しい頼みごとが来たら、前の結果は捨てる。 */
        volatile int ticket;
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private CourseDesigner() {
    }

    /**
     * ルートを探す。
     *
     * @param who     頼んだ人（1 人につき 1 コースぶんだけ覚えておく）
     * @param through 必ず通ってほしい所 {x, z}
     * @param rescan  路面から読み直すか（false なら、前に読んだものがあればそれを使う）
     */
    public static void search(UUID who, ServerLevel level, String course, List<double[]> through, boolean rescan,
                              Consumer<RouteList> found, Consumer<RoadGraph.BuildException> failed) {
        Session session = SESSIONS.computeIfAbsent(who, id -> new Session());
        int ticket = ++session.ticket;
        try {
            List<Gate> gates = CourseReader.gates(level, course)
                    .orElseThrow(() -> new RoadGraph.BuildException("ctsonnet.error.no_course", course));
            if (rescan || session.survey == null || session.level != level || !course.equals(session.course)
                    || !gates.get(0).equals(session.start)) {
                session.survey = null;
                session.found = List.of();
                session.changed.clear();
                session.level = level;
                session.course = course;
                session.start = gates.get(0);
                session.survey = read(level, gates, 0);
            }
            look(session, ticket, gates, through, 0, found, failed);
        } catch (RuntimeException e) {
            failed.accept(wrap(e));
        }
    }

    private static CourseSurvey read(ServerLevel level, List<Gate> gates, int attempt) {
        return new RoadKinds<>(new WorldRoadProbe(level), gates).survey(CTSonnetConfig.SCAN_RADIUS.get(),
                CTSonnetConfig.MAX_ROAD_BLOCKS.get(), TrackStore::name, attempt);
    }

    private static void look(Session session, int ticket, List<Gate> gates, List<double[]> through, int attempt,
                             Consumer<RouteList> found, Consumer<RoadGraph.BuildException> failed) {
        CourseSurvey survey = session.survey;
        work(session, ticket, () -> {
            List<CourseSurvey.Candidate> all = survey.candidates(through, MAX_ROUTES);
            RouteList list = all.isEmpty() ? null : RouteList.of(session.course, session.start, survey, all);
            return () -> {
                if (list != null) {
                    session.found = all;
                    session.changed.clear();
                    found.accept(list);
                } else if (through.isEmpty() && attempt + 1 < RoadKinds.ATTEMPTS) {
                    // 太い線で道が切れているのかもしれない。線をまたぐ幅を広げて、読み直す
                    session.survey = read(session.level, gates, attempt + 1);
                    look(session, ticket, gates, through, attempt + 1, found, failed);
                } else {
                    failed.accept(new RoadGraph.BuildException(
                            through.isEmpty() ? "ctsonnet.error.no_loop" : "ctsonnet.error.no_loop_through"));
                }
            };
        }, failed);
    }

    /** ルート index のチェックポイントの数を変える（道順を守るのに足りなければ、頼んだ数より多くなる）。 */
    public static void count(UUID who, int index, int count, Consumer<List<Gate>> done,
                             Consumer<RoadGraph.BuildException> failed) {
        Session session = SESSIONS.get(who);
        if (session == null || index < 0 || index >= session.found.size()) {
            failed.accept(new RoadGraph.BuildException("ctsonnet.error.search_again"));
            return;
        }
        CourseSurvey survey = session.survey;
        CourseSurvey.Candidate candidate = session.found.get(index);
        work(session, ++session.ticket, () -> {
            List<Gate> gates = survey.checkpoints(candidate.track(), count);
            return () -> {
                if (gates == null) {
                    failed.accept(new RoadGraph.BuildException("ctsonnet.error.count_impossible", count));
                    return;
                }
                session.changed.put(index, gates);
                done.accept(gates.subList(1, gates.size()));
            };
        }, failed);
    }

    /** ルート index のチェックポイントを、Kuruma のコースに置く。前からあるものは置き換わる。 */
    public static TrackStore.Checkpoints apply(UUID who, ServerLevel level, String course, int index) {
        CourseEditor.refuseWhileRacing(level, course);
        Session session = SESSIONS.get(who);
        if (session == null || session.level != level || !course.equals(session.course)
                || index < 0 || index >= session.found.size()
                || !CourseReader.gates(level, course).map(gates -> gates.get(0).equals(session.start)).orElse(false)) {
            // 探したあとに、コースが作り直された・別のワールドへ移った
            throw new RoadGraph.BuildException("ctsonnet.error.search_again");
        }
        CourseSurvey.Candidate candidate = session.found.get(index);
        List<Gate> gates = session.changed.getOrDefault(index, candidate.gates());
        return TrackStore.placeCheckpoints(level, course, gates, candidate.track());
    }

    /** もう使わない（画面を閉じた・サーバーから抜けた）。 */
    public static void forget(UUID who) {
        Session session = SESSIONS.remove(who);
        if (session != null) {
            session.ticket++;
        }
    }

    public static void clear() {
        SESSIONS.values().forEach(session -> session.ticket++);
        SESSIONS.clear();
    }

    /** 別のスレッドでする仕事。返した Runnable が、サーバーのスレッドで動く。 */
    private interface Work {
        Runnable run();
    }

    private static void work(Session session, int ticket, Work work, Consumer<RoadGraph.BuildException> failed) {
        ServerLevel level = session.level;
        WORKER.execute(() -> {
            if (session.ticket != ticket) {
                return;
            }
            Runnable after;
            try {
                after = work.run();
            } catch (RuntimeException e) {
                after = () -> failed.accept(wrap(e));
            }
            Runnable last = after;
            level.getServer().execute(() -> {
                if (session.ticket != ticket) {
                    return;
                }
                try {
                    last.run();
                } catch (RuntimeException e) {
                    failed.accept(wrap(e));
                }
            });
        });
    }

    private static RoadGraph.BuildException wrap(RuntimeException e) {
        if (e instanceof RoadGraph.BuildException known) {
            return known;
        }
        CTSonnet.LOGGER.error("CT Sonnet: route search failed", e);
        return new RoadGraph.BuildException("ctsonnet.error.unexpected", String.valueOf(e));
    }
}
