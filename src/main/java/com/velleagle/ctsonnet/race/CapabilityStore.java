package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.physics.CarSpec;
import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.ai.CarCapability;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 車の性能の測定を、サーバーのメインスレッドの外で行う。同じ諸元の車は 1 回だけ測る。
 *
 * <p>測定は Kuruma の物理をマイクラ抜きで回すだけで、ワールドには触れない。
 * 1 台あたり 0.5 秒ほどかかるので、メインスレッドで行うとサーバーが止まって見える。</p>
 */
public final class CapabilityStore {

    private static final Map<CarSpec, CompletableFuture<CarCapability>> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "CT Sonnet car measuring");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    private CapabilityStore() {
    }

    public static CompletableFuture<CarCapability> request(CarSpec spec) {
        return CACHE.computeIfAbsent(spec, s -> CompletableFuture.supplyAsync(() -> {
            long start = System.currentTimeMillis();
            CarCapability cap = CarCapability.measure(s);
            CTSonnet.LOGGER.debug("Measured car in {} ms: lateral {} + {} v^2, top {} km/h",
                    System.currentTimeMillis() - start, cap.lateralBase, cap.lateralAero, cap.topSpeed * 3.6);
            return cap;
        }, WORKER));
    }

    public static void clear() {
        CACHE.clear();
    }
}
