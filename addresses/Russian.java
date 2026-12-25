import java.util.*;

/**
 * Russian words of names, learned from the names the map gives in both languages: «лісова» stands for «лесная» in most of
 * them. Half of the streets have no Russian name of their own; a person who types one finds them by these. For
 * looking up only, never shown.
 */
final class Russian {
    private final Map<String, Map<String, Integer>> seen = new HashMap<>();

    /** The words of one name in both languages; told apart only where there are as many in each. */
    void learn(List<String> ukrainian, List<String> russian) {
        if (ukrainian.size() != russian.size()) return;
        for (int i = 0; i < ukrainian.size(); i++)
            seen.computeIfAbsent(ukrainian.get(i), k -> new HashMap<>()).merge(russian.get(i), 1, Integer::sum);
    }

    /** What [word] is in Russian in at least a fifth of the names it stands in, the commonest first; none where it is not known. */
    List<String> of(String word) {
        Map<String, Integer> m = seen.get(word);
        if (m == null) return List.of();
        int all = m.values().stream().mapToInt(x -> x).sum();
        return m.entrySet().stream().filter(e -> e.getValue() * 5 >= all)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).toList();
    }

    /** All of a name's words at their commonest; null where one of them is not known. */
    String name(List<String> words) {
        List<String> out = new ArrayList<>();
        for (String w : words) {
            List<String> r = of(w);
            if (r.isEmpty()) return null;
            out.add(r.get(0));
        }
        return String.join(" ", out);
    }
}
