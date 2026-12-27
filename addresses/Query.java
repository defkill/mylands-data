import java.util.*;

/**
 * What a person typed, understood: the words to look for, the number of the house apart, the kind of street apart.
 * «м. Дніпро, просп. Яворницького, буд. 50, кв. 7» is «дніпро яворницького», a prospect, house 50.
 */
final class Query {
    /** Folded, in the order typed; the last may be only begun. */
    final List<String> words;
    /** As it is compared ([Names.house]); null: none. */
    final String number;
    /** The same with its Latin letter as the Cyrillic one that looks like it, where that is another: «12b» is «12б», or «12в»; else null. */
    final String alike;
    /** One of [Names.KINDS]; 0: not said. */
    final int kind;
    /** How much less likely this reading is than the first. */
    final int doubt;

    Query(List<String> words, String number, String alike, int kind, int doubt) {
        this.words = words;
        this.number = number;
        this.alike = alike;
        this.kind = kind;
        this.doubt = doubt;
    }
    public String toString() {
        return words + (number == null ? "" : " № " + number) + (alike == null ? "" : " (" + alike + ")") + (kind == 0 ? "" : " kind " + kind) + (doubt == 0 ? "" : " −" + doubt);
    }

    /** A run of letters, or of digits, and what parts it from the one before: 0 nothing, else one of «,/-. »; [said]: the text, or what it says, in Latin letters, in ours: «St» is «вул». */
    private record Token(String text, String said, boolean digits, char before) {}

    private static final Set<String> FLAT = Names.folded("кв", "квартира", "оф", "офіс", "офис", "під'їзд", "подъезд", "під", "под", "поверх", "пов", "этаж", "эт",
            "кімн", "кімната", "комн", "комната", "секція", "секция", "блок", "парадне", "парадное", "вхід", "вход", "кабінет", "кабинет", "каб", "приміщення", "прим",
            "помещение", "пом", "домофон", "код"),
            // Of those the ones a number may stand before: «2 поверх», «2-й під'їзд».
            FLOOR = Names.folded("під'їзд", "подъезд", "поверх", "пов", "этаж", "эт", "секція", "секция", "парадне", "парадное", "вхід", "вход",
                    "кабінет", "кабинет", "каб"),
            // Of these the ones it is sure to belong to: «ТЦ Глобус, 3 поверх».
            STOREY = Names.folded("поверх", "пов", "этаж", "эт"),
            // And these, when nothing follows: there is a «вулиця Під Дубом».
            FLOOR_LAST = Names.folded("під", "под", "кв", "квартира", "оф", "офіс", "офис"),
            // What there may be several of at one address, each with a number of its own: «Хрещатик 36, ТЦ 2», «36, поштомат № 1234».
            UNIT = Names.folded("тц", "трц", "тк", "бц", "магазин", "маг", "бутік", "бутик", "павільйон", "павильон", "кіоск", "киоск", "відділення", "отделение", "відд",
                    "отд", "поштомат", "почтомат", "склад", "гараж", "бокс", "ангар", "контейнер", "ряд", "місце", "место", "каса", "касса"),
            LETTER = Names.folded("літера", "літ", "литера", "лит"),
            HOUSE = Names.folded("буд", "будинок", "будинку", "д", "дом", "house"),
            PART = Names.folded("корпус", "корп", "к"),
            // What stands beside a name wider than the place itself: «Львівська область», «Стрийський район».
            AROUND = Names.folded("область", "обл", "район", "громада", "сільрада", "сельсовет", "отг"),
            // The kinds of settlements.
            SETTLED = Names.folded("м", "місто", "г", "гор", "город", "с", "село", "сел", "селище", "пос", "посёлок", "смт", "пгт", "х", "хутір", "хутор",
                    "дер", "деревня"),
            COUNTRY = Names.folded("Україна", "Украина"),
            // «2-й» in Latin letters: «2-i», «1-sha», «3-tia»; and «2nd».
            ORDINAL = Set.of("i", "y", "yi", "iy", "sha", "ha", "ga", "ta", "tia", "tya", "ma", "ya", "ho", "go", "oi"),
            ENGLISH_ORDINAL = Set.of("st", "nd", "rd", "th");
    /** What is said in Latin letters besides names, a word of ours first: shortened, or in English, as Google's map has it. */
    private static final Map<String, String> SAID = new HashMap<>();
    /** The words of ours that say what a thing is, long enough to be known in any spelling: «vulytsia», «vulitsya». */
    private static final Set<String> KNOWN = new HashSet<>();
    static {
        for (String l : List.of("вул vul vulica ul street str st", "пров prov per lane ln", "просп prosp pr avenue ave av", "бульв bulv bul boulevard blvd", "пл pl square sq",
                "шосе highway hwy", "узвіз descent", "наб nab embankment", "дорога road rd", "алея alley", "квартал quarter", "мкр mkr microdistrict",
                "кв kv apt apartment flat", "оф office", "під'їзд entrance", "поверх floor pov", "кімн room", "тц mall tc tts", "трц trc trts", "магазин shop store", "павільйон pavilion", "літ lit", "буд bud dom d building bldg", "корп korp", "к k",
                "область obl region", "район district", "м m", "с s", "смт smt", "Україна Ukraine")) {
            String[] w = l.split(" ");
            for (int i = 1; i < w.length; i++) SAID.put(Names.fold(w[i]), Names.fold(w[0]));
        }
        for (Set<String> l : List.of(Names.KINDS.keySet(), FLAT, UNIT, LETTER, HOUSE, PART, AROUND, SETTLED, COUNTRY)) for (String w : l) if (w.length() > 3 && !Latin.is(w)) KNOWN.add(w);
    }
    /** [w] in our letters, where it is one of those words. */
    static String said(String w) {
        if (!Latin.is(w)) return w;
        if (w.length() > 3 && !SAID.containsKey(w)) for (Latin.Reading r : Latin.readings(w)) if (KNOWN.contains(r.word())) return r.word();
        return SAID.getOrDefault(w, w);
    }
    static final int MOST_WORDS = 7;
    /** Of a text pasted whole only the beginning is an address. */
    private static final int LONGEST = 300;

    /** The ways to read [typed], the likeliest first: the last number as a house's, and every number as a word («8 Березня»). */
    static List<Query> read(String typed) {
        List<Token> t = tokens(typed);
        int n = t.size();
        boolean[] gone = new boolean[n];
        for (int i = 0; i < n; i++) {
            Token x = t.get(i), next = i + 1 < n ? t.get(i + 1) : null;
            if (gone[i]) continue;
            int floor = floor(t, gone, i);
            if (x.digits) {
                // A postcode; «8-го», «1-ша»: the number alone.
                if (x.text.length() == 5) gone[i] = true;
                if (next != null && ordinal(next)) gone[i + 1] = true;
            } else if (floor >= 0) {
                gone[floor] = gone[i] = true;
            } else if (i > 0 && FLAT.contains(x.said) && next != null && next.digits && (x.before != '-' || t.get(i - 1).digits)) {
                // «кв. 7», «оф. 12а», «кв. 4/5»; not «Штаб-квартира 3».
                for (int end = numbers(t, i + 1, new StringBuilder()), j = i; j < end; j++) gone[j] = true;
            } else if (FLAT.contains(x.said) && (next == null || next.before == ',' || FLOOR.contains(x.said) || lettered(t, i + 1))
                    && (i > 1 && t.get(i - 1).digits || i > 2 && t.get(i - 1).text.length() == 1 && t.get(i - 2).digits)) {
                // No number of its own, and the one before it is the house's: «36, поверх», «36, кв.», «36, блок Б», «36а вхід з двору».
                gone[i] = true;
                for (int j = i + 1; j < n && t.get(j).before != ','; j++) gone[j] = true;
            } else if (i > 0 && LETTER.contains(x.said) && next != null && next.text.length() == 1) {
                // «10 літ. А»: a part of house 10 that few maps have.
                gone[i] = gone[i + 1] = true;
            } else if (UNIT.contains(x.said) && beside(t, gone, i) >= 0) {
                for (int j = beside(t, gone, i), end = unit(t, i); j < end; j++) gone[j] = true;
            } else if (AROUND.contains(x.said)) {
                if (i > 0 && !t.get(i - 1).digits && x.before == ' ') gone[i - 1] = gone[i] = true;
                else if (next != null && !next.digits && next.before != ',') gone[i] = gone[i + 1] = true;
            } else if (COUNTRY.contains(x.said) || x.text.length() == 1 && x.before != 0 && next != null && !next.digits
                    // «Т. Шевченка»: the name alone tells; «м. Дніпро» goes the same way.
                    && next.before == '.') gone[i] = true;
        }
        // The house's number: the one said to be it, else the last with a name before it.
        int at = -1;
        boolean said = false, named = false;
        for (int i = 0; i < n; i++) {
            Token x = t.get(i);
            if (gone[i]) continue;
            if (!x.digits) {
                if (HOUSE.contains(x.said) && i + 1 < n && t.get(i + 1).digits && !gone[i + 1]) {
                    gone[i] = true;
                    at = i + 1;
                    said = true;
                } else if (!SETTLED.contains(x.said) && Names.KINDS.getOrDefault(x.said, 0) != Names.STREET) named = true;
            } else {
                // «36/2 Хрещатик»: the second of them begins no number.
                boolean more = i > 0 && t.get(i - 1).digits && (x.before == '/' || x.before == '-');
                if (!said && named && !more && !eighth(t, gone, i) && x.text.length() <= 4 && !(at >= 0 && partOf(t, at, i))) at = i;
                named = true;
            }
        }
        List<Query> out = new ArrayList<>();
        if (at >= 0) withHouse(out, t, gone, at, 0);
        // Every number a word; but not where one stands twice: «2-й Одеський провулок, 2».
        boolean any = false, twice = false;
        for (int i = 0; i < n; i++) if (t.get(i).digits && !gone[i]) {
            any = true;
            for (int j = 0; j < i; j++) twice |= !gone[j] && t.get(j).text.equals(t.get(i).text);
        }
        if (!any || !said && !twice) add(out, t, gone, null, null, 0);
        // «36 Хрещатик», «01001, 36/2 Хрещатик».
        int first = 0;
        while (first < n && gone[first]) first++;
        if (at < 0 && first < n && t.get(first).digits && !eighth(t, gone, first) && t.get(first).text.length() <= 4) {
            int name = house(t, first, new StringBuilder());
            if (name < n && !t.get(name).digits) withHouse(out, t, gone, first, 12);
        }
        return out;
    }

    /** The reading with the house's number from token [at] on, where there is anything besides. */
    private static void withHouse(List<Query> out, List<Token> t, boolean[] gone, int at, int doubt) {
        boolean[] without = gone.clone();
        StringBuilder b = new StringBuilder();
        for (int i = at, end = house(t, at, b); i < end; i++) without[i] = true;
        String number = Names.house(b.toString()), as = t.stream().anyMatch(x -> x.text.length() > 2 && Latin.is(x.text)) ? Names.house(Latin.letters(b.toString())) : number;
        add(out, t, without, as, as.equals(number) ? null : number, doubt);
    }

    /** Whether [x], after a number, makes it «the eighth». */
    private static boolean ordinal(Token x) {
        return x.before == '-' && (Names.ORDINAL.contains(x.text) || ORDINAL.contains(x.text)) || x.before == 0 && ENGLISH_ORDINAL.contains(x.text);
    }
    /** Whether the number at [i] is «the eighth». */
    private static boolean eighth(List<Token> t, boolean[] gone, int i) {
        return i + 1 < t.size() && gone[i + 1] && ordinal(t.get(i + 1));
    }

    /** Whether a letter stands at [i] by itself: «блок Б»; not «м. Київ». */
    private static boolean lettered(List<Token> t, int i) {
        return !t.get(i).digits && t.get(i).text.length() == 1 && (i + 1 == t.size() || t.get(i + 1).before != '.');
    }

    /** For «поверх» or its like at [i], the number said before it, not after: «36, 2 поверх», «36, 2-й під'їзд»; −1: none is. */
    private static int floor(List<Token> t, boolean[] gone, int i) {
        Token x = t.get(i), next = i + 1 < t.size() ? t.get(i + 1) : null;
        boolean last = FLOOR_LAST.contains(x.said);
        // «36, поверх 2»: after a comma it is another matter than the number before.
        if (!last && !FLOOR.contains(x.said) || x.before == ',') return -1;
        int p = i - 1;
        boolean eighth = p > 0 && t.get(p - 1).digits && eighth(t, gone, p - 1);
        if (eighth) p--;
        if (p < 0 || gone[p] || !t.get(p).digits || t.get(p).before == '/' || t.get(p).before == '-') return -1;
        // «3 секція» and no more: a name; in «36 корп. 2, вхід з двору» 2 is the building's.
        if (p == 0 && next == null || p > 0 && PART.contains(t.get(p - 1).said)) return -1;
        // Whether another number, before it, may be the house's: in «Хрещатик 36 вхід з двору» there is none, and it is this one.
        boolean another = false, named = false;
        for (int j = 0; j < p; j++) if (t.get(j).digits && !gone[j] && !eighth(t, gone, j)) {
            another = true;
            named |= j > 0;
        }
        if (last) return another && (next == null || next.before == ',') ? p : -1;
        // «36, 2 під'їзд 3 поверх 4 кабінет»: one after another.
        if (eighth || named && t.get(p).before == ',' || p > 0 && gone[p - 1] && FLAT.contains(t.get(p - 1).said)) return p;
        // «36 поверх 2»: the one after it is its own, unless that is of the next: «2 під'їзд 3 поверх».
        boolean own = numbered(t, i) && !(i + 2 < t.size() && FLOOR.contains(t.get(i + 2).said) && t.get(i + 2).before != ',' && !numbered(t, i + 2));
        return !own && (another || p == 0 || STOREY.contains(x.said)) ? p : -1;
    }

    /** Whether a number follows the word at [i]: «поверх 2». */
    private static boolean numbered(List<Token> t, int i) {
        return i + 1 < t.size() && t.get(i + 1).digits && t.get(i + 1).before != ',';
    }

    /**
     * For «ТЦ» or its like at [i], where what is said of it begins, when a number is its own and another, before it, the house's:
     * «36, Нова Пошта, відділення 2», «36, ТЦ Глобус 2», «36 магазин 2», «36 Хрещатик, магазин 2»; −1: it may be what is looked for, or a name.
     */
    private static int beside(List<Token> t, boolean[] gone, int i) {
        int from = i, end = i + 1;
        while (from > 0 && t.get(from).before != ',') from--;
        while (end < t.size() && t.get(end).before != ',') end++;
        boolean own = false;
        for (int j = i + 1; j < end; j++) own |= t.get(j).digits;
        if (!own) return -1;
        // «36, магазин на вул. Складській 2»: a street said here is where the house is; «вул. Хрещатик 36 магазин 2»: its house before.
        int street = -1;
        for (int j = from; j < end; j++) if (Names.KINDS.containsKey(t.get(j).said) || HOUSE.contains(t.get(j).said)) street = j;
        if (street >= i) return -1;
        if (street >= 0) return housed(t, gone, street, i) ? i : -1;
        return housed(t, gone, 0, from) || begun(t, gone, from) ? from : housed(t, gone, 0, i) ? i : -1;
    }

    /** The token after what is said of «ТЦ» or its like at [i]: up to a comma, or to the settlement after its number: «ТЦ 2 Київ»; not «№ 2 Нової Пошти». */
    private static int unit(List<Token> t, int i) {
        int end = i + 1, last = -1;
        while (end < t.size() && t.get(end).before != ',') {
            if (t.get(end).digits) last = end;
            end++;
        }
        int town = last + 1;
        if (last < 0 || town >= end || t.get(town).before != ' ') return end;
        boolean one = town + 1 == end && t.get(town).text.length() > 2;
        return one || SETTLED.contains(t.get(town).said) && town + 1 < end ? town : end;
    }

    /** Whether what is before token [i] and its comma begins with a number and a name after it: «36 Хрещатик, …», «Київ, 8 Березня, …». */
    private static boolean begun(List<Token> t, boolean[] gone, int i) {
        if (i >= t.size() || t.get(i).before != ',') return false;
        boolean number = false;
        for (int j = 0; j < i; j++) {
            Token x = t.get(j);
            if (j == 0 || x.before == ',') number = false;
            if (x.digits && (j == 0 || x.before == ',' || gone[j - 1]) && x.text.length() <= 4) number = true;
            else if (number && !gone[j] && !x.digits && x.text.length() > 2) return true;
        }
        return false;
    }

    /** Whether a house's number stands between tokens [first] and [i], with a name before it and a comma, or [i], after: «Хрещатик 36 к. 2»; not «8 Березня». */
    private static boolean housed(List<Token> t, boolean[] gone, int first, int i) {
        boolean named = false;
        for (int j = first; j < i; j++) {
            if (gone[j]) continue;
            if (!t.get(j).digits) named = true;
            else if (named && t.get(j).text.length() <= 4 && !eighth(t, gone, j)) {
                int end = house(t, j, new StringBuilder());
                while (end < i && gone[end] && t.get(end).before != ',') end++;
                if (end >= i || t.get(end).before == ',') return true;
            }
        }
        return false;
    }

    /** Whether token [i] is still of the house's number begun at [at]: «12/3», «12-14», «12 к 2». */
    private static boolean partOf(List<Token> t, int at, int i) {
        return i < house(t, at, new StringBuilder());
    }

    /** The house's number from token [at] on, put into [out]; the token after it. */
    private static int house(List<Token> t, int at, StringBuilder out) {
        int n = t.size(), i = numbers(t, at, out);
        if (i + 1 < n && PART.contains(t.get(i).said) && t.get(i + 1).before != ',') {
            if (t.get(i + 1).digits) i = numbers(t, i + 1, out.append('к'));
            else if (t.get(i + 1).text.length() == 1 && t.get(i).text.length() > 1) {
                out.append('к').append(t.get(i + 1).text);
                i += 2;
            }
        }
        return i;
    }
    /** «12», «12а», «12/3», «12-14б». */
    private static int numbers(List<Token> t, int at, StringBuilder out) {
        int i = letter(t, at + 1, out.append(t.get(at).text));
        if (i < t.size() && t.get(i).digits && (t.get(i).before == '/' || t.get(i).before == '-'))
            i = letter(t, i + 1, out.append(t.get(i).before).append(t.get(i).text));
        return i;
    }

    /** «12а», «12-а», «12 а»; not «12 м. Львів», «12 с Дуліби», «12 к 2». */
    private static int letter(List<Token> t, int i, StringBuilder out) {
        if (i >= t.size()) return i;
        Token x = t.get(i);
        if (x.digits || x.text.length() != 1 || x.before != 0 && x.before != '-' && x.before != ' ') return i;
        Token next = i + 1 < t.size() ? t.get(i + 1) : null;
        if (PART.contains(x.said) && next != null && next.digits) return i;
        if (x.before == ' ' && next != null && (next.before == '.' || SETTLED.contains(x.said) && !next.digits)) return i;
        out.append(x.text);
        return i + 1;
    }

    /** The reading without the tokens that are [gone]; twice where the kind of a street may be its name: «Набережна», «Майдан». */
    private static void add(List<Query> out, List<Token> t, boolean[] gone, String number, String alike, int doubt) {
        List<String> words = new ArrayList<>(), all = new ArrayList<>();
        int kind = 0, named = 0, other = 0;
        for (int i = 0; i < t.size(); i++) {
            Token x = t.get(i);
            // «10а» is one word of a name.
            if (!x.digits && x.before == 0 && i > 0 && t.get(i - 1).digits && !gone[i] && !gone[i - 1]) {
                for (List<String> l : List.of(words, all)) if (!l.isEmpty()) l.set(l.size() - 1, l.get(l.size() - 1) + x.text);
                continue;
            }
            // «Селище» may be the name itself.
            if (gone[i] || SETTLED.contains(x.said) && (x.said.length() < 4 || i + 1 < t.size() && ",-".indexOf(t.get(i + 1).before) < 0)) continue;
            int k = Names.KINDS.getOrDefault(x.said, 0);
            if (kind == 0 || kind == Names.QUAY) kind = k != 0 ? k : kind;
            if (k == 0) words.add(x.text);
            else if (k == Names.SQUARE || k == Names.QUAY) named = k;
            else other = k;
            if (k != Names.STREET) all.add(k == 0 ? x.text : Names.whole(x.said));
        }
        if (!words.isEmpty()) out.add(new Query(few(words), number, alike, kind, doubt));
        if (all.isEmpty() || !words.isEmpty() && named == 0) return;
        out.add(new Query(few(all), number, alike, other, doubt));
    }
    private static List<String> few(List<String> words) {
        return words.size() > MOST_WORDS ? List.copyOf(words.subList(0, MOST_WORDS)) : words;
    }

    /** The same with less asked of it: without numbers and words of a letter or two, which may be of the house's number after all. Null: nothing less to ask. */
    Query looser() {
        List<String> w = words.stream().filter(x -> x.length() > 2 && !Names.digits(x)).toList();
        String n = number == null || Names.number(number) == 0 ? null : Integer.toString(Names.number(number));
        return w.isEmpty() || w.size() == words.size() && Objects.equals(n, number) ? null : new Query(w, n, null, kind, doubt + 10);
    }

    private static List<Token> tokens(String typed) {
        List<Token> out = new ArrayList<>();
        String l = (typed.length() > LONGEST ? typed.substring(0, LONGEST) : typed).toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        boolean digits = false;
        char gap = ' ';
        for (int i = 0; i <= l.length(); i++) {
            char raw = i < l.length() ? l.charAt(i) : ' ', c = Names.letter(raw);
            if (c == 0) continue;
            boolean digit = Character.isDigit(c);
            if (b.length() > 0 && (c == ' ' || digit != digits)) {
                String text = b.toString();
                put(out, new Token(text, said(text), digits, gap));
                b.setLength(0);
                gap = 0;
            }
            if (c != ' ') {
                if (b.length() == 0) digits = digit;
                b.append(c);
            } else if (i < l.length()) gap = wider(gap, raw);
        }
        return out;
    }

    /** [t] after the others: «б-р» and its like are made whole. */
    private static void put(List<Token> out, Token t) {
        Token last = out.isEmpty() ? null : out.get(out.size() - 1);
        if (last != null && !last.digits && !t.digits && t.before == '-') {
            String whole = switch (last.text + "-" + t.text) {
                case "б-р", "b-r" -> "булвар";
                case "пр-т", "пр-кт", "просп-т", "pr-t", "pr-kt" -> "проспект";
                case "кв-л" -> "квартал";
                case "м-н", "мкр-н" -> "микрорайон";
                case "р-н", "r-n" -> "район";
                default -> null;
            };
            if (whole != null) {
                out.set(out.size() - 1, new Token(whole, whole, false, last.before));
                return;
            }
        }
        out.add(t);
    }

    /** Of the marks between two tokens the one that says most; a dash only when it stands alone. */
    private static char wider(char gap, char c) {
        if (gap == ',' || c == ',' || c == ';' || c == '\n') return ',';
        if (gap == '/' || c == '/' || c == '\\') return '/';
        if (gap == 0 && (c == '-' || c == '‐' || c == '‑' || c == '–')) return '-';
        if (gap == '.' || c == '.') return '.';
        return ' ';
    }
}
