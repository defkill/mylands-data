# mylands-data

Данные о местах Украины, с которыми приложение MyLands работает без интернета:

- **адреса** — улицы, дома и места из OpenStreetMap, у мест — часы работы, телефон и сайт, если они там записаны; места без названия тоже: туалеты, источники, аптеки,
  магазины, стоянки, броды и другие, которые ищут рядом. © [участники OpenStreetMap](https://www.openstreetmap.org/copyright), лицензия
  [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/);
- **статьи** — начала статей Википедии о местах, на украинском, русском и английском. © авторы Википедии, лицензия
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.ru).

Подробнее о лицензиях — в [LICENSE](LICENSE).

*Addresses of Ukraine and the hours of its places from OpenStreetMap (© OpenStreetMap contributors, ODbL 1.0) and the beginnings of Wikipedia's articles about its places
(by Wikipedia contributors, CC BY-SA 4.0), made to be used offline by the MyLands app. How the files are laid out is told below, in English.*

## Что здесь

- **[Выпуски](../../releases)** — сами данные, по файлу на каждую область: адреса (`UA-12.mla` и так далее, всего около 22 МБ) и статьи
  (`UA-12.mlw`), списки файлов с размерами и контрольными суммами (`addresses.json`, `articles.json`) и все населённые пункты одним списком
  (`settlements.csv`).
- `addresses.json`, `articles.json` — списки последних выпусков.
- `addresses/`, `articles/` — программы, которые всё это собирают.

### Адреса

Раз в месяц, третьего числа, GitHub сам берёт свежие карты с [download.openstreetmap.fr](https://download.openstreetmap.fr/extracts/europe/ukraine/),
собирает файлы, проверяет их и публикует выпуск. Выпуск не выходит, если адреса в нём находятся хуже обычного или если пропало многое из того,
что было в прошлом: граница области, сломанная на карте, уносит с собой всю область. Не выходит он и тогда, когда карта какой-нибудь области старше полутора месяцев или старше, чем в прошлом выпуске. Тогда остаётся прошлый выпуск, а опубликовать новый можно
только руками: Actions → Addresses → Run workflow, с галочкой.

Ошибка в адресе, названии или часах работы исправляется в самом [OpenStreetMap](https://www.openstreetmap.org/): поправка попадёт сюда со следующим выпуском.

### Статьи

Пятого числа GitHub собирает статьи. Какие из них о местах Украины, известно из [дампов Википедии](https://dumps.wikimedia.org/); если в самой статье не сказано, где её место
(так бывает у рек и остановочных пунктов), это знают [Викиданные](https://www.wikidata.org/). Начала статей, описания и сведения о картинках программа спрашивает у Википедии,
Викиданных и Викисклада: по одному вопросу, с паузами, столько, сколько там просят. Что не успелось за один запуск, спросит следующий: собранное хранится в черновом выпуске
«Собранное». Самих картинок здесь нет, только названия их файлов, авторы и лицензии.

Ошибка в тексте исправляется в самой [Википедии](https://www.wikipedia.org/).

## Making it

Java 17 and Python 3, nothing else.

```sh
javac -encoding UTF-8 -d classes addresses/*.java
addresses/maps.sh addresses/regions.tsv maps                                  # about 1 GB
java -Xmx7g -cp classes Build addresses/regions.tsv maps out                  # about a minute
java -cp classes Check out                                                    # are the addresses found
java -cp classes Find out/UA-12.mla 48.4647,35.0462 "Яворницького 50"         # look for one from there
java -cp classes Find out/UA-12.mla 48.4647,35.0462 "Yavornytskoho Ave, 50"   # in Latin letters too
```

`toy.py` makes a small map with one of each thing the program treats apart; `toy.answers.txt` is what is to be found in it, `toy.settlements.csv` its settlements but
for the made-up region. After a change that is meant to find something else: `Answers <what Build made of toy.tsv> addresses/toy.questions.tsv > addresses/toy.answers.txt`,
and read the difference. The app is checked against the same answers.

| File | What it does |
|---|---|
| `Pbf`, `Extract` | read a map: borders, settlements, roads, houses, places |
| `Gather` | puts each street, house and place to its settlement; tells streets of one name apart |
| `Names`, `Query` | how names are compared, how a typed address is understood |
| `Latin` | what a word in Latin letters may stand for: «Khreshchatyk», «Khreschatik» and «Hreshchatyk» are one |
| `Russian` | Russian words of names, learned from the names the map gives in both languages |
| `Pack`, `Build` | write the files |
| `Find`, `Check`, `Answers` | look addresses up in them |
| `release.py` | the list, and what has changed since the last release |

The articles, Python 3 alone:

```sh
python3 articles/collect.py articles/borders.tsv collected                     # some hours, the first time
python3 articles/pack.py articles/borders.tsv collected files --names addresses/regions.tsv
python3 articles/check.py collected files                                      # are they found
python3 articles/read.py files/UA-07.mlw 50.7387,25.3233 500                   # what there is about a place
```

`toy.py` tries all of it on made-up articles, with a server of its own that answers, and refuses, as Wikimedia's do; `toy.answers.txt` is what is to be found then.

| File | What it does |
|---|---|
| `collect` | asks Wikipedia, Wikidata and Commons, and keeps what they told |
| `area`, `borders.tsv` | which region a place is in; the outlines, to a hundred metres or so, were drawn by `addresses/Borders.java` |
| `pack` | writes the files |
| `read`, `check` | look for articles in them |
| `release` | the list, and what has changed since the last release |

## addresses.json

`format` (1), `date`, `attribution`, `license`, `base` — where the files of this release are —, and for each of `regions`: `code` (ISO 3166-2), `names` by language,
`file`, `bytes`, `sha256`, `date` — of the map it was made from —, and how many `settlements`, `streets`, `houses` and `places` it holds, of how many of them `told` are the hours, the phones or the site, and
how many `nameless` places there are besides. A phone takes it from
`https://github.com/defkill/mylands-data/releases/latest/download/addresses.json`. Should the files ever be laid out otherwise, their list will have another name: this one
stays as it is.

## articles.json

The same of the articles, taken from `https://github.com/defkill/mylands-data/releases/latest/download/articles.json`; `date` is the day they were collected, and what is counted are
`places`, those told of in `uk`, `ru` and `en`, and those with a picture (`pictures`).

## settlements.csv

UTF-8, with a header: `name` in Ukrainian, `oblast`, `latitude`, `longitude`, `ru` — the name in Russian, only where it is not the same but for letters the two languages
spell differently; where the map does not say it, learned from other names and in small letters, to be compared, not shown —, `old` — what else it is or was called, in either language, parted by `|` —, `kind` (0 city, 1 town,
2 village, 3 hamlet), `raion`, `wikidata` — its number there, `Q1899`, where the map says it. Cities first, each kind by its people.

## An .mla file

Numbers in the head are 4 bytes, the high one first. In everything else `u` is a variable-length number (7 bits a byte, the low ones first, the high bit of a byte says that
more follow), `z` the same with a sign ((v << 1) ^ (v >> 63)), `s` a string: its length in bytes as `u`, then UTF-8. Coordinates are in 1/100 000 of a degree.

```
"MLA2"
length of the index as it lies, length of the index unpacked
lengths of the five parts: T, S, H, P, W
the parts
the index, deflated (raw, no header)
the sixth part, D
the seventh part, U
```

Each part is records one after another, cut into pieces of 8–16 KB, each deflated apart; a record never crosses from one piece to the next. To find an address only a few of
them are read.

- **T**, settlements, by name: `s` name, `u` kind (as above), `z` latitude and `z` longitude less those of the one before (from 0 in each piece), `u` streets, `u` places,
  `u` district (1 is the first in the index, 0 none).
- **S**, streets, those of the first settlement, then of the second and so on: `s` name (empty: houses of a settlement without streets), `s` what it was called before, `s` the part of
  the town where the town has several of the name, `z`, `z` place less that of the settlement, `u` houses, `u` its number in Wikidata (1899 is Q1899; 0: the map does not say).
- **H**, for each street its houses, by number: `u` number less the one before, doubled, plus 1 if something follows it; that something as `s` («а», «/2»); `z`, `z` place less the one before (the first:
  less the street's).
- **P**, places, by settlement: `s` name, `u` kind (index), `u` settlement less that of the one before (from 0 in each piece), `z`, `z` place less that of the settlement, `u` its number in
  Wikidata (as of a street; it may be that of a whole chain of shops, or of what a monument is of), `u` street of its address plus 1; 0: no address; else `s` number of the house.
- **W**, words, in order: `u` how many letters are the same as in the word before (none in the first of a piece), `s` the rest; then for settlements, for streets, for places: `u` how many
  have the word, and for each `u` its number less the one before. Words are compared as `Names.fold` makes them; a street is there under all of its words but «вулиця», in Ukrainian, in Russian and as
  it was called before; so is the part of the town. Of its English name the words are there that cannot be read as any of those: «independence» for майдан Незалежності.
- **D**, what the map tells of places besides their names, only those of which it does: `u` number of the place less that of the one before (from 0 in each piece), `u` what is told, a bit for each thing, and
  each of them as `s`: 1 its hours (`opening_hours`, as the map has them), 2 its phones, parted by `; `, 4 its own site, 8 a link, where it gives no site of its own, 16 the day the map says it was last looked at.
  32 other tags of the map, each as `key=value` in a line of its own (`ele=2061`, `atm=yes`): what else the place is of the kinds an app looks for (`shop=convenience` at a filling station), its height, whether the water
  is for drinking, how many it sleeps, whether it is out of use or only for some, and what else it is or was called (`old_name`, `alt_name`, `short_name`, `loc_name`).
  Further bits, should there be any, are of strings too. The files made before 2026-12-28 have no such part, and it lies where a program that does not know of it does not look.
- **U**, places without a name, only of the kinds an app looks for near somebody (`Extract.ASKED`, and bridges on paths), those near each other on the map near each other here: `u` kind (index), `z` latitude and `z` longitude less
  those of the one before (from 0 in each piece), `z` number of the settlement plus 1 less that of the one before (0: none near), `u` street of its address plus 1; 0: no address; else `s` number of the house; then `u` and strings as in D,
  with `brand` and `operator` among the tags, and the `name` of the way a bridge is on. Files have it since 2026-12-28 too, and it too lies where a program that does not know of it does not look.
- **Index**: for each part but D and U `u` pieces, and for each piece `u` length as it lies, `u` unpacked, `u` records; the first word of each piece of W; `u` kinds of places and their names
  (`amenity=cafe`), `u` districts and theirs; `s` code, `s` region, `s` date of the map, `s` whose data these are; then, where there is D, its pieces as those of the
  others, and for each `u` the first place in it; then, where there is U, its pieces, and for each the box its places are in, as `z`: south, west, north, east.

## An .mlw file

Numbers and strings as in an .mla file; the pieces of the texts are of some 50 KB.

```
"MLW1"
length of the index as it lies, length of the index unpacked
lengths of the four parts: P, T, Q, N
the parts
the index, deflated (raw, no header)
```

- **P**, places with an article, those near each other on the map near each other here: `u` length of the rest; `z` latitude and `z` longitude less those of the one before (from 0 in each piece);
  `u` number of the thing in Wikidata, 0: none; `u` articles, and for each: `u` its language (index), `s` title, `s` what it is about in a few words (may be empty), `u` how many other names the thing
  has in the language, and each as `s`; `u` articles in other languages, whose texts are not here, and for each: `u` its language, `s` title; then `s` the file of its picture on Commons (empty: none), and after it `u` pattern of the picture's address (1 is the first in the index; 0: the whole address
  follows as `s`), `u` width, `u` height, `s` author (may be empty), `u` licence (index).
- **T**, for each place, in the same order: `u` length of the rest, then for each of its articles `s` its beginning, the text before the first chapter: plain, whole paragraphs, no longer than 3000 letters or so.
- **Q**, numbers of Wikidata in order: `u` number less the one before (from 0 in each piece), `u` place.
- **N**, titles by their sums, those of the articles in other languages among them, in order: `u` crc32 of `uk:Луцьк` (UTF-8) less the one before (from 0 in each piece), `u` place. Two titles may have one sum: the place itself says what its articles are called.
- **Index**: for each part `u` pieces, and for each piece `u` length as it lies, `u` unpacked, `u` records; for each piece of P the box its places are in, as `z`: south, west, north, east; for each piece of Q, then
  of N, `u` its first number; `u` languages and each as `s`, those of the texts first; `u` patterns and each as `s`; `u` licences and each as `s`; `u` rings of the region's outline, and for each `u` points and `z` latitude, `z` longitude of each in 1/10 000
  of a degree, less those of the one before (the first: from 0); a place is in the region when it is inside an odd number of them; `s` code, `s` region, `s` the day they were collected, `s` whose the texts are.

In a pattern `{n}` stands for the name of the picture's file with `_` for spaces, percent-encoded but for letters, digits and `-_.~`; `{a}` and `{ab}` for the first one and the first two digits of the md5 of that name (not encoded).
