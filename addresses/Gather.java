import java.util.*;
import java.util.function.Consumer;

/** Puts what [Extract] found where it belongs: each street and house to its settlement, each settlement to its region. */
final class Gather {
    /** The kinds of settlements, the larger first. */
    static final List<String> KINDS = List.of("city", "town", "village", "hamlet");

    static final class Town {
        String name, ru = "", en = "";
        /** Its name is said to be the Ukrainian one. */
        boolean uk;
        int kind, lat, lon, wikidata;
        long people;
        /** Which of [regions]; -1: beyond them. */
        int region = -1;
        /** «Уманський район»; "": of none, as a large city may be. */
        String district = "";
        /** What else it is or was called, in either language. */
        final Set<String> old = new LinkedHashSet<>();
        final List<Extract.Area> areas = new ArrayList<>();
        final Map<String, Raw> raw = new LinkedHashMap<>();
        final List<Street> streets = new ArrayList<>();
        final List<Place> places = new ArrayList<>();
        int no;
    }

    /** The roads and houses of one name in one settlement, wherever they lie in it. */
    static final class Raw {
        final Map<String, Integer> names = new HashMap<>(), rus = new HashMap<>(), olds = new HashMap<>(), oldRus = new HashMap<>(), ens = new HashMap<>();
        /** Of each piece of a road: where it is, and its number in Wikidata. */
        final List<int[]> roads = new ArrayList<>();
        final List<House> houses = new ArrayList<>();
    }

    /** [drawn]: a building's outline, not a mere point. */
    record House(String number, int lat, int lon, boolean drawn) {}

    static final class Street {
        /** [part]: which part of the town, where it has several streets of one name. */
        String name, ru = "", old = "", oldRu = "", en = "", part = "";
        int lat, lon, no, wikidata;
        final List<House> houses = new ArrayList<>();
        Town town;
    }

    static final class Place {
        String name, ru = "", en = "", kind;
        int lat, lon, no, wikidata;
        /** What is told of it, as [Extract.Thing.told]. */
        String[] told = {};
        /** What else it is or was called, in either language. */
        final Set<String> others = new LinkedHashSet<>();
        boolean isTold() {
            for (String s : told) if (!s.isEmpty()) return true;
            return false;
        }
        /** Its hours, phones or site are told. */
        boolean open() {
            for (int i = 0; i < 4 && i < told.length; i++) if (!told[i].isEmpty()) return true;
            return false;
        }
        /** Its address, where it has one: a street of the town's and the number in it. */
        Street street;
        String number;
    }

    /** Streets of one name this far apart are different streets: cities took in villages with streets of their own. */
    static final double APART = 1500;

    /** Those the app looks for that have no name: by the region they lie in, each with the nearest settlement of it. */
    final Map<Integer, List<Place>> nameless = new HashMap<>();
    /** The settlement of each of them; none: there is none near. */
    final Map<Place, Town> about = new IdentityHashMap<>();

    static double metres(int la1, int lo1, int la2, int lo2) {
        double dy = (la1 - (double) la2) * 0.0111320, dx = (lo1 - (double) lo2) * 0.0111320 * Math.cos(Math.toRadians(la1 / 1e7));
        return Math.hypot(dx, dy);
    }
    /** How far a settlement known by its point alone may reach. */
    static double reach(int kind) {
        return switch (kind) {
            case 0 -> 9000;
            case 1 -> 4000;
            case 2 -> 2500;
            default -> 1200;
        };
    }

    /** Things by squares of 0.02 degrees. */
    static final class Grid<T> {
        static final int C = 200_000;
        final Map<Long, List<T>> m = new HashMap<>();
        static long key(int a, int b) {
            return ((long) a << 32) ^ (b & 0xffffffffL);
        }
        void add(int la, int lo, T t) {
            m.computeIfAbsent(key(Math.floorDiv(la, C), Math.floorDiv(lo, C)), k -> new ArrayList<>()).add(t);
        }
        void add(Extract.Area a, T t) {
            for (int y = Math.floorDiv(a.s, C); y <= Math.floorDiv(a.n, C); y++)
                for (int x = Math.floorDiv(a.w, C); x <= Math.floorDiv(a.e, C); x++) m.computeIfAbsent(key(y, x), k -> new ArrayList<>()).add(t);
        }
        List<T> at(int la, int lo) {
            return m.getOrDefault(key(Math.floorDiv(la, C), Math.floorDiv(lo, C)), List.of());
        }
        /** Those of the squares up to [r] away. */
        void near(int la, int lo, int r, Consumer<T> f) {
            int y = Math.floorDiv(la, C), x = Math.floorDiv(lo, C);
            for (int i = -r; i <= r; i++) for (int j = -r; j <= r; j++) m.getOrDefault(key(y + i, x + j), List.of()).forEach(f);
        }
    }
    record Drawn(Extract.Area area, Town town) {}
    record Part(String name, int lat, int lon) {}

    final List<Town> towns = new ArrayList<>();
    final List<Extract.Area> regions = new ArrayList<>(), districts = new ArrayList<>();
    private final Grid<Town> points = new Grid<>();
    private final Grid<Drawn> drawn = new Grid<>();
    private final Grid<Part> parts = new Grid<>();
    private final Map<String, List<Town>> byName = new HashMap<>();

    // --- names as they are shown

    /** A name as it is shown: one kind of apostrophe, no spaces to spare, no longer than a line or two. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length() && b.length() < 100; i++) {
            char c = s.charAt(i);
            if (Names.apostrophe(c)) c = '’';
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)) c = ' ';
            if (c != ' ' || b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(c);
        }
        return b.toString().trim();
    }
    /** A settlement's name: what follows a comma or stands in brackets is not of it. "": nothing of a name. */
    static String settled(String s) {
        int end = s.length();
        for (int i = 0; i < s.length(); i++) if (",;(\n".indexOf(s.charAt(i)) >= 0) {
            end = i;
            break;
        }
        String n = clean(s.substring(0, end).replace("\"", "").replace("«", "").replace("»", ""));
        return n.length() <= 60 && n.chars().filter(Character::isLetter).count() >= 2 ? n : "";
    }

    // --- whose is it

    /** The settlement of what lies at [la], [lo]: the smallest one drawn around it; else the one named, up to 25 km away; else the nearest by its size. */
    Town townOf(int la, int lo, String city) {
        Town best = null;
        double size = Double.MAX_VALUE;
        for (Drawn d : drawn.at(la, lo)) if (d.area.size < size && d.area.has(la, lo)) {
            best = d.town;
            size = d.area.size;
        }
        if (city != null && (best == null || !Names.fold(best.name).equals(Names.fold(city)))) {
            Town c = null;
            double far = 25_000;
            for (Town t : byName.getOrDefault(Names.fold(settled(city)), List.of())) {
                double x = metres(la, lo, t.lat, t.lon);
                if (x < far) {
                    far = x;
                    c = t;
                }
            }
            if (c != null) return c;
        }
        return best != null ? best : nearest(la, lo, 6, true, 2.5, -1);
    }
    /** The nearest settlement, of region [of] unless it is -1: by its size, up to [most] times its reach, or as it is, up to [most] metres. */
    private Town nearest(int la, int lo, int squares, boolean sized, double most, int of) {
        Town[] b = {null};
        double[] r = {most};
        points.near(la, lo, squares, t -> {
            double x = metres(la, lo, t.lat, t.lon) / (sized ? reach(t.kind) : 1);
            if (x < r[0] && (of < 0 || t.region == of)) {
                r[0] = x;
                b[0] = t;
            }
        });
        return b[0];
    }
    /** Which of [borders] it lies in; -1: none. */
    private static int in(List<Extract.Area> borders, int la, int lo) {
        for (int i = 0; i < borders.size(); i++) if (borders.get(i).has(la, lo)) return i;
        return -1;
    }

    // --- putting together

    Gather(Extract x) {
        settle(x);
        for (Town t : towns) t.region = in(regions, t.lat, t.lon);
        for (Extract.Thing t : x.places) if (Extract.PARTS.contains(t.t(Extract.PLACE))) place(t);
        for (Extract.Thing t : x.roads) {
            Town w = townOf(t.lat, t.lon, null);
            if (w == null) continue;
            Raw s = w.raw.computeIfAbsent(Names.same(t.name()), k -> new Raw());
            s.names.merge(clean(t.name()), 1, Integer::sum);
            count(s.rus, t.ru());
            count(s.olds, t.old());
            count(s.oldRus, t.oldRu());
            count(s.ens, t.en());
            s.roads.add(new int[]{t.lat, t.lon, t.wikidata()});
        }
        Set<Town> named = new HashSet<>();
        for (Town t : towns) if (!t.raw.isEmpty()) named.add(t);
        record Addressed(Place place, Town town, String street) {}
        List<Addressed> addressed = new ArrayList<>();
        for (Extract.Thing t : x.things) {
            String number = t.t(Extract.NUMBER), street = t.t(Extract.STREET) != null ? t.t(Extract.STREET) : t.t(Extract.APLACE);
            Town w = townOf(t.lat, t.lon, t.t(Extract.CITY));
            // «Село 7»: a village without streets. A house whose street is only missing leads nowhere.
            boolean bare = street == null && w != null && named.contains(w);
            if (street == null || w != null && Names.fold(street).equals(Names.fold(w.name))) street = "";
            if (w != null && number != null && !bare) {
                Raw s = w.raw.computeIfAbsent(Names.same(street), k -> new Raw());
                s.names.merge(clean(street), 1, Integer::sum);
                for (String one : number.split("[;,]")) {
                    one = clean(one);
                    if (!one.isEmpty() && one.length() <= 24) s.houses.add(new House(one, t.lat, t.lon, t.type != 'n'));
                }
            }
            if (t.name() != null && t.kind() != null) {
                Place p = place(t);
                if (p != null && number != null && w != null) {
                    p.number = clean(number);
                    addressed.add(new Addressed(p, w, Names.same(street)));
                }
            }
        }
        for (Extract.Thing t : x.nameless) {
            int r = in(regions, t.lat, t.lon);
            if (r < 0) continue;
            Place p = new Place();
            p.name = "";
            p.kind = t.asked();
            p.told = t.told();
            p.lat = t.lat;
            p.lon = t.lon;
            Town w = townOf(t.lat, t.lon, t.t(Extract.CITY));
            if (w == null || w.region != r) w = nearest(t.lat, t.lon, 20, false, 30_000, r);
            nameless.computeIfAbsent(r, k -> new ArrayList<>()).add(p);
            if (w == null) continue;
            about.put(p, w);
            String number = t.t(Extract.NUMBER), street = t.t(Extract.STREET);
            if (number != null && street != null) {
                p.number = clean(number);
                addressed.add(new Addressed(p, w, Names.same(street)));
            }
        }
        for (Town t : towns) {
            int d = in(districts, t.lat, t.lon);
            if (d >= 0) t.district = clean(districts.get(d).name);
            join(t);
            for (Map.Entry<String, Raw> e : t.raw.entrySet()) split(t, e.getKey(), e.getValue());
        }
        Map<Town, Map<String, List<Street>>> by = new HashMap<>();
        for (Addressed a : addressed) {
            Street best = null;
            double far = 5000;
            for (Street s : by.computeIfAbsent(a.town, t -> {
                Map<String, List<Street>> m = new HashMap<>();
                for (Street s : t.streets) m.computeIfAbsent(Names.same(s.name), k -> new ArrayList<>()).add(s);
                return m;
            }).getOrDefault(a.street, List.of())) {
                double d = metres(a.place.lat, a.place.lon, s.lat, s.lon);
                if (d < far) {
                    far = d;
                    best = s;
                }
            }
            a.place.street = best;
        }
        for (Town t : towns) {
            once(t);
            t.raw.clear();
        }
    }
    private static void count(Map<String, Integer> m, String s) {
        if (!s.isEmpty()) m.merge(clean(s.replace(";", ", ")), 1, Integer::sum);
    }

    private void settle(Extract x) {
        for (Extract.Thing t : x.places) if (Extract.SETTLED.contains(t.t(Extract.PLACE))) {
            Town w = new Town();
            w.name = settled(t.name());
            if (w.name.isEmpty()) continue;
            w.ru = settled(t.ru());
            w.en = clean(t.en());
            w.uk = t.t(Extract.UK) != null;
            w.wikidata = t.wikidata();
            w.kind = KINDS.indexOf(t.t(Extract.PLACE));
            w.lat = t.lat;
            w.lon = t.lon;
            String people = Objects.requireNonNullElse(t.t(Extract.POPULATION), "").replaceAll("[^0-9]", "");
            w.people = people.isEmpty() || people.length() > 8 ? 0 : Long.parseLong(people);
            for (int k : new int[]{Extract.OLD_UK, Extract.OLD, Extract.OLD_RU}) if (t.t(k) != null) for (String o : t.t(k).split("[;,|]")) {
                o = settled(o);
                if (!o.isEmpty() && w.old.size() < 4 && !Names.fold(o).equals(Names.fold(w.name)) && !Names.fold(o).equals(Names.fold(w.ru))) w.old.add(o);
            }
            towns.add(w);
            points.add(w.lat, w.lon, w);
        }
        for (Extract.Area a : x.areas) {
            if (a.level == 4) regions.add(a);
            if (a.level == 6 && a.name != null) districts.add(a);
            if (a.place == null || a.name == null || !Extract.SETTLED.contains(a.place)) continue;
            String name = settled(a.name);
            if (name.isEmpty()) continue;
            String ru = settled(Objects.requireNonNullElse(a.nameRu, ""));
            Town in = pointOf(a, name, ru);
            if (in == null) {
                in = new Town();
                in.name = name;
                in.ru = ru;
                in.uk = a.uk;
                in.kind = KINDS.indexOf(a.place);
                in.lat = a.lat;
                in.lon = a.lon;
                towns.add(in);
                points.add(in.lat, in.lon, in);
            } else {
                also(in, name, ru, a.uk);
            }
            if (in.wikidata == 0) in.wikidata = a.wikidata;
            in.areas.add(a);
            drawn.add(a, new Drawn(a, in));
        }
        for (Town t : towns) byName.computeIfAbsent(Names.fold(t.name), k -> new ArrayList<>()).add(t);
    }
    /**
     * The settlement that is drawn as [a]: the one whose point lies in it and bears its name, else the same name in the other language or
     * one it had; else the nearest of its name about: a village is often drawn in several pieces, and its point lies in
     * one of them or beside them all. Null: it has no point, its drawing is all there is of it.
     */
    private Town pointOf(Extract.Area a, String name, String ru) {
        Set<Town> about = new LinkedHashSet<>();
        for (int y = Math.floorDiv(a.s, Grid.C) - 5; y <= Math.floorDiv(a.n, Grid.C) + 5; y++)
            for (int z = Math.floorDiv(a.w, Grid.C) - 7; z <= Math.floorDiv(a.e, Grid.C) + 7; z++) about.addAll(points.m.getOrDefault(Grid.key(y, z), List.of()));
        Set<String> called = new HashSet<>(List.of(Names.fold(name), Names.fold(ru)));
        called.remove("");
        Town best = null;
        double least = Double.MAX_VALUE;
        for (Town t : about) {
            boolean same = Names.fold(t.name).equals(Names.fold(name)), now = same || called.contains(Names.fold(t.name)) || called.contains(Names.fold(t.ru));
            boolean inside = a.has(t.lat, t.lon);
            if (!now && !(inside && t.old.stream().anyMatch(o -> called.contains(Names.fold(o))))) continue;
            if (!inside && a.far(t.lat, t.lon) > reach(t.kind)) continue;
            double d = metres(t.lat, t.lon, a.lat, a.lon) + (inside ? 0 : 2e6) + (same ? 0 : 1e6);
            if (d < least) {
                least = d;
                best = t;
            }
        }
        return best;
    }
    /** What the drawing of [t] is called, when its point is called otherwise: the Ukrainian name is its name, the others lead to it too. */
    private static void also(Town t, String name, String ru, boolean uk) {
        if (uk && !t.uk && !Names.fold(name).equals(Names.fold(t.name))) {
            String was = t.name;
            t.name = name;
            t.uk = true;
            if (t.ru.isEmpty()) t.ru = was;
            else name = was;
        }
        if (t.ru.isEmpty()) t.ru = ru;
        for (String n : List.of(name, ru)) if (!n.isEmpty()) {
            String f = Names.fold(n);
            if (!f.equals(Names.fold(t.name)) && !f.equals(Names.fold(t.ru)) && t.old.stream().noneMatch(o -> Names.fold(o).equals(f))) t.old.add(n);
        }
    }

    /** A named place put to its settlement, else to the nearest however far: a peak has none of its own. */
    private Place place(Extract.Thing t) {
        Place p = new Place();
        p.name = clean(t.name());
        if (p.name.isEmpty()) return null;
        p.ru = clean(t.ru());
        p.en = clean(t.en());
        p.kind = t.kind();
        p.wikidata = t.wikidata();
        p.told = t.told();
        for (String o : t.others()) p.others.add(clean(o));
        p.lat = t.lat;
        p.lon = t.lon;
        if (p.kind.startsWith("place=") && !p.kind.equals("place=locality") && !p.kind.equals("place=island"))
            parts.add(p.lat, p.lon, new Part(p.name, p.lat, p.lon));
        Town w = townOf(t.lat, t.lon, t.t(Extract.CITY));
        // What lies in one region is not told of in another's file, though a village there is nearer.
        int r = in(regions, t.lat, t.lon);
        if (w == null || r >= 0 && w.region != r) {
            Town own = nearest(t.lat, t.lon, 20, false, 60_000, r);
            if (own != null) w = own;
        }
        if (w == null) return null;
        w.places.add(p);
        return p;
    }

    /** Houses whose street is written as it was called before, or in Russian, given to the street that is there. */
    private static void join(Town t) {
        Map<String, Raw> other = new HashMap<>();
        Set<String> two = new HashSet<>();
        for (Raw r : t.raw.values()) if (!r.roads.isEmpty()) for (Map<String, Integer> m : List.of(r.rus, r.olds, r.oldRus)) for (String l : m.keySet()) for (String n : l.split(", ")) {
            Raw had = other.putIfAbsent(Names.same(n), r);
            if (had != null && had != r) two.add(Names.same(n));
        }
        for (Iterator<Map.Entry<String, Raw>> i = t.raw.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<String, Raw> e = i.next();
            Raw to = other.get(e.getKey());
            if (!e.getValue().roads.isEmpty() || e.getKey().isEmpty() || to == null || two.contains(e.getKey())) continue;
            to.houses.addAll(e.getValue().houses);
            i.remove();
        }
    }

    /** The streets that one name stands for in a town: parts of it far from each other are different streets. */
    private void split(Town t, String key, Raw r) {
        List<int[]> at = r.roads;
        if (at.isEmpty()) {
            at = new ArrayList<>();
            for (House h : r.houses) at.add(new int[]{h.lat, h.lon, 0});
        }
        int[] of = key.isEmpty() ? new int[at.size()] : clusters(at);
        int n = 0;
        for (int c : of) n = Math.max(n, c + 1);
        Street[] all = new Street[n];
        for (int c = 0; c < n; c++) {
            Street s = all[c] = new Street();
            s.town = t;
            s.name = most(r.names);
            s.ru = differs(most(r.rus), s.name);
            s.old = differs(most(r.olds), s.name);
            s.oldRu = differs(most(r.oldRus), s.name);
            s.en = most(r.ens);
            long la = 0, lo = 0;
            int k = 0;
            Map<Integer, Integer> numbers = new HashMap<>();
            for (int i = 0; i < of.length; i++) if (of[i] == c) {
                la += at.get(i)[0];
                lo += at.get(i)[1];
                if (at.get(i)[2] != 0) numbers.merge(at.get(i)[2], 1, Integer::sum);
                k++;
            }
            // One that less than half of its pieces have is of a bridge on the way, or of a street that was there before.
            int number = most(numbers, 0);
            if (numbers.getOrDefault(number, 0) * 2 >= k) s.wikidata = number;
            // The piece of it nearest to its middle: the middle itself may lie off the street.
            int mla = (int) (la / k), mlo = (int) (lo / k);
            double far = Double.MAX_VALUE;
            for (int i = 0; i < of.length; i++) if (of[i] == c) {
                double d = metres(mla, mlo, at.get(i)[0], at.get(i)[1]);
                if (d < far) {
                    far = d;
                    s.lat = at.get(i)[0];
                    s.lon = at.get(i)[1];
                }
            }
            t.streets.add(s);
        }
        // Those drawn first: a shop in one of them is no other house.
        r.houses.sort(Comparator.comparing((House h) -> !h.drawn).thenComparing(House::number).thenComparing(House::lat).thenComparing(House::lon));
        for (House h : r.houses) {
            int c = 0;
            double far = Double.MAX_VALUE;
            if (n > 1) for (int i = 0; i < of.length; i++) {
                double d = metres(h.lat, h.lon, at.get(i)[0], at.get(i)[1]);
                if (d < far) {
                    far = d;
                    c = of[i];
                }
            }
            put(all[c].houses, h);
        }
        if (n > 1) for (Street s : all) s.part = partOf(s.lat, s.lon);
    }
    /** A house drawn, and once more as a shop in it: one. The same number far off is another house. */
    private static void put(List<House> houses, House h) {
        for (House o : houses) if (o.number.equals(h.number) && metres(o.lat, o.lon, h.lat, h.lon) <= 150) return;
        houses.add(h);
    }
    private static String differs(String s, String from) {
        return Names.same(s).equals(Names.same(from)) ? "" : s;
    }
    private String partOf(int la, int lo) {
        Part[] b = {null};
        double[] far = {4000};
        parts.near(la, lo, 3, p -> {
            double d = metres(la, lo, p.lat, p.lon);
            if (d < far[0]) {
                far[0] = d;
                b[0] = p;
            }
        });
        return b[0] == null ? "" : b[0].name;
    }

    /** For each of [at], which cluster it is of: those nearer than [APART] to one another are together. */
    static int[] clusters(List<int[]> at) {
        int n = at.size();
        int[] up = new int[n];
        for (int i = 0; i < n; i++) up[i] = i;
        // By squares a little wider than the gap: only neighbours are compared.
        Map<Long, List<Integer>> grid = new HashMap<>();
        int c = 150_000;
        for (int i = 0; i < n; i++) grid.computeIfAbsent(Grid.key(Math.floorDiv(at.get(i)[0], c), Math.floorDiv(at.get(i)[1], c)), k -> new ArrayList<>()).add(i);
        for (int i = 0; i < n; i++) {
            int y = Math.floorDiv(at.get(i)[0], c), x = Math.floorDiv(at.get(i)[1], c);
            for (int dy = 0; dy <= 1; dy++) for (int dx = dy == 0 ? 0 : -2; dx <= 2; dx++) for (int j : grid.getOrDefault(Grid.key(y + dy, x + dx), List.of())) {
                int a = root(up, i), b = root(up, j);
                if (a != b && metres(at.get(i)[0], at.get(i)[1], at.get(j)[0], at.get(j)[1]) < APART) up[Math.max(a, b)] = Math.min(a, b);
            }
        }
        int[] of = new int[n];
        Map<Integer, Integer> no = new HashMap<>();
        for (int i = 0; i < n; i++) of[i] = no.computeIfAbsent(root(up, i), k -> no.size());
        return of;
    }
    private static int root(int[] up, int i) {
        while (up[i] != i) i = up[i] = up[up[i]];
        return i;
    }
    static String most(Map<String, Integer> m) {
        return most(m, "");
    }
    private static <K extends Comparable<K>> K most(Map<K, Integer> m, K none) {
        return m.entrySet().stream().max(Map.Entry.<K, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(none);
    }

    /** Kinds that say what ground is, or what a building: not what is there. */
    private static final Set<String> GROUNDS = Set.of("landuse", "building", "boundary");
    /** One place given several times — a stop on both sides of the road, a river in pieces, a point and an outline — once. */
    private static void once(Town t) {
        Map<String, List<Place>> by = new HashMap<>(), all = new HashMap<>();
        List<Place> kept = new ArrayList<>();
        // A wood, a block of flats, the ground of a church after all else: they often bear the name of what stands there.
        List<Place> first = new ArrayList<>(), late = new ArrayList<>();
        for (Place p : t.places) (GROUNDS.contains(p.kind.substring(0, p.kind.indexOf('='))) ? late : first).add(p);
        first.addAll(late);
        // A square whose carriageway has its name is found by that; its number in Wikidata is the carriageway's too.
        first.removeIf(p -> {
            if (!p.kind.equals("place=square")) return false;
            for (Street s : t.streets) if (Names.same(s.name).equals(Names.same(p.name)) && metres(s.lat, s.lon, p.lat, p.lon) < 700) {
                if (s.wikidata == 0) s.wikidata = p.wikidata;
                return true;
            }
            return false;
        });
        for (Place p : first) {
            String key = p.kind.substring(0, p.kind.indexOf('=')), name = Names.fold(p.name);
            boolean stop = key.equals("railway") || key.equals("public_transport") || key.equals("highway"), ground = GROUNDS.contains(key);
            double near = key.equals("waterway") ? 20_000 : key.equals("place") ? 3000 : key.equals("boundary") || key.equals("landuse") ? 2000 : stop || ground ? 300 : 150;
            if (ground && all.getOrDefault(name, List.of()).stream().anyMatch(o -> metres(o.lat, o.lon, p.lat, p.lon) < near)) continue;
            all.computeIfAbsent(name, k -> new ArrayList<>()).add(p);
            List<Place> same = by.computeIfAbsent((stop ? "stop" : key) + " " + name, k -> new ArrayList<>());
            boolean had = false;
            for (Place o : same) if (metres(o.lat, o.lon, p.lat, p.lon) < near) {
                // Where one stops, not where the wheels stand: that is what is looked for.
                if (stop && Extract.ASKED.contains(p.kind) && !Extract.ASKED.contains(o.kind)) {
                    o.kind = p.kind;
                    o.lat = p.lat;
                    o.lon = p.lon;
                }
                o.others.addAll(p.others);
                if (o.number == null && p.number != null) {
                    o.number = p.number;
                    o.street = p.street;
                }
                if (o.ru.isEmpty()) o.ru = p.ru;
                if (o.en.isEmpty()) o.en = p.en;
                if (o.wikidata == 0) o.wikidata = p.wikidata;
                // All from one of them: the hours of one and the phone of the other may be of two shops.
                if (!o.isTold()) o.told = p.told;
                had = true;
                break;
            }
            if (had) continue;
            same.add(p);
            kept.add(p);
        }
        t.places.clear();
        t.places.addAll(kept);
    }
}
