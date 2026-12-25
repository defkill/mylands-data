import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

/**
 * Check <folder of Build>: looks in the files it made for houses taken at random, typed the ways people type them, and for
 * a list of well-known addresses. Fails when fewer are found than the program is known to find: then either the
 * map has changed so that it is no longer read right, or the program is broken.
 */
final class Check {
    private record House(String code, String town, String townRu, String street, String ru, String old, String number, double lat, double lon) {}
    private record Way(String name, Function<House, String> typed, boolean near, double first, double five) {}

    /** What must be the first answer in the file of its region: typed, from where, and what the name of the house holds. */
    private static final String[][] KNOWN = {
            {"UA-30", "Хрещатик 36", "50.45,30.52", "вулиця Хрещатик, 36"},
            {"UA-30", "Крещатик 36", "50.45,30.52", "вулиця Хрещатик, 36"},
            {"UA-30", "ул. Горького, 50, Киев", "50.45,30.52", "вулиця Антоновича, 50"},
            {"UA-30", "Большая Васильковская 72", "50.45,30.52", "Велика Васильківська вулиця, 72"},
            {"UA-46", "пл. Ринок 1", "49.84,24.03", "площа Ринок, 1"},
            {"UA-46", "Львів, вул. Городоцька, 100", "-", "Городоцька вулиця, 100"},
            {"UA-51", "Дерибасівська 16", "46.48,30.73", "Дерибасівська вулиця, 16"},
            {"UA-51", "Одесса, ул. Дерибасовская 16", "-", "Дерибасівська вулиця, 16"},
            {"UA-63", "Сумская 64 Харьков", "-", "Сумська вулиця, 64"},
            {"UA-12", "Дніпро, проспект Дмитра Яворницького, буд. 50", "-", "проспект Дмитра Яворницького, 50"},
            {"UA-12", "проспект Карла Маркса 50", "48.46,35.05", "проспект Дмитра Яворницького, 50"},
            {"UA-12", "Кривий Ріг, вул. Соборності 21", "-", "вулиця Соборності, 21"},
            {"UA-53", "Полтава Соборності 36", "-", "вулиця Соборності, 36"},
    };

    public static void main(String[] a) throws Exception {
        Path in = Path.of(a[0]);
        Map<String, List<House>> by = new TreeMap<>();
        for (String l : Files.readAllLines(in.resolve("samples.tsv"), StandardCharsets.UTF_8)) {
            String[] c = l.split("\t", -1);
            by.computeIfAbsent(c[0], k -> new ArrayList<>()).add(new House(c[0], c[1], c[2], c[3], c[4], c[5], c[6], Double.parseDouble(c[7]), Double.parseDouble(c[8])));
        }
        boolean show = a.length > 1;
        List<Way> ways = List.of(
                new Way("settlement, street, number", h -> h.town + ", " + h.street + ", " + h.number, false, .95, .97),
                new Way("street and number, near", h -> h.street.isEmpty() ? null : h.street + " " + h.number, true, .93, .97),
                new Way("in Russian, near", h -> h.ru.isEmpty() ? null : h.ru + " " + h.number, true, .90, .96),
                new Way("settlement in Russian too", h -> h.ru.isEmpty() || h.townRu.isEmpty() ? null : h.townRu + " " + h.ru + " " + h.number, false, .90, .95),
                new Way("as it was called before, near", h -> h.old.isEmpty() || h.old.contains(",") ? null : h.old + " " + h.number, true, .85, .93),
                new Way("the start of its word, near", h -> begun(h.street) == null ? null : begun(h.street) + " " + h.number, true, .60, .85));
        int[][] n = new int[ways.size()][3];
        List<Double> took = Collections.synchronizedList(new ArrayList<>());
        by.entrySet().parallelStream().forEach(e -> {
            try (Find f = new Find(in.resolve(e.getKey() + ".mla").toFile())) {
                for (int w = 0; w < ways.size(); w++) for (House h : e.getValue()) {
                    String typed = ways.get(w).typed.apply(h);
                    if (typed == null) continue;
                    long t = System.nanoTime();
                    // Someone about two kilometres away.
                    List<Find.Hit> hits = ways.get(w).near ? f.find(typed, h.lat + .012, h.lon + .015, 5) : f.find(typed, Double.NaN, Double.NaN, 5);
                    took.add((System.nanoTime() - t) / 1e6);
                    int at = -1;
                    for (int i = 0; i < hits.size() && at < 0; i++) if (hits.get(i).note().equals("house") && Gather.metres((int) (hits.get(i).lat() * 1e7), (int) (hits.get(i).lon() * 1e7), (int) (h.lat * 1e7), (int) (h.lon * 1e7)) < 160) at = i;
                    synchronized (n) {
                        n[w][0]++;
                        if (at == 0) n[w][1]++;
                        if (at >= 0) n[w][2]++;
                    }
                    if (show && at != 0 && a[1].equals(Integer.toString(w))) System.out.println("  " + (at < 0 ? "none " : (at + 1) + "    ") + e.getKey() + " " + typed + "  →  " + (hits.isEmpty() ? "" : hits.get(0).what() + " | " + hits.get(0).where()));
                }
            } catch (IOException x) {
                throw new UncheckedIOException(x);
            }
        });
        boolean well = true;
        for (int w = 0; w < ways.size(); w++) {
            double first = n[w][1] / (double) n[w][0], five = n[w][2] / (double) n[w][0];
            boolean ok = first >= ways.get(w).first && five >= ways.get(w).five;
            well &= ok;
            System.out.printf(Locale.ROOT, "%-32s %6d asked: first %.1f %%, in the first five %.1f %%%s%n", ways.get(w).name, n[w][0], first * 100, five * 100, ok ? "" : "  — TOO FEW");
        }
        Collections.sort(took);
        System.out.printf(Locale.ROOT, "%.2f ms each, %.2f ms in 95 of 100, %.1f ms at most%n", took.stream().mapToDouble(x -> x).average().orElse(0), took.get(took.size() * 95 / 100), took.get(took.size() - 1));
        for (String[] k : KNOWN) {
            Path p = in.resolve(k[0] + ".mla");
            if (!Files.exists(p)) continue;
            try (Find f = new Find(p.toFile())) {
                String[] c = k[2].split(",");
                List<Find.Hit> h = k[2].equals("-") ? f.find(k[1], Double.NaN, Double.NaN, 3) : f.find(k[1], Double.parseDouble(c[0]), Double.parseDouble(c[1]), 3);
                if (!h.isEmpty() && h.get(0).what().equals(k[3])) continue;
                System.out.println("«" + k[1] + "» in " + k[0] + " finds " + (h.isEmpty() ? "nothing" : h.get(0).what() + " | " + h.get(0).where()) + ", not " + k[3]);
                well = false;
            }
        }
        if (!well) {
            System.out.println("NOT WELL");
            System.exit(1);
        }
    }

    /** The first four letters of the longest word that tells of the street. */
    private static String begun(String street) {
        String best = "";
        for (String w : Names.telling(Names.words(street))) if (w.length() > best.length() && !Names.digits(w)) best = w;
        return best.length() < 6 ? null : best.substring(0, 5);
    }
}
