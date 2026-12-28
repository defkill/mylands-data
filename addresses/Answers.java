import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Answers <folder> <questions.tsv>: how each question is read and what it finds, line by line, to be compared with
 * what was found before. The app's own search is checked against the same lines. «*» asks for what has no name in a box.
 */
final class Answers {
    public static void main(String[] a) throws IOException {
        Map<String, Find> files = new HashMap<>();
        StringBuilder o = new StringBuilder();
        for (String line : Files.readAllLines(Path.of(a[1]), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\t");
            if (!files.containsKey(c[0])) files.put(c[0], new Find(Path.of(a[0], c[0] + ".mla").toFile()));
            o.append("?\t").append(line).append('\n');
            if (c[2].equals("*")) {
                double[] b = Arrays.stream(c[1].split(",")).mapToDouble(Double::parseDouble).toArray();
                for (Find.Hit h : files.get(c[0]).nameless(b[0], b[1], b[2], b[3])) {
                    o.append(String.format(Locale.ROOT, "*\t%s\t%s\t%.5f\t%.5f%n", h.where(), h.note(), h.lat(), h.lon())).append(told(h));
                }
                continue;
            }
            for (Query q : Query.read(c[2])) o.append("~\t").append(q).append('\n');
            boolean near = !c[1].equals("-");
            String[] p = c[1].split(",");
            for (Find.Hit h : files.get(c[0]).find(c[2], near ? Double.parseDouble(p[0]) : Double.NaN, near ? Double.parseDouble(p[1]) : Double.NaN, 5)) {
                o.append(String.format(Locale.ROOT, "=\t%s\t%s\t%s\t%s\t%.5f\t%.5f\t%.1f\t%s\t%s%n", h.what(), h.where(), h.note(), h.old(), h.lat(), h.lon(), h.score(), h.less() ? "less" : "",
                        h.wikidata() == 0 ? "" : "Q" + h.wikidata()));
                o.append(told(h));
            }
        }
        System.out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        System.out.flush();
    }

    private static String told(Find.Hit h) {
        return h.told() == null ? "" : "+\t" + String.join("\t", h.told()).replace('\n', '|') + '\n';
    }
}
