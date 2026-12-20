package app.booky;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.CRC32;

/** Sparse timestamps, in original recording time and UTF-16 EPUB row coordinates. */
public final class Alignment {
  public interface Progress { boolean update(Map partial, int percent); }

  public static final class Word {
    public final int row, start, end, startMs, endMs;
    public final boolean estimated;
    Word(int row, int start, int end, int startMs, int endMs) {
      this(row,start,end,startMs,endMs,false);
    }
    Word(int row, int start, int end, int startMs, int endMs,boolean estimated) {
      this.estimated=estimated;
      this.row=row; this.start=start; this.end=end; this.startMs=startMs; this.endMs=endMs;
    }
  }

  public static final class Map {
    public final List<Word> words;
    public final int durationMs, percent;
    public final boolean complete;
    final int through;
    Map(List<Word> words, int duration, int through, boolean complete) {
      ArrayList<Word> chronological=new ArrayList<>(words);
      // Migrated checkpoints may contain out-of-order windows. Both clock and
      // neighboring-word lookup require chronological order, even after a cold load.
      for(int i=1;i<chronological.size();i++) {
        if(chronological.get(i).startMs<chronological.get(i-1).startMs) {
          chronological.sort(Comparator.comparingInt(w->w.startMs));
          break;
        }
      }
      this.words=Collections.unmodifiableList(chronological);
      durationMs=duration; this.through=through; this.complete=complete;
      percent=complete ? 100 : (int)Math.min(99,100L*through/Math.max(1,duration));
    }
    public Word at(int ms) {
      int lo=0, hi=words.size();
      while(lo<hi) {
        int m=(lo+hi)>>>1;
        if(words.get(m).startMs<=ms) lo=m+1; else hi=m;
      }
      if(lo==0)return null;
      Word w=words.get(lo-1);
      return ms<w.endMs ? w : null;
    }
    // Recordings can revisit earlier passages. Keep playback chronological and
    // build a separate index only on the first text seek into a snapshot.
    private volatile List<Word> inTextOrder;
    private List<Word> seekIndex() {
      List<Word> index=inTextOrder;
      if(index!=null)return index;
      index=words;
      for(int i=1;i<words.size();i++) {
        Word a=words.get(i-1),b=words.get(i);
        if(a.row>b.row || a.row==b.row && a.end>b.end) {
          index=new ArrayList<>(words);
          index.sort(Comparator.comparingInt((Word w)->w.row).thenComparingInt(w->w.end));
          break;
        }
      }
      inTextOrder=index;
      return index;
    }
    public int seek(int row,int offset) {
      List<Word> words=seekIndex();
      int lo=0, hi=words.size();
      while(lo<hi) {
        int m=(lo+hi)>>>1;
        Word w=words.get(m);
        if(w.row<row || w.row==row && w.end<=offset)lo=m+1; else hi=m;
      }
      Word next=lo<words.size() ? words.get(lo) : null;
      Word prev=lo>0 ? words.get(lo-1) : null;
      if(next!=null && next.row==row && (prev==null || prev.row!=row ||
          next.start-offset<=offset-prev.end))return next.startMs;
      return prev!=null && prev.row==row ? prev.startMs : -1;
    }
  }

  private static final int LEGACY=0x424B4104, PREVIOUS=0x424B4105, VERSION=0x424B4106;
  private static MessageDigest sha() {
    try { return MessageDigest.getInstance("SHA-256"); }
    catch(Exception impossible) { throw new AssertionError(impossible); }
  }
  static File file(Context c,String id) {
    StringBuilder key=new StringBuilder("alignment-");
    for(byte b:sha().digest(id.getBytes(StandardCharsets.UTF_8)))
      key.append(Integer.toHexString((b&255)|256).substring(1));
    return new File(c.getNoBackupFilesDir(), key.toString());
  }
  static byte[] fingerprint(List<String> rows) {
    MessageDigest hash=sha();
    for(String row:rows) {
      hash.update(row.getBytes(StandardCharsets.UTF_8));
      hash.update((byte)0);
    }
    return hash.digest();
  }
  static File previous(File legacy){ return new File(legacy.getPath()+".v5"); }
  static File current(File legacy){ return new File(legacy.getPath()+".v6"); }
  public static void clear(Context c,String id) {
    File legacy=file(c,id);
    current(legacy).delete();
    previous(legacy).delete();
    legacy.delete();
  }

  // Earlier versions did not store unmatched subwords. Retain its verified anchors beyond the new
  // checkpoint until replacement recognition has reached that passage.
  static Map overlay(Map fresh,Map old) {
    if(fresh.complete || old.words.isEmpty() || fresh.through>=old.through)return fresh;
    Word last=fresh.words.isEmpty()?null:fresh.words.get(fresh.words.size()-1);
    ArrayList<Word> combined=new ArrayList<>(fresh.words);
    for(Word w:old.words) {
      if(w.startMs<fresh.through)continue;
      if(last!=null && (w.startMs<last.endMs || w.row<last.row ||
          w.row==last.row && w.start<last.end))continue;
      combined.add(w);
    }
    return new Map(combined,fresh.durationMs==0?old.durationMs:fresh.durationMs,fresh.through,false);
  }

  static Map fallback(File legacy,byte[] hash) {
    Map old=read(previous(legacy),hash,false);
    if(old.complete || !legacy.isFile())return old;
    Map earliest=read(legacy,hash,false);
    if(earliest.through<=old.through)return old;
    Map union=overlay(old,earliest);
    return new Map(union.words,union.durationMs,earliest.through,false);
  }

  static Map loadFiles(File legacy,byte[] hash) {
    Map fresh=read(current(legacy),hash,false);
    return fresh.complete?fresh:overlay(fresh,fallback(legacy,hash));
  }
  public static Map load(Context c,String id,List<String> rows) {
    File f=file(c,id);
    return f.isFile() || previous(f).isFile() || current(f).isFile()?loadFiles(f,fingerprint(rows)):empty();
  }
  static Map empty(){ return new Map(Collections.emptyList(),0,0,false); }

  // A length-delimited checkpoint per window. A killed process loses at most its last window.
  static Map read(File f,byte[] hash,boolean repair) {
    if(!f.isFile())return empty();
    ArrayList<Word> all=new ArrayList<>();
    int through=0,duration=0;
    boolean done=false;
    try(RandomAccessFile raf=new RandomAccessFile(f,repair?"rw":"r")) {
      int version=raf.readInt();
      if(version!=VERSION && version!=PREVIOUS && version!=LEGACY)return empty();
      byte[] saved=new byte[32]; raf.readFully(saved);
      if(!Arrays.equals(saved,hash))return empty();
      duration=raf.readInt();
      long valid=raf.getFilePointer(), size=raf.length();
      while(!done && valid+8<=size) {
        int n=raf.readInt(),checksum=raf.readInt();
        if(n<5 || (n-5)%20!=0 || n>1024*1024 || valid+8+n>size)break;
        byte[] bytes=new byte[n]; raf.readFully(bytes);
        CRC32 crc=new CRC32(); crc.update(bytes);
        if((int)crc.getValue()!=checksum)break;
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));
        through=in.readInt(); done=in.readBoolean();
        while(in.available()>0) {
          int row=in.readInt(),begin=in.readInt();
          boolean estimated=version!=LEGACY && begin<0;
          all.add(new Word(row,estimated?~begin:begin,in.readInt(),in.readInt(),in.readInt(),estimated));
        }
        valid=raf.getFilePointer();
      }
      if(repair && valid!=size)raf.setLength(valid);
    } catch(IOException e) { return empty(); }
    return new Map(all,duration,through,done);
  }

  static void append(File f,byte[] hash,int duration,int from,int through,boolean done,List<Word> words)
      throws IOException {
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
    DataOutputStream data=new DataOutputStream(bytes);
    data.writeInt(through); data.writeBoolean(done);
    for(Word w:words) {
      data.writeInt(w.row); data.writeInt(w.estimated?~w.start:w.start); data.writeInt(w.end);
      data.writeInt(w.startMs); data.writeInt(w.endMs);
    }
    byte[] payload=bytes.toByteArray();
    CRC32 crc=new CRC32(); crc.update(payload);
    try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f,from>0)))) {
      if(from==0) { out.writeInt(VERSION); out.write(hash); out.writeInt(duration); }
      out.writeInt(payload.length); out.writeInt((int)crc.getValue()); out.write(payload);
    }
  }

  public static Map run(Context c,String id,Uri audio,List<String> rows,Progress progress) throws Exception {
    File legacy=file(c,id),f=current(legacy);
    byte[] hash=fingerprint(rows);
    Map saved=read(f,hash,true);
    if(saved.complete)return saved;
    Map old=fallback(legacy,hash);
    try(SpeechDecoder decoder=new SpeechDecoder()) {
      decoder.open(c,audio,saved.through);
      int duration=decoder.duration;
      // Extractor estimates and exact MP3 frame durations can differ by encoder padding.
      if(saved.through>0 && Math.abs((long)duration-saved.durationMs)>250)
        throw new IOException("Recording changed. Pair again.");
      Transcript index=new Transcript(rows);
      ArrayList<Word> words=new ArrayList<>(saved.words);
      int start=saved.through;
      while(!Thread.currentThread().isInterrupted()) {
        SpeechDecoder.Window window=decoder.next(start);
        List<Word> delta=index.match(window.tokens,window.times,window.rms,window.base,start,window.end,words);
        append(f,hash,duration,start,window.end,window.done,delta);
        words.addAll(delta);
        saved=overlay(new Map(words,duration,window.end,window.done),old);
        if(progress!=null && !progress.update(saved,saved.percent))break;
        if(window.done)break;
        start=window.end;
      }
      if(saved.complete) { previous(legacy).delete(); legacy.delete(); }
      return saved;
    }
  }
}
