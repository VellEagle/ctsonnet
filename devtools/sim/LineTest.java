import com.velleagle.ctsonnet.ai.*;
import java.io.*;
import java.util.*;

/** ライン生成だけを試し、Python で絵にするための CSV を書く。 */
public class LineTest {
    public static void main(String[] args) throws Exception {
        new File("build/sim").mkdirs();
        for (TestTracks t : TestTracks.all()) {
            long t0 = System.nanoTime();
            Track track = TrackBuilder.build(t.gates, t.probe(), 320, 600000);
            long t1 = System.nanoTime();
            double[] off = RacingLine.optimize(track, 1.6);
            long t2 = System.nanoTime();
            DrivingLine line = new DrivingLine(track, off);
            double maxK = 0;
            for (double k : line.curvature) maxK = Math.max(maxK, Math.abs(k));
            System.out.printf("%s: points %d length %.0fm build %.0fms optimize %.0fms min radius %.1fm%n",
                    t.name, track.size(), line.length, (t1 - t0) / 1e6, (t2 - t1) / 1e6, 1 / maxK);
            try (PrintWriter w = new PrintWriter("build/sim/" + t.name + "_line.csv")) {
                for (int i = 0; i < track.size(); i++) {
                    w.printf("%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.5f%n", track.x[i], track.z[i], track.rightX[i], track.rightZ[i],
                            track.widthRight[i], track.widthLeft[i], line.x[i], line.z[i], line.curvature[i]);
                }
            }
            try (PrintWriter w = new PrintWriter("build/sim/" + t.name + "_road.csv")) {
                for (int i = 0; i < t.cx.length; i++) w.printf("%.3f,%.3f%n", t.cx[i], t.cz[i]);
                w.printf("hw,%.3f%n", t.halfWidth);
                for (Gate g : t.gates) w.printf("g,%.2f,%.2f,%.2f,%.2f%n", g.ax(), g.az(), g.bx(), g.bz());
            }
        }
    }
}
