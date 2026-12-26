"""The regions as borders.tsv draws them: which of them a place is in."""


class Region:
    def __init__(self, code):
        self.code, self.rings = code, []  # each: points (latitude, longitude) in 1/10 000 of a degree
        self.south = self.west = 10 ** 9
        self.north = self.east = -10 ** 9

    def add(self, ring):
        self.rings.append(ring)
        self.south, self.north = min(self.south, min(p[0] for p in ring)), max(self.north, max(p[0] for p in ring))
        self.west, self.east = min(self.west, min(p[1] for p in ring)), max(self.east, max(p[1] for p in ring))

    def has(self, la, lo):
        if not (self.south <= la <= self.north and self.west <= lo <= self.east): return False
        inside = False
        for ring in self.rings:
            a, b = ring[-1]
            for c, d in ring:
                if (c > la) != (a > la) and lo < (b - d) * (la - c) / (a - c) + d: inside = not inside
                a, b = c, d
        return inside

    def far(self, la, lo):
        """How far it is, in 1/10 000 of a degree of latitude, from a place beside it."""
        least = 10.0 ** 9
        if la < self.south - 100 or la > self.north + 100 or lo < self.west - 200 or lo > self.east + 200: return least
        for ring in self.rings:
            a, b = ring[-1]
            for c, d in ring:
                y, x, ly, lx = la - a, (lo - b) * .65, c - a, (d - b) * .65
                k = max(0.0, min(1.0, (y * ly + x * lx) / (ly * ly + lx * lx))) if ly or lx else 0.0
                least = min(least, ((y - k * ly) ** 2 + (x - k * lx) ** 2) ** .5)
                a, b = c, d
        return least


def read(path):
    regions = {}
    for line in open(path, encoding='utf-8'):
        code, points = line.rstrip('\n').split('\t')
        n, la, lo, ring = [int(x) for x in points.split()], 0, 0, []
        for i in range(0, len(n), 2):
            la, lo = la + n[i], lo + n[i + 1]
            ring.append((la, lo))
        regions.setdefault(code, Region(code)).add(ring)
    return list(regions.values())


def of(regions, latitude, longitude):
    """The code of the region a place is in; None: in none. The outlines are drawn roughly: between two of them, the nearer."""
    la, lo = latitude * 10_000, longitude * 10_000
    for r in regions:
        if r.has(la, lo): return r.code
    near = min(regions, key=lambda r: r.far(la, lo))
    return near.code if near.far(la, lo) <= 20 else None
