# mylands-data

Данные для поиска адресов без интернета в приложении MyLands: улицы, дома и места Украины из OpenStreetMap.

© [участники OpenStreetMap](https://www.openstreetmap.org/copyright). Данные распространяются по лицензии
[ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/), подробнее — в [LICENSE](LICENSE).

*Addresses of Ukraine from OpenStreetMap, made to be looked up offline by the MyLands app. © OpenStreetMap contributors, ODbL 1.0.
How the files are laid out is told below, in English.*

## Что здесь

- **[Выпуски](../../releases)** — сами данные: файл на каждую область (`UA-12.mla` и так далее, всего около 20 МБ), список файлов с
  размерами и контрольными суммами (`addresses.json`) и все населённые пункты одним списком (`settlements.csv`).
- `addresses.json` — список последнего выпуска.
- `addresses/` — программа, которая всё это собирает.

Раз в месяц, третьего числа, GitHub сам берёт свежие карты с [download.openstreetmap.fr](https://download.openstreetmap.fr/extracts/europe/ukraine/),
собирает файлы, проверяет их и публикует выпуск. Выпуск не выходит, если адреса в нём находятся хуже обычного или если пропало многое из того,
что было в прошлом: граница области, сломанная на карте, уносит с собой всю область. Тогда остаётся прошлый выпуск, а опубликовать новый можно
только руками: Actions → Addresses → Run workflow, с галочкой.

Ошибка в адресе или названии исправляется в самом [OpenStreetMap](https://www.openstreetmap.org/): поправка попадёт сюда со следующим выпуском.

## Making it

Java 17 and Python 3, nothing else.

```sh
javac -encoding UTF-8 -d classes addresses/*.java
addresses/maps.sh addresses/regions.tsv maps                                  # about 1 GB
java -Xmx7g -cp classes Build addresses/regions.tsv maps out                  # about a minute
java -cp classes Check out                                                    # are the addresses found
java -cp classes Find out/UA-12.mla 48.4647,35.0462 "Яворницького 50"         # look for one from there
```

`toy.py` makes a small map with one of each thing the program treats apart; `toy.answers.txt` is what is to be found in it. After a change that is meant to
find something else: `Answers <what Build made of toy.tsv> addresses/toy.questions.tsv > addresses/toy.answers.txt`, and read the difference. The app is
checked against the same answers.

| File | What it does |
|---|---|
| `Pbf`, `Extract` | read a map: borders, settlements, roads, houses, places |
| `Gather` | puts each street, house and place to its settlement; tells streets of one name apart |
| `Names`, `Query` | how names are compared, how a typed address is understood |
| `Russian` | Russian words of names, learned from the names the map gives in both languages |
| `Pack`, `Build` | write the files |
| `Find`, `Check`, `Answers` | look addresses up in them |
| `release.py` | the list, and what has changed since the last release |

## addresses.json

`format` (1), `date`, `attribution`, `license`, `base` — where the files of this release are —, and for each of `regions`: `code` (ISO 3166-2), `names` by language,
`file`, `bytes`, `sha256`, `date` — of the map it was made from —, and how many `settlements`, `streets`, `houses` and `places` it holds. A phone takes it from
`https://github.com/defkill/mylands-data/releases/latest/download/addresses.json`. Should the files ever be laid out otherwise, their list will have another name: this one
stays as it is.

## settlements.csv

UTF-8, with a header: `name` in Ukrainian, `oblast`, `latitude`, `longitude`, `ru` — the name in Russian, only where it is not the same but for letters the two languages
spell differently; where the map does not say it, learned from other names and in small letters, to be compared, not shown —, `old` — what else it is or was called, in either language, parted by `|` —, `kind` (0 city, 1 town,
2 village, 3 hamlet), `raion`. Cities first, each kind by its people.

## An .mla file

Numbers in the head are 4 bytes, the high one first. In everything else `u` is a variable-length number (7 bits a byte, the low ones first, the high bit of a byte says that
more follow), `z` the same with a sign ((v << 1) ^ (v >> 63)), `s` a string: its length in bytes as `u`, then UTF-8. Coordinates are in 1/100 000 of a degree.

```
"MLA1"
length of the index as it lies, length of the index unpacked
lengths of the five parts: T, S, H, P, W
the parts
the index, deflated (raw, no header)
```

Each part is records one after another, cut into pieces of 8–16 KB, each deflated apart; a record never crosses from one piece to the next. To find an address only a few of
them are read.

- **T**, settlements, by name: `s` name, `u` kind (as above), `z` latitude and `z` longitude less those of the one before (from 0 in each piece), `u` streets, `u` places,
  `u` district (1 is the first in the index, 0 none).
- **S**, streets, those of the first settlement, then of the second and so on: `s` name (empty: houses of a settlement without streets), `s` what it was called before, `s` the part of
  the town where the town has several of the name, `z`, `z` place less that of the settlement, `u` houses.
- **H**, for each street its houses, by number: `u` number less the one before, doubled, plus 1 if something follows it; that something as `s` («а», «/2»); `z`, `z` place less the one before (the first:
  less the street's).
- **P**, places, by settlement: `s` name, `u` kind (index), `u` settlement less that of the one before (from 0 in each piece), `z`, `z` place less that of the settlement, `u` street of
  its address plus 1; 0: no address; else `s` number of the house.
- **W**, words, in order: `u` how many letters are the same as in the word before (none in the first of a piece), `s` the rest; then for settlements, for streets, for places: `u` how many
  have the word, and for each `u` its number less the one before. Words are compared as `Names.fold` makes them; a street is there under all of its words but «вулиця», in Ukrainian, in Russian and as
  it was called before; so is the part of the town.
- **Index**: for each part `u` pieces, and for each piece `u` length as it lies, `u` unpacked, `u` records; the first word of each piece of W; `u` kinds of places and their names
  (`amenity=cafe`), `u` districts and theirs; `s` code, `s` region, `s` date of the map, `s` whose data these are.
