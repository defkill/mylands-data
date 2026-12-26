"""toy.py <new empty folder>

The whole of it tried on a few made-up articles of made-up regions, with a server of its own that answers as Wikimedia's do, their refusals
too. Leaves in the folder the files made (out/) and answers.txt, what is to be found in them; the app is checked on both. After a change
that is meant to find something else, copy answers.txt over toy.answers.txt, and read the difference.
"""
import gzip, hashlib, http.server, json, pathlib, subprocess, sys, threading, urllib.parse, zlib

HERE = pathlib.Path(__file__).parent
UK, RU, EN = 'uk', 'ru', 'en'
# UA-98 is a hole in UA-99, as in the map of addresses/toy.py; UA-97 is many things of made-up names, for its file to be of several pieces.
BORDERS = {
    'UA-97': [[(500000, 340000), (500000, 360000), (510000, 360000), (510000, 340000)]],
    'UA-98': [[(487000, 356000), (487000, 358000), (488000, 358000), (488000, 356000)]],
    'UA-99': [[(480000, 340000), (480000, 360000), (490000, 360000), (490000, 340000)], [(487000, 356000), (487000, 358000), (488000, 358000), (488000, 356000)]],
}
NAMES = {'UA-97': 'Велика область', 'UA-98': 'Столиця', 'UA-99': 'Тестова область'}

# --- what Wikipedia has: by language, the number of the page → its fields

PAGES, PICTURES, AT = {UK: {}, RU: {}, EN: {}}, {}, {UK: [], RU: [], EN: []}
# And what Wikidata knows of besides: the articles of a thing in other languages.
BESIDES = {'Q9001': {'de': 'Mistetschko', 'ja': 'ミステーチコ', 'zh': '小镇', 'pl': 'Misteczko'}, 'Q9012': {'de': 'Fischerinsel', 'fr': "L'Île aux pêcheurs"}, 'Q9008': {'ru': 'Вишнёвое'},
           'Q9103': {'de': 'Tycha (Synja)'}, 'Q9020': {'uk': 'Стара назва'}}
# A title that leads to the article of something else.
REDIRECTS = {'Вишнёвое': 'Вишнёвый район', 'Стара назва': 'Тиха (притока Синьої)'}
# Where Wikidata says a thing is.
PLACED = [('Q9001', 'Point(35.05 48.45)'), ('Q9005', 'Point(34.1 48.9)'), ('Q9013', 'Point(35.01 48.3)'), ('Q9014', 'Point(35 47.9)')]


def page(lang, title, la, lo, qid, text, about=None, names=(), image=None, label=None, **more):
    n = 100 + len(PAGES[lang])
    PAGES[lang][n] = {'ns': 0, 'title': title, 'extract': text, 'qid': qid, 'description': about, 'alias': list(names), 'label': label or title.split(' (')[0], 'pageimage': image, **more}
    if la is not None: AT[lang].append((n, 'earth', 1, la, lo))


def picture(name, width=4000, height=3000, author='', licence='CC BY-SA 4.0', mime='image/jpeg', **more):
    PICTURES[name] = {'width': width, 'height': height, 'author': author, 'licence': licence, 'mime': mime, **more}


def toy():
    # A town told of in three languages, one of which has it a little elsewhere.
    page(UK, 'Містечко', 48.45, 35.05, 'Q9001', 'Місте́чко — місто в Україні, центр Західного району. Населення — 1000 осіб.\n\nВідоме з 1650 року.', 'місто в Тестовій області, Україна', ['Червоне', 'Слобода'], 'Містечко, центр.jpg')
    page(RU, 'Местечко (город)', 48.45, 35.0501, 'Q9001', 'Местечко (укр. Містечко) — город на Украине.', 'город в Тестовой области Украины', ['Красное'], 'Містечко, центр.jpg')
    page(EN, 'Mistechko', 48.55, 35.15, 'Q9001', 'Mistechko is a city in Ukraine.', 'City in Test Oblast, Ukraine', ['Horodok', 'Mistechko, Ukraine'], 'Flag of Mistechko.svg')
    picture('Містечко, центр.jpg', author='<a href="//commons.wikimedia.org/wiki/User:Somebody" title="User:Somebody">Хтось  Такий</a> &amp; Co.')
    picture('Flag of Mistechko.svg', 900, 600, '', 'Public domain', 'image/svg+xml')
    # In the middle of it: a castle, its stop of the same name, a museum with nothing told of what it is and no number.
    page(UK, 'Замок', 48.4510, 35.0490, 'Q9002', 'За́мок — пам’ятка архітектури.', 'замок у Містечку', image="Castle (view) & moat's \"wall\".jpg")
    page(EN, 'Mistechko Castle', 48.4510, 35.0490, 'Q9002', 'Mistechko Castle is a castle.', 'castle', ['The Castle'])
    picture("Castle (view) & moat's \"wall\".jpg", 1000, 800, 'Unknown author' + ' and others' * 20, 'CC BY 3.0')
    # Told of in Russian too, where it is not said where it is; of the monument in English there is a page, and nothing in it.
    page(RU, 'Замок (Местечко)', None, None, 'Q9002', 'Замок — памятник архитектуры.', 'замок в Местечке', image='Замок из далека.jpg')
    page(EN, 'Monument (Mistechko)', None, None, 'Q9005', '')
    # Its picture is not one of Commons; the Russian article, of no place, has one.
    page(UK, 'Замок (станція метро)', 48.4511, 35.0491, 'Q9003', '«Замок» — станція метро.', 'станція метро', image='Not on Commons.jpg')
    page(RU, 'Замок (станция метро)', None, None, 'Q9003', '«Замок» — станция метро.', image='Станция.jpg')
    picture('Станция.jpg', author='Я', licence='CC BY-SA 4.0')
    page(UK, 'Музей міста', 48.4550, 35.0550, None, 'Музе́й мі́ста — музей.')
    page(RU, 'Памятник', 48.4550, 35.0551, 'Q9005', 'Памятник стоит в городе.\nВторая строка.', names=['Монумент'], image='Памятник.tif')
    picture('Памятник.tif', 5000, 5000, '', '', 'image/tiff')
    # A long beginning is told in part: by its paragraphs, by its sentences, or as it comes.
    page(UK, 'Довга гора', 48.60, 35.50, 'Q9006', 'Довга гора — гора.\n' + 'Вона довга. ' * 60 + '\n' + 'Дуже довга. ' * 200, image='Sound.ogg')
    page(RU, 'Долгая гора', 48.60, 35.50, 'Q9006', 'Она ' + 'долгая, ' * 40 + 'и всё. ' + 'Очень долгая. ' * 200, image='Mountain.png')
    page(EN, 'Long mountain', 48.60, 35.50, 'Q9006', 'word ' * 1000, image='Mountain.png')
    picture('Sound.ogg', mime='audio/ogg')
    picture('Mountain.png', 640, 480, 'Me', 'CC0', 'image/png')
    # Two of one name; two titles of one number (crc32); a city that is a region by itself; one just past the border, one between two outlines.
    page(UK, 'Вишневе (Західний район)', 48.10, 34.20, 'Q9007', 'Вишне́ве — село.', 'село')
    page(UK, 'Вишневе (Східний район)', 48.10, 35.80, 'Q9008', 'Вишне́ве — село.', 'село')
    page(RU, 'Вишнёвый район', None, None, 'Q9100', 'Вишнёвый район — район.')
    one, other = same()
    page(UK, one, 48.20, 34.30, 'Q9009', 'Перша.')
    page(UK, other, 48.21, 34.31, 'Q9010', 'Друга.')
    page(UK, 'Столиця', 48.75, 35.70, 'Q9011', 'Столиця — місто.', 'місто', image='Renamed.jpg')
    picture('New name.jpg', 1280, 960, 'X', 'CC BY 4.0')
    page(UK, 'Рибальський острів', 47.999, 35.00, 'Q9012', 'Острів.')
    # No article of the river says where it is, Wikidata does, of both its ends.
    page(UK, 'Тиха (притока Синьої)', None, None, 'Q9103', 'Ти́ха — річка в Україні, ліва притока Синьої.', 'річка в Тестовій області', image='Річка.jpg')
    page(RU, 'Тихая (приток Синей)', None, None, 'Q9103', 'Тихая — река на Украине.')
    picture('Річка.jpg', 1600, 1200, 'Рибалка', 'CC BY-SA 4.0')
    PLACED.extend([('Q9103', 'Point(35.02 48.49)'), ('Q9103', 'Point(35.025 48.415)')])
    # Of those Wikidata places these are left out: a council, a place on another planet, an article that is of something else by now.
    page(UK, 'Містечківська міська рада (Тестова область)', None, None, 'Q9018', 'Рада — орган місцевого самоврядування.')
    page(EN, 'Sea of Mistechko', None, None, 'Q9019', 'A sea.')
    PLACED.extend([('Q9018', 'Point(35.05 48.45)'), ('Q9019', '<http://www.wikidata.org/entity/Q405> Point(35.05 48.45)'), ('Q9020', 'Point(35.2 48.2)')])
    # What is left out: a list of namesakes, nothing before the first chapter, deleted since, elsewhere on the earth, on another planet, one of many in its article.
    page(UK, 'Замок (значення)', 48.30, 35.00, None, 'Замок — багатозначний термін.', disambiguation=True)
    page(UK, 'Порожнє', 48.30, 35.01, 'Q9013', '')
    AT[UK] += [(9999, 'earth', 1, 48.30, 35.02), (100, 'earth', 0, 48.31, 35.03), (101, 'moon', 1, 48.32, 35.04)]
    page(UK, 'Чужина', 47.90, 35.00, 'Q9014', 'Чужа.')
    # The server cannot tell of this one, whoever it is asked with.
    page(RU, 'Поломка', 48.30, 35.05, 'Q9015', 'Не узнать.', broken=True)
    # Many: every village of a made-up region, as robots write of them.
    for i in range(1500):
        la, lo = 50.02 + i % 50 * .019, 34.03 + i // 50 * .064
        near = f'{["Синій", "Білий", "Чорний"][i % 3]} район'
        page(UK, f'Село {i} ({near})', la, lo, f'Q{20000 + i * 7919 % 100000}', f'Село́ {i} — село в Україні, у Великій області, {near}. Населення становить {i * 37 % 900} осіб. '
             f'Орган місцевого самоврядування — Сільська рада {i % 80}.', 'село в Україні', [f'Хутір {i}'], f'Село {i}.jpg' if i % 3 == 0 else None)
        if i % 3 == 0: picture(f'Село {i}.jpg', author=f'Автор {i % 7}', licence=['CC BY-SA 4.0', 'CC BY-SA 3.0', 'Public domain'][i % 5 % 3])
        if i % 2: page(RU, f'Село {i} (Большая область)', la, lo, f'Q{20000 + i * 7919 % 100000}', f'Село {i} — село на Украине, в Большой области. Население — {i * 37 % 900} человек.', 'село на Украине')


def same():
    """Two titles of one crc32."""
    had = {}
    for i in range(1_000_000):
        t = 'Тест ' + hashlib.md5(str(i).encode()).hexdigest()[:9]
        c = zlib.crc32(f'uk:{t}'.encode())
        if c in had: return had[c], t
        had[c] = t


# --- the server

class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    asked, times = 0, 0
    # The service that says where Wikidata has things.
    down = False
    log = []

    def log_message(self, *a): pass

    def do_GET(self): self.answer(urllib.parse.urlsplit(self.path).query)
    def do_POST(self): self.answer(self.rfile.read(int(self.headers['Content-Length'])).decode())

    def give(self, code, data, **headers):
        self.send_response(code)
        for k, v in headers.items(): self.send_header(k.replace('_', '-'), v)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def answer(self, query):
        where = urllib.parse.urlsplit(self.path).path
        if where.endswith('.geo_tags.sql.gz'): return self.give(200, dump(where[1:3]))
        assert 'github.com/defkill/mylands-data' in self.headers['User-Agent'], 'nobody it knows'
        q = dict(urllib.parse.parse_qsl(query, keep_blank_values=True))
        Handler.asked += 1
        Handler.log.append((where, q))
        # As it is now and then: too many, behind with its work, broken, a page of the proxy's instead of an answer.
        if Handler.asked == 3: return self.give(429, b'Too many requests', Retry_After='1')
        if Handler.asked == 5: return self.give(200, b'{"error":{"code":"maxlag","info":"Waiting"}}', Retry_After='1')
        if Handler.asked == 7: return self.give(503, b'<html>', Retry_After='1')
        if where == '/sparql':
            if Handler.down: return self.give(500, b'java.util.concurrent.TimeoutException', Retry_After='0')
            a = self.placed(q['query'])
        elif where == '/commons/api.php': a = self.pictures(q)
        elif where == '/wikidata/api.php': a = self.things(q)
        else: a = self.articles(where[1:3], q)
        if a is None: return self.give(400, b'<html>no</html>')
        data = json.dumps(a, ensure_ascii=False).encode()
        if 'gzip' in self.headers.get('Accept-Encoding', ''): self.give(200, gzip.compress(data), Content_Encoding='gzip', Content_Type='application/json')
        else: self.give(200, data, Content_Type='application/json')

    def placed(self, query):
        lang, out = query.split('.wikipedia.org')[0][-2:], []
        titles = {p['qid']: p['title'] for p in PAGES[lang].values()} | {qid: links[lang] for qid, links in BESIDES.items() if lang in links}
        for qid, at in PLACED:
            if qid in titles: out.append({'item': {'type': 'uri', 'value': f'http://www.wikidata.org/entity/{qid}'}, 'title': {'xml:lang': lang, 'type': 'literal', 'value': titles[qid]},
                                          'where': {'datatype': 'http://www.opengis.net/ont/geosparql#wktLiteral', 'type': 'literal', 'value': at}})
        return {'head': {'vars': ['item', 'where', 'title']}, 'results': {'bindings': out}}

    def things(self, q):
        asked = q['ids'].split('|')
        assert q['action'] == 'wbgetentities' and len(asked) <= 50 and len(set(asked)) == len(asked)
        sites, out = q['sitefilter'].split('|'), {}
        for qid in asked:
            links = {lang: p['title'] for lang in PAGES for p in PAGES[lang].values() if p['qid'] == qid} | BESIDES.get(qid, {})
            links = {f'{lang}wiki': {'site': f'{lang}wiki', 'title': title, 'badges': []} for lang, title in links.items() if f'{lang}wiki' in sites}
            out[qid] = {'type': 'item', 'id': qid, 'sitelinks': links}
        return {'entities': out, 'success': 1}

    def articles(self, lang, q):
        moved = []
        if 'titles' in q:
            numbers, titles = {p['title']: n for n, p in PAGES[lang].items()}, q['titles'].split('|')
            moved = [{'from': t, 'to': REDIRECTS[t]} for t in titles if t in REDIRECTS]
            asked = [numbers[REDIRECTS.get(t, t)] for t in titles]
        else: asked = [int(p) for p in q['pageids'].split('|')]
        assert len(asked) <= 20, 'more than it tells of at once'
        out, more = [], None
        for i, n in enumerate(asked):
            p = PAGES[lang].get(n)
            if p is None:
                out.append({'pageid': n, 'missing': True})
                continue
            if p.get('broken'): return None
            o = {'pageid': n, 'ns': p['ns'], 'title': p['title']}
            # The beginnings of the last few come in a second answer.
            first = i < 15 or len(asked) < 20
            if first == ('excontinue' not in q): o['extract'] = p['extract']
            else: more = {'excontinue': 15, 'continue': '||pageimages|pageprops'}
            if 'excontinue' not in q:
                props = {}
                if p['qid']: props['wikibase_item'] = p['qid']
                if p.get('disambiguation'): props['disambiguation'] = ''
                if props: o['pageprops'] = props
                if p['pageimage']: o['pageimage'] = p['pageimage'].replace(' ', '_')
                if p['description']: o |= {'description': p['description'], 'descriptionsource': 'central'}
                o['terms'] = {'label': [p['label']]} | ({'alias': p['alias']} if p['alias'] else {})
            out.append(o)
        a = {'batchcomplete': True, 'query': {'redirects': moved, 'pages': out}}
        return a | {'continue': more} if more and 'excontinue' not in q else a

    def pictures(self, q):
        out, normalized, redirects = [], [], []
        titles = q['titles'].split('|')
        assert len(titles) <= 50
        for t in titles:
            if t == 'File:Renamed.jpg':
                redirects.append({'from': t, 'to': 'File:New name.jpg'})
                t = 'File:New name.jpg'
            p = PICTURES.get(t[5:])
            if p is None:
                out.append({'ns': 6, 'title': t, 'missing': True})
                continue
            out.append({'pageid': 1000 + len(out), 'ns': 6, 'title': t, 'imageinfo': [address(t[5:], p, int(q['iiurlwidth']))]})
        return {'batchcomplete': True, 'query': {'normalized': normalized, 'redirects': redirects, 'pages': out}}


def address(name, p, wide):
    n = name.replace(' ', '_')
    h, e = hashlib.md5(n.encode()).hexdigest(), urllib.parse.quote(n, safe='')
    whole = f'https://upload.wikimedia.org/wikipedia/commons/{h[0]}/{h[:2]}/{e}'
    o = {'url': whole, 'width': p['width'], 'height': p['height'], 'mime': p['mime'], 'descriptionurl': f'https://commons.wikimedia.org/wiki/File:{e}'}
    if p['mime'].startswith('image'):
        if p['width'] <= wide and p['mime'] in ('image/jpeg', 'image/png'): o |= {'thumburl': whole, 'thumbwidth': wide, 'thumbheight': 1}
        else:
            made = {'image/svg+xml': f'{wide}px-{e}.png', 'image/tiff': f'lossy-page1-{wide}px-{e}.jpg'}.get(p['mime'], f'{wide}px-{e}')
            o |= {'thumburl': f'https://thumb.wikimedia.org/wikipedia/commons/thumb/{h[0]}/{h[:2]}/{e}/{made}', 'thumbwidth': wide, 'thumbheight': round(p['height'] * wide / p['width'])}
    told = {k: {'value': v, 'source': 'commons-desc-page'} for k, v in (('Artist', p['author']), ('LicenseShortName', p['licence'])) if v}
    return o | {'extmetadata': told}


def dump(lang):
    """A table as the dumps have it: now a line for each row, before all of them in one."""
    names = ['gt_id', 'gt_page_id', 'gt_globe', 'gt_primary', 'gt_lat', 'gt_lon', 'gt_dim', 'gt_type', 'gt_name', 'gt_country', 'gt_region', 'gt_lat_int', 'gt_lon_int']
    rows = [f"({i},{n},'{globe}',{first},{la:.8f},{lo:.8f},1000,'city','It''s \\'so\\', (or not)',NULL,'UA',{round(la * 10)},{round(lo * 10)})".replace("It''s", "It\\'s")
            for i, (n, globe, first, la, lo) in enumerate(AT[lang])]
    text = 'DROP TABLE IF EXISTS `geo_tags`;\nCREATE TABLE `geo_tags` (\n' + ''.join(f'  `{n}` int(10) unsigned NOT NULL,\n' for n in names) + '  PRIMARY KEY (`gt_id`)\n);\n'
    begin, between = ('INSERT INTO `geo_tags` VALUES ', ',') if lang == RU else ('INSERT INTO `geo_tags` VALUES\n', ',\n')
    for i in range(0, len(rows), 400): text += begin + between.join(rows[i:i + 400]) + ';\n'
    return gzip.compress(text.encode())


# --- what is asked of the files

def answers(out):
    sys.path.insert(0, str(HERE))
    import read
    files = {c: read.File(out / f'{c}.mlw') for c in BORDERS}
    one, other = same()
    for line in open(HERE / 'toy.questions.tsv', encoding='utf-8'):
        code, what, q = line.rstrip('\n').replace('{one}', one).replace('{other}', other).split('\t')
        f = files[code]
        yield f'? {code} {what} {q}'
        if what == 'has': yield str(f.has(*map(float, q.split(',')))).lower()
        elif what == 'file': yield f'{f.code} | {f.name} | {len(f.languages)} | {f.parts[0][1]} | {f.credit}'
        else:
            if what == 'number': found = [f.by_number(int(q))]
            elif what == 'title': found = [f.by_title(*q.split(':', 1))]
            else:
                la, lo, metres = map(float, q.split(','))
                found = [p for _, p in f.near(la, lo, metres)]
            yield from [read.told(f, p) for p in found if p] or ['nothing']


def main():
    folder = pathlib.Path(sys.argv[1])
    folder.mkdir(parents=True, exist_ok=True)
    if any(folder.iterdir()): sys.exit(f'{folder} is not empty')
    toy()
    with open(folder / 'borders.tsv', 'w', encoding='utf-8') as f:
        for code, rings in BORDERS.items():
            for ring in rings:
                before = [(0, 0)] + ring
                f.write(code + '\t' + ' '.join(f'{a - c} {b - d}' for (a, b), (c, d) in zip(ring, before)) + '\n')
    (folder / 'regions.tsv').write_text(''.join(f'{c}\ttoy\t{n}\n' for c, n in NAMES.items()), encoding='utf-8')
    server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    run = lambda name, *a, code=0: subprocess.run([sys.executable, HERE / name, folder / 'borders.tsv', *a], check=code == 0).returncode == code or sys.exit(f'{name} did not end with {code}')
    at = ['--at', f'http://127.0.0.1:{server.server_port}', '--pause', '0']
    # First with too little time, then to the end; and once more, when there is nothing left to ask: pictures not there and pages gone are not asked about again,
    # and what Wikidata places stays though it does not answer.
    run('collect.py', folder / 'collected', *at, '--minutes', '.03', code=3)
    some = Handler.asked
    run('pack.py', folder / 'collected', folder / 'none', code=1)
    # The one it cannot tell of is never told of: that is not to stop all the others for ever.
    run('collect.py', folder / 'collected', *at, '--minutes', '5')
    every = Handler.asked
    Handler.down = True
    run('collect.py', folder / 'collected', *at, '--minutes', '5')
    print(f'questions: {some} before the time was up, {every} in all, then {Handler.asked - every}')
    run('pack.py', folder / 'collected', folder / 'out', '--names', folder / 'regions.tsv')
    subprocess.run([sys.executable, HERE / 'check.py', folder / 'collected', folder / 'out'], check=True)
    (folder / 'answers.txt').write_text('\n'.join(answers(folder / 'out')) + '\n', encoding='utf-8')


if __name__ == '__main__': main()
