# toy.py <file>: a small .osm.pbf written by hand, to see that everything is read, put together and found as it is meant to be.
# UA-99 has one of each thing the program treats apart; UA-98 is a city that is a hole in it; UA-97 is many things of made-up
# names, so that its file is of several pieces. Build and Find are checked on it, and the app with what they make of it.
import random, struct, sys, zlib

# --- the format, as far as it is needed

def varint(v):
    v &= (1 << 64) - 1
    o = b''
    while v > 127:
        o += bytes([v & 127 | 128])
        v >>= 7
    return o + bytes([v])

def zigzag(v): return varint((v << 1) ^ (v >> 63))
def field(n, b): return varint(n << 3 | 2) + varint(len(b)) + b
def number(n, v): return varint(n << 3) + varint(v)

def deltas(vs):
    o, p = [], 0
    for v in vs:
        o.append(zigzag(v - p))
        p = v
    return b''.join(o)

class Block:
    def __init__(s): s.strings = {'': 0}
    def key(s, t): return s.strings.setdefault(t, len(s.strings))
    def tags(s, t): return field(2, b''.join(varint(s.key(k)) for k in t)) + field(3, b''.join(varint(s.key(v)) for v in t.values()))
    def out(s, group): return field(1, b''.join(field(1, t.encode()) for t in s.strings)) + field(2, group)

def nodes(ns):
    b, kv = Block(), []
    for n in ns:
        kv += [varint(b.key(k)) + varint(b.key(v)) for k, v in n[3].items()] + [b'\0']
    return b.out(field(2, field(1, deltas([n[0] for n in ns])) + field(8, deltas([round(n[1] * 1e7) for n in ns]))
                       + field(9, deltas([round(n[2] * 1e7) for n in ns])) + field(10, b''.join(kv))))

def ways(ws):
    b = Block()
    return b.out(b''.join(field(3, number(1, w) + b.tags(t) + field(8, deltas(r))) for w, r, t in ws))

def relations(rs):
    b = Block()
    return b.out(b''.join(field(4, number(1, r) + b.tags(t) + field(8, b''.join(varint(b.key(x[1])) for x in m)) + field(9, deltas([x[0] for x in m]))
                                + field(10, b'\1' * len(m))) for r, m, t in rs))

def blob(kind, body):
    z = number(2, len(body)) + field(3, zlib.compress(body))
    h = field(1, kind.encode()) + number(3, len(z))
    return struct.pack('>i', len(h)) + h + z

# --- the map

N, W, R = [], [], []

def tags(t): return {k.replace('__', ':'): v for k, v in t.items()}
def node(la, lo, **t):
    N.append((100 + len(N), la, lo, tags(t)))
    return N[-1][0]
def line(*points): return [node(*p) for p in points]
def way(refs, **t):
    W.append((10 + len(W), refs, tags(t)))
    return W[-1][0]
def relation(members, **t): R.append((1 + len(R), members, tags(t)))
def box(la, lo, h=.0001):
    a = line((la, lo), (la, lo + h), (la + h, lo + h), (la + h, lo))
    return a + a[:1]
def road(name, *points, **t): way(line(*points), highway='residential', name=name, **t)
def house(la, lo, number, street, **t): node(la, lo, addr__housenumber=number, addr__street=street, **t)

# The region: 48..49 x 34..36, of two halves; its two districts share the line at 35.3.
a, b, c, d = line((48, 34), (48, 36), (49, 36), (49, 34))
halves = [way([a, b, c]), way([a, d, c])]
square = lambda s, w, n, e, **t: way((lambda p: p + p[:1])(line((s, w), (s, e), (n, e), (n, w))), **t)
city = square(48.70, 35.60, 48.80, 35.80)
relation([(halves[0], 'outer'), (halves[1], 'outer'), (city, 'inner')], type='boundary', boundary='administrative', admin_level='4', name='Тестова область', ISO3166_2='UA-99')
relation([(city, 'outer')], type='boundary', boundary='administrative', admin_level='4', name='Столиця', ISO3166_2='UA-98', place='city')
relation([(square(48, 34, 49, 35.3), 'outer')], type='boundary', boundary='administrative', admin_level='6', name='Західний район')
relation([(square(48, 35.3, 49, 36), 'outer')], type='boundary', boundary='administrative', admin_level='6', name='Східний район')
house(48.75, 35.70, '36', 'вулиця Столична')
road('вулиця Столична', (48.75, 35.70), (48.751, 35.701))
node(48.75, 35.70, place='city', name='Столиця')

# A town drawn as a square of three lines, one of them the other way round.
p, q, r, s = line((48.40, 35.00), (48.40, 35.10), (48.50, 35.10), (48.50, 35.00))
relation([(way([p, q]), 'outer'), (way([s, r, q]), 'outer'), (way([s, p]), 'outer')], type='boundary', place='city', name='Містечко', name__ru='Городок')
node(48.45, 35.05, place='city', name='Містечко', name__ru='Городок', name__en='Smalltown', population='1 000', old_name='Червоне; Слобода', old_name__ru='Красное', wikidata='Q9001')
node(48.405, 35.005, place='suburb', name='Окраїна', name__ru='Окраина')
node(48.495, 35.095, place='suburb', name='Залізничне')
road('вулиця Зелена', (48.45, 35.05), (48.451, 35.051), (48.452, 35.052), name__ru='улица Зелёная', wikidata='Q9101')
way(line((48.451, 35.06), (48.452, 35.06)), highway='footway')
# One house as an outline, and once more as a shop in it; two numbers of one house; a house of several outlines; numbers with letters.
way(box(48.4511, 35.0509), building='yes', addr__housenumber='12', addr__street='вулиця Зелена')
house(48.45115, 35.05095, '12', 'вулиця Зелена', shop='bakery', name='Хліб', opening_hours='Mo-Fr 08:00-18:00; Sa 09:00-14:00', phone='+380 44 111 22 33;+380 44 111 22 34',
      contact__phone='+380 44 111 22 33', website='https://bread.example/', url='https://list.example/7', check_date__opening_hours='2026-10-01', check_date='2024-01-01')
house(48.4520, 35.0523, '14а', 'Зелена вулиця')
way(box(48.4530, 35.0530), building='yes', addr__housenumber='16;18', addr__street='вулиця Зелена')
relation([(way(box(48.4540, 35.0540)), 'outer'), (way(box(48.45405, 35.05405, .00002)), 'inner')], type='multipolygon', building='yes', addr__housenumber='20/2', addr__street='вулиця Зелена')
house(48.4550, 35.0545, '22 корп. 3', 'вулиця Зелена')
house(48.4552, 35.0547, '22-А', 'вулиця Зелена')
house(48.4990, 35.1050, '5', 'вулиця Дальня', addr__city='Містечко')   # outside the square, said to be of the town
house(49.5, 37.0, '1', 'вулиця Нічия')                                  # nowhere near anything
node(48.4600, 35.0600, addr__housenumber='9')                           # its street is missing: it leads nowhere
# Renamed; one house still written by the old name, one in Russian.
road('вулиця Лесі Українки', (48.460, 35.040), (48.461, 35.041), old_name__uk='вулиця 8 Березня', old_name__ru='улица 8 Марта', name__ru='улица Леси Украинки',
     name__en='Lesia Ukrainka Street')
house(48.4601, 35.0401, '1', 'вулиця Лесі Українки')
house(48.4603, 35.0403, '3', 'вулиця 8 Березня')
house(48.4605, 35.0405, '5', 'улица Леси Украинки')
house(48.4607, 35.0407, '8', 'вулиця Лесі Українки')
# Two streets of one name far from each other, a house on each of them.
road('Садова вулиця', (48.406, 35.006), (48.407, 35.007), name__ru='Садовая улица')
road('Садова вулиця', (48.494, 35.094), (48.493, 35.093))
house(48.4061, 35.0061, '7', 'Садова вулиця')
house(48.4931, 35.0931, '7', 'Садова вулиця')
road('Набережна вулиця', (48.470, 35.070), (48.471, 35.071))
house(48.4701, 35.0701, '4', 'Набережна вулиця')
road('Дніпровська набережна', (48.472, 35.072), (48.473, 35.073))
house(48.4721, 35.0721, '4', 'Дніпровська набережна')
road('майдан Волі', (48.451, 35.049), (48.4511, 35.0491), name__en='Freedom Square')
house(48.4510, 35.0490, '1', 'майдан Волі')
road('2-й Зелений провулок', (48.448, 35.048), (48.4481, 35.0481))
house(48.4480, 35.0480, '2', '2-й Зелений провулок')
road('проспект Івана Франка', (48.442, 35.042), (48.443, 35.043), old_name='проспект Мира')
house(48.4421, 35.0421, '50', 'проспект Івана Франка')
road('вулиця Мирна', (48.444, 35.044), (48.445, 35.045), name__ru='улица Мирная')
house(48.4441, 35.0441, '2', 'вулиця Мирна', amenity='pharmacy', name='Аптека «Добра»', name__ru='Аптека «Добрая»', opening_hours='24/7', contact__mobile='050 111 22 33', url='list.example/apteka')
# Its name begins as «entrance 2» does.
road('вулиця Під Дубом', (48.447, 35.060), (48.4471, 35.0601))
house(48.4470, 35.0600, '2', 'вулиця Під Дубом')
node(48.4550, 35.0550, tourism='museum', name='Музей міста', name__ru='Музей города', name__en='City Museum', opening_hours='Tu-Su 10:00-17:00; Mo off')
# Two of one name side by side are one: what is told of it is all from one of them, the first of which anything is told. A day alone is nothing told.
node(48.4570, 35.0570, amenity='cafe', name='Затишок', check_date='2026-11-11')
node(48.4571, 35.0571, amenity='cafe', name='Затишок', opening_hours='Mo-Su 09:00-22:00')
node(48.4572, 35.0572, amenity='cafe', name='Затишок', opening_hours='Mo-Su 10:00-20:00', phone='+380441112255')
node(48.4560, 35.0560, highway='bus_stop', public_transport='platform', name='Музей')
node(48.4561, 35.0562, highway='bus_stop', public_transport='platform', name='Музей', wikidata='Q9102')
# Which thing of Wikidata's it is: said of the whole river, not of its pieces; of a street, not of the library in it; of one piece of
# three, which is a bridge; of a place that is called otherwise there.
relation([(way(line((48.41, 35.02), (48.42, 35.03)), waterway='river', name='Тиха'), 'main_stream'),
          (way(line((48.42, 35.03), (48.43, 35.04)), waterway='river', name='Тиха'), 'main_stream')], type='waterway', name='Тиха', wikidata='Q9103')
relation([(way(line((48.446, 35.046), (48.447, 35.047)), highway='residential', name='вулиця Тінява'), 'street'),
          (way(box(48.4465, 35.0465), building='yes', amenity='library', name='Книгарня', addr__housenumber='4', addr__street='вулиця Тінява'), 'house')],
         type='associatedStreet', name='вулиця Тінява', wikidata='Q9104')
road('узвіз Крутий', (48.440, 35.040), (48.4401, 35.0401))
road('узвіз Крутий', (48.4402, 35.0402), (48.4403, 35.0403), bridge='yes', wikidata='Q9105')
road('узвіз Крутий', (48.4404, 35.0404), (48.4405, 35.0405))
node(48.4500, 35.0510, historic='castle', name='Палац', wikidata='Q9002')
# A village known by its point alone; two of one name, of which one has no streets; a peak far from all of them.
node(48.60, 35.50, place='village', name='Село-на-Горі')
road('Зелена вулиця', (48.6005, 35.501), (48.601, 35.502))
house(48.6006, 35.5015, '1', 'вулиця Зелена')
node(48.10, 34.20, place='village', name='Вишневе', name__ru='Вишнёвое', wikidata='Q9007')
node(48.10, 35.80, place='village', name='Вишневе', wikidata='Q9008')
node(48.1003, 35.8003, addr__housenumber='7', addr__place='Вишневе')
node(48.1004, 35.8005, addr__housenumber='11')
road('вулиця Перша', (48.1001, 34.2001), (48.1002, 34.2002))
house(48.1002, 34.2003, '7', 'вулиця Перша')
node(48.60, 34.90, natural='peak', name='Гостра', wikidata='Q9106;Q9107')
# Drawn under another name than its point has, and once more beside it: one settlement. One whose point is named in Russian alone.
node(48.80, 34.50, place='village', name='Калинове', name__uk='Калинове', name__ru='Калиновое')
square(48.79, 34.49, 48.81, 34.51, place='village', name='Ягідне', name__uk='Ягідне', name__ru='Калиновое')
square(48.815, 34.505, 48.825, 34.515, place='village', name='Калинове')
road('Польова вулиця', (48.820, 34.510), (48.821, 34.511))
house(48.8201, 34.5101, '3', 'Польова вулиця')
node(48.30, 34.50, place='village', name='Мирное')
square(48.29, 34.49, 48.31, 34.51, place='village', name='Мирное', name__uk='Мирне', wikidata='Q9108')
house(48.3001, 34.5001, '5', 'улица Степная')
# A line that has a name is no place.
way(line((48.30, 34.60), (48.80, 34.60)), railway='rail', name='Тестова — Калинова')
node(48.80, 34.60, railway='station', name='Калинова', wikidata='9109')   # no such number

# --- many things of made-up names

z = random.Random(5)
s, w, n, e = 46.0, 31.0, 47.0, 32.0
relation([(square(s, w, n, e), 'outer')], type='boundary', boundary='administrative', admin_level='4', name='Велика область', ISO3166_2='UA-97')
syllables = 'ба ве гі ду ка ло мо на пе ри са ту фа хо це ча ша ще ки ля ня рі се зу жо вал дор мир гор лис бір вер сон'.split()
def word(k): return ''.join(z.choice(syllables) for _ in range(k)).capitalize()
# What is told of them, by a chance of its own: the names are to stay as they were.
y2 = random.Random(6)
def told():
    a, b, n = y2.randint(6, 11), y2.randint(16, 23), y2.randint(1000000, 9999999)
    all = {'opening_hours': f'Mo-Fr {a:02}:00-{b}:30; Sa,Su {a + 1:02}:00-15:00', 'phone': f'+38044{n}', 'website': f'https://a{n}.example/', 'check_date': f'2026-0{y2.randint(1, 9)}'}
    return {k: v for k, v in all.items() if y2.random() < .5}
for i in range(700):
    la, lo = s + .02 + .96 * (i // 27) / 26, w + .02 + .96 * (i % 27) / 27
    town = word(2) + z.choice(['ка', 'не', 'ів', 'ове'])
    node(la, lo, place=('city' if i == 350 else 'town' if i % 50 == 7 else 'village'), name=town)
    for j in range(40 if i == 350 else 2):
        y, x = la + z.uniform(-.004, .004), lo + z.uniform(-.004, .004)
        street = z.choice(['вулиця {}', '{} вулиця', 'провулок {}', '{}-й {} провулок', 'вулиця {} {}']).replace('{}-й', str(z.randint(1, 9)) + '-й', 1)
        while '{}' in street: street = street.replace('{}', word(z.choice([2, 3])) + 'а', 1)
        road(street, (y, x), (y + .0005, x + .0005))
        for k in range(z.randint(0, 9)): house(y + .0001 * k, x + .0002, str(z.randint(1, 60)) + z.choice(['', '', '', 'а', '-Б', '/2', ' к3']), street)
    for j in range(2): node(la + z.uniform(-.004, .004), lo + z.uniform(-.004, .004), name=word(2) + ' ' + word(2).lower(), **z.choice([{'shop': 'convenience'}, {'amenity': 'cafe'}, {'natural': 'spring'}, {'place': 'locality'}]), **told())

with open(sys.argv[1], 'wb') as o:
    o.write(blob('OSMHeader', field(4, b'OsmSchema-V0.6') + field(4, b'DenseNodes') + number(32, 1766620800)))   # 25.12.2025
    for i in range(0, len(N), 8000): o.write(blob('OSMData', nodes(N[i:i + 8000])))
    for i in range(0, len(W), 1500): o.write(blob('OSMData', ways(W[i:i + 1500])))
    o.write(blob('OSMData', relations([(r, m, {k.replace('ISO3166_2', 'ISO3166-2'): v for k, v in t.items()}) for r, m, t in R])))
