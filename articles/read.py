"""read.py <file.mlw> <latitude,longitude | Q243 | uk:Луцьк> [metres]

What a file has about a place on the map, a thing of Wikidata or an article. The app reads the files in the same way.
"""
import collections, hashlib, math, struct, sys, zlib

from pack import MAGIC, crc, quoted

Told = collections.namedtuple('Told', 'lang title about names')
Picture = collections.namedtuple('Picture', 'file url width height author licence')


class Reader:
    def __init__(self, b, at=0): self.b, self.at = b, at

    def u(self):
        v = shift = 0
        while True:
            c = self.b[self.at]
            self.at += 1
            v |= (c & 0x7f) << shift
            if c < 0x80: return v
            shift += 7

    def z(self):
        v = self.u()
        return v >> 1 if not v & 1 else -(v + 1 >> 1)

    def s(self):
        n = self.u()
        self.at += n
        return self.b[self.at - n:self.at].decode()


class Place:
    def __init__(self, no, la, lo, qid, told, titles, picture):
        self.no, self.la, self.lo, self.qid, self.told, self.titles, self.picture = no, la, lo, qid, told, titles, picture


class File:
    def __init__(self, path):
        self.b = open(path, 'rb').read()
        if self.b[:4] != MAGIC: raise ValueError('not a file of articles')
        z, raw, *lengths = struct.unpack('>6I', self.b[4:28])
        starts, at = [], 28
        for n in lengths:
            starts.append(at)
            at += n
        index = Reader(self.unpacked(at, z, raw))
        self.parts = []  # for each: where each piece lies, its lengths, its first record
        for at in starts:
            pieces, first = [], 0
            for _ in range(index.u()):
                packed, raw, records = index.u(), index.u(), index.u()
                pieces.append((at, packed, raw, first))
                at += packed
                first += records
            self.parts.append((pieces, first))
        self.boxes = [[index.z() for _ in range(4)] for _ in self.parts[0][0]]
        self.firsts = [[index.u() for _ in self.parts[i][0]] for i in (2, 3)]
        self.languages, self.patterns, self.licences = [[index.s() for _ in range(index.u())] for _ in range(3)]
        self.rings = []
        for _ in range(index.u()):
            ring, y, x = [], 0, 0
            for _ in range(index.u()):
                y += index.z()
                x += index.z()
                ring.append((y, x))
            self.rings.append(ring)
        self.code, self.name, self.date, self.credit = [index.s() for _ in range(4)]

    def unpacked(self, at, packed, raw):
        b = zlib.decompress(self.b[at:at + packed], -15)
        if len(b) != raw: raise ValueError('damaged')
        return b

    def piece(self, part, i): return Reader(self.unpacked(*self.parts[part][0][i][:3]))

    def places(self, i):
        """Those of one piece."""
        r, no, la, lo = self.piece(0, i), self.parts[0][0][i][3], 0, 0
        while r.at < len(r.b):
            n = r.u()
            end = r.at + n
            la += r.z()
            lo += r.z()
            qid = r.u()
            told = []
            for _ in range(r.u()): told.append(Told(self.languages[r.u()], r.s(), r.s(), [r.s() for _ in range(r.u())]))
            titles = [(self.languages[r.u()], r.s()) for _ in range(r.u())]
            file, picture = r.s(), None
            if file:
                p = r.u()
                h = hashlib.md5(file.replace(' ', '_').encode()).hexdigest()
                url = self.patterns[p - 1].replace('{n}', quoted(file)).replace('{ab}', h[:2]).replace('{a}', h[0]) if p else r.s()
                picture = Picture(file, url, r.u(), r.u(), r.s(), self.licences[r.u()])
            if r.at != end: raise ValueError('damaged')
            yield Place(no, la, lo, qid, told, titles, picture)
            no += 1

    def holding(self, part, record):
        """The piece of a part with the record."""
        lo, hi, all_ = 0, len(self.parts[part][0]), self.parts[part][0]
        while hi - lo > 1:
            mid = (lo + hi) // 2
            if all_[mid][3] <= record: lo = mid
            else: hi = mid
        return lo

    def place(self, no):
        for p in self.places(self.holding(0, no)):
            if p.no == no: return p

    def texts(self, place):
        i = self.holding(1, place.no)
        r = self.piece(1, i)
        for _ in range(place.no - self.parts[1][0][i][3]):
            n = r.u()
            r.at += n
        r.u()
        return [r.s() for _ in place.told]

    def under(self, part, key):
        """The places under a number: of Wikidata in the third part, of a title in the fourth."""
        first, found = self.firsts[part - 2], []
        for i in range(len(first)):
            # What stands at the end of a piece may go on in the next one.
            if first[i] > key or i + 1 < len(first) and first[i + 1] < key: continue
            r, had = self.piece(part, i), 0
            while r.at < len(r.b):
                had += r.u()
                no = r.u()
                if had == key: found.append(no)
        return found

    def by_number(self, qid): return next(map(self.place, self.under(2, qid)), None)

    def by_title(self, lang, title):
        # Two titles may come to one number: the place itself says what it is called.
        return next((p for p in map(self.place, self.under(3, crc(lang, title))) if (lang, title) in [t[:2] for t in p.told] + p.titles), None)

    def near(self, latitude, longitude, metres):
        """The places no farther than so many metres, the nearest first, each with how far it is."""
        tall = metres / 1.1132 + 1
        wide = tall / max(.01, math.cos(math.radians(latitude)))
        y, x = latitude * 1e5, longitude * 1e5
        found = []
        for i, (south, west, north, east) in enumerate(self.boxes):
            if south > y + tall or north < y - tall or west > x + wide or east < x - wide: continue
            for p in self.places(i):
                d = far(latitude, longitude, p.la / 1e5, p.lo / 1e5)
                if d <= metres: found.append((d, p))
        return sorted(found, key=lambda f: (f[0], f[1].no))

    def has(self, latitude, longitude):
        """Whether the place is in the region the file is of."""
        y, x, inside = latitude * 1e4, longitude * 1e4, False
        for ring in self.rings:
            a, b = ring[-1]
            for c, d in ring:
                if (c > y) != (a > y) and x < (b - d) * (y - c) / (a - c) + d: inside = not inside
                a, b = c, d
        return inside


def far(la, lo, la2, lo2):
    """Metres between two places near each other."""
    y, x = math.radians(la2 - la), math.radians(lo2 - lo)
    h = math.sin(y / 2) ** 2 + math.cos(math.radians(la)) * math.cos(math.radians(la2)) * math.sin(x / 2) ** 2
    return 2 * 6_371_008.8 * math.asin(math.sqrt(h))


def told(f, p):
    out = [f'{p.la / 1e5:.5f} {p.lo / 1e5:.5f} Q{p.qid}']
    for t, text in zip(p.told, f.texts(p)): out.append(f'  {t.lang}: {t.title} | {t.about} | {"; ".join(t.names)} | {text}'.replace('\n', '¶'))
    if p.titles: out.append('  besides: ' + '; '.join(f'{lang}: {title}' for lang, title in p.titles))
    if p.picture: out.append('  ' + ' | '.join(map(str, p.picture)))
    return '\n'.join(out)


def main():
    f, q = File(sys.argv[1]), sys.argv[2]
    if q[:1] == 'Q' and q[1:].isdigit(): found = [f.by_number(int(q[1:]))]
    elif ':' in q: found = [f.by_title(*q.split(':', 1))]
    else: found = [p for _, p in f.near(*map(float, q.split(',')), float(sys.argv[3]) if len(sys.argv) > 3 else 1000)]
    print('\n'.join(told(f, p) for p in found if p) or 'nothing')


if __name__ == '__main__': main()
