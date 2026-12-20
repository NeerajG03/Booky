package app.booky;

import java.io.*;

public class Test {
  static void put(java.util.zip.ZipOutputStream z, String path, String data) throws IOException {
    z.putNextEntry(new java.util.zip.ZipEntry(path));
    z.write(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    z.closeEntry();
  }

  static void navigationTest(boolean legacy, boolean inline) throws Exception {
    File fixture = File.createTempFile("booky-navigation", ".epub");
    try {
      String opening = "The first chapter opens with a quotation.";
      try (java.util.zip.ZipOutputStream z =
          new java.util.zip.ZipOutputStream(new FileOutputStream(fixture))) {
        put(
            z,
            "META-INF/container.xml",
            "<container><rootfile full-path='OPS/book.opf'/></container>");
        String nav =
            legacy
                ? "<item id='ncx' media-type='application/x-dtbncx+xml' href='guide/index.ncx'/>"
                : "<item id='toc' properties='scripted nav' href='guide/nav.xhtml'/>";
        put(
            z,
            "OPS/book.opf",
            "<package><metadata><title>Test book</title></metadata><manifest>"
                + nav
                + "<item id='one' href='text/Part%201.xhtml'/><item id='tocpage'"
                + " href='index.xhtml'/></manifest><spine><itemref idref='tocpage'/><itemref"
                + " idref='one'/></spine></package>");
        String target = "text/Part%201.xhtml";
        String links =
            "<a href='"
                + target
                + "'>Chapter 1</a></div><div><a href='"
                + target
                + "#part%2B2'>Chapter 2</a>";
        put(
            z,
            "OPS/index.xhtml",
            "<html><body><h1>Contents</h1>"
                + (inline ? "<div>" + links + "</div>" : "")
                + "</body></html>");
        put(
            z,
            "OPS/text/Part 1.xhtml",
            "<html><body><p>"
                + opening
                + "</p><p>"
                + "Body text. ".repeat(96)
                + "Testing <i>silver-wing</i> and <em>starlight</em> together."
                + "</p><section id='part+2'><h2>Chapter 2</h2><p>Second"
                + " chapter.</p></section></body></html>");
        if (!inline) {
          put(
              z,
              "OPS/guide/nav.xhtml",
              "<html><body><nav epub:type='landmarks'><a href='../"
                  + target
                  + "'>Start</a></nav><nav epub:type='toc'><div>"
                  + links.replace("href='text", "href='../text")
                  + "</div></nav></body></html>");
          put(
              z,
              "OPS/guide/index.ncx",
              "<ncx><navMap><navPoint><navLabel><text>Chapter 1</text></navLabel><content src='../"
                  + target
                  + "'/><navPoint><navLabel><text>Chapter 2</text></navLabel><content src='../"
                  + target
                  + "#part%2B2'/></navPoint></navPoint></navMap></ncx>");
        }
      }
      Book b = new Book(fixture);
      Pages p = b.pages;
      int one = b.rows.indexOf(opening), two = b.rows.lastIndexOf("Chapter 2");
      for (String term : new String[] {"silver-wing", "starlight"}) {
        int found = 0;
        for (int i = 0; i < b.rows.size(); i++) {
          int offset = b.rows.get(i).indexOf(term);
          if (offset < 0) continue;
          int page = p.page.get(i), start = p.offset.get(i) + offset;
          Pages.Paragraph paragraph = p.paragraphs.get(page);
          assert p.offset.get(i) > 0;
          assert p.passage(page, start) == i;
          assert paragraph.text.startsWith(term, start);
          for (Pages.Run span : paragraph.runs)
            if ((span.tag.equals("i") || span.tag.equals("em"))
                && span.start == start
                && span.end == start + term.length()) found++;
        }
        assert found == 1;
      }
      assert p.navigation.size() == 2;
      assert "Chapter 1".equals(p.navigation.get(one));
      assert "Chapter 2".equals(p.navigation.get(two));
      assert p.paragraphs.get(p.destination(one)).suppliedTitle;
      assert p.page.get(one) == p.destination(one) + 1;
      assert p.page.get(two) == p.destination(two);
      for (int i = 0; i < b.rows.size(); i++) assert p.passage(p.page.get(i), p.offset.get(i)) == i;
    } finally {
      fixture.delete();
    }
  }

  static void handoff() {
    int edges=0;
    for(int d:new int[]{55,95,245,760}) for(int e:new int[]{50,178,920}) {
      float h=.12f;
      float a=WordMotion.phase(d-h,134,d,e);
      float b=WordMotion.phase(h,d,e,265);
      // The same two boxes must meet and continue moving at equal speed.
      float before=WordMotion.next(a),after=WordMotion.center(b);
      assert before<.5f && after>.5f;
      // Three-point one-sided derivatives remove the acceleration term on short words.
      double incoming=1.5-4*before+WordMotion.next(WordMotion.phase(d-2*h,134,d,e));
      double outgoing=4*after-1.5-WordMotion.center(WordMotion.phase(2*h,d,e,265));
      assert Math.abs(incoming/outgoing-1)<.01 : d+" -> "+e+" ratio="+incoming/outgoing;
      for(int i=0;i<=d;i++){
        float t=WordMotion.phase(i,134,d,e);
        assert Math.abs(WordMotion.center(t)+WordMotion.next(t)+WordMotion.previous(t)-1)<.00001;
      }
      edges++;
    }
    PlaybackClock clock=new PlaybackClock();
    for(float speed:new float[]{.8f,1,1.5f,2}) {
      clock.reset(500,speed,1);double last=500;
      for(int frame=1;frame<=1200;frame++) {
        long now=1+frame*1000000000L/120;
        if(frame%5==0)clock.observe(500+(int)(frame*speed*1000/120/20)*20,speed,now);
        double pos=clock.frame(now);
        assert pos>last && pos-last<speed*9.6;
        last=pos;
      }
      assert Math.abs(last-500-speed*10000)<22;
      assert clock.frame(12000000000L)==clock.frame(13000000000L);
    }
    System.out.println(edges+" handoffs, 4800 frames and clock stalls passed");
  }

  public static void main(String[] args) throws Exception {
    handoff();
    java.util.Set<Integer> seen = new java.util.HashSet<>();
    for (int group = 0; group < 4; group++) {
      int[] choices = VoiceCatalog.choices(group);
      assert choices.length == (group < 2 ? 4 : 2);
      for (int id : choices) {
        assert !VoiceCatalog.style(id).isEmpty();
        assert seen.add(id) && VoiceCatalog.group(id) == group;
        if (id == VoiceCatalog.GOOGLE) {
          assert group == 2;
        } else {
          int speaker = VoiceCatalog.SPEAKERS[id];
          // Kokoro v1 speaker ranges: US female, US male, UK female, UK male.
          assert (speaker < 11 ? 0 : speaker < 20 ? 1 : speaker < 24 ? 2 : 3) == group;
          assert VoiceCatalog.NAMES[id].endsWith(group < 2 ? "US" : "UK");
        }
      }
    }
    navigationTest(false, false);
    navigationTest(true, false);
    navigationTest(false, true);
    Book b = new Book(new File(args[0]));
    System.out.println(b.title + " " + b.rows.size() + " passages, headings " + b.headings.size());
    assert b.title.contains("Alice") && b.rows.size() > 800;
    assert Book.resolve("a/b/t.opf", "../text/a%20b.xhtml#top").equals("a/text/a b.xhtml");
    int n = 0;
    for (String s : b.rows) {
      assert s.length() <= 340;
      if (s.startsWith("Alice was beginning")) break;
      n++;
    }
    assert b.pages.page.size() == b.rows.size();
    assert b.pages.paragraphs.size() < b.rows.size();
    for (int i = 0; i < b.rows.size(); i++) {
      int page = b.pages.page.get(i);
      assert b.pages.paragraphs.get(page).text.startsWith(b.rows.get(i), b.pages.offset.get(i));
      assert b.pages.passage(page, b.pages.offset.get(i)) == i;
    }
    int links = 0;
    for (Pages.Paragraph p : b.pages.paragraphs)
      for (Pages.Run link : p.runs)
        if (link.tag.equals("a") && p.contents) {
          Integer dest = b.pages.anchors.get(link.target);
          assert dest != null && b.headings.contains(dest);
          links++;
        }
    assert links == 12;
    Jacket jacket = new Jacket(new File(args[0]));
    assert jacket.image.length > 5000 && jacket.author.equals("Lewis Carroll");
    String third = b.rows.get(n + 2);
    int end = third.indexOf("late!”") + 6;
    assert end > 6;
    String excerpt = b.rows.get(n) + "\n" + b.rows.get(n + 1) + "\n" + third.substring(0, end);
    assert java.nio.file.Files.readString(java.nio.file.Path.of("assets/alice.txt")).trim().equals(excerpt);
  }
}
