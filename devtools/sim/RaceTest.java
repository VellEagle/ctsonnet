import com.velleagle.ctsonnet.ai.*;
import com.jdmmc.kurumamod.physics.*;
import java.util.*;

/** 何台かの AI を同じコースで同時に走らせ、接触と順位の入れ替わりを数える。 */
public class RaceTest {
    public static void main(String[] a) throws Exception {
        String name = a[0]; int cars = Integer.parseInt(a[1]); double grip = a.length > 2 ? Double.parseDouble(a[2]) : 1.0;
        CarSpec spec = DriveTest.car("s15");
        CarCapability cap = CarCapability.measure(spec);
        TestTracks t = TestTracks.all().stream().filter(x -> x.name.equals(name)).findFirst().get();
        Track track = TrackBuilder.build(t.gates, t.probe(), 320, 600000);
        double[] opt = RacingLine.optimize(track, 1.6);
        List<AiDriver> ais = new ArrayList<>(); List<FlatSim> sims = new ArrayList<>();
        int n = track.size();
        for (int k = 0; k < cars; k++) {
            // 遅い人が前、速い人が後ろのグリッド（抜きが起きるように）
            double diff = 0.4 + 0.6 * k / Math.max(1, cars - 1);
            AiDriver ai = new AiDriver(spec, cap, track, opt, Personality.random("ai" + k, diff, 100 + k));
            ai.setSurfaceGrip(grip, 0.0);
            FlatSim s = new FlatSim(spec);
            s.surface = (x, z) -> (t.onRoad(x, z) ? 1.0 : 0.75) * grip;
            int idx = ((-(cars - 1 - k) * 9) % n + n) % n; // 先頭が遅い人
            DrivingLine l = ai.line();
            double side = (k % 2 == 0) ? 2.0 : -2.0;
            s.x = track.x[idx] + track.rightX[idx] * side; s.z = track.z[idx] + track.rightZ[idx] * side; s.state.yaw = l.heading[idx];
            ais.add(ai); sims.add(s);
        }
        int contacts = 0; double time = 0; double minSep = 99; int offTicks = 0;
        int[] lastOrder = null; int swaps = 0;
        long cpu = 0; long calls = 0;
        boolean[][] touching = new boolean[cars][cars];
        while (time < 200) {
            for (int k = 0; k < cars; k++) {
                List<Opponent> ops = new ArrayList<>();
                for (int m = 0; m < cars; m++) if (m != k) { FlatSim o = sims.get(m); ops.add(new Opponent(o.x, o.z, 64, o.state.velocityX(), o.state.velocityZ(), o.state.yaw, 4.4)); }
                FlatSim s = sims.get(k);
                long c0 = System.nanoTime();
                CarInput in = ais.get(k).drive(s.state, s.x, s.z, ops);
                cpu += System.nanoTime() - c0; calls++;
                s.tick(in);
                if (!t.onRoad(s.x, s.z)) offTicks++;
            }
            // 接触判定（車体を 4.4m × 1.9m の箱として、向きを無視した円で近似）
            for (int i = 0; i < cars; i++) for (int j = i + 1; j < cars; j++) {
                FlatSim p = sims.get(i), q = sims.get(j);
                double dx = q.x - p.x, dz = q.z - p.z;
                double along = dx * p.state.forwardX() + dz * p.state.forwardZ();
                double lat = dx * p.state.rightX() + dz * p.state.rightZ();
                boolean touch = Math.abs(along) < 4.4 && Math.abs(lat) < 1.9;
                if (touch && !touching[i][j]) { contacts++; if (System.getProperty("v")!=null) System.out.printf("  contact t=%.1f %d-%d along=%.1f lat=%.1f v=%.0f/%.0f idx=%d err=%.1f/%.1f%n", time, i, j, along, lat, p.speed()*3.6, q.speed()*3.6, ais.get(i).index(), ais.get(i).lateralError(), ais.get(j).lateralError()); }
                touching[i][j] = touch;
                minSep = Math.min(minSep, Math.hypot(dx, dz));
                if (touch) { // 押し合い（簡易）: 速度を少し揃える
                }
            }
            // 順位（進んだ距離）
            Integer[] order = new Integer[cars];
            for (int k = 0; k < cars; k++) order[k] = k;
            final double[] prog = new double[cars];
            for (int k = 0; k < cars; k++) prog[k] = ais.get(k).laps() * n + ais.get(k).index();
            Arrays.sort(order, (x, y) -> Double.compare(prog[y], prog[x]));
            int[] o2 = new int[cars]; for (int k = 0; k < cars; k++) o2[k] = order[k];
            if (lastOrder != null && time > 3) for (int k = 0; k < cars; k++) if (o2[k] != lastOrder[k]) { swaps++; break; }
            lastOrder = o2;
            time += FlatSim.TICK;
        }
        StringBuilder sb = new StringBuilder();
        for (int k : lastOrder) sb.append(ais.get(k).personality().name()).append("(").append(ais.get(k).laps()).append(") ");
        System.out.printf("%s cars=%d grip=%.2f contacts=%d orderChanges=%d offroadTicks=%d minSep=%.2f  avg AI cpu %.1fus/tick | final: %s%n",
                name, cars, grip, contacts, swaps, offTicks, minSep, cpu / 1e3 / calls, sb);
    }
}
