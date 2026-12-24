import com.velleagle.ctsonnet.ai.*;
import com.jdmmc.kurumamod.physics.*;
import java.io.*;
import java.util.*;

/** 架空サーキットを Kuruma の物理で AI に走らせる。 */
public class DriveTest {
    public static CarSpec car(String which) {
        CarSpec base = CarSpec.DEFAULT.toBuilder().wheelBase(3.15).frontTrackWidth(1.9).rearTrackWidth(1.9).wheelRadius(0.4).build();
        switch (which) {
            case "porsche": return base.toBuilder().mass(1450).weightBias(0.4).driveLayout(1.0).frontAntiRollStiffness(4500).rearAntiRollStiffness(1500)
                    .peakTorque(420).peakTorqueRpm(4400).peakPowerRpm(6500).redlineRpm(7400).dragArea(0.72).build();
            case "prado": return base.toBuilder().wheelBase(3.0).wheelRadius(0.46).mass(2100).weightBias(0.54).staticSag(0.7).bodyClearance(0.4544)
                    .frontAntiRollStiffness(5500).rearAntiRollStiffness(2600).peakPowerRpm(3632.5).peakTorque(452.58).peakTorqueRpm(2400).redlineRpm(4600)
                    .dragArea(2.7429).maxSteerAngle(0.5585).build();
            case "aero": return base.toBuilder().frontDownforceArea(0.5).rearDownforceArea(0.8).build();
            case "manual": return base.toBuilder().manualTransmission(1.0).build();
            case "monster": return base.toBuilder().peakTorque(750).tractionControl(0).abs(0).build();
            default: return base;
        }
    }
    public static void main(String[] args) throws Exception {
        String only = args.length > 0 ? args[0] : null;
        int laps = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        double difficulty = args.length > 2 ? Double.parseDouble(args[2]) : 1.0;
        CarSpec spec = car(System.getProperty("car","s15"));
        long t0 = System.nanoTime();
        CarCapability cap = CarCapability.measure(spec);
        System.out.printf("capability: %.0fms lat=%.2f+%.5fv2 top=%.1f a(10)=%.2f a(30)=%.2f b(30)=%.2f%n",
                (System.nanoTime() - t0) / 1e6, cap.lateralBase, cap.lateralAero, cap.topSpeed * 3.6, cap.accelAt(10), cap.accelAt(30), cap.brakeAt(30));
        for (TestTracks t : TestTracks.all()) {
            if (only != null && !only.equals("all") && !only.equals(t.name)) continue;
            Track track = TrackBuilder.build(t.gates, t.probe(), 320, 600000);
            double[] opt = RacingLine.optimize(track, 1.6);
            Personality p = difficulty >= 1.0 ? new Personality("ace", 0.97, 0.95, 1.0, 0.0, 1.0, 1.0, 0.5, 7L)
                                               : Personality.random("ai", difficulty, 42);
            AiDriver ai = new AiDriver(spec, cap, track, opt, p);
            FlatSim sim = new FlatSim(spec);
            sim.surface = (x, z) -> t.onRoad(x, z) ? 1.0 : 0.75;
            DrivingLine l0 = ai.line();
            sim.x = l0.x[0]; sim.z = l0.z[0]; sim.state.yaw = l0.heading[0];
            int lapsDone = 0; double lapStart = 0, time = 0; double maxErr = 0, offTime = 0; int spins = 0; boolean spinning = false;
            PrintWriter w = new PrintWriter("build/sim/" + t.name + "_drive.csv");
            List<String> lapInfo = new ArrayList<>();
            double maxSpeed = 0;
            while (lapsDone < laps && time < 600) {
                CarInput in = ai.drive(sim.state, sim.x, sim.z, List.of());
                sim.tick(in);
                time += FlatSim.TICK;
                maxErr = Math.max(maxErr, Math.abs(ai.lateralError()));
                maxSpeed = Math.max(maxSpeed, sim.speed());
                // 4 輪どれかが路面外
                boolean off = false;
                for (double fo : new double[]{1.6, -1.5}) for (double so : new double[]{0.95, -0.95}) {
                    double wx = sim.x + sim.state.forwardX() * fo + sim.state.rightX() * so;
                    double wz = sim.z + sim.state.forwardZ() * fo + sim.state.rightZ() * so;
                    if (!t.onRoad(wx, wz)) off = true;
                }
                if (off) offTime += FlatSim.TICK;
                boolean sp = Math.abs(sim.state.slipAngle()) > 0.35;
                if (sp && !spinning) spins++;
                spinning = sp;
                if (ai.laps() > lapsDone) {
                    lapInfo.add(String.format("%.2fs", time - lapStart));
                    lapStart = time; lapsDone = ai.laps();
                }
                w.printf("%.2f,%.2f,%.2f,%.2f,%.2f%n", sim.x, sim.z, sim.speed() * 3.6, ai.targetSpeed() * 3.6, ai.lateralError());
            }
            w.close();
            System.out.printf("%-8s laps %s | max err %.2fm off-road %.1fs spins %d vmax %.0fkm/h%n", t.name, lapInfo, maxErr, offTime, spins, maxSpeed * 3.6);
        }
    }
}
