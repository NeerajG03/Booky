package app.booky;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.*;
import org.jsoup.*;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;

class Book {
  String title;
  final ArrayList<String> rows = new ArrayList<>();
  final ArrayList<Integer> headings = new ArrayList<>();
  final Pages pages = new Pages();
  private int remaining = 32000000;

  private Document read(ZipFile z, String path, boolean xml) throws IOException {
    ZipEntry e = z.getEntry(path);
    if (e == null) throw new IOException("Missing chapter");
    try (InputStream in = z.getInputStream(e)) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) != -1) {
        remaining -= n;
        if (remaining < 0 || out.size() + n > 8000000) throw new IOException("Book too large");
        out.write(buf, 0, n);
      }
      return Jsoup.parse(
          new ByteArrayInputStream(out.toByteArray()),
          null,
          "",
          xml ? Parser.xmlParser() : Parser.htmlParser());
    }
  }

  static String resolve(String path, String href) throws Exception {
    String rel = URLDecoder.decode(href.split("#", -1)[0].replace("+", "%2B"), "UTF-8");
    return new URI(null, null, "/" + path, null)
        .resolve(new URI(null, null, rel, null))
        .normalize()
        .getPath()
        .substring(1);
  }

  Book(File file) throws Exception {
    try (ZipFile z = new ZipFile(file)) {
      String path = read(z, "META-INF/container.xml", true).select("rootfile").attr("full-path");
      Document opf = read(z, path, true);
      title = opf.select("dc|title, title").text();
      if (title.isEmpty()) title = "Untitled book";
      Map<String, String> ids = new HashMap<>();
      String nav = "", ncx = "";
      for (Element item : opf.select("manifest item")) {
        ids.put(item.id(), item.attr("href"));
        if (Arrays.asList(item.attr("properties").split("\\s+")).contains("nav"))
          nav = item.attr("href");
        if (item.attr("media-type").equals("application/x-dtbncx+xml")) ncx = item.attr("href");
      }
      ncx = ids.getOrDefault(opf.select("spine").attr("toc"), ncx);
      Map<Integer, String> spineTitles = new TreeMap<>();
      for (Element ref : opf.select("spine itemref")) {
        if (ref.attr("linear").equals("no")) continue;
        String chapter = resolve(path, ids.get(ref.attr("idref")));
        Document doc = read(z, chapter, false);
        pages.anchors.put(chapter, rows.size());
        doc.select("script, style, [hidden]").remove();
        int start = rows.size();
        String blocks =
            "p,h1,h2,h3,h4,h5,h6,li,pre,blockquote,dt,dd,div,section,td,th,article,header,aside,figcaption";
        Set<Element> handled = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Element e : doc.body().getAllElements()) {
          if (handled.contains(e)) continue;
          pages.anchor(e, chapter, rows.size());
          if (!e.is(blocks)) continue;
          boolean table =
              e.normalName().equals("td")
                  && e.parent().normalName().equals("tr")
                  && e.parent().select("a[href]").size() == 1
                  && e.parent().select("p").isEmpty();
          if (!table && !e.children().select(blocks).isEmpty()) continue;
          int first = rows.size();
          Element block = table ? e.parent() : e;
          String text = block.text().trim();
          if (text.isEmpty()) continue;
          if (block.normalName().matches("h[1-6]")) headings.add(first);
          if (table) {
            for (Element cell : block.children()) add(cell.text());
            text = String.join(" ", rows.subList(first, rows.size()));
          } else add(text);
          pages.add(rows, first, chapter, block, text);
          handled.addAll(block.getAllElements());
        }
        if (start == rows.size()) {
          String text = doc.body().text();
          add(text);
          pages.add(rows, start, chapter, doc.body(), text);
        }
        // A cover or title page with no text must not point to the following chapter.
        if (start == rows.size()) pages.anchors.remove(chapter);
        else if (!doc.title().isEmpty() && !doc.title().equalsIgnoreCase(title))
          spineTitles.put(start, doc.title());
      }
      if (rows.isEmpty()) throw new IOException("No text");
      readContents(z, path, nav, false);
      readContents(z, path, ncx, true);
      if (pages.navigation.isEmpty()) {
        for (Pages.Paragraph p : pages.paragraphs)
          if (p.contents)
            for (Pages.Run link : p.runs) if (link.tag.equals("a")) entry(link.target, p.text);
      }
      if (pages.navigation.isEmpty() && headings.isEmpty()) {
        Set<String> seen = new HashSet<>();
        for (Map.Entry<Integer, String> title : spineTitles.entrySet())
          if (seen.add(title.getValue())) pages.navigation.put(title.getKey(), title.getValue());
      }
      if (!pages.navigation.isEmpty()) {
        if (pages.navigation.size() == 1)
          for (int row : headings) pages.navigation.putIfAbsent(row, rows.get(row));
        pages.addTitles();
      }
    }
  }

  private void entry(String target, String title) {
    Integer row = pages.anchors.get(target);
    if (row != null && row < rows.size() && !title.trim().isEmpty())
      pages.navigation.putIfAbsent(row, title.trim());
  }

  private void readContents(ZipFile z, String opf, String href, boolean legacy) {
    if (href.isEmpty()) return;
    try {
      String file = resolve(opf, href);
      Document directory = read(z, file, legacy);
      if (legacy) {
        for (Element point : directory.select("navMap navPoint")) {
          Element src = null, label = null;
          for (Element child : point.children()) {
            if (child.tagName().equalsIgnoreCase("content")) src = child;
            if (child.tagName().equalsIgnoreCase("navLabel")) label = child;
          }
          if (src != null && label != null)
            entry(Pages.resolve(file, src.attr("src")), label.text());
        }
      } else {
        Element toc = null;
        for (Element section : directory.select("nav")) {
          if (Arrays.asList(section.attr("epub:type").split("\\s+")).contains("toc")
              || section.attr("role").equals("doc-toc")
              || section.id().equals("toc")) {
            toc = section;
            break;
          }
        }
        if (toc == null && directory.select("nav").size() == 1) toc = directory.selectFirst("nav");
        if (toc != null)
          for (Element link : toc.select("a[href]"))
            entry(
                Pages.resolve(file, link.attr("href")),
                link.text().isEmpty() ? link.attr("aria-label") : link.text());
      }
    } catch (Exception ignored) {
      // A malformed optional directory must not prevent reading the spine.
    }
  }

  void add(String text) throws IOException {
    text = text.trim();
    for (int i = 0; i < text.length(); ) {
      if (rows.size() >= 100000) throw new IOException("Too many paragraphs");
      int end = Math.min(i + 340, text.length());
      if (end < text.length()) {
        int sentence = text.lastIndexOf(". ", end - 1);
        int space = text.lastIndexOf(' ', end);
        if (sentence > i + 100) end = sentence + 1;
        else if (space > i) end = space;
        else if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
      }
      String part = text.substring(i, end).trim();
      if (!part.isEmpty()) {
        rows.add(part);
      }
      i = end;
    }
  }
}
