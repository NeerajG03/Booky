package app.booky;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;

/** Read only the package and cover, including older books already on the shelf. */
final class Jacket {
  String author = "";
  byte[] image;
  private int budget = 20000000;

  private byte[] read(ZipFile zip, String path) throws IOException {
    ZipEntry entry = zip.getEntry(path);
    if (entry == null || entry.getSize() > budget) return null;
    try (InputStream in = zip.getInputStream(entry)) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buf = new byte[16384];
      int n;
      while ((n = in.read(buf)) != -1) {
        if ((budget -= n) < 0) throw new IOException("Cover too large");
        bytes.write(buf, 0, n);
      }
      return bytes.toByteArray();
    }
  }

  private Document xml(byte[] bytes) throws IOException {
    if (bytes == null || bytes.length > 2000000)
      throw new IOException("Missing package or oversized cover page");
    return Jsoup.parse(new ByteArrayInputStream(bytes), null, "", Parser.xmlParser());
  }

  Jacket(File file) throws Exception {
    try (ZipFile z = new ZipFile(file)) {
      String path = xml(read(z, "META-INF/container.xml")).select("rootfile").attr("full-path");
      Document opf = xml(read(z, path));
      Element writer = opf.selectFirst("dc|creator, creator");
      if (writer != null) author = writer.text();
      String id = opf.select("meta[name=cover]").attr("content");
      String first = opf.select("spine itemref").attr("idref");
      Set<String> refs = new LinkedHashSet<>();
      Map<String, String> types = new HashMap<>();
      for (Element item : opf.select("manifest item")) {
        String href = item.attr("href");
        types.put(href, item.attr("media-type"));
        if (Arrays.asList(item.attr("properties").split("\\s+")).contains("cover-image")
            || (!id.isEmpty() && id.equals(item.id()))) refs.add(href);
      }
      for (Element ref : opf.select("guide reference[type=cover]")) refs.add(ref.attr("href"));
      for (Element item : opf.select("manifest item")) {
        String href = item.attr("href");
        if ((item.id() + " " + href).toLowerCase(Locale.ROOT).contains("cover")) refs.add(href);
      }
      for (Element item : opf.select("manifest item"))
        if (item.id().equals(first)) refs.add(item.attr("href"));
      for (String href : refs) {
        if (href.isEmpty() || budget <= 0) continue;
        try {
          String page = Book.resolve(path, href);
          byte[] data = read(z, page);
          if (data == null) continue;
          String type = types.getOrDefault(href, "");
          if ((type.startsWith("image/") && !type.contains("svg"))
              || page.toLowerCase(Locale.ROOT).matches(".*\\.(jpg|jpeg|png|gif|webp|avif)")) {
            image = data;
            return;
          }
          Document doc = xml(data);
          if (doc.text().length() > 350 && !href.toLowerCase(Locale.ROOT).contains("cover"))
            continue;
          for (Element img : doc.select("img, image, svg|image, object")) {
            for (String key : new String[] {"src", "xlink:href", "href", "data"}) {
              String src = img.attr(key);
              if (src.isEmpty() || src.contains(":")) continue;
              image = read(z, Book.resolve(page, src));
              if (image != null) return;
            }
          }
        } catch (IOException | IllegalArgumentException ignored) {
        }
      }
    }
  }
}
