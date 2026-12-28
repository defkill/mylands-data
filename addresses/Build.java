import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/**
 * Build <regions.tsv> <maps> <new empty folder>: for each region its file, and beside them counts.tsv, what is in
 * each; settlements.csv, all of them; samples.tsv, houses taken at random to be looked for by [Check].
 */
final class Build {
    private record Region(String code, String map, String name, Gather found, String date) {}

    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        Path maps = Path.of(a[1]), out = Files.createDirectories(Path.of(a[2]));
        try (var l = Files.list(out)) {
            if (l.findAny().isPresent()) throw new IOException(out + " is not empty");
        }
        List<Region> regions = new ArrayList<>();
        Map<String, Gather> read = new HashMap<>();
        Map<String, String> dates = new HashMap<>();
        for (String line : Files.readAllLines(Path.of(a[0]), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\t");
            Path map = maps.resolve(c[1] + ".osm.pbf");
            if (!Files.exists(map)) {
                if (a.length > 3 && a[3].equals("--some")) continue;
                throw new IOException("no map of " + c[0] + ": " + map);
            }
            if (!read.containsKey(c[1])) {
                Extract x = new Extract(map.toFile());
                x.run();
                read.put(c[1], new Gather(x));
                long when = Pbf.when(map.toFile());
                dates.put(c[1], when == 0 ? "" : LocalDate.ofInstant(Instant.ofEpochSecond(when), ZoneOffset.UTC).toString());
            }
            regions.add(new Region(c[0], c[1], c[2], read.get(c[1]), dates.get(c[1])));
        }
        System.out.printf("read in %.0f s%n", (System.nanoTime() - t0) / 1e9);
        Map<Region, List<Gather.Town>> own = new LinkedHashMap<>();
        Russian towns = new Russian(), streets = new Russian();
        for (Region r : regions) {
            List<Gather.Town> l = new ArrayList<>();
            for (Gather.Town t : r.found.towns) if (t.region >= 0 && r.code.equals(r.found.regions.get(t.region).iso)) l.add(t);
            if (l.isEmpty()) throw new IOException("nothing of " + r.code + " in its map: is its border there?");
            own.put(r, l);
            for (Gather.Town t : l) {
                if (!t.ru.isEmpty()) towns.learn(Names.words(t.name), Names.words(t.ru));
                for (Gather.Street s : t.streets) {
                    if (!s.ru.isEmpty()) streets.learn(Names.telling(Names.words(s.name)), Names.telling(Names.words(s.ru)));
                    if (!s.old.isEmpty() && !s.oldRu.isEmpty()) streets.learn(Names.telling(Names.words(s.old)), Names.telling(Names.words(s.oldRu)));
                }
            }
        }
        List<String> counts = new ArrayList<>(List.of("code\tdate\tbytes\tsettlements\tstreets\thouses\tplaces\ttold\tnameless")), samples = new ArrayList<>();
        long[] all = new long[7];
        for (Map.Entry<Region, List<Gather.Town>> e : own.entrySet()) {
            Region r = e.getKey();
            Path f = out.resolve(r.code + ".mla");
            sample(samples, r.code, e.getValue(), 400);
            Pack.Told t = Pack.write(f.toFile(), r.code, r.name, r.date, e.getValue(), nameless(r), r.found.about, towns, streets);
            long[] n = {Files.size(f), t.settlements(), t.streets(), t.houses(), t.places(), t.told(), t.nameless()};
            counts.add(r.code + "\t" + r.date + "\t" + n[0] + "\t" + n[1] + "\t" + n[2] + "\t" + n[3] + "\t" + n[4] + "\t" + n[5] + "\t" + n[6]);
            for (int i = 0; i < 7; i++) all[i] += n[i];
        }
        Files.write(out.resolve("counts.tsv"), counts);
        Files.write(out.resolve("samples.tsv"), samples);
        settlements(out.resolve("settlements.csv"), own, towns);
        System.out.printf("%d files, %,d KB: settlements %,d, streets %,d, houses %,d, places %,d, %,d of them with their hours, phones or site; without a name %,d; %.0f s%n", own.size(), all[0] >> 10, all[1], all[2], all[3], all[4], all[5], all[6],
                (System.nanoTime() - t0) / 1e9);
    }

    private static List<Gather.Place> nameless(Region r) {
        List<Gather.Place> out = new ArrayList<>();
        r.found.nameless.forEach((i, l) -> {
            if (r.code.equals(r.found.regions.get(i).iso)) out.addAll(l);
        });
        return out;
    }

    /** Every settlement: the larger first, so that the first of a name is the one meant by it alone. */
    private static void settlements(Path f, Map<Region, List<Gather.Town>> own, Russian learned) throws IOException {
        record Row(Gather.Town t, String region) {}
        List<Row> rows = new ArrayList<>();
        own.forEach((r, l) -> l.forEach(t -> rows.add(new Row(t, r.name))));
        rows.sort(Comparator.comparingInt((Row r) -> r.t.kind).thenComparing(r -> -r.t.people).thenComparing(r -> r.t.name).thenComparing(Row::region).thenComparing(r -> r.t.lat).thenComparing(r -> r.t.lon));
        List<String> out = new ArrayList<>(List.of("name,oblast,latitude,longitude,ru,old,kind,raion,wikidata"));
        for (Row r : rows) {
            String ru = r.t.ru;
            if (ru.isEmpty()) ru = Objects.requireNonNullElse(learned.name(Names.words(r.t.name)), "");
            // Only where it says something the Ukrainian name does not.
            if (Names.fold(ru).equals(Names.fold(r.t.name))) ru = "";
            out.add(String.join(",", r.t.name, r.region, coordinate(r.t.lat), coordinate(r.t.lon), ru, String.join("|", r.t.old), Integer.toString(r.t.kind), r.t.district,
                    r.t.wikidata == 0 ? "" : "Q" + r.t.wikidata));
        }
        Files.write(f, out);
    }
    static String coordinate(int e7) {
        return String.format(Locale.ROOT, "%.4f", e7 / 1e7);
    }

    /** [n] houses of a region taken at random, the same ones each time: what they are called, and where they are. */
    private static void sample(List<String> out, String code, List<Gather.Town> towns, int n) {
        Random z = new Random(7);
        List<String> rows = new ArrayList<>();
        int seen = 0;
        for (Gather.Town t : towns) for (Gather.Street s : t.streets) for (Gather.House h : s.houses) {
            int at = seen++ < n ? rows.size() : z.nextInt(seen);
            if (at >= n) continue;
            String row = String.join("\t", code, t.name, t.ru, s.name, s.ru, s.old, h.number(), Double.toString(h.lat() / 1e7), Double.toString(h.lon() / 1e7));
            if (at == rows.size()) rows.add(row);
            else rows.set(at, row);
        }
        out.addAll(rows);
    }
}
