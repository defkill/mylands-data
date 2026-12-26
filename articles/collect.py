"""collect.py <borders.tsv> <folder> [--minutes 300] [--pause 0.5] [--only UA-07,UA-46] [--fresh 20] [--show]

What Wikipedia tells of the places of Ukraine, in Ukrainian, Russian and English: which articles have a place on the map is read from
the dumps, their beginnings and pictures are asked of Wikipedia and Commons. An article that does not say where its subject is may be of
a thing that another one puts on the map, or Wikidata does: rivers and stops, mostly. In which languages a thing has articles, Wikidata
tells too. Into the folder: articles.jsonl, things.jsonl, others.jsonl (the articles with no place) and pictures.jsonl, a line for each
asked about; placed.jsonl, the things Wikidata has in Ukraine; and places.tsv, where each article is, and each thing no article places.

What is in the folder already is not asked for anew: first come those never asked about, then those asked about the longest ago, until the
time is up. So a run that was cut short goes on in the next one, whatever the servers allow. Ends with 3 while something has never been
asked about.
"""
import argparse, datetime, gzip, html, http.client, json, pathlib, re, sys, time, urllib.parse, urllib.request

import area

LANGUAGES = ['uk', 'ru', 'en']
# The app speaks these too: of an article in one of them only its title is kept, for the app to ask for that one and no other.
SPOKEN = LANGUAGES + ['de', 'es', 'fr', 'hi', 'ja', 'zh']
# Who asks, and where to find who that is: https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy
AGENT = 'mylands-data/1.0 (https://github.com/defkill/mylands-data) python-http.client'
DUMP = 'https://dumps.wikimedia.org/{0}wiki/latest/{0}wiki-latest-geo_tags.sql.gz'
WIKIPEDIA = 'https://{0}.wikipedia.org/w/api.php'
COMMONS = 'https://commons.wikimedia.org/w/api.php'
WIKIDATA = 'https://www.wikidata.org/w/api.php'
SPARQL = 'https://query.wikidata.org/sparql'
# Everything of Ukraine that has a place and an article in one Wikipedia: plain SPARQL, for whichever engine is behind the service.
IN_UKRAINE = '''PREFIX wd: <http://www.wikidata.org/entity/>
PREFIX wdt: <http://www.wikidata.org/prop/direct/>
PREFIX schema: <http://schema.org/>
SELECT ?item ?where ?title WHERE {{
  ?item wdt:P17 wd:Q212 ; wdt:P625 ?where .
  ?article schema:about ?item ; schema:isPartOf <https://{0}.wikipedia.org/> ; schema:name ?title .
}}'''
# Not a place: of village councils alone there are ten thousand, each told of in the article of its village as well.
COUNCIL = re.compile(r'(^|\s)(рада|совет)( \(|$)', re.I)
# So many articles with their beginnings one answer holds, and so many of anything else.
ARTICLES, PICTURES, THINGS = 20, 50, 50
# As wide as the app shows a picture on the whole screen: one of the widths Wikimedia's servers make for everyone.
WIDE = 1280
SHOWN = {'image/jpeg', 'image/png', 'image/webp', 'image/gif'}


class Over(Exception):
    """The time is up."""


class Refused(Exception):
    """The server gives no answer to this question."""


class Server:
    """Asked as Wikimedia wishes its servers to be: one question at a time, a pause after each, and none for as long as they say to wait."""

    def __init__(self, pause, until, shown=0):
        self.pause, self.until = pause, until
        self.shown = {} if shown else None
        self.open = {}
        self.asked = self.waits = self.refused = 0
        self.waited = 0.0
        self.next = 0.0

    def sleep(self, seconds):
        if time.time() + seconds > self.until: raise Over()
        time.sleep(max(0.0, seconds))

    def send(self, url, body):
        u = urllib.parse.urlsplit(url)
        for again in (True, False):
            c = self.open.get(u.netloc)
            fresh = c is None
            if fresh:
                kind = http.client.HTTPSConnection if u.scheme == 'https' else http.client.HTTPConnection
                c = self.open[u.netloc] = kind(u.netloc, timeout=120)
            try:
                headers = {'User-Agent': AGENT, 'Accept-Encoding': 'gzip'}
                if body is not None: headers['Content-Type'] = 'application/x-www-form-urlencoded'
                c.request('GET' if body is None else 'POST', u.path + ('?' + u.query if u.query else ''), body, headers)
                r = c.getresponse()
                data = r.read()
                if r.headers.get('Content-Encoding') == 'gzip': data = gzip.decompress(data)
                return r.status, r.headers, data
            except (OSError, http.client.HTTPException) as e:
                c.close()
                del self.open[u.netloc]
                # A connection kept open that the server has closed meanwhile: once more, by a new one.
                if fresh or not again: return 0, {}, repr(e).encode()

    def ask(self, url, question, post=False):
        return self.answered(url, {'action': 'query', 'format': 'json', 'formatversion': 2, 'maxlag': 5, **question}, post)

    def answered(self, url, question, post, tries=8):
        q = urllib.parse.urlencode(question)
        wait = 15
        for attempt in range(tries):
            self.sleep(self.next - time.time())
            code, headers, data = self.send(url, q.encode()) if post else self.send(url + '?' + q, None)
            self.next = time.time() + self.pause
            self.asked += 1
            answer = None
            if code == 200:
                try:
                    answer = json.loads(data)
                except ValueError:
                    pass
            error = answer.get('error', {}).get('code') if answer else None
            if answer is not None and error is None:
                self.refused = 0
                if self.shown is not None and url not in self.shown:
                    self.shown[url] = print(f'{url}\n  {dict(headers)}\n  {data.decode()[:6000]}', flush=True)
                return answer
            if code in (400, 403, 404, 413, 414) or error not in (None, 'ratelimited', 'maxlag', 'readonly', 'internal_api_error_DBQueryError'): break
            said = headers.get('Retry-After', '')
            seconds = int(said) + 1 if said.isdigit() else wait
            print(f'  {code} {error or ""}: waiting {seconds} s (question {self.asked})', flush=True)
            self.waits += 1
            self.waited += seconds
            # Told to slow down: from now on a little slower than before.
            if code == 429 or error == 'ratelimited': self.pause = min(self.pause * 1.25, 8.0)
            wait = min(wait * 2, 300)
            self.sleep(seconds)
        self.refused += 1
        # Not of one question any more, but of all of them: what is kept stays as it is.
        if self.refused > 30: sys.exit(f'nothing is answered any more: {code} {error}: {data[:300]!r}')
        raise Refused(f'{code} {error}: {data[:300]!r}')

    def pages(self, url, question, post=False):
        """All the pages of the answer, those of its continuations put together; and what it calls otherwise than it was asked."""
        pages, names, more = {}, {}, {}
        while True:
            answer = self.ask(url, {**question, **more}, post)
            q = answer.get('query', {})
            for n in q.get('normalized', []) + q.get('redirects', []): names[n['from']] = n['to']
            for p in q.get('pages', []):
                own = pages.setdefault(p.get('pageid') or p.get('title'), {})
                for k, v in p.items():
                    if isinstance(v, dict) and isinstance(own.get(k), dict): own[k].update(v)
                    elif isinstance(v, list) and isinstance(own.get(k), list): own[k] += v
                    else: own[k] = v
            more = answer.get('continue')
            if not more: return pages, names


def rows(lines, wanted):
    """The rows of a table in a dump, of each only the columns wanted, in bytes: all in one line after VALUES, or a line for each."""
    value = re.compile(rb"'((?:[^'\\]|\\.)*)'|([^',()]+)")
    row = re.compile(rb"\(((?:[^'()]|'(?:[^'\\]|\\.)*')*)\)")
    names = []
    for line in lines:
        if line.startswith(b'  `'): names.append(line.split(b'`')[1].decode())
        elif line.startswith((b'INSERT INTO', b'(')):
            at = [names.index(w) for w in wanted]
            for m in row.finditer(line, line.index(b'VALUES') + 6 if line.startswith(b'I') else 0):
                v = value.findall(m[1])
                yield [v[i][0] or v[i][1] for i in at]


def fetched(url, into):
    for left in (4, 3, 2, 1, 0):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': AGENT}), timeout=120) as r, open(into, 'wb') as f:
                n = 0
                while b := r.read(1 << 20):
                    f.write(b)
                    n += len(b)
                if int(r.headers.get('Content-Length') or n) != n: raise OSError('cut short')
            print(f'{url}: {n:,} bytes, of {r.headers.get("Last-Modified")}', flush=True)
            return
        except OSError as e:
            print(f'{url}: {e!r}', flush=True)
            if not left: raise
            time.sleep(30)


def on_the_map(lang, regions, folder):
    """Every article of one Wikipedia about a place in one of the regions: the number of its page, its latitude and longitude, the region."""
    f = folder / f'{lang}.geo_tags.sql.gz'
    fetched(DUMP.format(lang), f)
    south, north = min(r.south for r in regions) / 1e4 - .01, max(r.north for r in regions) / 1e4 + .01
    west, east = min(r.west for r in regions) / 1e4 - .01, max(r.east for r in regions) / 1e4 + .01
    all_, found = 0, {}
    with gzip.open(f, 'rb') as lines:
        for page, globe, primary, la, lo in rows(lines, ['gt_page_id', 'gt_globe', 'gt_primary', 'gt_lat', 'gt_lon']):
            all_ += 1
            if primary != b'1' or globe != b'earth' or la == b'NULL' or lo == b'NULL': continue
            la, lo = float(la), float(lo)
            if south <= la <= north and west <= lo <= east:
                code = area.of(regions, la, lo)
                if code: found[int(page)] = (la, lo, code)
    print(f'{lang}: {all_:,} places on its map, {len(found):,} of them here', flush=True)
    if not found:
        # Not that there are none: the table is laid out otherwise than it was.
        with gzip.open(f, 'rb') as lines: sys.exit(b''.join(line[:400].rstrip(b'\n') + b'\n' for _, line in zip(range(60), lines)).decode(errors='replace'))
    return found


def by_wikidata(server, regions, kept, today):
    """The things Wikidata puts on the map of the regions: by their numbers, where each is. What the service does not answer stays as it was."""
    found, titles, whole = {}, {}, True
    for lang in LANGUAGES:
        try:
            all_ = server.answered(SPARQL, {'query': IN_UKRAINE.format(lang), 'format': 'json'}, True, tries=3)['results']['bindings']
        except (Refused, Over) as e:
            print(f'{lang}: what Wikidata has on the map is not told: {e!r}', flush=True)
            whole = False
            continue
        for r in all_:
            qid, at = r['item']['value'].rsplit('/', 1)[-1], re.fullmatch(r'Point\((\S+) (\S+)\)', r['where']['value'], re.I)
            titles.setdefault(qid, set()).add(r['title']['value'])
            code = at and area.of(regions, float(at[2]), float(at[1]))
            # Of a river it may have both ends: here most of them run south.
            if code: found[qid] = min(found.get(qid, (90.0,)), (float(at[2]), float(at[1]), code))
        print(f'{lang}: {len(all_):,} places in Wikidata', flush=True)
    here = {r.code for r in regions}
    if whole: kept.all = {q: r for q, r in kept.all.items() if r['code'] not in here}
    for q, (la, lo, code) in found.items():
        if not any(map(COUNCIL.search, titles[q])): kept.all[q] = {'qid': q, 'on': today.isoformat(), 'la': la, 'lo': lo, 'code': code}
    return {q: (r['la'], r['lo'], r['code']) for q, r in kept.all.items() if r['code'] in here}


def plain(text):
    """What a picture's page says of its author, without the markup it says it in; as the app itself makes it (WikiApi.plain)."""
    one = re.sub(r'[\s\u00A0]+', ' ', html.unescape(re.sub(r'<[^>]*>', ' ', text)))
    one = re.sub(r' ([,.;:)])', r'\1', one).strip()
    return one if len(one) <= 120 else one[:120].rstrip() + '…'


def article(page):
    """What is kept of an article; nothing of one that is gone, tells of no one place, or has no words before its first chapter."""
    props = page.get('pageprops', {})
    text = re.sub(r'\n{3,}', '\n\n', re.sub(r'[ \t]+', ' ', page.get('extract', ''))).strip()
    if page.get('missing') or page.get('ns') != 0 or 'disambiguation' in props or not text: return {}
    terms = page.get('terms', {})
    names = [n for n in dict.fromkeys(terms.get('label', []) + terms.get('alias', [])) if n != page['title']]
    kept = {'title': page['title'], 'qid': props.get('wikibase_item'), 'about': page.get('description'), 'names': names, 'text': text, 'image': page.get('pageimage', '').replace('_', ' ')}
    return {k: v for k, v in kept.items() if v}


def picture(page):
    """Where a picture is, how large it is there, whose; nothing of one that is not on Commons or cannot be shown."""
    info = (page.get('imageinfo') or [{}])[0]
    mime, thumb, whole = info.get('mime', ''), info.get('thumburl'), info.get('url')
    url = thumb or (whole if mime in SHOWN else None)
    if not url or mime.startswith(('audio', 'video')): return {}
    made = thumb and thumb.split('?')[0] != (whole or '').split('?')[0]
    told = info.get('extmetadata') or {}
    said = lambda k: plain(str((told.get(k) or {}).get('value') or ''))
    kept = {'url': url, 'w': made and info.get('thumbwidth') or info.get('width'), 'h': made and info.get('thumbheight') or info.get('height'),
            'author': said('Artist'), 'licence': said('LicenseShortName')}
    return {k: v for k, v in kept.items() if v}


class Kept:
    """What was told before, a line for each: by what it was asked by, and when."""

    def __init__(self, path, key):
        self.path, self.key, self.all = path, key, {}
        if path.exists():
            for line in open(path, encoding='utf-8'):
                r = json.loads(line)
                self.all[key(r)] = r

    def put(self, r, words=None):
        """[words]: what there has to be in it, or else what was told before stays."""
        old = self.all.get(self.key(r))
        self.all[self.key(r)] = {**old, 'on': r['on']} if old and words in old and words not in r else r

    def save(self):
        part = self.path.with_suffix('.part')
        with open(part, 'w', encoding='utf-8') as f:
            for k in sorted(self.all): f.write(json.dumps(self.all[k], ensure_ascii=False, separators=(',', ':')) + '\n')
        part.replace(self.path)


def told_of(places, articles, things, placed=()):
    """The articles that say of a thing on the map something, but not where it is: by their languages and titles, as Wikidata has them.
    placed: what is on the map by Wikidata's own word."""
    had = {q: set() for q in placed}
    for k in places:
        a = articles.get(k, {})
        if 'qid' in a: had.setdefault(a['qid'], set()).add(k[0])
    found = {}
    for q, langs in had.items():
        for lang, title in things.get(q, {}).get('links', {}).items():
            if lang in LANGUAGES and lang not in langs: found[lang, title] = q
    return list(found)


def due(kept, wanted, fresh, today):
    """Those never asked about first, then those asked about the longest ago; those asked about in the last [fresh] days are left alone."""
    since = (today - datetime.timedelta(days=fresh)).isoformat()
    old = sorted((k for k in wanted if k in kept.all and kept.all[k]['on'] < since), key=lambda k: kept.all[k]['on'])
    return [k for k in wanted if k not in kept.all], old


def in_parts(all_, most):
    return [all_[i:i + most] for i in range(0, len(all_), most)]


def main():
    global DUMP, WIKIPEDIA, COMMONS, WIKIDATA, SPARQL
    p = argparse.ArgumentParser()
    p.add_argument('borders')
    p.add_argument('folder', type=pathlib.Path)
    p.add_argument('--minutes', type=float, default=300)
    p.add_argument('--pause', type=float, default=.5)
    p.add_argument('--only', default='')
    p.add_argument('--fresh', type=int, default=20)
    p.add_argument('--show', action='store_true', help='print the first answer of each server')
    p.add_argument('--at', default='', help='another server instead of the real ones, to try the program')
    a = p.parse_args()
    if a.at: DUMP, WIKIPEDIA, COMMONS, WIKIDATA, SPARQL = (a.at + way for way in ('/{0}.geo_tags.sql.gz', '/{0}/api.php', '/commons/api.php', '/wikidata/api.php', '/sparql'))
    a.folder.mkdir(parents=True, exist_ok=True)
    today = datetime.date.today()
    server = Server(a.pause, time.time() + a.minutes * 60, a.show)
    regions = [r for r in area.read(a.borders) if not a.only or r.code in a.only.split(',')]

    places = {(lang, page): at for lang in LANGUAGES for page, at in on_the_map(lang, regions, a.folder).items()}
    known = Kept(a.folder / 'placed.jsonl', lambda r: r['qid'])
    placed = by_wikidata(server, regions, known, today)
    known.save()
    with open(a.folder / 'places.tsv', 'w', encoding='utf-8') as f:
        for (lang, page), (la, lo, code) in places.items(): f.write(f'{lang}\t{page}\t{la:.5f}\t{lo:.5f}\t{code}\n')
        for q, (la, lo, code) in placed.items(): f.write(f'wikidata\t{q[1:]}\t{la:.5f}\t{lo:.5f}\t{code}\n')

    articles = Kept(a.folder / 'articles.jsonl', lambda r: (r['lang'], r['page']))
    things = Kept(a.folder / 'things.jsonl', lambda r: r['qid'])
    others = Kept(a.folder / 'others.jsonl', lambda r: (r['lang'], r['asked']))
    pictures = Kept(a.folder / 'pictures.jsonl', lambda r: r['file'])
    beginnings = {'prop': 'extracts|pageimages|pageprops|description|pageterms', 'exintro': 1, 'explaintext': 1, 'exlimit': ARTICLES,
                  'piprop': 'name', 'pilimit': ARTICLES, 'ppprop': 'disambiguation|wikibase_item', 'wbptterms': 'alias|label'}

    def ask_articles(all_):
        parts = [(lang, some) for lang in LANGUAGES for some in in_parts([page for l, page in all_ if l == lang], ARTICLES)]
        for n, (lang, some) in enumerate(parts):
            try:
                pages, _ = server.pages(WIKIPEDIA.format(lang), {**beginnings, 'pageids': '|'.join(map(str, some))})
            except Refused as e:
                print(f'  {lang}: {len(some)} articles not told of: {e}', flush=True)
                # One of them may be what the server stumbles over: by halves, down to that one.
                if len(some) > 1: parts += [(lang, some[:len(some) // 2]), (lang, some[len(some) // 2:])]
                else: articles.put({'lang': lang, 'page': some[0], 'on': today.isoformat()}, 'text')
                continue
            for page in some:
                p = pages.get(page, {'missing': True})
                # An article that is there, but this time without a word of it: as it was before.
                articles.put({'lang': lang, 'page': page, 'on': today.isoformat(), **article(p)}, None if p.get('missing') or p.get('extract') else 'text')
            if n % 100 == 99: told(f'{lang}, {n + 1} questions about articles of {len(parts)}')

    def ask_things(all_):
        parts = in_parts(all_, THINGS)
        for n, some in enumerate(parts):
            try:
                # Its lag counts the search engine behind it too, which has nothing to do with this.
                found = server.ask(WIKIDATA, {'action': 'wbgetentities', 'props': 'sitelinks', 'sitefilter': '|'.join(f'{l}wiki' for l in SPOKEN),
                                              'ids': '|'.join(some), 'maxlag': 60}, post=True)['entities']
            except Refused as e:
                print(f'  {len(some)} things not told of: {e}', flush=True)
                if len(some) > 1: parts += [some[:len(some) // 2], some[len(some) // 2:]]
                else: things.put({'qid': some[0], 'on': today.isoformat()}, 'links')
                continue
            for q in some:
                links = found.get(q, {}).get('sitelinks') or {}
                things.put({'qid': q, 'on': today.isoformat(), 'links': {l: links[f'{l}wiki']['title'] for l in SPOKEN if f'{l}wiki' in links}})
            if n % 100 == 99: told(f'{n + 1} questions about things of {len(parts)}')

    def ask_others(all_):
        parts = [(lang, some) for lang in LANGUAGES for some in in_parts([title for l, title in all_ if l == lang], ARTICLES)]
        for n, (lang, some) in enumerate(parts):
            try:
                pages, names = server.pages(WIKIPEDIA.format(lang), {**beginnings, 'redirects': 1, 'titles': '|'.join(some)}, post=True)
            except Refused as e:
                print(f'  {lang}: {len(some)} articles not told of: {e}', flush=True)
                if len(some) > 1: parts += [(lang, some[:len(some) // 2]), (lang, some[len(some) // 2:])]
                else: others.put({'lang': lang, 'asked': some[0], 'on': today.isoformat()}, 'text')
                continue
            by_title = {p['title']: p for p in pages.values()}
            for asked in some:
                title = asked
                for _ in range(3): title = names.get(title, title)
                p = by_title.get(title, {'missing': True})
                others.put({'lang': lang, 'asked': asked, 'on': today.isoformat(), **article(p)}, None if p.get('missing') or p.get('extract') else 'text')
            if n % 100 == 99: told(f'{lang}, {n + 1} questions about articles with no place of {len(parts)}')

    def ask_pictures(all_):
        parts = in_parts(all_, PICTURES)
        for n, some in enumerate(parts):
            try:
                pages, names = server.pages(COMMONS, {
                    'prop': 'imageinfo', 'iiprop': 'url|size|mime|extmetadata', 'iiurlwidth': WIDE, 'iiextmetadatafilter': 'Artist|LicenseShortName',
                    'redirects': 1, 'titles': '|'.join('File:' + f for f in some)}, post=True)
            except Refused as e:
                print(f'  {len(some)} pictures not told of: {e}', flush=True)
                if len(some) > 1: parts += [some[:len(some) // 2], some[len(some) // 2:]]
                else: pictures.put({'file': some[0], 'on': today.isoformat()}, 'url')
                continue
            by_title = {p['title']: p for p in pages.values()}
            for f in some:
                title = 'File:' + f
                for _ in range(3): title = names.get(title, title)
                pictures.put({'file': f, 'on': today.isoformat(), **picture(by_title.get(title, {}))})
            if n % 100 == 99: told(f'{n + 1} questions about pictures of {len(parts)}')

    began = time.time()

    def told(what):
        minutes = (time.time() - began) / 60
        print(f'{what}; {minutes:.0f} min, {server.asked / max(minutes, .01):.0f} questions a minute, waited {server.waits} times, {server.waited:.0f} s', flush=True)
        for kept in articles, things, others, pictures: kept.save()

    on_it = lambda: [r for r in (articles.all.get(k, {}) for k in places) if r]
    qids = lambda: list(dict.fromkeys([r['qid'] for r in on_it() if 'qid' in r] + list(placed)))
    besides = lambda: told_of(places, articles.all, things.all, placed)
    shown = lambda: list(dict.fromkeys(r['image'] for r in on_it() + [others.all.get(k, {}) for k in besides()] if 'image' in r))
    in_time = True
    try:
        new, old = due(articles, places, a.fresh, today)
        print(f'articles: {len(new):,} new, {len(old):,} asked about before', flush=True)
        # What nobody was asked about yet, all of it, before anything is asked about anew.
        ask_articles(new)
        for what, kept, wanted, ask in ('things', things, qids, ask_things), ('articles with no place', others, besides, ask_others), ('pictures', pictures, shown, ask_pictures):
            new, _ = due(kept, wanted(), a.fresh, today)
            print(f'{what}: {len(new):,} new', flush=True)
            ask(new)
        ask_articles(old)
        for kept, wanted, ask in (things, qids, ask_things), (others, besides, ask_others), (pictures, shown, ask_pictures):
            new, old = due(kept, wanted(), a.fresh, today)
            ask(new + old)
    except Over:
        in_time = False
        print('the time is up', flush=True)
    told('all of it' if in_time else 'as far as it went')
    left = sum(k not in articles.all for k in places) + sum(k not in kept.all for kept, wanted in ((things, qids), (others, besides), (pictures, shown)) for k in wanted())
    print(f'never asked about: {left:,}')
    sys.exit(3 if left else 0)


if __name__ == '__main__': main()
