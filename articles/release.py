"""release.py <regions.tsv> <folder of pack.py> <articles.json of the last release, or -> <tag> [--accept]

Writes into the folder what is published beside the files: articles.json, the list a phone takes, and notes.md, what is said of the
release. Refuses if much of what was there is gone; such a release is published only by hand, with --accept, by someone who has looked.
"""
import csv, hashlib, json, pathlib, sys

NAMES = ['uk', 'ru', 'en', 'de', 'es', 'fr', 'hi', 'ja', 'zh']
REPOSITORY = 'https://github.com/defkill/mylands-data'
COUNTED = ['places', 'uk', 'ru', 'en', 'pictures']
# How much of each must still be there, of what was.
LEAST = .95

regions, out, last, tag = sys.argv[1], pathlib.Path(sys.argv[2]), sys.argv[3], sys.argv[4]
names = {c[0]: c[2:] for c in (l.rstrip('\n').split('\t') for l in open(regions, encoding='utf-8')) if len(c) > 2}
before = {r['code']: r for r in json.loads(pathlib.Path(last).read_text(encoding='utf-8'))['regions']} if last != '-' else {}
wrong, rows, listed = [], [], []
for c in csv.DictReader(open(out / 'counts.tsv', encoding='utf-8'), delimiter='\t'):
    code, was = c['code'], before.pop(c['code'], None)
    data = (out / f'{code}.mlw').read_bytes()
    r = {'code': code, 'names': dict(zip(NAMES, names[code])), 'file': f'{code}.mlw', 'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(), 'date': c['date']}
    for k in COUNTED: r[k] = int(c[k])
    listed.append(r)
    for k in COUNTED:
        if was and r[k] < was[k] * LEAST: wrong.append(f'{code}: {k} {was[k]} → {r[k]}')
    told = lambda k: f'{r[k]:,}'.replace(',', ' ') + (f' ({r[k] - was[k]:+d})' if was and r[k] != was[k] else '')
    rows.append(f'| {code} | {names[code][0]} | {len(data) / 1e6:.2f} | ' + ' | '.join(told(k) for k in COUNTED) + ' |')
wrong += [f'{code}: no longer there' for code in before]
if len(listed) != len(names): wrong.append(f'{len(listed)} regions of {len(names)}')
(out / 'articles.json').write_text(json.dumps({
    'format': 1, 'date': max(r['date'] for r in listed), 'attribution': 'Wikipedia contributors', 'license': 'CC-BY-SA-4.0',
    'base': f'{REPOSITORY}/releases/download/{tag}/', 'regions': listed}, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
total = lambda k: f'{sum(r[k] for r in listed):,}'.replace(',', ' ')
(out / 'notes.md').write_text('\n'.join([
    'Начала статей Википедии о местах Украины, чтобы читать их без сети. © авторы Википедии, лицензия [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.ru); '
    'у каждого текста — язык и название статьи, из которой он взят.', '',
    'The beginnings of Wikipedia\'s articles about places of Ukraine, to be read offline. By Wikipedia contributors, [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); '
    'each text comes with the language and the title of its article.', '',
    f'Всего: {sum(r["bytes"] for r in listed) / 1e6:.1f} МБ, мест {total("places")}; статей: украинских {total("uk")}, русских {total("ru")}, английских {total("en")}; мест с картинкой {total("pictures")} '
    '(сами картинки сюда не входят, только названия файлов на Викискладе, авторы и лицензии).', '',
    '| Код | Область | МБ | Мест | uk | ru | en | С картинкой |', '|---|---|---|---|---|---|---|---|', *rows, '']), encoding='utf-8')
print('\n'.join(rows))
if wrong:
    print('\nMuch has changed:\n' + '\n'.join(wrong))
    if '--accept' not in sys.argv[5:]: sys.exit(1)
