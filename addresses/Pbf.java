import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Reads an OpenStreetMap .osm.pbf file, block by block. Nothing but the JDK. */
final class Pbf {
    record Blob(long at, int size, boolean data) {}

    /** Where each blob of the file lies, the first [most] of them: the headers alone are read. */
    static List<Blob> blobs(RandomAccessFile f, int most) throws IOException {
        List<Blob> out = new ArrayList<>();
        long at = 0, end = f.length();
        byte[] head = new byte[64 * 1024];
        while (at < end && out.size() < most) {
            f.seek(at);
            int n = f.readInt();
            if (n < 0 || n > head.length) throw new IOException("header of " + n + " at " + at);
            f.readFully(head, 0, n);
            Reader r = new Reader(head, 0, n);
            String type = null;
            int size = -1;
            while (r.more()) {
                int tag = r.varint32();
                switch (tag >>> 3) {
                    case 1 -> type = r.string();
                    case 3 -> size = r.varint32();
                    default -> r.skip(tag & 7);
                }
            }
            if (type == null || size < 0 || size > 64 * 1024 * 1024) throw new IOException("blob " + type + " of " + size);
            out.add(new Blob(at + 4 + n, size, type.equals("OSMData")));
            at += 4 + n + size;
        }
        return out;
    }

    /** The moment the map in [f] was as it is there, in seconds of 1970; 0: the file does not say. */
    static long when(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            Blob head = blobs(r, 1).get(0);
            byte[] raw = new byte[head.size];
            r.seek(head.at);
            r.readFully(raw);
            byte[] b = inflate(raw, raw.length);
            Reader in = new Reader(b, 0, b.length);
            while (in.more()) {
                int tag = in.varint32();
                if (tag >>> 3 == 32) return in.varint64();
                in.skip(tag & 7);
            }
            return 0;
        }
    }

    static byte[] inflate(byte[] blob, int size) throws IOException {
        Reader r = new Reader(blob, 0, size);
        int raw = -1;
        byte[] out = null;
        int zAt = -1, zLen = 0;
        while (r.more()) {
            int tag = r.varint32();
            switch (tag >>> 3) {
                case 1 -> {
                    int n = r.varint32();
                    out = Arrays.copyOfRange(blob, r.at, r.at + n);
                    r.at += n;
                }
                case 2 -> raw = r.varint32();
                case 3 -> {
                    zLen = r.varint32();
                    zAt = r.at;
                    r.at += zLen;
                }
                default -> r.skip(tag & 7);
            }
        }
        if (out != null) return out;
        if (zAt < 0 || raw < 0 || raw > 64 * 1024 * 1024) throw new IOException("a blob packed in another way");
        Inflater inf = new Inflater();
        try {
            inf.setInput(blob, zAt, zLen);
            out = new byte[raw];
            int n = 0;
            while (n < raw) {
                int k = inf.inflate(out, n, raw - n);
                if (k <= 0) throw new IOException("blob cut short");
                n += k;
            }
            return out;
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            inf.end();
        }
    }

    /** What is told of a block's things as they are read. Tags are given as indexes into the block's strings. */
    interface Sink {
        default boolean nodes() {
            return true;
        }
        default boolean ways() {
            return true;
        }
        default boolean relations() {
            return true;
        }
        void node(Block b, long id, int lat, int lon, int[] kv, int from, int to);
        void way(Block b, long id, int[] keys, int[] vals, int tags, long[] refs, int n);
        void relation(Block b, long id, int[] keys, int[] vals, int tags, long[] ids, int[] types, int[] roles, int n);
    }

    /** One block unpacked: its strings, and how its coordinates are counted. Coordinates are given in 1e-7 degrees. */
    static final class Block {
        final byte[] b;
        final int[] sAt, sLen;
        final String[] made;
        int granularity = 100;
        long latOff = 0, lonOff = 0;
        final List<int[]> groups = new ArrayList<>();
        boolean hasNodes, hasWays, hasRelations;

        Block(byte[] b) {
            this.b = b;
            Reader r = new Reader(b, 0, b.length);
            int[] at = new int[1024], len = new int[1024];
            int n = 0;
            while (r.more()) {
                int tag = r.varint32();
                switch (tag >>> 3) {
                    case 1 -> {
                        int end = r.varint32() + r.at;
                        while (r.at < end) {
                            r.varint32();
                            int l = r.varint32();
                            if (n == at.length) {
                                at = Arrays.copyOf(at, n * 2);
                                len = Arrays.copyOf(len, n * 2);
                            }
                            at[n] = r.at;
                            len[n++] = l;
                            r.at += l;
                        }
                    }
                    case 2 -> {
                        int l = r.varint32();
                        groups.add(new int[]{r.at, r.at + l});
                        int kind = (b[r.at] & 0xff) >>> 3;
                        if (kind <= 2) hasNodes = true;
                        else if (kind == 3) hasWays = true;
                        else hasRelations = true;
                        r.at += l;
                    }
                    case 17 -> granularity = r.varint32();
                    case 19 -> latOff = r.varint64();
                    case 20 -> lonOff = r.varint64();
                    default -> r.skip(tag & 7);
                }
            }
            sAt = Arrays.copyOf(at, n);
            sLen = Arrays.copyOf(len, n);
            made = new String[n];
        }

        String s(int i) {
            String v = made[i];
            if (v == null) made[i] = v = new String(b, sAt[i], sLen[i], StandardCharsets.UTF_8);
            return v;
        }

        int e7(long off, long v) {
            return (int) ((off + granularity * v) / 100);
        }

        void read(Sink k) {
            for (int[] g : groups) {
                Reader r = new Reader(b, g[0], g[1]);
                while (r.more()) {
                    int tag = r.varint32();
                    int field = tag >>> 3;
                    int l = r.varint32(), end = r.at + l;
                    switch (field) {
                        case 1 -> {
                            if (k.nodes()) plain(new Reader(b, r.at, end), k);
                        }
                        case 2 -> {
                            if (k.nodes()) dense(new Reader(b, r.at, end), k);
                        }
                        case 3 -> {
                            if (k.ways()) way(new Reader(b, r.at, end), k);
                        }
                        case 4 -> {
                            if (k.relations()) relation(new Reader(b, r.at, end), k);
                        }
                        default -> {
                        }
                    }
                    r.at = end;
                }
            }
        }

        private int[] ints = new int[256], ints2 = new int[256], types = new int[256], roles = new int[256];
        private long[] longs = new long[8192];

        private int packed32(Reader r, boolean second) {
            int end = r.varint32() + r.at, n = 0;
            int[] to = second ? ints2 : ints;
            while (r.at < end) {
                if (n == to.length) to = Arrays.copyOf(to, n * 2);
                to[n++] = r.varint32();
            }
            if (second) ints2 = to;
            else ints = to;
            return n;
        }

        private void plain(Reader r, Sink k) {
            long id = 0, lat = 0, lon = 0;
            int n = 0;
            while (r.more()) {
                int tag = r.varint32();
                switch (tag >>> 3) {
                    case 1 -> id = r.sint64();
                    case 2 -> n = packed32(r, false);
                    case 3 -> packed32(r, true);
                    case 8 -> lat = r.sint64();
                    case 9 -> lon = r.sint64();
                    default -> r.skip(tag & 7);
                }
            }
            int[] kv = new int[2 * n];
            for (int i = 0; i < n; i++) {
                kv[2 * i] = ints[i];
                kv[2 * i + 1] = ints2[i];
            }
            k.node(this, id, e7(latOff, lat), e7(lonOff, lon), kv, 0, 2 * n);
        }

        private void dense(Reader r, Sink k) {
            int[] at = new int[4], end = new int[4];
            while (r.more()) {
                int tag = r.varint32(), field = tag >>> 3;
                int i = switch (field) {
                    case 1 -> 0;
                    case 8 -> 1;
                    case 9 -> 2;
                    case 10 -> 3;
                    default -> -1;
                };
                if (i < 0) {
                    r.skip(tag & 7);
                    continue;
                }
                int l = r.varint32();
                at[i] = r.at;
                end[i] = r.at += l;
            }
            Reader ids = new Reader(b, at[0], end[0]), lats = new Reader(b, at[1], end[1]), lons = new Reader(b, at[2], end[2]);
            int[] kv = new int[Math.max(16, end[3] - at[3])];
            int n = 0;
            Reader t = new Reader(b, at[3], end[3]);
            while (t.more()) kv[n++] = t.varint32();
            long id = 0, lat = 0, lon = 0;
            int p = 0;
            while (ids.more()) {
                id += ids.sint64();
                lat += lats.sint64();
                lon += lons.sint64();
                int from = p;
                if (n > 0) {
                    while (kv[p] != 0) p += 2;
                }
                k.node(this, id, e7(latOff, lat), e7(lonOff, lon), kv, from, p);
                if (n > 0) p++;
            }
        }

        private void way(Reader r, Sink k) {
            long id = 0;
            int n = 0, refs = 0;
            while (r.more()) {
                int tag = r.varint32();
                switch (tag >>> 3) {
                    case 1 -> id = r.varint64();
                    case 2 -> n = packed32(r, false);
                    case 3 -> packed32(r, true);
                    case 8 -> {
                        int end = r.varint32() + r.at;
                        long v = 0;
                        while (r.at < end) {
                            if (refs == longs.length) longs = Arrays.copyOf(longs, refs * 2);
                            longs[refs++] = v += r.sint64();
                        }
                    }
                    default -> r.skip(tag & 7);
                }
            }
            k.way(this, id, ints, ints2, n, longs, refs);
        }

        private void relation(Reader r, Sink k) {
            long id = 0;
            int n = 0, m = 0;
            while (r.more()) {
                int tag = r.varint32();
                switch (tag >>> 3) {
                    case 1 -> id = r.varint64();
                    case 2 -> n = packed32(r, false);
                    case 3 -> packed32(r, true);
                    case 8 -> {
                        int end = r.varint32() + r.at, i = 0;
                        while (r.at < end) {
                            if (i == roles.length) roles = Arrays.copyOf(roles, i * 2);
                            roles[i++] = r.varint32();
                        }
                    }
                    case 9 -> {
                        int end = r.varint32() + r.at;
                        long v = 0;
                        while (r.at < end) {
                            if (m == longs.length) longs = Arrays.copyOf(longs, m * 2);
                            longs[m++] = v += r.sint64();
                        }
                    }
                    case 10 -> {
                        int end = r.varint32() + r.at, i = 0;
                        while (r.at < end) {
                            if (i == types.length) types = Arrays.copyOf(types, i * 2);
                            types[i++] = r.varint32();
                        }
                    }
                    default -> r.skip(tag & 7);
                }
            }
            k.relation(this, id, ints, ints2, n, longs, types, roles, m);
        }
    }

    static final class Reader {
        final byte[] b;
        int at;
        final int end;
        Reader(byte[] b, int at, int end) {
            this.b = b;
            this.at = at;
            this.end = end;
        }
        boolean more() {
            return at < end;
        }
        int varint32() {
            return (int) varint64();
        }
        long varint64() {
            long v = 0;
            int s = 0;
            while (true) {
                byte x = b[at++];
                v |= (long) (x & 0x7f) << s;
                if (x >= 0) return v;
                s += 7;
                if (s > 63) throw new IllegalStateException("varint");
            }
        }
        long sint64() {
            long v = varint64();
            return (v >>> 1) ^ -(v & 1);
        }
        String string() {
            int n = varint32();
            String s = new String(b, at, n, StandardCharsets.UTF_8);
            at += n;
            return s;
        }
        void skip(int wire) {
            switch (wire) {
                case 0 -> varint64();
                case 1 -> at += 8;
                case 2 -> {
                    int n = varint32();
                    at += n;
                }
                case 5 -> at += 4;
                default -> throw new IllegalStateException("wire " + wire);
            }
        }
    }
}
