import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

/** What an address search needs out of an .osm.pbf: houses, streets, settlements and named places, each with where it is. */
final class Extract {
    static final String[] KEYS = {"name", "name:uk", "name:ru", "old_name", "old_name:uk", "old_name:ru", "highway", "place", "addr:housenumber",
            "addr:street", "addr:place", "addr:city", "boundary", "admin_level", "amenity", "shop", "tourism", "historic", "leisure", "office",
            "railway", "public_transport", "natural", "craft", "healthcare", "man_made", "aeroway", "waterway", "type", "population", "ISO3166-2",
            "water", "wikidata", "name:en", "opening_hours", "phone", "contact:phone", "mobile", "contact:mobile", "website", "contact:website", "url",
            "check_date:opening_hours", "opening_hours:check_date", "check_date", "survey:date",
            "building", "landuse", "barrier", "aerialway", "emergency", "mountain_pass", "ford", "bridge", "alt_name", "alt_name:uk", "short_name", "short_name:uk",
            "loc_name", "brand", "operator", "access", "atm", "shelter_type", "ele", "drinking_water", "capacity", "beds", "fireplace", "stove", "bed", "mattress", "military", "power",
            "disused", "abandoned", "ruins", "operational_status"};
    static final Map<String, Integer> KEY = new HashMap<>();
    static {
        for (int i = 0; i < KEYS.length; i++) KEY.put(KEYS[i], i);
    }
    static int k(String s) {
        return KEY.get(s);
    }
    static final int NAME = k("name"), UK = k("name:uk"), RU = k("name:ru"), OLD = k("old_name"), OLD_UK = k("old_name:uk"), OLD_RU = k("old_name:ru"),
            HIGHWAY = k("highway"), RAILWAY = k("railway"), PLACE = k("place"), NUMBER = k("addr:housenumber"), STREET = k("addr:street"), APLACE = k("addr:place"),
            CITY = k("addr:city"), BOUNDARY = k("boundary"), LEVEL = k("admin_level"), TYPE = k("type"), POPULATION = k("population"),
            ISO = k("ISO3166-2"), WATERWAY = k("waterway"), WIKIDATA = k("wikidata"), EN = k("name:en"), HOURS = k("opening_hours"), ACCESS = k("access"),
            BRIDGE = k("bridge"), MILITARY = k("military"), POWER = k("power");
    /** Where each thing told of a place is said, the first that is there; of phones, all that are. */
    static final int[] PHONES = {k("phone"), k("contact:phone"), k("mobile"), k("contact:mobile")}, SITE = {k("website"), k("contact:website")}, LINK = {k("url")},
            CHECKED = {k("check_date:opening_hours"), k("opening_hours:check_date"), k("check_date"), k("survey:date")};

    /** Kinds of a named place, the first that is there. */
    static final int[] KIND = {k("amenity"), k("shop"), k("tourism"), k("historic"), k("healthcare"), k("office"), k("craft"),
            k("leisure"), k("railway"), k("aeroway"), k("highway"), k("public_transport"), k("natural"), k("water"), k("waterway"), k("man_made"), k("mountain_pass"),
            k("aerialway"), k("emergency"), k("barrier"), k("place"), k("boundary"), k("landuse"), k("building"), k("ford")};
    /** Of these keys not every value is a place, only these. */
    static final Map<Integer, Set<String>> ONLY = new HashMap<>();
    static {
        ONLY.put(HIGHWAY, Set.of("bus_stop", "services", "rest_area"));
        ONLY.put(k("mountain_pass"), Set.of("yes"));
        ONLY.put(k("aerialway"), Set.of("station"));
        ONLY.put(k("emergency"), Set.of("mountain_rescue", "ambulance_station", "lifeguard"));
        ONLY.put(k("barrier"), Set.of("border_control"));
        ONLY.put(PLACE, Set.of("suburb", "neighbourhood", "quarter", "locality", "isolated_dwelling", "allotments", "farm", "island", "islet", "square"));
        ONLY.put(BOUNDARY, Set.of("protected_area", "national_park"));
        ONLY.put(k("landuse"), Set.of("cemetery", "forest", "allotments", "residential", "retail", "recreation_ground", "religious"));
        ONLY.put(k("building"), Set.of("apartments", "dormitory", "train_station", "transportation", "hotel", "church", "chapel", "cathedral", "temple", "monastery", "mosque",
                "synagogue", "religious", "retail", "supermarket", "commercial", "office", "public", "civic", "government", "school", "kindergarten", "college", "university", "hospital"));
        ONLY.put(k("ford"), Set.of("yes", "stepping_stones"));
    }
    /** Of these a name is told only if it says something: «28» of a wood or «Корпус 2» of a school does not. */
    private static final Set<Integer> LATE = Set.of(k("landuse"), k("building"), BOUNDARY);
    private static final Set<String> SAYING_NOTHING = new HashSet<>();
    static {
        for (String s : "будинок дом буд корпус головний главный навчальний учебный адміністративний административный прохідна проходная приймальне приемное прийомне відділення отделение рентген мрт хірургія хирургия блок секція секция черга очередь".split(" "))
            SAYING_NOTHING.addAll(Names.words(s));
    }
    private static boolean says(String name) {
        for (String w : Names.words(name)) if (w.chars().filter(Character::isLetter).count() > 2 && !SAYING_NOTHING.contains(w)) return true;
        return false;
    }
    /**
     * What the app's own list of kinds looks for (poi/PoiCatalog.kt there: the two go together): of these a place is told of though it has no name, and
     * though it is something else before that: a shop at a filling station, a bank with a cash machine.
     */
    static final Set<String> ASKED = Set.of("amenity=cafe", "amenity=restaurant", "amenity=fast_food", "amenity=food_court", "amenity=bar", "amenity=pub", "amenity=biergarten",
            "amenity=fuel", "amenity=charging_station", "amenity=parking", "shop=supermarket", "shop=convenience", "shop=general", "shop=mall", "shop=department_store",
            "amenity=pharmacy", "amenity=hospital", "amenity=clinic", "amenity=doctors", "tourism=hotel", "tourism=motel", "tourism=guest_house", "tourism=hostel",
            "tourism=camp_site", "tourism=caravan_site", "tourism=alpine_hut", "tourism=wilderness_hut", "amenity=shelter", "tourism=museum", "tourism=attraction",
            "tourism=viewpoint", "historic=monument", "historic=memorial", "historic=castle", "historic=ruins", "historic=archaeological_site", "highway=bus_stop",
            "railway=tram_stop", "railway=station", "railway=halt", "amenity=bus_station", "amenity=bank", "amenity=atm", "amenity=toilets", "amenity=drinking_water",
            "amenity=police", "amenity=fire_station", "natural=spring", "amenity=water_point", "man_made=water_well", "ford=yes", "ford=stepping_stones",
            "amenity=ferry_terminal", "natural=peak", "natural=volcano", "mountain_pass=yes", "natural=saddle", "emergency=mountain_rescue");
    /** A bridge of such a way is one the app looks for too. */
    private static final Set<String> BRIDGES = Set.of("yes", "boardwalk", "cantilever", "movable", "trestle"), PATHS = Set.of("path", "footway", "track", "bridleway", "cycleway", "steps");
    /** What is told of a place as the map has it, where it has it, for what it is; [NAMES]: what else it is called. */
    private static final int[] TELLING = {k("atm"), k("disused"), k("abandoned"), k("ruins"), k("operational_status")}, NAMES = {k("alt_name"), k("short_name"), k("loc_name")},
            HUT = {k("capacity"), k("beds"), k("drinking_water"), k("fireplace"), k("stove"), k("bed"), k("mattress")}, WATER = {k("drinking_water")}, HEIGHT = {k("ele")};
    static final Set<String> SETTLED = Set.of("city", "town", "village", "hamlet"), PARTS = Set.of("suburb", "neighbourhood", "quarter",
            "locality", "isolated_dwelling", "allotments", "farm", "island");
    /** Of railways a station is a place; a line of them, though it has a name, is not. */
    static final Set<String> LINES = Set.of("rail", "tram", "subway", "light_rail", "narrow_gauge", "monorail", "miniature", "preserved", "disused",
            "abandoned", "construction", "proposed", "razed");
    /** What the map tells of as one while its pieces bear the name: a river, a street with its houses. */
    static final Set<String> WHOLES = Set.of("waterway", "associatedStreet", "street");

    /** A thing with its tags of interest, and where it is (1e-7 degrees). */
    static final class Thing {
        long id;
        char type;
        int lat, lon;
        /** The number of the river or street it is a piece of; 0: of none that has one. */
        int whole;
        final String[] tags = new String[KEYS.length];
        int[] line;
        String t(int k) {
            return tags[k];
        }
        /** In Ukrainian where the map says it so: in Crimea the name on the ground is in Russian. Null: it has none. */
        String name() {
            return tags[UK] != null ? tags[UK] : tags[NAME];
        }
        /** In Russian, said to be so or standing on the ground beside a Ukrainian one; "": not said. */
        String ru() {
            if (tags[RU] != null) return tags[RU];
            return tags[UK] != null && tags[NAME] != null && !tags[NAME].equals(tags[UK]) && cyrillic(tags[NAME]) ? tags[NAME] : "";
        }
        /** In English; "": not said. */
        String en() {
            return tags[EN] != null ? tags[EN] : "";
        }
        /** What it was called before. */
        String old() {
            return tags[OLD_UK] != null ? tags[OLD_UK] : tags[OLD] != null ? tags[OLD] : "";
        }
        String oldRu() {
            return tags[OLD_RU] != null ? tags[OLD_RU] : "";
        }
        /** What the map tells of the place besides its name: when it is open, its phones, its own site, else a link, when that was last looked at, [more]. "": it does not. */
        String[] told() {
            Set<String> phones = new LinkedHashSet<>();
            for (int k : PHONES) if (tags[k] != null) for (String p : tags[k].split("[;,]")) if (!p.isBlank()) phones.add(p.strip());
            String site = first(SITE);
            String[] out = {first(new int[] {HOURS}), String.join("; ", phones), site, site.isEmpty() ? first(LINK) : "", first(CHECKED), more()};
            // The day alone, of a place nothing else is told of, says nothing.
            if (out[0].isEmpty() && out[1].isEmpty() && out[2].isEmpty() && out[3].isEmpty()) out[4] = "";
            return out;
        }
        /** What else of the map's tags the app shows or goes by, each as «ele=2061» in a line of its own. */
        private String more() {
            Map<String, String> out = new LinkedHashMap<>();
            String kind = kind(), of = Objects.requireNonNullElse(kind, "");
            for (int k : KIND) if (tags[k] != null && asked(k) && !(KEYS[k] + "=" + tags[k]).equals(kind)) out.put(KEYS[k], tags[k]);
            if (footbridge()) out.put("highway", tags[HIGHWAY]);
            if (is("access=private") || is("access=no")) out.put("access", tags[ACCESS]);
            if (is("shelter_type=public_transport")) out.put("shelter_type", "public_transport");
            for (int k : TELLING) if (tags[k] != null && !tags[k].equals("no")) out.put(KEYS[k], tags[k]);
            if (of.equals("amenity=shelter") || of.equals("tourism=alpine_hut") || of.equals("tourism=wilderness_hut")) put(out, HUT);
            if (is("natural=spring") || is("amenity=drinking_water") || is("amenity=water_point") || is("man_made=water_well")) put(out, WATER);
            if (is("natural=peak") || is("natural=volcano") || is("natural=saddle") || is("mountain_pass=yes")) put(out, HEIGHT);
            if (name() == null || footbridge()) {
                if (name() != null) out.put("name", name());
                for (String k : List.of("brand", "operator")) if (tags[k(k)] != null) out.put(k, tags[k(k)]);
            } else {
                if (!old().isEmpty()) out.put("old_name", old());
                for (int k : NAMES) if (called(k) != null && !Names.fold(called(k)).equals(Names.fold(name()))) out.put(KEYS[k], called(k));
            }
            StringBuilder b = new StringBuilder();
            out.forEach((k, v) -> {
                v = Gather.clean(v);
                if (!v.isEmpty()) b.append(b.length() == 0 ? "" : "\n").append(k).append('=').append(v);
            });
            return b.toString();
        }
        private void put(Map<String, String> out, int[] of) {
            for (int k : of) if (tags[k] != null) out.put(KEYS[k], tags[k]);
        }
        private boolean is(String kind) {
            int i = kind.indexOf('=');
            return kind.substring(i + 1).equals(tags[k(kind.substring(0, i))]);
        }
        /** Another name of it, in Ukrainian where the map says it so. */
        private String called(int k) {
            Integer uk = KEY.get(KEYS[k] + ":uk");
            return uk != null && tags[uk] != null ? tags[uk] : tags[k];
        }
        /** All it was and is called besides its name: words that lead to it. */
        List<String> others() {
            List<String> out = new ArrayList<>();
            for (String s : new String[]{old(), oldRu(), called(NAMES[0]), called(NAMES[1]), called(NAMES[2])}) if (s != null && !s.isEmpty()) out.add(s);
            return out;
        }
        private boolean asked(int k) {
            if (!ASKED.contains(KEYS[k] + "=" + tags[k])) return false;
            // Nobody's to come to; a bus stop's roof is no shelter to sleep in.
            if ("private".equals(tags[ACCESS]) || "no".equals(tags[ACCESS])) return !is("amenity=parking") && !is("amenity=toilets");
            return !(tags[k].equals("shelter") && is("shelter_type=public_transport"));
        }
        /** A bridge on a path: the app looks for it, and it is no street. */
        boolean footbridge() {
            return type == 'w' && tags[BRIDGE] != null && BRIDGES.contains(tags[BRIDGE]) && tags[HIGHWAY] != null && PATHS.contains(tags[HIGHWAY]);
        }
        /** What it is of those the app looks for; null: none of them. */
        String asked() {
            if (footbridge()) return "bridge=" + tags[BRIDGE];
            for (int k : KIND) if (tags[k] != null && asked(k)) return KEYS[k] + "=" + tags[k];
            return null;
        }
        private String first(int[] of) {
            for (int k : of) if (tags[k] != null && !tags[k].isBlank()) return tags[k].strip();
            return "";
        }
        /** Which thing of Wikidata's it is; 0: the map does not say. */
        int wikidata() {
            int n = number(tags[WIKIDATA]);
            return n != 0 ? n : whole;
        }
        /** What it is, as the map says it: «amenity=cafe»; a part of a town: «place=suburb». Null: nothing of the kind. */
        String kind() {
            for (int k : KIND) {
                if (tags[k] == null || k == RAILWAY && LINES.contains(tags[k]) || ONLY.containsKey(k) && !ONLY.get(k).contains(tags[k])) continue;
                return LATE.contains(k) && (name() == null || !says(name()) || tags[MILITARY] != null || tags[POWER] != null) ? null : KEYS[k] + "=" + tags[k];
            }
            return null;
        }
    }

    /** 1899 of «Q1899», and of «Q1899;Q1900»; 0: it is no number of Wikidata's. */
    static int number(String s) {
        if (s == null || !s.startsWith("Q")) return 0;
        int n = 0, i = 1;
        for (; i < s.length() && i < 10 && s.charAt(i) >= '0' && s.charAt(i) <= '9'; i++) n = n * 10 + s.charAt(i) - '0';
        return i == s.length() || s.charAt(i) == ';' ? n : 0;
    }

    static boolean cyrillic(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i)) && Character.UnicodeBlock.of(s.charAt(i)) != Character.UnicodeBlock.CYRILLIC) return false;
        return true;
    }

    static final ConcurrentHashMap<String, String> POOL = new ConcurrentHashMap<>();
    static String pooled(String s) {
        String o = POOL.putIfAbsent(s, s);
        return o == null ? s : o;
    }

    final File file;
    final List<Pbf.Blob> blobs;
    final ExecutorService pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
    long[][] ids;
    int[][] lats, lons;
    long[] firstId;
    int nodeBlobs;
    final ThreadLocal<RandomAccessFile> open;
    final List<Thing> things = new ArrayList<>();
    // houses and named places
    /** Those the app looks for that have no name. */
    final List<Thing> nameless = new ArrayList<>();
    final List<Thing> roads = new ArrayList<>();
    final List<Thing> places = new ArrayList<>();
    // settlements and parts of them, those that are points
    final List<Area> areas = new ArrayList<>();
    /** Of the pieces of rivers and streets, the numbers of the whole. */
    private final Map<Long, Integer> wholes = new ConcurrentHashMap<>();
    final AtomicLong nodes = new AtomicLong(), ways = new AtomicLong(), relations = new AtomicLong();

    Extract(File f) throws IOException {
        file = f;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            blobs = Pbf.blobs(r, Integer.MAX_VALUE).stream().filter(Pbf.Blob::data).toList();
        }
        open = ThreadLocal.withInitial(() -> {
            try {
                return new RandomAccessFile(f, "r");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    Pbf.Block block(int i) {
        try {
            Pbf.Blob b = blobs.get(i);
            byte[] raw = new byte[b.size()];
            RandomAccessFile r = open.get();
            r.seek(b.at());
            r.readFully(raw);
            return new Pbf.Block(Pbf.inflate(raw, raw.length));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void each(int from, int to, IntConsumer work) throws Exception {
        List<Future<?>> all = new ArrayList<>();
        AtomicInteger next = new AtomicInteger(from);
        for (int t = 0; t < Runtime.getRuntime().availableProcessors(); t++) all.add(pool.submit(() -> {
            int i;
            while ((i = next.getAndIncrement()) < to) work.accept(i);
        }));
        for (Future<?> f : all) f.get();
    }

    /** The first blob for which [is] says yes; the file has nodes first, then ways, then relations. */
    int first(Predicate<Pbf.Block> is) {
        int lo = 0, hi = blobs.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (is.test(block(mid))) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }

    /** For each string of the block, which of [KEYS] it is; -1: none. */
    static byte[] keys(Pbf.Block b) {
        byte[] out = new byte[b.sAt.length];
        Arrays.fill(out, (byte) -1);
        for (int i = 0; i < out.length; i++) if (b.sLen[i] >= 3 && b.sLen[i] <= 24) {
            Integer k = KEY.get(b.s(i));
            if (k != null) out[i] = (byte) (int) k;
        }
        return out;
    }

    static boolean keep(Thing t) {
        if (t.t(NUMBER) != null) return true;
        return t.name() != null && t.kind() != null;
    }
    static boolean nameless(Thing t) {
        return t.name() == null && t.asked() != null;
    }

    static final class Area {
        String name, nameRu, place; // as [Thing.name] and [Thing.ru] give them
        /** Its name is said to be the Ukrainian one. */
        boolean uk;
        int level = -1;
        String iso;
        List<int[]> rings = new ArrayList<>();
        int s = Integer.MAX_VALUE, w = Integer.MAX_VALUE, n = Integer.MIN_VALUE, e = Integer.MIN_VALUE;
        int lat, lon;
        long id;
        char type;
        int wikidata;
        double size;
        void done() {
            for (int[] r : rings) for (int i = 0; i < r.length; i += 2) {
                s = Math.min(s, r[i]);
                n = Math.max(n, r[i]);
                w = Math.min(w, r[i + 1]);
                e = Math.max(e, r[i + 1]);
            }
            lat = (int) (((long) s + n) / 2);
            lon = (int) (((long) w + e) / 2);
            size = (double) (n - s) * (e - w);
        }
        /** How far from it a point beside it is, in metres: from the nearest of its corners. */
        double far(int la, int lo) {
            double d = Double.MAX_VALUE;
            for (int[] r : rings) for (int i = 0; i < r.length; i += 2) d = Math.min(d, Gather.metres(la, lo, r[i], r[i + 1]));
            return d;
        }
        boolean has(int la, int lo) {
            if (la < s || la > n || lo < w || lo > e) return false;
            boolean in = false;
            for (int[] r : rings) for (int i = 0, j = r.length - 2; i < r.length; j = i, i += 2) if ((r[i] > la) != (r[j] > la)
                    && lo < (double) (r[j + 1] - r[i + 1]) * (la - r[i]) / (r[j] - r[i]) + r[i + 1]) in = !in;
            return in;
        }
    }

    static final class Rel {
        long id;
        Thing t;
        /** A border to be asked what lies in it; else only where it is matters. */
        boolean area;
        long[] outer;
    }

    void run() throws Exception {
        int w0 = first(b -> !b.hasNodes || b.hasWays || b.hasRelations), r0 = first(b -> b.hasRelations);
        // Relations first: which ways they need.
        List<Rel> rels = Collections.synchronizedList(new ArrayList<>());
        each(Math.max(0, r0 - 1), blobs.size(), i -> {
            Pbf.Block b = block(i);
            byte[] key = keys(b);
            b.read(new Pbf.Sink() {
                public boolean nodes() {
                    return false;
                }
                public boolean ways() {
                    return false;
                }
                public void node(Pbf.Block x, long id, int lat, int lon, int[] kv, int f, int t) {}
                public void way(Pbf.Block x, long id, int[] k, int[] v, int n, long[] refs, int m) {}
                public void relation(Pbf.Block x, long id, int[] k, int[] v, int n, long[] mem, int[] types, int[] roles, int m) {
                    relations.incrementAndGet();
                    Thing t = null;
                    for (int j = 0; j < n; j++) if (key[k[j]] >= 0) {
                        if (t == null) t = new Thing();
                        t.tags[key[k[j]]] = pooled(x.s(v[j]));
                    }
                    if (t == null) return;
                    t.id = id;
                    t.type = 'r';
                    String type = t.t(TYPE);
                    int whole = number(t.t(WIKIDATA));
                    if (whole != 0 && type != null && WHOLES.contains(type)) for (int j = 0; j < m; j++) if (types[j] == 1) wholes.merge(mem[j], whole, Math::min);
                    boolean area = ("boundary".equals(type) || "multipolygon".equals(type)) && (("4".equals(t.t(LEVEL)) || "6".equals(t.t(LEVEL)))
                            && "administrative".equals(t.t(BOUNDARY)) || (t.t(PLACE) != null && SETTLED.contains(t.t(PLACE))
                            && t.name() != null));
                    if (!area && !(("multipolygon".equals(type) || "boundary".equals(type)) && (keep(t) || nameless(t)))) return;
                    long[] out = new long[m];
                    int c = 0;
                    // A border keeps its holes: Kyiv is a hole in its region. Of a building the outline is enough.
                    for (int j = 0; j < m; j++) if (types[j] == 1 && (area || !"inner".equals(x.s(roles[j])))) out[c++] = mem[j];
                    Rel r = new Rel();
                    r.id = id;
                    r.t = t;
                    r.area = area;
                    r.outer = Arrays.copyOf(out, c);
                    if (c > 0) rels.add(r);
                }
            });
        });
        Set<Long> needed = new HashSet<>();
        for (Rel r : rels) for (long w : r.outer) needed.add(w);

        // Nodes.
        nodeBlobs = Math.min(blobs.size(), w0 + 1);
        ids = new long[nodeBlobs][];
        lats = new int[nodeBlobs][];
        lons = new int[nodeBlobs][];
        each(0, nodeBlobs, i -> {
            Pbf.Block b = block(i);
            if (!b.hasNodes) {
                ids[i] = new long[0];
                return;
            }
            byte[] key = keys(b);
            List<Thing> kept = new ArrayList<>(), settled = new ArrayList<>(), bare = new ArrayList<>();
            long[][] id = {new long[8000]};
            int[][] la = {new int[8000]}, lo = {new int[8000]};
            int[] n = {0};
            b.read(new Pbf.Sink() {
                public boolean ways() {
                    return false;
                }
                public boolean relations() {
                    return false;
                }
                public void node(Pbf.Block x, long nid, int lat, int lon, int[] kv, int f, int t) {
                    if (n[0] == id[0].length) {
                        id[0] = Arrays.copyOf(id[0], n[0] * 2);
                        la[0] = Arrays.copyOf(la[0], n[0] * 2);
                        lo[0] = Arrays.copyOf(lo[0], n[0] * 2);
                    }
                    id[0][n[0]] = nid;
                    la[0][n[0]] = lat;
                    lo[0][n[0]++] = lon;
                    if (f == t) return;
                    Thing th = null;
                    for (int j = f; j < t; j += 2) if (key[kv[j]] >= 0) {
                        if (th == null) th = new Thing();
                        th.tags[key[kv[j]]] = pooled(x.s(kv[j + 1]));
                    }
                    if (th == null) return;
                    th.id = nid;
                    th.type = 'n';
                    th.lat = lat;
                    th.lon = lon;
                    if (th.t(PLACE) != null && th.name() != null && (SETTLED.contains(th.t(PLACE))
                            || PARTS.contains(th.t(PLACE)))) settled.add(th);
                    else {
                        if (keep(th)) kept.add(th);
                        if (nameless(th)) bare.add(th);
                    }
                }
                public void way(Pbf.Block x, long wid, int[] k, int[] v, int m, long[] refs, int c) {}
                public void relation(Pbf.Block x, long rid, int[] k, int[] v, int m, long[] mem, int[] types, int[] roles, int c) {}
            });
            ids[i] = Arrays.copyOf(id[0], n[0]);
            lats[i] = Arrays.copyOf(la[0], n[0]);
            lons[i] = Arrays.copyOf(lo[0], n[0]);
            nodes.addAndGet(n[0]);
            synchronized (things) {
                things.addAll(kept);
                places.addAll(settled);
                nameless.addAll(bare);
            }
        });
        firstId = new long[nodeBlobs];
        long last = Long.MIN_VALUE;
        for (int i = 0; i < nodeBlobs; i++) {
            firstId[i] = ids[i].length == 0 ? Long.MAX_VALUE : ids[i][0];
            if (firstId[i] < last) throw new IllegalStateException("nodes are not in order");
            last = firstId[i];
        }

        // Ways.
        Map<Long, int[]> lines = new ConcurrentHashMap<>();
        each(Math.max(0, w0 - 1), Math.min(blobs.size(), r0 + 1), i -> {
            Pbf.Block b = block(i);
            if (!b.hasWays) return;
            byte[] key = keys(b);
            List<Thing> kept = new ArrayList<>(), named = new ArrayList<>(), bare = new ArrayList<>();
            List<Area> own = new ArrayList<>();
            b.read(new Pbf.Sink() {
                public boolean nodes() {
                    return false;
                }
                public boolean relations() {
                    return false;
                }
                public void node(Pbf.Block x, long id, int lat, int lon, int[] kv, int f, int t) {}
                public void relation(Pbf.Block x, long rid, int[] k, int[] v, int m, long[] mem, int[] types, int[] roles, int c) {}
                public void way(Pbf.Block x, long wid, int[] k, int[] v, int m, long[] refs, int c) {
                    ways.incrementAndGet();
                    if (needed.contains(wid)) lines.put(wid, line(refs, c));
                    Thing th = null;
                    for (int j = 0; j < m; j++) if (key[k[j]] >= 0) {
                        if (th == null) th = new Thing();
                        th.tags[key[k[j]]] = pooled(x.s(v[j]));
                    }
                    if (th == null) return;
                    th.id = wid;
                    th.type = 'w';
                    if (th.t(HIGHWAY) != null || th.t(WATERWAY) != null) th.whole = wholes.getOrDefault(wid, 0);
                    boolean closed = c > 3 && refs[0] == refs[c - 1];
                    String place = th.t(PLACE), name = th.name();
                    if (place != null && name != null && closed && SETTLED.contains(place)) {
                        Area a = new Area();
                        a.id = wid;
                        a.type = 'w';
                        a.name = name;
                        a.nameRu = th.ru();
                        a.uk = th.t(UK) != null;
                        a.wikidata = th.wikidata();
                        a.place = place;
                        a.rings.add(line(refs, c));
                        a.done();
                        own.add(a);
                        return;
                    }
                    if (th.footbridge() || th.t(HIGHWAY) != null && nameless(th)) {
                        int[] l = line(refs, c);
                        if (l.length == 0) return;
                        int mid = (l.length / 4) * 2;
                        th.lat = l[mid];
                        th.lon = l[mid + 1];
                        Thing b = th;
                        if (name != null) {
                            // The bridge is the app's, the name the street's.
                            b = new Thing();
                            System.arraycopy(th.tags, 0, b.tags, 0, KEYS.length);
                            b.id = th.id;
                            b.type = th.type;
                            b.lat = th.lat;
                            b.lon = th.lon;
                        }
                        bare.add(b);
                    }
                    if (th.t(HIGHWAY) != null && !STOPS.contains(th.t(HIGHWAY))) {
                        if (name == null || !inTown(th.t(HIGHWAY))) return;
                        int[] l = line(refs, c);
                        if (l.length == 0) return;
                        th.line = l;
                        int mid = (l.length / 4) * 2;
                        th.lat = l[mid];
                        th.lon = l[mid + 1];
                        named.add(th);
                        return;
                    }
                    if (!keep(th) && (th.t(HIGHWAY) != null || !nameless(th))) return;
                    int[] l = line(refs, c);
                    if (l.length == 0) return;
                    middle(th, l, closed);
                    if (keep(th)) kept.add(th);
                    if (th.t(HIGHWAY) == null && nameless(th)) bare.add(th);
                }
            });
            synchronized (things) {
                things.addAll(kept);
                roads.addAll(named);
                nameless.addAll(bare);
                areas.addAll(own);
            }
        });

        for (Rel r : rels) {
            if (r.area) {
                Area a = new Area();
                a.id = r.id;
                a.type = 'r';
                a.name = r.t.name();
                a.nameRu = r.t.ru();
                a.uk = r.t.t(UK) != null;
                a.wikidata = r.t.wikidata();
                a.place = r.t.t(PLACE);
                a.iso = r.t.t(ISO);
                a.level = "4".equals(r.t.t(LEVEL)) ? 4 : "6".equals(r.t.t(LEVEL)) ? 6 : -1;
                a.rings = rings(r.outer, lines);
                if (a.rings.isEmpty()) continue;
                a.done();
                areas.add(a);
            } else {
                // The middle of all its lines that are in the file.
                int s = Integer.MAX_VALUE, w = Integer.MAX_VALUE, n = Integer.MIN_VALUE, e = Integer.MIN_VALUE;
                for (long way : r.outer) {
                    int[] l = lines.get(way);
                    for (int i = 0; l != null && i + 1 < l.length; i += 2) {
                        s = Math.min(s, l[i]);
                        n = Math.max(n, l[i]);
                        w = Math.min(w, l[i + 1]);
                        e = Math.max(e, l[i + 1]);
                    }
                }
                if (n < s) continue;
                r.t.id = r.id;
                r.t.lat = (int) (((long) s + n) / 2);
                r.t.lon = (int) (((long) w + e) / 2);
                if (keep(r.t)) things.add(r.t);
                if (nameless(r.t)) nameless.add(r.t);
            }
        }
        // The blocks are read side by side and end in any order: the same file is to give the same result each time.
        Comparator<Thing> order = Comparator.comparing((Thing t) -> t.type).thenComparing(t -> t.id);
        things.sort(order);
        nameless.sort(order);
        roads.sort(order);
        places.sort(order);
        areas.sort(Comparator.comparing((Area a) -> a.type).thenComparing(a -> a.id));
        pool.shutdown();
        ids = null;
        lats = null;
        lons = null;
    }

    /** Of highways these are no roads: what has a name of them is a place. */
    static final Set<String> STOPS = Set.of("bus_stop", "platform", "rest_area", "services");
    static boolean inTown(String h) {
        return !h.equals("bus_stop") && !h.equals("proposed") && !h.equals("construction") && !h.equals("platform")
                && !h.equals("rest_area") && !h.equals("services");
    }

    static void middle(Thing t, int[] l, boolean closed) {
        long la = 0, lo = 0;
        int n = l.length / 2 - (closed && l.length > 2 ? 1 : 0);
        for (int i = 0; i < n; i++) {
            la += l[2 * i];
            lo += l[2 * i + 1];
        }
        t.lat = (int) (la / n);
        t.lon = (int) (lo / n);
    }

    int[] line(long[] refs, int n) {
        int[] out = new int[2 * n];
        int c = 0;
        for (int i = 0; i < n; i++) {
            int b = Arrays.binarySearch(firstId, refs[i]);
            if (b < 0) b = -b - 2;
            if (b < 0) continue;
            int j = Arrays.binarySearch(ids[b], refs[i]);
            if (j < 0) continue;
            out[c++] = lats[b][j];
            out[c++] = lons[b][j];
        }
        return c == out.length ? out : Arrays.copyOf(out, c);
    }

    /** How far apart, in 1e-7 of a degree, the ends of a border may be to be joined all the same: a slip of the map's, about 2 km. */
    private static final int GAP = 200_000;

    /**
     * The ways of a border joined end to end into rings. None if one of them does not close: such a border is cut at the edge
     * of the file, belongs to a neighbour, and would be taken for lying where it does not.
     */
    static List<int[]> rings(long[] outer, Map<Long, int[]> lines) {
        List<int[]> left = new ArrayList<>();
        for (long w : outer) {
            int[] l = lines.get(w);
            if (l != null && l.length >= 4) left.add(l);
        }
        List<int[]> out = new ArrayList<>();
        Map<Long, List<int[]>> ends = new HashMap<>();
        for (int[] l : left) {
            ends.computeIfAbsent(key(l, 0), z -> new ArrayList<>()).add(l);
            ends.computeIfAbsent(key(l, l.length - 2), z -> new ArrayList<>()).add(l);
        }
        Set<int[]> used = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int[] s : left) {
            if (!used.add(s)) continue;
            int[] ring = Arrays.copyOf(s, s.length);
            while (key(ring, 0) != key(ring, ring.length - 2)) {
                int[] next = null;
                for (int[] c : ends.getOrDefault(key(ring, ring.length - 2), List.of())) if (!used.contains(c)) {
                    next = c;
                    break;
                }
                if (next == null) break;
                used.add(next);
                int[] add = next;
                if (key(next, 0) != key(ring, ring.length - 2)) {
                    add = new int[next.length];
                    for (int i = 0; i < next.length; i += 2) {
                        add[i] = next[next.length - 2 - i];
                        add[i + 1] = next[next.length - 1 - i];
                    }
                }
                int at = ring.length;
                ring = Arrays.copyOf(ring, at + add.length - 2);
                System.arraycopy(add, 2, ring, at, add.length - 2);
            }
            int e = ring.length - 2;
            if (Math.abs(ring[0] - (long) ring[e]) > GAP || Math.abs(ring[1] - (long) ring[e + 1]) > GAP) return List.of();
            if (ring.length >= 8) out.add(ring);
        }
        return out;
    }
    static long key(int[] l, int i) {
        return ((long) l[i] << 32) ^ (l[i + 1] & 0xffffffffL);
    }
}
