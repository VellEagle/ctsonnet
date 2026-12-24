package com.velleagle.ctsonnet.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.jdmmc.kurumamod.entity.CarEntity;
import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.ai.AiDriver;
import com.velleagle.ctsonnet.ai.RoadGraph;
import com.velleagle.ctsonnet.ai.RouteList;
import com.velleagle.ctsonnet.net.ServerRequests;
import com.velleagle.ctsonnet.platform.Mc;
import com.velleagle.ctsonnet.race.AiManager;
import com.velleagle.ctsonnet.race.AiRacer;
import com.velleagle.ctsonnet.race.CarChoice;
import com.velleagle.ctsonnet.race.CourseDesigner;
import com.velleagle.ctsonnet.race.RaceTrack;
import com.velleagle.ctsonnet.race.TrackStore;
import com.velleagle.ctsonnet.world.CourseEditor;
import com.velleagle.ctsonnet.world.CourseReader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@code /ctsonnet} コマンド。
 *
 * <pre>
 * /ctsonnet line build &lt;コース&gt;            レーシングラインを作り直す
 * /ctsonnet line show &lt;コース&gt; [秒]         レーシングラインを粒で見せる
 * /ctsonnet checkpoints                     チェックポイントを作る画面を開く
 * /ctsonnet checkpoints auto &lt;コース&gt; [ルート]   画面を使わずに自動で置く
 * /ctsonnet checkpoints clear &lt;コース&gt;    チェックポイントを全部消す
 * /ctsonnet spawn &lt;コース&gt; [台数] [強さ] [hotbar|random]   AI の車をグリッドに並べる
 * /ctsonnet race add [台数] [強さ] [hotbar|random]   受付中の Kuruma のレースに AI をエントリーさせる
 * /ctsonnet race remove                       レースに出ている AI を抜けさせて片付ける
 * /ctsonnet go [コース]                       スタート
 * /ctsonnet hold [コース]                     止めて待たせる
 * /ctsonnet remove [コース]                   AI の車を消す
 * /ctsonnet list                              AI の一覧
 * </pre>
 */
public final class SonnetCommands {

    private static final SuggestionProvider<CommandSourceStack> COURSES = (ctx, builder) -> {
        List<String> names = new ArrayList<>();
        for (String name : CourseReader.courseNames(ctx.getSource().getLevel())) {
            names.add(StringArgumentType.escapeIfRequired(name));
        }
        return SharedSuggestionProvider.suggest(names, builder);
    };

    private static final java.util.Random RANDOM = new java.util.Random();

    private SonnetCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ctsonnet")
                .requires(Mc::isOp)
                .then(Commands.literal("line")
                        .then(Commands.literal("build")
                                .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                        .executes(ctx -> buildLine(ctx, course(ctx)))))
                        .then(Commands.literal("show")
                                .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                        .executes(ctx -> showLine(ctx, course(ctx), 30))
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600))
                                                .executes(ctx -> showLine(ctx, course(ctx),
                                                        IntegerArgumentType.getInteger(ctx, "seconds")))))))
                .then(Commands.literal("checkpoints")
                        .executes(SonnetCommands::openDesigner)
                        .then(Commands.literal("auto")
                                .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                        .executes(ctx -> autoCheckpoints(ctx, course(ctx), 1))
                                        .then(Commands.argument("route",
                                                        IntegerArgumentType.integer(1, CourseDesigner.MAX_ROUTES))
                                                .executes(ctx -> autoCheckpoints(ctx, course(ctx),
                                                        IntegerArgumentType.getInteger(ctx, "route"))))))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                        .executes(ctx -> clearCheckpoints(ctx, course(ctx))))))
                .then(Commands.literal("spawn")
                        .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                .executes(ctx -> spawn(ctx, course(ctx), 1, 0.8, CarChoice.HOTBAR))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                                        .executes(ctx -> spawn(ctx, course(ctx), count(ctx), 0.8, CarChoice.HOTBAR))
                                        .then(Commands.argument("difficulty", DoubleArgumentType.doubleArg(0.0, 1.0))
                                                .executes(ctx -> spawn(ctx, course(ctx), count(ctx), difficulty(ctx),
                                                        CarChoice.HOTBAR))
                                                .then(Commands.argument("cars", StringArgumentType.word()).suggests(CARS)
                                                        .executes(ctx -> spawn(ctx, course(ctx), count(ctx),
                                                                difficulty(ctx), cars(ctx))))))))
                .then(Commands.literal("race")
                        .then(Commands.literal("add")
                                .executes(ctx -> joinRace(ctx, 5, 0.8, CarChoice.HOTBAR))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 31))
                                        .executes(ctx -> joinRace(ctx, count(ctx), 0.8, CarChoice.HOTBAR))
                                        .then(Commands.argument("difficulty", DoubleArgumentType.doubleArg(0.0, 1.0))
                                                .executes(ctx -> joinRace(ctx, count(ctx), difficulty(ctx), CarChoice.HOTBAR))
                                                .then(Commands.argument("cars", StringArgumentType.word()).suggests(CARS)
                                                        .executes(ctx -> joinRace(ctx, count(ctx), difficulty(ctx),
                                                                cars(ctx)))))))
                        .then(Commands.literal("remove")
                                .executes(SonnetCommands::leaveRace)))
                .then(Commands.literal("go")
                        .executes(ctx -> go(ctx, null))
                        .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                .executes(ctx -> go(ctx, course(ctx)))))
                .then(Commands.literal("hold")
                        .executes(ctx -> hold(ctx, null))
                        .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                .executes(ctx -> hold(ctx, course(ctx)))))
                .then(Commands.literal("remove")
                        .executes(ctx -> remove(ctx, null))
                        .then(Commands.argument("course", StringArgumentType.string()).suggests(COURSES)
                                .executes(ctx -> remove(ctx, course(ctx)))))
                .then(Commands.literal("list")
                        .executes(SonnetCommands::list)));
    }

    private static final SuggestionProvider<CommandSourceStack> CARS = (ctx, builder) -> {
        List<String> ids = new ArrayList<>();
        for (CarChoice choice : CarChoice.values()) {
            ids.add(choice.id);
        }
        return SharedSuggestionProvider.suggest(ids, builder);
    };

    private static String course(CommandContext<CommandSourceStack> ctx) {
        return StringArgumentType.getString(ctx, "course");
    }

    private static int count(CommandContext<CommandSourceStack> ctx) {
        return IntegerArgumentType.getInteger(ctx, "count");
    }

    private static int laps(CommandContext<CommandSourceStack> ctx) {
        return IntegerArgumentType.getInteger(ctx, "laps");
    }

    private static double difficulty(CommandContext<CommandSourceStack> ctx) {
        return DoubleArgumentType.getDouble(ctx, "difficulty");
    }

    /** 車の選び方。知らない値なら hotbar。 */
    private static CarChoice cars(CommandContext<CommandSourceStack> ctx) {
        CarChoice choice = CarChoice.byId(StringArgumentType.getString(ctx, "cars"));
        return choice == null ? CarChoice.HOTBAR : choice;
    }

    // ------------------------------------------------------------------

    private static int buildLine(CommandContext<CommandSourceStack> ctx, String course) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        try {
            RaceTrack track = TrackStore.build(level, course);
            int length = (int) Math.round(track.track().length());
            source.sendSuccess(() -> Component.translatable("ctsonnet.line.built", course, length,
                    String.join(", ", track.roadBlocks()), track.buildMillis()), true);
            return 1;
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: command failed", e);
            source.sendFailure(Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
            return 0;
        }
    }

    /** チェックポイントの画面を開く。 */
    private static int openDesigner(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.translatable("ctsonnet.error.player_only"));
            return 0;
        }
        ServerRequests.openDesigner(player, CourseReader.courseNames(Mc.level(player)));
        return 1;
    }

    /** コンソールやコマンドブロックから頼まれたとき用。 */
    private static final UUID NOBODY = new UUID(0L, 0L);

    /** ルートを探して、number 番目（1 から）のチェックポイントを置く。探し終わるまで待たずに戻る。 */
    private static int autoCheckpoints(CommandContext<CommandSourceStack> ctx, String course, int number) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        UUID who = source.getPlayer() == null ? NOBODY : source.getPlayer().getUUID();
        try {
            CourseEditor.refuseWhileRacing(level, course);
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.searching", course), false);
        CourseDesigner.search(who, level, course, List.of(), true, routes -> {
            for (int i = 0; i < routes.options().size(); i++) {
                RouteList.Option option = routes.options().get(i);
                int index = i + 1;
                source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.route", index, option.length(),
                        option.gates().size()), false);
            }
            try {
                if (number > routes.options().size()) {
                    throw new RoadGraph.BuildException("ctsonnet.error.no_such_route", number);
                }
                TrackStore.Checkpoints made = CourseDesigner.apply(who, level, course, number - 1);
                int length = (int) Math.round(made.track().track().length());
                source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.placed", course, made.count(),
                        length).withStyle(ChatFormatting.GREEN), true);
                if (made.recordsCleared()) {
                    source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.records_cleared", course)
                            .withStyle(ChatFormatting.YELLOW), false);
                }
                ServerPlayer player = source.getPlayer();
                if (player != null) {
                    AiManager.showLine(player, course, 60);
                    source.sendSuccess(() -> Component.translatable("ctsonnet.line.showing", course, 60), false);
                }
            } catch (RoadGraph.BuildException e) {
                source.sendFailure(Component.translatable(e.key, e.args));
            } finally {
                CourseDesigner.forget(who);
            }
        }, e -> {
            source.sendFailure(Component.translatable(e.key, e.args));
            CourseDesigner.forget(who);
        });
        return 1;
    }

    private static int clearCheckpoints(CommandContext<CommandSourceStack> ctx, String course) {
        CommandSourceStack source = ctx.getSource();
        try {
            boolean cleared = CourseEditor.replaceCheckpoints(source.getLevel(), course, List.of());
            source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.cleared", course), true);
            if (cleared) {
                source.sendSuccess(() -> Component.translatable("ctsonnet.checkpoints.records_cleared", course)
                        .withStyle(ChatFormatting.YELLOW), false);
            }
            return 1;
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: command failed", e);
            source.sendFailure(Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
            return 0;
        }
    }

    private static int showLine(CommandContext<CommandSourceStack> ctx, String course, int seconds) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("ctsonnet.error.player_only"));
            return 0;
        }
        try {
            TrackStore.get(source.getLevel(), course);
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: command failed", e);
            source.sendFailure(Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
            return 0;
        }
        AiManager.showLine(player, course, seconds);
        source.sendSuccess(() -> Component.translatable("ctsonnet.line.showing", course, seconds), false);
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> ctx, String course, int count, double difficulty,
                             CarChoice choice) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        try {
            List<ItemStack> cars = choice.pick(player, count, RANDOM);
            int spawned = AiManager.spawn(source.getLevel(), course, cars, difficulty).size();
            source.sendSuccess(() -> Component.translatable("ctsonnet.spawned", spawned, course), true);
            return spawned;
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: command failed", e);
            source.sendFailure(Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
            return 0;
        }
    }

    private static int joinRace(CommandContext<CommandSourceStack> ctx, int count, double difficulty, CarChoice choice) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        try {
            List<ItemStack> cars = choice.pick(player, count, RANDOM);
            AiManager.RaceEntry entry = AiManager.joinKurumaRace(source.getLevel(), cars, difficulty);
            if (entry == null) {
                source.sendFailure(Component.translatable("ctsonnet.race.no_open_race"));
                return 0;
            }
            source.sendSuccess(() -> Component.translatable("ctsonnet.race.joined", entry.joined(), entry.course()), true);
            return entry.joined();
        } catch (RoadGraph.BuildException e) {
            source.sendFailure(Component.translatable(e.key, e.args));
            return 0;
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: command failed", e);
            source.sendFailure(Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
            return 0;
        }
    }

    /** 受付中・走行中の Kuruma のレースから、AI を抜けさせて片付ける。 */
    private static int leaveRace(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        int count = AiManager.removeRaceAis(source.getServer(), level);
        source.sendSuccess(() -> Component.translatable("ctsonnet.removed", count), true);
        return count;
    }

    private static int go(CommandContext<CommandSourceStack> ctx, String course) {
        int count = AiManager.go(ctx.getSource().getLevel(), course);
        ctx.getSource().sendSuccess(() -> Component.translatable("ctsonnet.go", count), true);
        return count;
    }

    private static int hold(CommandContext<CommandSourceStack> ctx, String course) {
        int count = AiManager.hold(ctx.getSource().getLevel(), course);
        ctx.getSource().sendSuccess(() -> Component.translatable("ctsonnet.hold", count), true);
        return count;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx, String course) {
        CommandSourceStack source = ctx.getSource();
        int count = AiManager.remove(source.getServer(), source.getLevel(), course);
        source.sendSuccess(() -> Component.translatable("ctsonnet.removed", count), true);
        return count;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<AiRacer> racers = AiManager.racers();
        if (racers.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("ctsonnet.list.empty"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("ctsonnet.list.header", racers.size()), false);
        for (AiRacer racer : racers) {
            ServerLevel level = source.getServer().getLevel(racer.dimension);
            Entity entity = level == null ? null : level.getEntity(racer.carId);
            int kmh = 0;
            if (entity instanceof CarEntity car) {
                var state = car.carCore().state();
                kmh = (int) Math.round(Math.hypot(state.forwardSpeed, state.lateralSpeed) * 3.6);
            }
            AiDriver driver = racer.driver;
            String status;
            if (driver == null) {
                status = "ctsonnet.status.measuring";
            } else if (entity instanceof CarEntity car && car.getControllingPassenger() != null) {
                status = "ctsonnet.status.player";
            } else if (racer.holding) {
                status = "ctsonnet.status.holding";
            } else {
                status = "ctsonnet.status.racing";
            }
            int laps = driver == null ? 0 : driver.laps();
            int speed = kmh;
            int skill = (int) Math.round(racer.personality.pace() * 100.0);
            source.sendSuccess(() -> Component.translatable("ctsonnet.list.entry",
                    Component.literal(racer.personality.name()).withStyle(ChatFormatting.AQUA),
                    racer.course, Component.translatable(status), laps, speed, skill), false);
        }
        return racers.size();
    }
}
