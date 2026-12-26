import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Borders <regions.tsv> <maps> <out>: the outline of each region, to a hundred metres or so. A line for each ring: the code,
 * then latitude and longitude of its points in 1/10 000 of a degree, each less those of the point before. Made once and kept
 * in articles/borders.tsv: borders of regions do not change from month to month.
 */
final class Borders {
    /** How far, in 1e-7 of a degree of latitude, the outline may be from the border itself. */
    private static final double OFF = 9_000;
    /** A ring smaller than this either way is not worth a word. */
    private static final int LEAST = 100_000;

    public static void main(String[] a) throws Exception {
        Map<String, Extract> read = new HashMap<>();
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of(a[0]), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\t");
            if (!read.containsKey(c[1])) {
                Extract x = new Extract(Path.of(a[1]).resolve(c[1] + ".osm.pbf").toFile());
                x.run();
                read.put(c[1], x);
            }
            Extract.Area border = read.get(c[1]).areas.stream().filter(r -> r.level == 4 && c[0].equals(r.iso)).findFirst().orElseThrow(() -> new IllegalStateException("no border of " + c[0]));
            int points = 0;
            for (int[] ring : border.rings) {
                int[] r = fewer(ring);
                if (r == null) continue;
                StringBuilder s = new StringBuilder(c[0]);
                int la = 0, lo = 0;
                for (int i = 0; i < r.length; i += 2) {
                    int y = Math.floorDiv(r[i] + 500, 1000), x = Math.floorDiv(r[i + 1] + 500, 1000);
                    s.append(i == 0 ? '\t' : ' ').append(y - la).append(' ').append(x - lo);
                    la = y;
                    lo = x;
                }
                out.add(s.toString());
                points += r.length / 2;
            }
            System.out.printf("%s: rings %d, points %d%n", c[0], border.rings.size(), points);
        }
        Files.write(Path.of(a[2]), out);
    }

    /** A ring with only the points it needs, the last one not the first again; null: too small. */
    private static int[] fewer(int[] ring) {
        int n = ring.length / 2;
        if (ring[0] == ring[2 * n - 2] && ring[1] == ring[2 * n - 1]) n--;
        int s = Integer.MAX_VALUE, w = Integer.MAX_VALUE, e = Integer.MIN_VALUE, t = Integer.MIN_VALUE, far = 0;
        double most = -1;
        double wide = Math.cos(Math.toRadians(ring[0] / 1e7));
        for (int i = 0; i < n; i++) {
            s = Math.min(s, ring[2 * i]);
            t = Math.max(t, ring[2 * i]);
            w = Math.min(w, ring[2 * i + 1]);
            e = Math.max(e, ring[2 * i + 1]);
            double d = Math.hypot(ring[2 * i] - (double) ring[0], (ring[2 * i + 1] - (double) ring[1]) * wide);
            if (d > most) {
                most = d;
                far = i;
            }
        }
        if (t - s < LEAST && e - w < LEAST) return null;
        BitSet kept = new BitSet(n + 1);
        kept.set(0);
        kept.set(far);
        Deque<int[]> left = new ArrayDeque<>(List.of(new int[]{0, far}, new int[]{far, n}));
        while (!left.isEmpty()) {
            int[] p = left.pop();
            int a = p[0], b = p[1], worst = -1;
            double off = OFF, ay = ring[2 * a], ax = ring[2 * a + 1] * wide, by = ring[2 * (b % n)], bx = ring[2 * (b % n) + 1] * wide, len = Math.hypot(by - ay, bx - ax);
            for (int i = a + 1; i < b; i++) {
                double y = ring[2 * i], x = ring[2 * i + 1] * wide;
                double k = len == 0 ? 0 : Math.max(0, Math.min(1, ((y - ay) * (by - ay) + (x - ax) * (bx - ax)) / (len * len)));
                double d = Math.hypot(y - ay - k * (by - ay), x - ax - k * (bx - ax));
                if (d > off) {
                    off = d;
                    worst = i;
                }
            }
            if (worst < 0) continue;
            kept.set(worst);
            left.push(new int[]{a, worst});
            left.push(new int[]{worst, b});
        }
        int[] out = new int[2 * kept.cardinality()];
        int c = 0;
        for (int i = kept.nextSetBit(0); i >= 0; i = kept.nextSetBit(i + 1)) {
            out[c++] = ring[2 * i];
            out[c++] = ring[2 * i + 1];
        }
        return out;
    }
}
