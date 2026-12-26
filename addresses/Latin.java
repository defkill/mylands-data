import java.util.*;

/**
 * A word in Latin letters as the Ukrainian or the Russian one it may stand for: «Khreshchatyk», «Khreschatik» and
 * «Hreshchatyk» are all «хрещатик». Ukraine has one way of spelling them, and people have many: each likely reading is
 * given, and one that is no word of a file leads nowhere in it. Readings are folded, as [Names.fold] makes a word.
 */
final class Latin {
    /** [off]: how much less likely it is than the likeliest. */
    record Reading(String word, int off) {}

    /** So many of a word are tried at most, and so many kept on the way there. */
    static final int MOST = 12;
    /** Nothing longer is a word of a name. */
    private static final int LONGEST = 40;

    /** What the letters may stand for, of those that begin alike the longest; the likeliest first, after each how much it is off. */
    private static final String[] LETTERS = {
            "shch щ0 шч2", "sch щ1 сч1 ш2", "zgh зг0", "kh х0 кг3", "zh ж0 зг2", "sh ш0 сх1 сг3", "ch ч0 х2", "ts ц0 тс1", "tz ц1 тз2", "cz ч1", "sz сз0 ш2",
            "ck цк1 к1", "ph ф1 пг2", "th т1 тг2", "qu кв1",
            "a а0", "b б0", "c к1 ц1 с2", "d д0", "e е0", "f ф0", "g г0", "h г0 х1", "k к0", "l л0", "m м0", "n н0", "o о0", "p п0", "q к1", "r р0", "s с0", "t т0",
            "u у0", "v в0", "w в0", "x кс0 х2", "z з0"};
    private static final Map<String, List<Reading>> STANDS = new HashMap<>();
    static {
        for (String l : LETTERS) {
            String[] w = l.split(" ");
            List<Reading> r = new ArrayList<>();
            for (int i = 1; i < w.length; i++) r.add(new Reading(w[i].substring(0, w[i].length() - 1), w[i].charAt(w[i].length() - 1) - '0'));
            STANDS.put(w[0], r);
        }
    }

    /** Whether [w], in small letters, is all of Latin ones. */
    static boolean is(String w) {
        for (int i = 0; i < w.length(); i++) if (w.charAt(i) < 'a' || w.charAt(i) > 'z') return false;
        return !w.isEmpty();
    }

    /** A house's number with its Latin letters as ours that sound so: «12b» is «12б», «12v» is «12в». */
    static String letters(String number) {
        StringBuilder b = new StringBuilder(number.toLowerCase(Locale.ROOT));
        for (int i = 0; i < b.length(); i++) {
            int k = "abvwghdezklmnoprstuf".indexOf(b.charAt(i));
            if (k >= 0) b.setCharAt(i, "абввггдезклмнопрстуф".charAt(k));
        }
        return b.toString();
    }

    /** What [w] may stand for, the likeliest first. */
    static List<Reading> readings(String w) {
        int n = w.length();
        if (n > LONGEST) return List.of();
        List<List<Reading>> at = new ArrayList<>();
        for (int i = 0; i <= n; i++) at.add(new ArrayList<>());
        at.get(0).add(new Reading("", 0));
        for (int i = 0; i < n; i++) {
            List<Reading> had = best(at.get(i));
            char c = w.charAt(i);
            if (c == 'i' || c == 'y' || c == 'j') glide(w, i, had, at);
            else for (int l = Math.min(4, n - i); l > 0; l--) {
                List<Reading> stands = STANDS.get(w.substring(i, i + l));
                if (stands == null) continue;
                for (Reading r : stands) on(at, i + l, had, r.word, r.off);
                // «Zaporizhia» is «Запоріжжя».
                if (l == 2 && c == 'z' && stands.get(0).word.equals("ж") && i + 3 < n && glides(w.charAt(i + 2)) && vowel(w.charAt(i + 3))) on(at, i + l, had, "жж", 2);
                break;
            }
            // «Odessa» is «Одеса».
            if (i + 1 < n && w.charAt(i + 1) == c && !vowel(c) && !glides(c) && STANDS.get(w.substring(i, i + 1)) != null) on(at, i + 2, had, STANDS.get(w.substring(i, i + 1)).get(0).word, 2);
        }
        return best(at.get(n));
    }

    /** «i», «y» and «j» at [i]: a vowel, a consonant, or the beginning of «я», «ю», «є», «ї». */
    private static void glide(String w, int i, List<Reading> had, List<List<Reading>> at) {
        char c = w.charAt(i), before = i > 0 ? w.charAt(i - 1) : ' ', next = i + 1 < w.length() ? w.charAt(i + 1) : ' ';
        boolean after = i == 0 || vowel(before) || glides(before);
        switch (next) {
            case 'a' -> {
                on(at, i + 2, had, "я", 0);
                // «Sofia», «Feodosia».
                if (c == 'i' && !after) on(at, i + 2, had, "ия", 2);
            }
            case 'u' -> on(at, i + 2, had, "ю", 0);
            case 'e' -> on(at, i + 2, had, "е", 0);
            case 'o' -> {
                on(at, i + 2, had, "йо", 0);
                on(at, i + 2, had, "е", 1);
                on(at, i + 2, had, "о", 2);
            }
            // «Yizhakevycha», «Mykolayiv»: «ї».
            case 'i' -> {
                if (c != 'i') on(at, i + 2, had, "и", after ? 0 : 2);
            }
            default -> {
            }
        }
        on(at, i + 1, had, "и", vowel(next) || after && i > 0 ? 1 : 0);
        // «Stary», «Kryvy».
        if (c == 'y' && next == ' ' && !after) on(at, i + 1, had, "ий", 2);
        if (after && !(i == 0 && !vowel(next)) || c == 'j') on(at, i + 1, had, "й", i == 0 ? 2 : 0);
        if (c == 'j') on(at, i + 1, had, "ж", 2);
    }
    private static boolean vowel(char c) {
        return c == 'a' || c == 'e' || c == 'o' || c == 'u';
    }
    private static boolean glides(char c) {
        return c == 'i' || c == 'y' || c == 'j';
    }

    private static void on(List<List<Reading>> at, int i, List<Reading> had, String more, int off) {
        for (Reading r : had) at.get(i).add(new Reading(r.word + more, r.off + off));
    }

    /** The likeliest of them, each once; of those alike those that came first. */
    private static List<Reading> best(List<Reading> all) {
        List<Reading> sorted = new ArrayList<>(all), out = new ArrayList<>();
        sorted.sort(Comparator.comparingInt(Reading::off));
        Set<String> had = new HashSet<>();
        for (Reading r : sorted) if (out.size() < MOST && had.add(r.word)) out.add(r);
        return out;
    }
}
