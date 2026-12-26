"""pack.py <borders.tsv> <folder of collect.py> <new empty folder> [--only UA-07] [--some]

Writes what was collected into a file for each region. How a file is laid out is told in README.md; read.py reads it. Beside them counts.tsv:
what is in each. Refuses while something has not been asked about yet, unless told --some.
"""
import argparse, collections, hashlib, json, math, pathlib, struct, sys, urllib.parse, zlib

import area
from collect import LANGUAGES, SPOKEN, told_of

MAGIC = b'MLW1'
# Said in each file itself: whose the texts are.
CREDIT = 'Wikipedia contributors, CC BY-SA 4.0, https://creativecommons.org/licenses/by-sa/4.0/; names and descriptions: Wikidata, CC0'
# A beginning longer than this ends with the paragraph, or else the sentence, that does not go over it.
LONGEST = 3000
# More names than this of one thing in one language are not of use.
NAMES = 12


class Buf:
    def __init__(self): self.b = bytearray()

    def u(self, v):
        while v > 0x7f:
            self.b.append(v & 0x7f | 0x80)
            v >>= 7
        self.b.append(v)

    def z(self, v): self.u(v << 1 if v >= 0 else (-v << 1) - 1)

    def s(self, text):
        t = text.encode()
        self.u(len(t))
        self.b += t


def squeezed(raw):
    c = zlib.compressobj(9, zlib.DEFLATED, -15, 9)
    return c.compress(bytes(raw)) + c.flush()


class Part:
    """Records one after another, cut into pieces of about [size] bytes, each squeezed apart."""

    def __init__(self, size): self.size, self.out, self.pieces, self.buf, self.records = size, bytearray(), [], Buf(), 0

    def starts(self): return not self.records

    def end(self):
        self.records += 1
        if len(self.buf.b) >= self.size: self.flush()

    def flush(self):
        if not self.records: return
        z = squeezed(self.buf.b)
        self.out += z
        self.pieces.append((len(z), len(self.buf.b), self.records))
        self.buf, self.records = Buf(), 0


def shorter(text, most=LONGEST):
    """The beginning of [text] no longer than [most]: whole paragraphs, or whole sentences of the first; «…» where a sentence had to be cut."""
    if len(text) <= most: return text
    at = text.rfind('\n', 0, most + 1)
    if at >= most // 3: return text[:at].rstrip()
    ends = [text.rfind(m, 0, most) + 1 for m in ('. ', '! ', '? ', '.\n')]
    if max(ends) >= most // 3: return text[:max(ends)].rstrip()
    return text[:text.rfind(' ', 0, most)].rstrip(' ,;:—–-') + '…'


def quoted(file):
    """A picture's name as it stands in its address."""
    return urllib.parse.quote(file.replace(' ', '_'), safe='')


def pattern(file, url):
    """The address with {n} for the picture's name, {a} and {ab} for the folders it is in: the same for nearly all pictures."""
    h = hashlib.md5(file.replace(' ', '_').encode()).hexdigest()
    p = url.replace(quoted(file), '{n}').replace(f'/{h[0]}/{h[:2]}/', '/{a}/{ab}/')
    return p if p.replace('{n}', quoted(file)).replace('{ab}', h[:2]).replace('{a}', h[0]) == url and '{n}' in p else None


def morton(la, lo):
    """Places near each other on the map near each other in the file: by the digits of both, one of each in turn."""
    m = 0
    for i in range(24): m |= (la >> i & 1) << 2 * i + 1 | (lo >> i & 1) << 2 * i
    return m


def middle(all_):
    """Where a place is, of what its articles say: with three of them, what is nearest to the two others; else the first."""
    if len(all_) < 3: return all_[0]
    d = lambda a, b: math.hypot(a[0] - b[0], (a[1] - b[1]) * .65)
    return min(all_, key=lambda a: sum(d(a, b) for b in all_))


def crc(lang, title): return zlib.crc32(f'{lang}:{title}'.encode())


def write(path, code, name, date, places, rings):
    """places: of each {'at', 'qid', 'told': [(language, article)], 'titles': [(another language, title)], 'picture': (file, what is known of it) or None}."""
    unit = lambda d: math.floor(d * 100_000 + .5)
    places.sort(key=lambda p: (morton(unit(p['at'][0]), unit(p['at'][1])), p['qid'] or 0, p['told'][0][1]['title']))
    heads, texts, numbers, titles = Part(16384), Part(49152), Part(8192), Part(8192)
    patterns = collections.Counter(q for p in places if p['picture'] and (q := pattern(p['picture'][0], p['picture'][1]['url'])))
    patterns = [q for q, n in patterns.most_common() if n > 2]
    licences = [q for q, _ in collections.Counter(p['picture'][1].get('licence', '') for p in places if p['picture']).most_common()]
    boxes, by_number, by_title, la, lo = [], [], [], 0, 0
    for i, p in enumerate(places):
        y, x = unit(p['at'][0]), unit(p['at'][1])
        if heads.starts():
            la = lo = 0
            boxes.append([y, x, y, x])
        box = boxes[-1]
        box[:] = min(box[0], y), min(box[1], x), max(box[2], y), max(box[3], x)
        r = Buf()
        r.z(y - la)
        r.z(x - lo)
        la, lo = y, x
        r.u(p['qid'] or 0)
        r.u(len(p['told']))
        for lang, a in p['told']:
            r.u(SPOKEN.index(lang))
            r.s(a['title'])
            r.s(a.get('about', ''))
            names = a.get('names', [])[:NAMES]
            r.u(len(names))
            for n in names: r.s(n)
            by_title.append((crc(lang, a['title']), i))
        r.u(len(p['titles']))
        for lang, title in p['titles']:
            r.u(SPOKEN.index(lang))
            r.s(title)
            by_title.append((crc(lang, title), i))
        if not p['picture']: r.s('')
        else:
            file, told = p['picture']
            r.s(file)
            q = pattern(file, told['url'])
            if q in patterns: r.u(patterns.index(q) + 1)
            else:
                r.u(0)
                r.s(told['url'])
            r.u(told.get('w', 0))
            r.u(told.get('h', 0))
            r.s(told.get('author', ''))
            r.u(licences.index(told.get('licence', '')))
        heads.buf.u(len(r.b))
        heads.buf.b += r.b
        heads.end()
        r = Buf()
        for _, a in p['told']: r.s(shorter(a['text']))
        texts.buf.u(len(r.b))
        texts.buf.b += r.b
        texts.end()
        if p['qid']: by_number.append((p['qid'], i))
    heads.flush()
    texts.flush()
    firsts = []
    for part, all_ in (numbers, by_number), (titles, by_title):
        first, had = [], 0
        for key, i in sorted(all_):
            if part.starts():
                had = 0
                first.append(key)
            part.buf.u(key - had)
            part.buf.u(i)
            had = key
            part.end()
        part.flush()
        firsts.append(first)
    index = Buf()
    parts = [heads, texts, numbers, titles]
    for part in parts:
        index.u(len(part.pieces))
        for piece in part.pieces:
            for n in piece: index.u(n)
    for box in boxes:
        for n in box: index.z(n)
    for first in firsts:
        for key in first: index.u(key)
    for words in SPOKEN, patterns, licences:
        index.u(len(words))
        for w in words: index.s(w)
    index.u(len(rings))
    for ring in rings:
        index.u(len(ring))
        y = x = 0
        for a, b in ring:
            index.z(a - y)
            index.z(b - x)
            y, x = a, b
    for w in code, name, date, CREDIT: index.s(w)
    z = squeezed(index.b)
    with open(path, 'wb') as f:
        f.write(MAGIC + struct.pack('>2I', len(z), len(index.b)) + struct.pack('>4I', *(len(p.out) for p in parts)))
        for p in parts: f.write(p.out)
        f.write(z)
    return [len(p.out) for p in parts], len(z)


def collected(folder):
    """What there is of every place on the map: the places of each region, and what was never asked about."""
    read = lambda f, key: {key(r): r for r in map(json.loads, open(folder / f, encoding='utf-8'))}
    articles = read('articles.jsonl', lambda r: (r['lang'], r['page']))
    known = read('things.jsonl', lambda r: r['qid'])
    others = read('others.jsonl', lambda r: (r['lang'], r['asked']))
    pictures = read('pictures.jsonl', lambda r: r['file'])
    things, on_it, by_wikidata, left = {}, [], {}, 0
    for line in open(folder / 'places.tsv', encoding='utf-8'):
        lang, page, la, lo, code = line.rstrip('\n').split('\t')
        at = float(la), float(lo)
        if lang == 'wikidata':
            by_wikidata[f'Q{page}'] = at, code
            continue
        on_it.append((lang, int(page)))
        a = articles.get((lang, int(page)))
        if a is None: left += 1
        elif 'text' in a: things.setdefault(a.get('qid') or (lang, page), {}).setdefault(lang, (a, at, code))
    left += sum(k not in others for k in told_of(on_it, articles, known, by_wikidata))
    regions = collections.defaultdict(list)
    for qid, told in {**dict.fromkeys(by_wikidata, {}), **things}.items():
        links = {}
        if isinstance(qid, str):
            left += qid not in known
            links = known.get(qid, {}).get('links', {})
        # Where it is, its articles say, and only when none does, Wikidata.
        placed = [told[lang][1:] for lang in LANGUAGES if lang in told] or [by_wikidata[qid]]
        at = middle([p[0] for p in placed])
        words = []
        for lang in LANGUAGES:
            a = told[lang][0] if lang in told else others.get((lang, links.get(lang)), {})
            # What an article with no place leads to may be of another thing: of the district, where the village has only a line in it.
            if 'text' in a and (lang in told or a.get('qid') == qid): words.append((lang, a))
        if not words: continue
        images = [a['image'] for _, a in words if 'image' in a]
        left += sum(i not in pictures for i in images[:1])
        shown = next(((i, pictures[i]) for i in images if 'url' in pictures.get(i, {})), None)
        regions[next(code for where, code in placed if where == at)].append({
            'at': at, 'qid': int(qid[1:]) if isinstance(qid, str) else None, 'told': words,
            'titles': [(lang, links[lang]) for lang in SPOKEN if lang not in LANGUAGES and lang in links], 'picture': shown})
    return regions, left


def main():
    p = argparse.ArgumentParser()
    p.add_argument('borders')
    p.add_argument('collected', type=pathlib.Path)
    p.add_argument('out', type=pathlib.Path)
    p.add_argument('--names', default='', help='regions.tsv: what each is called')
    p.add_argument('--only', default='')
    p.add_argument('--some', action='store_true')
    a = p.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    if any(a.out.iterdir()): sys.exit(f'{a.out} is not empty')
    names = {c[0]: c[2] for c in (line.rstrip('\n').split('\t') for line in open(a.names, encoding='utf-8')) if len(c) > 2} if a.names else {}
    regions, left = collected(a.collected)
    if left and not a.some: sys.exit(f'{left:,} not asked about yet')
    date = max(json.loads(line)['on'] for line in open(a.collected / 'articles.jsonl', encoding='utf-8'))
    rows = ['\t'.join(['code', 'date', 'bytes', 'places', *LANGUAGES, 'pictures'])]
    sums, sizes = [0] * (3 + len(LANGUAGES)), [0] * 5
    for r in area.read(a.borders):
        if a.only and r.code not in a.only.split(','): continue
        places = regions.get(r.code, [])
        if not places: sys.exit(f'nothing of {r.code}')
        f = a.out / f'{r.code}.mlw'
        parts, index = write(f, r.code, names.get(r.code, r.code), date, places, r.rings)
        row = [f.stat().st_size, len(places), *(sum(any(l == lang for l, _ in q['told']) for q in places) for lang in LANGUAGES), sum(q['picture'] is not None for q in places)]
        rows.append('\t'.join([r.code, date, *map(str, row)]))
        sums = [x + y for x, y in zip(sums, row)]
        sizes = [x + y for x, y in zip(sizes, [*parts, index])]
    (a.out / 'counts.tsv').write_text('\n'.join(rows) + '\n', encoding='utf-8')
    print('\n'.join(rows))
    print(f'{len(rows) - 1} files, {sums[0] / 1e6:.1f} MB: places {sums[1]:,}, ' + ', '.join(f'{lang} {n:,}' for lang, n in zip(LANGUAGES, sums[2:])) + f', pictures {sums[-1]:,}')
    print('of that: ' + ', '.join(f'{n} {s / 1e6:.2f} MB' for n, s in zip(['heads', 'texts', 'numbers', 'titles', 'indices'], sizes)))


if __name__ == '__main__': main()
