# release.py <regions.tsv> <folder of Build> <folder of the last release, or -> <tag> [--accept]
# Writes into the folder of Build what is published beside the files: addresses.json, the list a phone takes, and notes.md, what is said of
# the release. Refuses if much of what was there is gone: a border broken on the map takes a whole region with it. Such a
# release is published only by hand, with --accept, by someone who has looked.
import csv, datetime, hashlib, json, math, pathlib, sys

LANGUAGES = ['uk', 'ru', 'en', 'de', 'es', 'fr', 'hi', 'ja', 'zh']
REPOSITORY = 'https://github.com/defkill/mylands-data'
# How much of each thing must still be there, of what was.
LEAST = {'settlements': .97, 'streets': .95, 'houses': .95, 'places': .90, 'told': .80, 'nameless': .85}
# A map older than this many days is not being renewed where it comes from.
OLDEST = 45

regions, out, last, tag = sys.argv[1], pathlib.Path(sys.argv[2]), sys.argv[3], sys.argv[4]
accept = '--accept' in sys.argv[5:]
names = {c[0]: c[2:] for c in (l.rstrip('\n').split('\t') for l in open(regions, encoding='utf-8')) if len(c) > 2}
before = {}
if last != '-':
    before = {r['code']: r for r in json.loads((pathlib.Path(last) / 'addresses.json').read_text(encoding='utf-8'))['regions']}

wrong, rows, listed = [], [], []
for c in csv.DictReader(open(out / 'counts.tsv', encoding='utf-8'), delimiter='\t'):
    code, was = c['code'], before.pop(c['code'], None)
    data = (out / f'{code}.mla').read_bytes()
    r = {'code': code, 'names': dict(zip(LANGUAGES, names[code])), 'file': f'{code}.mla', 'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(), 'date': c['date']}
    for k in LEAST: r[k] = int(c[k])
    if len(names[code]) != len(LANGUAGES): wrong.append(f'{code}: {len(names[code])} names, not {len(LANGUAGES)}')
    listed.append(r)
    age = (datetime.date.today() - datetime.date.fromisoformat(c['date'])).days
    if age > OLDEST: wrong.append(f'{code}: its map is of {c["date"]}, {age} days old')
    if was and c['date'] < was['date']: wrong.append(f'{code}: its map is of {c["date"]}, older than the last one, of {was["date"]}')
    for k, least in LEAST.items():
        if was and k in was and r[k] < was[k] * least: wrong.append(f'{code}: {k} {was[k]} → {r[k]}')
    told = lambda k: f'{r[k]:,}'.replace(',', ' ') + (f' ({r[k] - was[k]:+d})' if was and k in was and r[k] != was[k] else '')
    rows.append(f'| {code} | {names[code][0]} | {c["date"]} | {len(data) / 1e6:.2f} | ' + ' | '.join(told(k) for k in LEAST) + ' |')
wrong += [f'{code}: no longer there' for code in before]
if len(listed) != len(names): wrong.append(f'{len(listed)} regions of {len(names)}')

def settlements(folder): return list(csv.DictReader(open(pathlib.Path(folder) / 'settlements.csv', encoding='utf-8')))
if last != '-':
    at = {}
    for s in settlements(out): at.setdefault(s['name'], []).append((float(s['latitude']), float(s['longitude'])))
    # Cities are renamed, but not several in a month.
    near = lambda s: any(math.hypot(a - float(s['latitude']), (o - float(s['longitude'])) * .65) < .2 for a, o in at.get(s['name'], []))
    gone = [s['name'] for s in settlements(last) if s['kind'] == '0' and not near(s)]
    if len(gone) > 3: wrong.append('cities gone: ' + ', '.join(gone))

(out / 'addresses.json').write_text(json.dumps({
    'format': 1, 'date': max(r['date'] for r in listed), 'attribution': '© OpenStreetMap contributors', 'license': 'ODbL-1.0',
    'base': f'{REPOSITORY}/releases/download/{tag}/', 'regions': listed}, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
total = lambda k: f'{sum(r[k] for r in listed):,}'.replace(',', ' ')
(out / 'notes.md').write_text('\n'.join([
    'Адреса Украины из OpenStreetMap для поиска без сети. © участники OpenStreetMap, лицензия [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/).',
    '', 'Addresses of Ukraine from OpenStreetMap, to be looked up offline. © OpenStreetMap contributors, [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/).', '',
    f'Всего: {sum(r["bytes"] for r in listed) / 1e6:.1f} МБ, населённых пунктов {total("settlements")}, улиц {total("streets")}, домов {total("houses")}, мест {total("places")}, часы работы, телефон или сайт — у {total("told")}; ещё мест без названия {total("nameless")}.', '',
    '| Код | Область | Карта от | МБ | Населённых пунктов | Улиц | Домов | Мест с названием | Из них с часами, телефоном или сайтом | Мест без названия |', '|---|---|---|---|---|---|---|---|---|---|', *rows, '']), encoding='utf-8')
print('\n'.join(rows))
if wrong:
    print('\nMuch has changed:\n' + '\n'.join(wrong))
    if not accept: sys.exit(1)
