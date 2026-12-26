import java.util.*;

/**
 * The one way names are compared, by the program that writes the files and by whoever reads them. Ukrainian and
 * Russian spell the same sounds with different letters: here they are made one, so that «Яворницкого» finds
 * «Яворницького». For matching only: what is shown is always the name as the map has it.
 */
final class Names {
    /** [s] in small letters, those the two languages spell differently made one, everything but letters and digits a space. */
    static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        String l = s.toLowerCase(Locale.ROOT);
        for (int i = 0; i < l.length(); i++) {
            char c = letter(l.charAt(i));
            if (c == 0) continue;
            if (c != ' ') b.append(c);
            else if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
        }
        int n = b.length();
        return n > 0 && b.charAt(n - 1) == ' ' ? b.substring(0, n - 1) : b.toString();
    }

    /** One small letter as it is compared; 0: not at all; a space for what parts words. */
    static char letter(char c) {
        return switch (c) {
            case 'і', 'ї', 'ы' -> 'и';
            case 'є', 'э', 'ё' -> 'е';
            case 'ґ' -> 'г';
            case 'ь', 'ъ', '"' -> 0;
            default -> apostrophe(c) || Character.getType(c) == Character.NON_SPACING_MARK ? 0 : Character.isLetterOrDigit(c) ? c : ' ';
        };
    }
    static boolean apostrophe(char c) {
        return switch (c) {
            case '\'', '’', '‘', 'ʼ', '`', '´', '′' -> true;
            default -> false;
        };
    }

    /** What follows a number to make it «the eighth»: not a word of the name. */
    static final Set<String> ORDINAL = folded("й", "я", "е", "го", "му", "ий", "ша", "га", "та", "тя", "ма", "ти", "х", "ої", "ій", "ая", "ой", "ое", "ый");

    /** The words of a name. */
    static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        boolean number = false;
        for (String w : fold(s).split(" ")) {
            if (w.isEmpty() || number && ORDINAL.contains(w)) {
                number = false;
                continue;
            }
            number = digits(w);
            out.add(w);
        }
        return out;
    }
    static boolean digits(String w) {
        for (int i = 0; i < w.length(); i++) if (!Character.isDigit(w.charAt(i))) return false;
        return !w.isEmpty();
    }

    /** The words a street's kind is said by, each kind under one number. */
    static final Map<String, Integer> KINDS = new HashMap<>();
    /** The one word that stands for all of its kind: «пл», «площадь» are «площа». */
    private static final Map<String, String> WHOLE = new HashMap<>();
    static final int STREET = 1, SQUARE = 5, QUAY = 10;
    static {
        String[] kinds = {"вулиця вул улица ул street st strada", "провулок пров провул переулок пер lane", "проспект просп пр avenue ave",
                "бульвар бульв бул boulevard", "площа пл площадь майдан square", "шосе шоссе", "узвіз узв спуск", "проїзд проезд", "тупик туп",
                "набережна наб набережная", "дорога road", "алея аллея", "лінія линия", "в'їзд въезд заїзд заезд", "квартал",
                "мікрорайон микрорайон мкр мкрн"};
        for (int i = 0; i < kinds.length; i++) for (String w : kinds[i].split(" ")) {
            KINDS.put(fold(w), i + 1);
            WHOLE.put(fold(w), fold(kinds[i].split(" ")[0]));
        }
        // A square of its own name, and many a village's.
        WHOLE.put("майдан", "майдан");
    }
    /** [w] as it is looked for: the words of a kind made one. */
    static String whole(String w) {
        return WHOLE.getOrDefault(w, w);
    }

    /** The words that tell a street from another: without «вулиця» and its like. None: «Набережна вулиця» has no others. */
    static List<String> telling(List<String> words) {
        List<String> out = new ArrayList<>();
        for (String w : words) if (!KINDS.containsKey(w)) out.add(w);
        return out;
    }
    /** The words a street is looked for by: all but «вулиця», which most of them have. */
    static List<String> sought(List<String> words) {
        List<String> out = new ArrayList<>();
        for (String w : words) if (KINDS.getOrDefault(w, 0) != STREET) out.add(whole(w));
        return out.isEmpty() ? words : out;
    }

    /** What kind of street a name says it is: «Набережна вулиця» is a street; 0: it does not say. */
    static int kind(List<String> words) {
        int quay = 0;
        for (String w : words) {
            int k = KINDS.getOrDefault(w, 0);
            if (k != 0 && k != QUAY) return k;
            if (k == QUAY) quay = k;
        }
        return quay;
    }

    /** One street however its words stand: «вулиця Хрещатик», «Хрещатик вулиця». */
    static String same(String s) {
        List<String> w = words(s);
        w.replaceAll(Names::whole);
        Collections.sort(w);
        return String.join(" ", w);
    }

    private static final Set<String> ENDINGS = Set.of("ая", "яя", "ое", "ее", "ие", "ии", "ой", "ий");
    /** Whether [w] ends as an adjective does in Russian. */
    static boolean adjective(String w) {
        return w.length() >= 6 && ENDINGS.contains(w.substring(w.length() - 2));
    }
    /** What stays of [w] in every case: «шевченко», «шевченка» — «шевченк». */
    static String stem(String w) {
        int n = w.length() - (adjective(w) ? 2 : w.length() > 3 && "аеиоуюяй".indexOf(w.charAt(w.length() - 1)) >= 0 ? 1 : 0);
        return w.substring(0, n);
    }

    static Set<String> folded(String... words) {
        Set<String> out = new HashSet<>();
        for (String w : words) out.add(fold(w));
        return out;
    }

    /** The number a house's begins with, and what follows it. */
    static int number(String s) {
        int i = 0;
        while (i < s.length() && i < 7 && s.charAt(i) >= '0' && s.charAt(i) <= '9') i++;
        return i == 0 ? 0 : Integer.parseInt(s.substring(0, i));
    }
    static String tail(String s) {
        int i = 0;
        while (i < s.length() && i < 7 && s.charAt(i) >= '0' && s.charAt(i) <= '9') i++;
        return s.substring(i);
    }

    /** A house's number as it is compared: «12-А», «12 а», «12A» are one; «14 корп. 2», «14 к2» too. */
    static String house(String s) {
        StringBuilder b = new StringBuilder();
        String l = s.toLowerCase(Locale.ROOT);
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            switch (c) {
                case 'a' -> c = 'а';
                case 'b' -> c = 'в';
                case 'c' -> c = 'с';
                case 'e' -> c = 'е';
                case 'i' -> c = 'и';
                case 'k' -> c = 'к';
                case 'm' -> c = 'м';
                case 'o' -> c = 'о';
                case 'p' -> c = 'р';
                case 'x' -> c = 'х';
                case '\\' -> c = '/';
                default -> c = c == '/' ? c : letter(c);
            }
            if (c == 0) continue;
            // A dash or a space between two numbers says something; beside a letter it does not.
            if (c == ' ') c = i > 0 && i + 1 < l.length() && Character.isDigit(l.charAt(i - 1)) && Character.isDigit(l.charAt(i + 1)) ? '-' : 0;
            if (c != 0) b.append(c);
        }
        return b.toString().replace("корпус", "к").replace("корп", "к");
    }
}
