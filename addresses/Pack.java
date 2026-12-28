import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.Deflater;

/** Writes the settlements of one region into its file. How the file is laid out is told in README.md. */
final class Pack {
    static final int MAGIC = 0x4D4C4132; // «MLA2»
    /** Said in each file itself: whose the data are. */
    static final String CREDIT = "© OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright";

    static final class Buf {
        byte[] b = new byte[1 << 16];
        int n;
        private void need(int k) {
            if (n + k > b.length) b = Arrays.copyOf(b, Math.max(b.length * 2, n + k));
        }
        void u(long v) {
            need(10);
            while ((v & ~0x7fL) != 0) {
                b[n++] = (byte) (v | 0x80);
                v >>>= 7;
            }
            b[n++] = (byte) v;
        }
        void z(long v) {
            u((v << 1) ^ (v >> 63));
        }
        void s(String s) {
            byte[] x = s.getBytes(StandardCharsets.UTF_8);
            u(x.length);
            raw(x, x.length);
        }
        void raw(byte[] x, int len) {
            need(len);
            System.arraycopy(x, 0, b, n, len);
            n += len;
        }
        byte[] squeezed() {
            Deflater d = new Deflater(9, true);
            d.setInput(b, 0, n);
            d.finish();
            byte[] z = new byte[n + 64];
            int k = d.deflate(z);
            d.end();
            return Arrays.copyOf(z, k);
        }
    }

    /** Records one after another, squeezed in pieces of about [size] bytes; the index: how long each is and how many records it holds. */
    private static final class Pieces {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final int size;
        final Buf buf = new Buf(), index = new Buf();
        int count, inPiece;
        Pieces(int size) {
            this.size = size;
        }
        boolean starts() {
            return buf.n == 0;
        }
        void end() {
            inPiece++;
            if (buf.n >= size) flush();
        }
        void flush() {
            if (buf.n == 0) return;
            byte[] z = buf.squeezed();
            out.write(z, 0, z.length);
            index.u(z.length);
            index.u(buf.n);
            index.u(inPiece);
            count++;
            buf.n = 0;
            inPiece = 0;
        }
    }

    /** Coordinates in the file are in 1/100 000 of a degree, about a metre. */
    private static int unit(int e7) {
        return Math.floorDiv(e7 + 50, 100);
    }

    /** What is in a file, for the list. */
    record Told(String code, String name, String date, int settlements, int streets, int houses, int places, int told, int nameless) {}

    private static List<String> sought(String name) {
        return Names.sought(Names.words(name));
    }
    /** The words that lead to a thing: of its name, of what it was called, and of both in Russian, learned where the map does not say. */
    private static Set<String> words(List<String> name, List<String> ru, Russian learned) {
        Set<String> out = new LinkedHashSet<>(name);
        if (!ru.isEmpty()) out.addAll(ru);
        else for (String w : name) out.addAll(learned.of(w));
        return out;
    }

    /** Words of English names that lead to nothing. */
    private static final Set<String> SMALL = Set.of("the", "and", "for", "near", "from", "with");
    /**
     * Words that are to lead to a thing too: those of what it is called in English that are read as none of [to], which do already — «Independence
     * Square» for «майдан Незалежності», but nothing of «Khreshchatyk Street».
     */
    private static List<String> english(String name, Set<String> to) {
        List<String> out = new ArrayList<>();
        for (String w : Names.words(name)) if (w.length() > 2 && Latin.is(w) && !SMALL.contains(w) && Query.said(w).equals(w) && !leads(w, to)) out.add(w);
        return out;
    }
    private static boolean leads(String latin, Set<String> to) {
        for (Latin.Reading r : Latin.readings(latin)) for (String w : to) if (w.equals(r.word()) || r.word().length() > 2 && w.startsWith(r.word())) return true;
        return false;
    }

    /** What is told of a place besides, if anything is: a bit for each thing, and the things. */
    private static void tell(Buf b, String[] told) {
        int has = 0;
        for (int i = 0; i < told.length; i++) if (!told[i].isEmpty()) has |= 1 << i;
        b.u(has);
        for (String s : told) if (!s.isEmpty()) b.s(s);
    }
    /** Near each other on the map, near each other in the file: by squares of 1/100 of a degree, their numbers' bits in turn. */
    private static long square(Gather.Place p) {
        long k = 0;
        int y = Math.floorDiv(unit(p.lat), 1000), x = Math.floorDiv(unit(p.lon), 1000);
        for (int i = 0; i < 16; i++) k |= ((long) (y >> i & 1) << (2 * i + 1)) | ((long) (x >> i & 1) << (2 * i));
        return k;
    }

    static Told write(File f, String code, String region, String date, List<Gather.Town> towns, List<Gather.Place> nameless, Map<Gather.Place, Gather.Town> about, Russian ofTowns,
            Russian ofStreets) throws IOException {
        towns.sort(Comparator.comparing((Gather.Town t) -> Names.fold(t.name)).thenComparing(t -> t.lat).thenComparing(t -> t.lon));
        Pieces towns_ = new Pieces(16384), streets_ = new Pieces(16384), houses_ = new Pieces(16384), places_ = new Pieces(16384), words_ = new Pieces(8192), told_ = new Pieces(16384), bare_ = new Pieces(16384);
        List<Gather.Street> streets = new ArrayList<>();
        int places = 0, houses = 0;
        Map<String, Integer> districts = new LinkedHashMap<>();
        TreeMap<String, List<Integer>[]> words = new TreeMap<>();
        int la = 0, lo = 0;
        for (int i = 0; i < towns.size(); i++) {
            Gather.Town t = towns.get(i);
            t.no = i;
            t.streets.sort(Comparator.comparing((Gather.Street s) -> Names.fold(s.name)).thenComparing(s -> s.name).thenComparing(s -> s.lat).thenComparing(s -> s.lon));
            for (Gather.Street s : t.streets) {
                s.no = streets.size();
                streets.add(s);
            }
            t.places.sort(Comparator.comparing((Gather.Place p) -> p.kind).thenComparing(p -> p.name).thenComparing(p -> p.lat).thenComparing(p -> p.lon));
            for (Gather.Place p : t.places) p.no = places++;
            Buf b = towns_.buf;
            if (towns_.starts()) la = lo = 0;
            b.s(t.name);
            b.u(t.kind);
            b.z(unit(t.lat) - la);
            b.z(unit(t.lon) - lo);
            la = unit(t.lat);
            lo = unit(t.lon);
            b.u(t.streets.size());
            b.u(t.places.size());
            b.u(t.district.isEmpty() ? 0 : districts.computeIfAbsent(t.district, k -> districts.size() + 1));
            towns_.end();
            Set<String> to = words(Names.words(t.name), Names.words(t.ru), ofTowns);
            for (String o : t.old) to.addAll(Names.words(o));
            to.addAll(english(t.en, to));
            for (String w : to) list(words, w, 0).add(i);
        }
        towns_.flush();
        for (Gather.Street s : streets) {
            Buf b = streets_.buf;
            b.s(s.name);
            b.s(s.old);
            b.s(s.part);
            b.z(unit(s.lat) - unit(s.town.lat));
            b.z(unit(s.lon) - unit(s.town.lon));
            b.u(s.houses.size());
            b.u(s.wikidata);
            streets_.end();
            s.houses.sort(Comparator.comparingInt((Gather.House h) -> Names.number(h.number())).thenComparing(h -> Names.tail(h.number())).thenComparing(Gather.House::lat).thenComparing(Gather.House::lon));
            int had = 0;
            la = unit(s.lat);
            lo = unit(s.lon);
            for (Gather.House h : s.houses) {
                int k = Names.number(h.number());
                String tail = Names.tail(h.number());
                houses_.buf.u(((long) (k - had) << 1) | (tail.isEmpty() ? 0 : 1));
                if (!tail.isEmpty()) houses_.buf.s(tail);
                houses_.buf.z(unit(h.lat()) - la);
                houses_.buf.z(unit(h.lon()) - lo);
                had = k;
                la = unit(h.lat());
                lo = unit(h.lon());
                houses++;
            }
            houses_.end();
            Set<String> to = words(sought(s.name), sought(s.ru), ofStreets);
            to.addAll(words(sought(s.old), sought(s.oldRu), ofStreets));
            to.addAll(Names.words(s.part));
            to.addAll(english(s.en, to));
            for (String w : to) list(words, w, 1).add(s.no);
        }
        streets_.flush();
        houses_.flush();
        Map<String, Integer> kinds = new LinkedHashMap<>();
        int before = 0, told = 0, lastTold = 0;
        Buf firstTold = new Buf();
        for (Gather.Town t : towns) for (Gather.Place p : t.places) {
            if (places_.starts()) before = 0;
            Buf b = places_.buf;
            b.s(p.name);
            b.u(kinds.computeIfAbsent(p.kind, k -> kinds.size()));
            b.u(t.no - before);
            before = t.no;
            b.z(unit(p.lat) - unit(t.lat));
            b.z(unit(p.lon) - unit(t.lon));
            b.u(p.wikidata);
            if (p.street == null || p.number == null) b.u(0);
            else {
                b.u(p.street.no + 1);
                b.s(p.number);
            }
            places_.end();
            if (p.isTold()) {
                Buf d = told_.buf;
                if (told_.starts()) {
                    lastTold = 0;
                    firstTold.u(p.no);
                }
                d.u(p.no - lastTold);
                lastTold = p.no;
                tell(d, p.told);
                told_.end();
                if (p.open()) told++;
            }
            Set<String> to = new LinkedHashSet<>(Names.words(p.name));
            to.addAll(Names.words(p.ru));
            for (String o : p.others) to.addAll(Names.words(o));
            to.addAll(english(p.en, to));
            for (String w : to) list(words, w, 2).add(p.no);
        }
        places_.flush();
        told_.flush();
        nameless.sort(Comparator.comparingLong(Pack::square).thenComparing(p -> p.lat).thenComparing(p -> p.lon).thenComparing(p -> p.kind).thenComparing(p -> String.join("\t", p.told)));
        Buf boxes = new Buf();
        int[] box = null;
        for (Gather.Place p : nameless) {
            Buf b = bare_.buf;
            int y = unit(p.lat), x = unit(p.lon);
            if (bare_.starts()) {
                if (box != null) for (int v : box) boxes.z(v);
                box = new int[]{y, x, y, x};
                la = lo = before = 0;
            }
            box = new int[]{Math.min(box[0], y), Math.min(box[1], x), Math.max(box[2], y), Math.max(box[3], x)};
            b.u(kinds.computeIfAbsent(p.kind, k -> kinds.size()));
            b.z(y - la);
            b.z(x - lo);
            la = y;
            lo = x;
            Gather.Town t = about.get(p);
            int no = t == null ? 0 : t.no + 1;
            b.z(no - before);
            before = no;
            if (p.street == null || p.number == null) b.u(0);
            else {
                b.u(p.street.no + 1);
                b.s(p.number);
            }
            tell(b, p.told);
            bare_.end();
        }
        if (box != null) for (int v : box) boxes.z(v);
        bare_.flush();
        // Every word there is, and where it stands: settlements, streets, places.
        Buf firsts = new Buf();
        String had = "";
        for (Map.Entry<String, List<Integer>[]> e : words.entrySet()) {
            Buf b = words_.buf;
            String w = e.getKey();
            if (words_.starts()) {
                had = "";
                firsts.s(w);
            }
            int c = 0;
            while (c < had.length() && c < w.length() && had.charAt(c) == w.charAt(c)) c++;
            b.u(c);
            b.s(w.substring(c));
            had = w;
            for (List<Integer> l : e.getValue()) {
                b.u(l == null ? 0 : l.size());
                int q = 0;
                if (l != null) for (int no : l) {
                    b.u(no - q);
                    q = no;
                }
            }
            words_.end();
        }
        words_.flush();
        List<Pieces> all = List.of(towns_, streets_, houses_, places_, words_);
        Buf index = new Buf();
        for (Pieces p : all) {
            index.u(p.count);
            index.raw(p.index.b, p.index.n);
        }
        index.raw(firsts.b, firsts.n);
        for (Map<String, Integer> l : List.of(kinds, districts)) {
            index.u(l.size());
            for (String k : l.keySet()) index.s(k);
        }
        for (String s : List.of(code, region, date, CREDIT)) index.s(s);
        // What was not there at first is after all that was: who does not know of it does not come to it.
        index.u(told_.count);
        index.raw(told_.index.b, told_.index.n);
        index.raw(firstTold.b, firstTold.n);
        index.u(bare_.count);
        index.raw(bare_.index.b, bare_.index.n);
        index.raw(boxes.b, boxes.n);
        byte[] z = index.squeezed();
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(MAGIC);
            o.writeInt(z.length);
            o.writeInt(index.n);
            for (Pieces p : all) o.writeInt(p.out.size());
            for (Pieces p : all) p.out.writeTo(o);
            o.write(z);
            told_.out.writeTo(o);
            bare_.out.writeTo(o);
        }
        return new Told(code, region, date, towns.size(), streets.size(), houses, places, told, nameless.size());
    }

    @SuppressWarnings("unchecked") private static List<Integer> list(TreeMap<String, List<Integer>[]> m, String w, int i) {
        List<Integer>[] a = m.computeIfAbsent(w, k -> (List<Integer>[]) new List<?>[3]);
        if (a[i] == null) a[i] = new ArrayList<>();
        return a[i];
    }
}
