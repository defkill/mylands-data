import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Answers a typed address from one region's file as a phone does: only the pieces it needs are read. The app has the same
 * in its own language; what this finds is what the app is checked against.
 */
final class Find implements Closeable {
    static final int TOWNS = 0, STREETS = 1, HOUSES = 2, PLACES = 3, WORDS = 4, TOLD = 5, BARE = 6;
    /** What a word may be of, besides a settlement (0). */
    private static final int OF_STREET = 1, OF_PLACE = 2;
    private final RandomAccessFile f;
    private final long[][] at = new long[7][];
    private final int[][] packed = new int[7][], raw = new int[7][];
    /** For each piece its first record; one more at the end: how many there are. */
    final int[][] from = new int[7][];
    /** For each piece of what is told of places, the first place in it. */
    private int[] firstTold = {};
    /** For each piece of the places without a name the box they are in: south, west, north, east. */
    private int[][] boxes = {};
    private final String[] firsts, kinds, districts;
    final String code, region, date, credit;
    final String[] town;
    final int[] tKind, tLat, tLon, tStreets, tPlaces, tDistrict;
    long read;
    private final LinkedHashMap<Long, byte[]> cache = new LinkedHashMap<>(16, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Long, byte[]> e) {
            return size() > 48;
        }
    };

    private final LinkedHashMap<Integer, int[]> begins = new LinkedHashMap<>(16, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Integer, int[]> e) {
            return size() > 8;
        }
    };

    static final class In {
        final byte[] b;
        int at;
        In(byte[] b) {
            this.b = b;
        }
        int u() {
            int v = 0, s = 0;
            while (true) {
                byte x = b[at++];
                v |= (x & 0x7f) << s;
                if (x >= 0) return v;
                s += 7;
            }
        }
        int z() {
            int v = u();
            return (v >>> 1) ^ -(v & 1);
        }
        String s() {
            int n = u();
            String s = new String(b, at, n, StandardCharsets.UTF_8);
            at += n;
            return s;
        }
        void skip() {
            int n = u();
            at += n;
        }
        boolean more() {
            return at < b.length;
        }
    }
    private static byte[] unpack(byte[] z, int raw) throws IOException {
        Inflater i = new Inflater(true);
        try {
            i.setInput(z);
            byte[] o = new byte[raw];
            int n = 0;
            while (n < raw) {
                int k = i.inflate(o, n, raw - n);
                if (k == 0 && (i.finished() || i.needsInput())) throw new IOException("cut short");
                n += k;
            }
            return o;
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            i.end();
        }
    }

    Find(File file) throws IOException {
        f = new RandomAccessFile(file, "r");
        if (f.readInt() != Pack.MAGIC) throw new IOException("another file");
        int zn = f.readInt(), n = f.readInt();
        long p = 32;
        long[] start = new long[5];
        for (int i = 0; i < 5; i++) {
            start[i] = p;
            p += f.readInt();
        }
        f.seek(p);
        byte[] z = new byte[zn];
        f.readFully(z);
        In in = new In(unpack(z, n));
        for (int i = 0; i < 5; i++) pieces(in, i, start[i]);
        firsts = new String[at[WORDS].length];
        for (int i = 0; i < firsts.length; i++) firsts[i] = in.s();
        kinds = new String[in.u()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = in.s();
        districts = new String[in.u() + 1];
        districts[0] = "";
        for (int i = 1; i < districts.length; i++) districts[i] = in.s();
        code = in.s();
        region = in.s();
        date = in.s();
        credit = in.s();
        // The files made before 2026-12-28 have nothing after that.
        if (in.more()) {
            pieces(in, TOLD, p + zn);
            firstTold = new int[at[TOLD].length];
            for (int i = 0; i < firstTold.length; i++) firstTold[i] = in.u();
        }
        // Those made on that day, nothing after this.
        if (in.more()) {
            long end = p + zn;
            for (int x : packed[TOLD]) end += x;
            pieces(in, BARE, end);
            boxes = new int[at[BARE].length][4];
            for (int[] b : boxes) for (int i = 0; i < 4; i++) b[i] = in.z();
        }
        int c = from[TOWNS][at[TOWNS].length];
        town = new String[c];
        tKind = new int[c];
        tLat = new int[c];
        tLon = new int[c];
        tStreets = new int[c + 1];
        tPlaces = new int[c + 1];
        tDistrict = new int[c];
        for (int j = 0, k = 0; j < at[TOWNS].length; j++) {
            In t = new In(piece(TOWNS, j));
            int la = 0, lo = 0;
            while (t.more()) {
                town[k] = t.s();
                tKind[k] = t.u();
                tLat[k] = la += t.z();
                tLon[k] = lo += t.z();
                tStreets[k + 1] = tStreets[k] + t.u();
                tPlaces[k + 1] = tPlaces[k] + t.u();
                tDistrict[k] = t.u();
                k++;
            }
        }
    }
    private void pieces(In in, int what, long start) {
        int c = in.u();
        at[what] = new long[c];
        packed[what] = new int[c];
        raw[what] = new int[c];
        from[what] = new int[c + 1];
        for (int j = 0; j < c; j++) {
            packed[what][j] = in.u();
            raw[what][j] = in.u();
            from[what][j + 1] = from[what][j] + in.u();
            at[what][j] = start;
            start += packed[what][j];
        }
    }
    public void close() throws IOException {
        f.close();
    }

    byte[] piece(int what, int i) throws IOException {
        long key = (long) what << 32 | i;
        byte[] b = cache.get(key);
        if (b != null) return b;
        byte[] z = new byte[packed[what][i]];
        f.seek(at[what][i]);
        f.readFully(z);
        read += z.length;
        b = unpack(z, raw[what][i]);
        cache.put(key, b);
        return b;
    }
    private int pieceOf(int what, int record) {
        int i = Arrays.binarySearch(from[what], record);
        return i < 0 ? -i - 2 : i;
    }
    /** Whose is record [no], by where each one's records begin. */
    private static int owner(int[] starts, int no) {
        int i = Arrays.binarySearch(starts, no);
        if (i < 0) return -i - 2;
        // Those before it with none of their own begin at the same place.
        while (starts[i + 1] == no) i++;
        return i;
    }

    // --- words

    /**
     * Where a word stands, and every word beginning with it: settlements, streets, places; and where it stands whole. [off]: how much less
     * likely it is that this word was meant, when what was typed may stand for several.
     */
    private record Found(String word, int off, int[][] all, int[][] whole) {
        boolean nowhere() {
            return all[0].length + all[1].length + all[2].length == 0;
        }
    }
    /** The words one typed may stand for, the likeliest first, and where any of them stands. */
    private record Where(List<Found> of, int[][] all) {
        /** The likeliest of them that record [no] has. */
        Found in(int what, int no) {
            for (Found f : of) if (Find.in(f.all[what], no)) return f;
            return null;
        }
    }

    private Where where(String word, boolean cases) throws IOException {
        List<Latin.Reading> as = new ArrayList<>(List.of(new Latin.Reading(word, 0)));
        if (Latin.is(word)) as.addAll(Latin.readings(word));
        List<Found> of = new ArrayList<>();
        for (Latin.Reading r : as) add(of, found(cases ? Names.stem(r.word()) : r.word(), r.word(), r.off() + (cases ? 5 : 0)));
        // «Зеленая» where only «Зелена» is known: the endings of Russian adjectives.
        if (of.isEmpty()) for (Latin.Reading r : as) if (Names.adjective(r.word())) add(of, found(Names.stem(r.word()), r.word(), r.off()));
        int[][] all = new int[3][];
        for (int k = 0; k < 3; k++) {
            List<int[]> l = new ArrayList<>();
            for (Found f : of) if (f.all[k].length > 0) l.add(f.all[k]);
            all[k] = union(l);
        }
        return new Where(of, all);
    }
    private static void add(List<Found> of, Found f) {
        if (!f.nowhere()) of.add(f);
    }
    private Found found(String word, String whole, int off) throws IOException {
        // A word of one or two letters, or a number, is looked for as it is.
        boolean begins = word.length() >= 3 && !Names.digits(word);
        int i = Arrays.binarySearch(firsts, word);
        if (i < 0) i = Math.max(0, -i - 2);
        List<List<int[]>> all = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        int[][] exact = {new int[0], new int[0], new int[0]};
        int hits = 0;
        out: for (; i < firsts.length; i++) {
            In in = new In(piece(WORDS, i));
            String w = "";
            while (in.more()) {
                int c = in.u();
                w = w.substring(0, c) + in.s();
                boolean is = begins ? w.startsWith(word) : w.equals(word);
                for (int k = 0; k < 3; k++) {
                    int n = in.u();
                    if (!is) {
                        for (int j = 0; j < n; j++) in.u();
                        continue;
                    }
                    int[] l = new int[n];
                    for (int j = 0, q = 0; j < n; j++) l[j] = q += in.u();
                    if (n > 0) all.get(k).add(l);
                    if (w.equals(whole)) exact[k] = l;
                }
                if (is && ++hits > 4000 || !is && w.compareTo(word) > 0) break out;
            }
        }
        int[][] o = new int[3][];
        for (int k = 0; k < 3; k++) o[k] = union(all.get(k));
        return new Found(whole, off, o, exact);
    }
    private static int[] union(List<int[]> l) {
        if (l.size() == 1) return l.get(0);
        int n = 0;
        for (int[] x : l) n += x.length;
        int[] m = new int[n];
        n = 0;
        for (int[] x : l) {
            System.arraycopy(x, 0, m, n, x.length);
            n += x.length;
        }
        Arrays.sort(m);
        int u = 0;
        for (int j = 0; j < n; j++) if (j == 0 || m[j] != m[j - 1]) m[u++] = m[j];
        return Arrays.copyOf(m, u);
    }
    private static boolean in(int[] sorted, int v) {
        return Arrays.binarySearch(sorted, v) >= 0;
    }
    private static int[] both(int[] a, int[] b) {
        if (a.length > b.length) return both(b, a);
        int[] o = new int[a.length];
        int n = 0;
        for (int x : a) if (in(b, x)) o[n++] = x;
        return Arrays.copyOf(o, n);
    }

    // --- records

    private record Street(String name, String old, String part, int town, int lat, int lon, int houses, int wikidata) {}
    private Street street(int no) throws IOException {
        int p = pieceOf(STREETS, no);
        In in = new In(piece(STREETS, p));
        for (int i = from[STREETS][p]; i < no; i++) {
            in.skip();
            in.skip();
            in.skip();
            in.u();
            in.u();
            in.u();
            in.u();
        }
        int t = owner(tStreets, no);
        return new Street(in.s(), in.s(), in.s(), t, tLat[t] + in.z(), tLon[t] + in.z(), in.u(), in.u());
    }

    /** For piece [p] of the houses: where in it each street's begin. */
    private int[] begins(int p) throws IOException {
        int[] had = begins.get(p);
        if (had != null) return had;
        int first = from[HOUSES][p], end = from[HOUSES][p + 1];
        int[] out = new int[end - first];
        In h = new In(piece(HOUSES, p));
        for (int q = pieceOf(STREETS, first); q < at[STREETS].length && from[STREETS][q] < end; q++) {
            In in = new In(piece(STREETS, q));
            for (int j = from[STREETS][q]; j < from[STREETS][q + 1] && j < end; j++) {
                in.skip();
                in.skip();
                in.skip();
                in.u();
                in.u();
                int n = in.u();
                in.u();
                if (j < first) continue;
                out[j - first] = h.at;
                for (; n > 0; n--) {
                    if ((h.u() & 1) == 1) h.skip();
                    h.u();
                    h.u();
                }
            }
        }
        begins.put(p, out);
        return out;
    }

    private record House(String number, int lat, int lon) {}
    /** The houses of a street with this very number, else those whose number goes on from it: «12» — «12а», «12/1». */
    private List<House> houses(int no, Street s, String number, String alike) throws IOException {
        List<House> whole = new ArrayList<>(), longer = new ArrayList<>();
        if (s.houses == 0) return whole;
        int p = pieceOf(HOUSES, no);
        In in = new In(piece(HOUSES, p));
        in.at = begins(p)[no - from[HOUSES][p]];
        int n = 0, la = s.lat, lo = s.lon, want = Names.number(number);
        for (int j = 0; j < s.houses; j++) {
            int k = in.u();
            n += k >>> 1;
            String tail = (k & 1) == 1 ? in.s() : "";
            la += in.z();
            lo += in.z();
            if (n > want) break;
            if (n < want) continue;
            String full = n == 0 ? tail : n + tail, as = Names.house(full);
            if (as.equals(number) || as.equals(alike)) whole.add(new House(full, la, lo));
            // «12/1» is no beginning of «12/14».
            else if (as.startsWith(number) && !Character.isDigit(as.charAt(number.length()))) longer.add(new House(full, la, lo));
        }
        return whole.isEmpty() ? longer : whole;
    }

    private record Place(String name, String kind, int town, int lat, int lon, int wikidata, int street, String number) {}
    private Place place(int no) throws IOException {
        int p = pieceOf(PLACES, no);
        In in = new In(piece(PLACES, p));
        int t = 0;
        for (int i = from[PLACES][p]; i < no; i++) {
            in.skip();
            in.u();
            t += in.u();
            in.u();
            in.u();
            in.u();
            if (in.u() != 0) in.skip();
        }
        String name = in.s(), kind = kinds[in.u()];
        t += in.u();
        int la = tLat[t] + in.z(), lo = tLon[t] + in.z(), wikidata = in.u(), s = in.u();
        return new Place(name, kind, t, la, lo, wikidata, s - 1, s == 0 ? "" : in.s());
    }

    /** How many things may be told of a place. */
    private static final int THINGS = 6;
    private static String[] things(In in) {
        String[] out = new String[THINGS];
        Arrays.fill(out, "");
        int has = in.u();
        // More may be told one day: each thing is a string.
        for (int i = 0; has >> i != 0; i++) if ((has >> i & 1) == 1) {
            String s = in.s();
            if (i < THINGS) out[i] = s;
        }
        return out;
    }

    /** What is told of a place: its hours, phones, own site, a link, the day that was last looked at, and tags of the map, one a line; null: nothing. */
    String[] told(int place) throws IOException {
        int p = Arrays.binarySearch(firstTold, place);
        if (p < 0) p = -p - 2;
        if (p < 0) return null;
        In in = new In(piece(TOLD, p));
        for (int no = 0; in.more(); ) {
            no += in.u();
            if (no > place) return null;
            String[] out = things(in);
            if (no == place) return out;
        }
        return null;
    }

    /** Those without a name in a box, in the order they lie; [what] of each is "". */
    List<Hit> nameless(double south, double west, double north, double east) throws IOException {
        List<Hit> out = new ArrayList<>();
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i][0] / 1e5 > north || boxes[i][1] / 1e5 > east || boxes[i][2] / 1e5 < south || boxes[i][3] / 1e5 < west) continue;
            In in = new In(piece(BARE, i));
            for (int la = 0, lo = 0, t = 0; in.more(); ) {
                String kind = kinds[in.u()];
                la += in.z();
                lo += in.z();
                t += in.z();
                int s = in.u();
                String number = s == 0 ? "" : in.s();
                String[] told = things(in);
                if (la / 1e5 < south || la / 1e5 > north || lo / 1e5 < west || lo / 1e5 > east) continue;
                out.add(new Hit("", (t == 0 ? "" : town(t - 1)) + (s == 0 ? "" : ", " + street(s - 1).name + ", " + number), kind, "", la / 1e5, lo / 1e5, 0, false, 0, told));
            }
        }
        return out;
    }

    // --- looking

    /**
     * [what] is there: a street with the number of a house, a street, a place; [where]: its settlement, with the part of it
     * where that tells it from another; [note]: «house», «street» — no such house, or none asked —, else the kind of place;
     * [old]: what the street was called, or what else the place is or was, when that is what was typed; [less]: not all that was typed is there; [wikidata]: the
     * number there of the street or the place, 0: not known, or a house.
     */
    record Hit(String what, String where, String note, String old, double lat, double lon, double score, boolean less, int wikidata, String[] told) {
        Hit(String what, String where, String note, String old, double lat, double lon, double score, boolean less, int wikidata) {
            this(what, where, note, old, lat, lon, score, less, wikidata, null);
        }
    }

    /** What [typed] finds, the likeliest first; nearer to [lat], [lon] is better, unless they are NaN. */
    List<Hit> find(String typed, double lat, double lon, int most) throws IOException {
        List<Query> all = Query.read(typed);
        List<Hit> hits = new ArrayList<>();
        for (Query q : all) look(q, lat, lon, false, false, hits);
        // «Леся Українка 26», «Lesya Ukrainka Blvd»: it is «бульвар Лесі Українки».
        boolean street = hits.stream().anyMatch(h -> h.note.equals("street") || h.note.equals("house"));
        if (!street) for (Query q : all) if (hits.isEmpty() || q.number != null || q.kind != 0) look(q, lat, lon, true, false, hits);
        if (hits.isEmpty()) for (Query q : all) {
            Query l = q.looser();
            if (l != null) look(l, lat, lon, false, true, hits);
            if (!hits.isEmpty()) break;
        }
        if (hits.isEmpty()) for (Query q : all) {
            // One word too many, or one that is not known: without it.
            for (int i = 0; i < q.words.size() && q.words.size() > 1; i++) {
                List<String> w = new ArrayList<>(q.words);
                w.remove(i);
                look(new Query(w, q.number, q.alike, q.kind, q.doubt + 15), lat, lon, false, true, hits);
            }
            if (!hits.isEmpty()) break;
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        List<Hit> out = new ArrayList<>();
        Set<String> had = new HashSet<>();
        for (Hit h : hits) if (out.size() < most && had.add(h.what + "|" + h.lat + "|" + h.lon)) out.add(h);
        return out;
    }

    /** The records of [what] that hold all the words of a query, some of which may name their settlement. */
    private TreeSet<Integer> holding(int what, Where[] w, int[] starts) {
        TreeSet<Integer> found = new TreeSet<>();
        for (int mask = 1; mask < 1 << w.length; mask++) {
            int[] s = null, t = null;
            for (int i = 0; i < w.length; i++) if ((mask >> i & 1) == 1) s = s == null ? w[i].all[what] : both(s, w[i].all[what]);
            else t = t == null ? w[i].all[0] : both(t, w[i].all[0]);
            if (s.length == 0) continue;
            if (t == null) for (int x : s) found.add(x);
            else for (int x : t) {
                int a = Arrays.binarySearch(s, starts[x]);
                if (a < 0) a = -a - 1;
                for (; a < s.length && s[a] < starts[x + 1]; a++) found.add(s[a]);
            }
        }
        return found;
    }
    /** Those in the settlements that are the nearest and the largest. */
    private List<Integer> best(TreeSet<Integer> found, int[] starts, double lat, double lon) {
        Map<Integer, List<Integer>> by = new HashMap<>();
        for (int x : found) by.computeIfAbsent(owner(starts, x), k -> new ArrayList<>()).add(x);
        record Town(List<Integer> of, double how) {}
        List<Town> towns = new ArrayList<>();
        by.forEach((t, l) -> towns.add(new Town(l, near(tLat[t], tLon[t], lat, lon) - 3 * tKind[t])));
        towns.sort(Comparator.comparingDouble(Town::how).reversed().thenComparing(t -> t.of.get(0)));
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < towns.size() && i < 60 && out.size() < 500; i++) out.addAll(towns.get(i).of);
        return out;
    }

    /** What [q] finds, into [hits]; [cases]: its words in whatever case they stand there. */
    private void look(Query q, double lat, double lon, boolean cases, boolean less, List<Hit> hits) throws IOException {
        Where[] w = new Where[q.words.size()];
        for (int i = 0; i < w.length; i++) w[i] = where(q.words.get(i), cases);
        TreeSet<Integer> streets = holding(OF_STREET, w, tStreets);
        if (q.number != null) {
            // «Село 7»: a village without streets.
            int[] t = null;
            for (Where x : w) t = t == null ? x.all[0] : both(t, x.all[0]);
            for (int x : t) if (tStreets[x] < tStreets[x + 1] && street(tStreets[x]).name.isEmpty()) streets.add(tStreets[x]);
        }
        for (int no : best(streets, tStreets, lat, lon)) {
            Street s = street(no);
            // The words typed that are of the street, not of its settlement or of the part of it.
            List<String> own = new ArrayList<>(), part = Names.words(s.part), said = new ArrayList<>(q.words);
            int whole = 0, telling = 0, begun = 0, of = 0, off = 0;
            for (int i = 0; i < w.length; i++) {
                Found f = w[i].in(OF_STREET, no);
                if (f == null) {
                    f = w[i].in(0, s.town);
                    if (f != null) off += f.off;
                    continue;
                }
                String x = f.word;
                said.set(i, x);
                off += f.off;
                if (begins(part, x) && !begins(Names.words(s.name + " " + s.old), x)) {
                    of++;
                    continue;
                }
                own.add(x);
                boolean is = in(f.whole[OF_STREET], no);
                if (is) whole++;
                if (!Names.KINDS.containsKey(x)) {
                    begun++;
                    if (is) telling++;
                }
            }
            // «Троєщина»: the part itself is meant, not every street of it.
            if (of > 0 && own.isEmpty()) continue;
            String old = old(s, own);
            List<String> name = Names.words(old.isEmpty() ? s.name : old), tell = Names.telling(name);
            double score = 20 - q.doubt - off - 3 * tKind[s.town] + 2 * whole + 4 * of + near(s.lat, s.lon, lat, lon) - (old.isEmpty() ? 0 : 2);
            // All of its name typed, not a part of it.
            if (tell.isEmpty() ? whole > 0 : telling >= tell.size()) score += 4;
            else if (begun >= tell.size() && begun > 0) score += 2;
            int kind = Names.kind(name);
            if (q.kind != 0 && kind != 0) score += q.kind == kind ? 4 : -4;
            else if (kind == Names.STREET) score += 1;
            if (q.number == null && beside(said, name)) score += 35;
            String where = town(s.town) + (s.part.isEmpty() ? "" : ", " + s.part);
            if (q.number == null) {
                if (!s.name.isEmpty()) hits.add(new Hit(s.name, where, "street", old, s.lat / 1e5, s.lon / 1e5, score, less, s.wikidata));
                continue;
            }
            List<House> h = houses(no, s, q.number, q.alike);
            int block = q.number.indexOf('к');
            // «12 к2» where only 12 is known.
            if (h.isEmpty() && block > 0) h = houses(no, s, q.number.substring(0, block), null);
            if (h.isEmpty() && !s.name.isEmpty()) hits.add(new Hit(s.name, where, "street", old, s.lat / 1e5, s.lon / 1e5, score - 25, less, s.wikidata));
            for (House x : h.subList(0, Math.min(4, h.size()))) hits.add(new Hit((s.name.isEmpty() ? town[s.town] : s.name) + ", " + x.number, where, "house", old, x.lat / 1e5, x.lon / 1e5,
                    score + (Names.house(x.number).equals(q.number) ? 30 : Names.house(x.number).equals(q.alike) ? 28 : 20) - near(s.lat, s.lon, lat, lon) + near(x.lat, x.lon, lat, lon), less, 0));
        }
        if (q.number != null) return;
        for (int no : best(holding(OF_PLACE, w, tPlaces), tPlaces, lat, lon)) {
            Place p = place(no);
            String[] told = told(no);
            int whole = 0, begun = 0, off = 0;
            List<String> own = new ArrayList<>();
            for (Where x : w) {
                Found f = x.in(OF_PLACE, no);
                if (f != null) {
                    own.add(f.word);
                    begun++;
                    if (in(f.whole[OF_PLACE], no)) whole++;
                } else f = x.in(0, p.town);
                if (f != null) off += f.off;
            }
            String other = told == null ? "" : other(p.name, told[THINGS - 1], own);
            int size = Names.words(other.isEmpty() ? p.name : other).size();
            double score = 14 - q.doubt - off + near(p.lat, p.lon, lat, lon) - (other.isEmpty() ? 0 : 2);
            score += 2 * whole + (whole >= size ? 6 : begun >= size ? 2 : 0);
            // A part of a town, a peak, a lake: more than a shop of the name.
            if (p.kind.startsWith("place=") || p.kind.startsWith("natural=")) score += 4;
            String address = p.street < 0 ? "" : street(p.street).name;
            if (!p.number.isEmpty()) address = address.isEmpty() ? p.number : address + ", " + p.number;
            hits.add(new Hit(p.name, town(p.town) + (address.isEmpty() ? "" : ", " + address), p.kind, other, p.lat / 1e5, p.lon / 1e5, score, less, p.wikidata, told));
        }
    }

    /** A settlement as it is told: with its district where the region has another of the name. */
    private String town(int no) {
        boolean two = no > 0 && town[no - 1].equals(town[no]) || no + 1 < town.length && town[no + 1].equals(town[no]);
        return two && tDistrict[no] != 0 ? town[no] + " (" + districts[tDistrict[no]] + ")" : town[no];
    }

    /** Which of the names a street had before is the one typed; "": what was typed is its name now, or it had no other. */
    private static String old(Street s, List<String> typed) {
        if (s.old.isEmpty() || like(typed, Names.words(s.name)) > 0 || typed.stream().allMatch(Latin::is)) return "";
        String best = "";
        int most = -1;
        for (String o : s.old.split(", ")) {
            int n = like(typed, Names.words(o));
            if (n > most) {
                most = n;
                best = o;
            }
        }
        return best;
    }
    /** Which of the other names of a place, among the map's [tags] of it, is the one typed; "": none of them is more like it than its name. */
    private static String other(String name, String tags, List<String> typed) {
        if (tags.isEmpty()) return "";
        String best = "";
        int most = like(typed, Names.words(name));
        for (String l : tags.split("\n")) {
            int e = l.indexOf('=');
            if (e < 0 || !l.startsWith("_name", e - 5)) continue;
            for (String o : l.substring(e + 1).split(", |;")) {
                int n = like(typed, Names.words(o));
                if (n > most) {
                    most = n;
                    best = o.strip();
                }
            }
        }
        return best;
    }
    /** How many of the words typed are like one of a name: in the other language they differ in their ends. */
    private static int like(List<String> typed, List<String> name) {
        int n = 0;
        for (String t : typed) for (String x : name) {
            int c = 0;
            while (c < t.length() && c < x.length() && t.charAt(c) == x.charAt(c)) c++;
            if (Names.whole(x).equals(t) || c >= 3 || c == x.length() || c == t.length() && !Names.digits(t)) {
                n++;
                break;
            }
        }
        return n;
    }

    private static boolean begins(List<String> name, String typed) {
        for (String x : name) if (x.startsWith(typed)) return true;
        return false;
    }
    /** «8 Березня» typed so, and standing so in the name: its number is no house's. */
    private static boolean beside(List<String> typed, List<String> name) {
        for (int i = 0; i + 1 < typed.size(); i++) if (Names.digits(typed.get(i))) {
            int j = name.indexOf(typed.get(i));
            if (j >= 0 && j + 1 < name.size() && name.get(j + 1).startsWith(typed.get(i + 1))) return true;
        }
        return false;
    }

    /** Nearer is better: nothing off at the place itself, two for each doubling past a kilometre. */
    private static double near(int la, int lo, double lat, double lon) {
        if (Double.isNaN(lat)) return 0;
        double dy = (la / 1e5 - lat) * 111.32, dx = (lo / 1e5 - lon) * 111.32 * Math.cos(Math.toRadians(lat));
        return -2 * Math.log(1 + Math.hypot(dx, dy)) / Math.log(2);
    }

    /** Find <file> <lat,lon or -> <what is typed>... */
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        try (Find x = new Find(new File(a[0]))) {
            System.out.printf("%s, %s, %s; opened in %.1f ms, %d KB read%n", x.region, x.date, x.credit, (System.nanoTime() - t0) / 1e6, x.read >> 10);
            double lat = Double.NaN, lon = Double.NaN;
            if (!a[1].equals("-")) {
                lat = Double.parseDouble(a[1].split(",")[0]);
                lon = Double.parseDouble(a[1].split(",")[1]);
            }
            for (int i = 2; i < a.length; i++) {
                x.read = 0;
                long t = System.nanoTime();
                List<Hit> h = x.find(a[i], lat, lon, 6);
                System.out.printf("«%s»  %.1f ms, %d KB%n", a[i], (System.nanoTime() - t) / 1e6, x.read >> 10);
                for (Hit o : h) System.out.printf("   %-46s %-30s %-20s %-30s %.5f, %.5f  %.1f%n", o.what, o.where, o.note, o.old, o.lat, o.lon, o.score);
            }
        }
    }
}
