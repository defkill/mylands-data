"""check.py <folder of collect.py> <folder of pack.py> [how many]

Reads the files made and looks in them for places taken at random from what was collected, the same ones each time: by the thing's number,
by the titles of its articles and by where it is. Ends with 1 when one is not there or tells of itself otherwise. Says what the beginnings are like.
"""
import collections, pathlib, random, sys, time

import read
from collect import LANGUAGES
from pack import LONGEST, collected, shorter


def main():
    folder, out, many = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 3000
    files = {f.stem: read.File(f) for f in sorted(out.glob('*.mlw'))}
    regions, _ = collected(folder)
    all_ = [(code, p) for code in files for p in regions[code]]
    if len(all_) != sum(f.parts[0][1] for f in files.values()): sys.exit('not as many places as were collected')
    some = random.Random(7).sample(all_, min(many, len(all_)))
    wrong, began = [], time.time()
    for code, p in some:
        f, titles = files[code], [(lang, a['title']) for lang, a in p['told']]
        same = lambda q: q is not None and [(t.lang, t.title) for t in q.told] == titles and q.titles == p['titles']
        ways = [f.by_title(*t) for t in titles + p['titles']] + ([f.by_number(p['qid'])] if p['qid'] else [])
        ways.append(next((q for _, q in f.near(*p['at'], 2) if same(q)), None))
        if not all(map(same, ways)): wrong.append(f'{code} {titles}: not found')
        elif f.texts(ways[0]) != [shorter(a['text']) for _, a in p['told']]: wrong.append(f'{code} {titles}: another text')
        elif (ways[0].picture and (ways[0].picture.file, ways[0].picture.url)) != (p['picture'] and (p['picture'][0], p['picture'][1]['url'])): wrong.append(f'{code} {titles}: another picture')
        elif not f.has(*p['at']) and not any(f.has(p['at'][0] + y, p['at'][1] + x) for y in (-.003, 0, .003) for x in (-.004, 0, .004)): wrong.append(f'{code} {titles}: not in its region')
    print(f'looked for {len(some):,} places of {len(all_):,}, {time.time() - began:.0f} s: {len(wrong)} wrong')
    for lang in LANGUAGES:
        long_ = sorted(len(a['text']) for _, p in all_ for l, a in p['told'] if l == lang)
        if long_: print(f'{lang}: beginnings {len(long_):,}, half of them no longer than {long_[len(long_) // 2]}, nine in ten {long_[len(long_) * 9 // 10]}, the longest {long_[-1]:,}; '
                        f'cut at {LONGEST}: {sum(n > LONGEST for n in long_):,}; {sum(long_) / 1e6:.1f} million letters')
    print('told of in: ' + ', '.join(f'{"+".join(k)} {n:,}' for k, n in collections.Counter(tuple(l for l, _ in p['told']) for _, p in all_).most_common()))
    print('and has an article in: ' + ', '.join(f'{lang} {n:,}' for lang, n in collections.Counter(lang for _, p in all_ for lang, _ in p['titles']).most_common()))
    print(f'without a number: {sum(not p["qid"] for _, p in all_):,}; without a picture, though its article has one: {sum(not p["picture"] and any("image" in a for _, a in p["told"]) for _, p in all_):,}')
    for code, p in random.Random(11).sample(all_, min(12, len(all_))): print(code + ' ' + read.told(files[code], files[code].by_title(p['told'][0][0], p['told'][0][1]['title'])))
    if wrong: sys.exit('\n'.join(wrong[:30]))


if __name__ == '__main__': main()
