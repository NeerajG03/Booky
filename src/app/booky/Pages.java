package app.booky;

import java.net.URLDecoder;
import java.util.*;
import org.jsoup.nodes.*;

/** Display paragraphs stay whole even when audio is split into shorter passages. */
final class Pages {
  static class Run {
    final String tag, target;
    final int start, end;

    Run(String tag, String target, int start, int end) {
      this.tag = tag;
      this.target = target;
      this.start = start;
      this.end = end;
    }
  }

  static class Paragraph {
    final int first, level;
    final String text;
    final List<Run> runs = new ArrayList<>();
    boolean contents, suppliedTitle;

    Paragraph(int first, int level, String text) {
      this.first = first;
      this.level = level;
      this.text = text;
    }
  }

  final ArrayList<Paragraph> paragraphs = new ArrayList<>();
  final ArrayList<Integer> page = new ArrayList<>(), offset = new ArrayList<>();
  final Map<String, Integer> anchors = new HashMap<>();
  final TreeMap<Integer, String> navigation = new TreeMap<>();
  int start = -1;

  // The publisher's directory may name a chapter that opens directly with prose.
  // Insert only a display paragraph. Keep all passage numbers stable for saved audio and places.
  void addTitles() {
    if (navigation.isEmpty()) return;
    ArrayList<Paragraph> original = new ArrayList<>(paragraphs);
    paragraphs.clear();
    int oldIndex = 0;
    for (Paragraph p : original) {
      String name = navigation.get(p.first);
      if (name != null
          && p.level == 0
          && !p.text.equalsIgnoreCase(name)
          && !p.text.toLowerCase(Locale.ROOT).startsWith(name.toLowerCase(Locale.ROOT) + " ")) {
        Paragraph heading = new Paragraph(p.first, 2, name);
        heading.suppliedTitle = true;
        paragraphs.add(heading);
      }
      for (int i = p.first; i < page.size() && page.get(i) == oldIndex; i++)
        page.set(i, paragraphs.size());
      oldIndex++;
      paragraphs.add(p);
    }
  }

  int destination(int row) {
    int index = page.get(row);
    return index > 0
            && paragraphs.get(index - 1).suppliedTitle
            && paragraphs.get(index - 1).first == row
        ? index - 1
        : index;
  }

  void anchor(Element e, String path, int row) {
    String id = e.id().isEmpty() ? e.attr("name") : e.id();
    if (!id.isEmpty()) anchors.putIfAbsent(path + "#" + id, row);
  }

  static String resolve(String path, String href) {
    href = href.trim();
    if (href.isEmpty() || href.startsWith("//") || href.contains(":")) return "";
    try {
      int hash = href.indexOf('#');
      String file = hash == 0 ? path : Book.resolve(path, href);
      return hash < 0 || hash == href.length() - 1
          ? file
          : file + "#" + URLDecoder.decode(href.substring(hash + 1).replace("+", "%2B"), "UTF-8");
    } catch (Exception ignored) {
      return "";
    }
  }

  void add(List<String> rows, int first, String path, Element e, String text) {
    if (first == rows.size()) return;
    int level = e != null && e.normalName().matches("h[1-6]") ? e.normalName().charAt(1) - '0' : 0;
    Paragraph p = new Paragraph(first, level, text);
    int at = 0;
    for (int i = first; i < rows.size(); i++) {
      int from = text.indexOf(rows.get(i), at);
      if (from < 0) from = at;
      page.add(paragraphs.size());
      offset.add(from);
      at = from + rows.get(i).length();
    }
    paragraphs.add(p);
    if (e == null) return;
    if (start < 0 && level == 1) start = first;
    p.contents =
        e.normalName().equals("tr")
            || (e.select("a[href]").size() == 1 && e.select("a[href]").text().equals(text));
    Map<String, Integer> cursor = new HashMap<>();
    for (Element child : e.getAllElements()) {
      anchor(child, path, first);
      String tag = child.normalName();
      if (tag.equals("br")) {
        int pos = text.indexOf(child.parent().text(), 0);
        String prefix = "";
        for (Node n : child.parent().childNodes()) {
          if (n == child) break;
          prefix +=
              (n instanceof TextNode
                  ? ((TextNode) n).text()
                  : n instanceof Element ? ((Element) n).text() : "");
        }
        int split = pos + prefix.trim().replaceAll("\\s+", " ").length();
        if (pos >= 0 && split > 0 && split < text.length() && text.charAt(split) == ' ')
          p.runs.add(new Run("br", "", split, split + 1));
        continue;
      }
      if (!tag.matches("a|em|i|strong|b|sup|sub")) continue;
      String label = child.text();
      if (label.isEmpty()) continue;
      int from = text.indexOf(label, cursor.getOrDefault(tag, 0));
      if (from < 0) continue;
      int end = from + label.length();
      cursor.put(tag, end);
      String target = tag.equals("a") ? resolve(path, child.attr("href")) : "";
      if (tag.equals("a") && target.isEmpty()) continue;
      p.runs.add(new Run(tag, target, from, end));
    }
  }

  int passage(int paragraph, int at) {
    int row = paragraphs.get(paragraph).first;
    while (row + 1 < page.size() && page.get(row + 1) == paragraph && offset.get(row + 1) <= at)
      row++;
    return row;
  }
}
