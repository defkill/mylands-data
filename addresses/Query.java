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
    /** One of [Names.KINDS]; 0: not said. */
    final int kind;
    /** How much less likely this reading is than the first. */
    final int doubt;

    Query(List<String> words, String number, int kind, int doubt) {
        this.words = words;
        this.number = number;
        this.kind = kind;
        this.doubt = doubt;
    }
    public String toString() {
        return words + (number == null ? "" : " № " + number) + (kind == 0 ? "" : " kind " + kind) + (doubt == 0 ? "" : " −" + doubt);
    }

    /** A run of letters, or of digits, and what parts it from the one before: 0 nothing, else one of «,/-. ». */
    private record Token(String text, boolean digits, char before) {}

    private static final Set<String> FLAT = Names.folded("кв", "квартира", "оф", "офіс", "офис", "під'їзд", "подъезд", "под", "поверх", "этаж", "эт",
            "кімн", "кімната", "комн", "комната"),
            LETTER = Names.folded("літера", "літ", "литера", "лит"),
            HOUSE = Names.folded("буд", "будинок", "будинку", "д", "дом", "house"),
            PART = Names.folded("корпус", "корп", "к"),
            // What stands beside a name wider than the place itself: «Львівська область», «Стрийський район».
            AROUND = Names.folded("область", "обл", "район", "громада", "сільрада", "сельсовет", "отг"),
            // The kinds of settlements.
            SETTLED = Names.folded("м", "місто", "г", "гор", "город", "с", "село", "сел", "селище", "пос", "посёлок", "смт", "пгт", "х", "хутір", "хутор",
                    "дер", "деревня"),
            COUNTRY = Names.folded("Україна", "Украина", "Ukraine");
    static final int MOST_WORDS = 7;

    /** The ways to read [typed], the likeliest first: the last number as a house's, and every number as a word («8 Березня»). */
    static List<Query> read(String typed) {
        List<Token> t = tokens(typed);
        int n = t.size();
        boolean[] gone = new boolean[n];
        for (int i = 0; i < n; i++) {
            Token x = t.get(i);
            if (gone[i]) continue;
            if (x.digits) {
                // A postcode; «8-го», «1-ша»: the number alone.
                if (x.text.length() == 5) gone[i] = true;
                if (i + 1 < n && t.get(i + 1).before == '-' && Names.ORDINAL.contains(t.get(i + 1).text)) gone[i + 1] = true;
            } else if (i > 0 && FLAT.contains(x.text) && i + 1 < n && t.get(i + 1).digits) {
                gone[i] = gone[i + 1] = true;
                if (i + 2 < n && t.get(i + 2).before == 0) gone[i + 2] = true;
            } else if (i > 0 && LETTER.contains(x.text) && i + 1 < n && t.get(i + 1).text.length() == 1) {
                // «10 літ. А»: a part of house 10 that few maps have.
                gone[i] = gone[i + 1] = true;
            } else if (AROUND.contains(x.text)) {
                if (i > 0 && !t.get(i - 1).digits && x.before == ' ') gone[i - 1] = gone[i] = true;
                else if (i + 1 < n && !t.get(i + 1).digits && t.get(i + 1).before != ',') gone[i] = gone[i + 1] = true;
            } else if (COUNTRY.contains(x.text) || x.text.length() == 1 && x.before != 0 && i + 1 < n && !t.get(i + 1).digits
                    // «Т. Шевченка»: the name alone tells; «м. Дніпро» goes the same way.
                    && t.get(i + 1).before == '.') gone[i] = true;
        }
        // The house's number: the one said to be it, else the last with a name before it.
        int at = -1;
        boolean said = false, named = false;
        for (int i = 0; i < n; i++) {
            Token x = t.get(i);
            if (gone[i]) continue;
            if (!x.digits) {
                if (HOUSE.contains(x.text) && i + 1 < n && t.get(i + 1).digits && !gone[i + 1]) {
                    gone[i] = true;
                    at = i + 1;
                    said = true;
                } else if (!SETTLED.contains(x.text) && Names.KINDS.getOrDefault(x.text, 0) != Names.STREET) named = true;
            } else {
                boolean ordinal = i + 1 < n && gone[i + 1] && t.get(i + 1).before == '-';
                if (!said && named && !ordinal && x.text.length() <= 4 && !(at >= 0 && partOf(t, at, i))) at = i;
                named = true;
            }
        }
        List<Query> out = new ArrayList<>();
        if (at >= 0) {
            boolean[] without = gone.clone();
            StringBuilder number = new StringBuilder();
            int end = house(t, at, number);
            for (int i = at; i < end; i++) without[i] = true;
            add(out, t, without, Names.house(number.toString()), 0);
        }
        // Every number a word; but not where one stands twice: «2-й Одеський провулок, 2».
        boolean any = false, twice = false;
        for (int i = 0; i < n; i++) if (t.get(i).digits && !gone[i]) {
            any = true;
            for (int j = 0; j < i; j++) twice |= !gone[j] && t.get(j).text.equals(t.get(i).text);
        }
        if (!any || !said && !twice) add(out, t, gone, null, 0);
        // «36 Хрещатик».
        if (at < 0 && n > 1 && t.get(0).digits && !gone[0] && t.get(0).text.length() <= 4 && !t.get(1).digits) {
            boolean[] without = gone.clone();
            StringBuilder number = new StringBuilder();
            int end = house(t, 0, number);
            for (int i = 0; i < end; i++) without[i] = true;
            if (end < n) add(out, t, without, Names.house(number.toString()), 12);
        }
        return out;
    }

    /** Whether token [i] is still of the house's number begun at [at]: «12/3», «12-14», «12 к 2». */
    private static boolean partOf(List<Token> t, int at, int i) {
        return i < house(t, at, new StringBuilder());
    }

    /** The house's number from token [at] on, put into [out]; the token after it. */
    private static int house(List<Token> t, int at, StringBuilder out) {
        int n = t.size(), i = numbers(t, at, out);
        if (i + 1 < n && PART.contains(t.get(i).text) && t.get(i + 1).before != ',') {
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
        if (PART.contains(x.text) && next != null && next.digits) return i;
        if (x.before == ' ' && next != null && (next.before == '.' || SETTLED.contains(x.text) && !next.digits)) return i;
        out.append(x.text);
        return i + 1;
    }

    /** The reading without the tokens that are [gone]; twice where the kind of a street may be its name: «Набережна», «Майдан». */
    private static void add(List<Query> out, List<Token> t, boolean[] gone, String number, int doubt) {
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
            if (gone[i] || SETTLED.contains(x.text) && (x.text.length() < 4 || i + 1 < t.size() && ",-".indexOf(t.get(i + 1).before) < 0)) continue;
            int k = Names.KINDS.getOrDefault(x.text, 0);
            if (kind == 0 || kind == Names.QUAY) kind = k != 0 ? k : kind;
            if (k == 0) words.add(x.text);
            else if (k == Names.SQUARE || k == Names.QUAY) named = k;
            else other = k;
            if (k != Names.STREET) all.add(Names.whole(x.text));
        }
        if (!words.isEmpty()) out.add(new Query(few(words), number, kind, doubt));
        if (all.isEmpty() || !words.isEmpty() && named == 0) return;
        out.add(new Query(few(all), number, other, doubt));
    }
    private static List<String> few(List<String> words) {
        return words.size() > MOST_WORDS ? List.copyOf(words.subList(0, MOST_WORDS)) : words;
    }

    /** The same with less asked of it: without numbers and words of a letter or two, which may be of the house's number after all. Null: nothing less to ask. */
    Query looser() {
        List<String> w = words.stream().filter(x -> x.length() > 2 && !Names.digits(x)).toList();
        String n = number == null || Names.number(number) == 0 ? null : Integer.toString(Names.number(number));
        return w.isEmpty() || w.size() == words.size() && Objects.equals(n, number) ? null : new Query(w, n, kind, doubt + 10);
    }

    private static List<Token> tokens(String typed) {
        List<Token> out = new ArrayList<>();
        String l = typed.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        boolean digits = false;
        char gap = ' ';
        for (int i = 0; i <= l.length(); i++) {
            char raw = i < l.length() ? l.charAt(i) : ' ', c = Names.letter(raw);
            if (c == 0) continue;
            boolean digit = Character.isDigit(c);
            if (b.length() > 0 && (c == ' ' || digit != digits)) {
                put(out, new Token(b.toString(), digits, gap));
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
                case "б-р" -> "булвар";
                case "пр-т", "пр-кт", "просп-т" -> "проспект";
                case "кв-л" -> "квартал";
                case "м-н", "мкр-н" -> "микрорайон";
                case "р-н" -> "район";
                default -> null;
            };
            if (whole != null) {
                out.set(out.size() - 1, new Token(whole, false, last.before));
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
