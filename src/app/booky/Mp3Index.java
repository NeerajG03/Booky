package app.booky;

import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;

/**
 * Xing carries just 100 seek points. A point can span minutes in a long VBR audiobook. Locate
 * actual Layer III frames on a worker and open the original audio at a frame boundary.
 */
final class Mp3Index {
  private static final int[] RATES = {44100, 48000, 32000};
  private static final int[] V1 = {
    0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0
  };
  private static final int[] V2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0};
  private static final HashMap<String, WeakReference<Mp3Index>> cache = new HashMap<>();
  final int rate, samples;
  private int[] offsets = new int[4096];
  private int count;

  private Mp3Index(int header) {
    int version = (header >>> 19) & 3;
    samples = version == 3 ? 1152 : 576;
    rate = RATES[(header >>> 10) & 3] >> (version == 3 ? 0 : version == 2 ? 1 : 2);
  }

  static synchronized Mp3Index read(String path) {
    WeakReference<Mp3Index> ref = cache.get(path);
    if (ref != null && ref.get() != null) return ref.get();
    try (FileInputStream in = new FileInputStream(path)) {
      FileChannel channel = in.getChannel();
      if (channel.size() < 256 || channel.size() > Integer.MAX_VALUE) return null;
      ByteBuffer b = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size());
      int p = 0;
      if ((b.getInt(0) >>> 8) == 0x494433) {
        for (int n = 6; n < 10; n++) p = (p << 7) | (b.get(n) & 127);
        p += 10;
      }
      if (p > b.limit() - 4) return null;
      int first = b.getInt(p);
      if ((first & 0xffe60000) != 0xffe20000 || (first >>> 19 & 3) == 1 || (first >>> 10 & 3) == 3)
        return null;
      Mp3Index index = new Mp3Index(first);
      int[] kbps = index.samples == 1152 ? V1 : V2;
      while (p <= b.limit() - 4) {
        int h = b.getInt(p);
        if (((h ^ first) & 0xfffe0c00) != 0) {
          // Recover from a damaged packet only when the next two headers agree.
          int q = p + 1;
          for (; q < p + 8192 && q < b.limit() - 4; q++) {
            int candidate = b.getInt(q);
            if (((candidate ^ first) & 0xfffe0c00) != 0) continue;
            int size =
                (index.samples * 125 * kbps[candidate >>> 12 & 15]) / index.rate
                    + (candidate >>> 9 & 1);
            if (size >= 24
                && q + size <= b.limit() - 4
                && ((b.getInt(q + size) ^ first) & 0xfffe0c00) == 0) break;
          }
          if (q >= p + 8192 || q >= b.limit() - 4) break;
          p = q;
          continue;
        }
        int bytes = (index.samples * 125 * kbps[h >>> 12 & 15]) / index.rate + (h >>> 9 & 1);
        if (bytes < 24 || bytes > b.limit() - p) break;
        int side =
            index.samples == 1152 ? ((h >>> 6 & 3) == 3 ? 17 : 32) : ((h >>> 6 & 3) == 3 ? 9 : 17);
        int signature = p + 4 + side;
        boolean tag =
            index.count == 0
                && signature + 4 <= p + bytes
                && (b.getInt(signature) == 0x58696e67 || b.getInt(signature) == 0x496e666f);
        if (!tag) {
          if (index.count == index.offsets.length)
            index.offsets = Arrays.copyOf(index.offsets, index.count * 2);
          index.offsets[index.count++] = p;
        }
        p += bytes;
      }
      if (index.count < 20 || b.limit() - p > 4096) return null;
      cache.put(path, new WeakReference<>(index));
      return index;
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  int frame(int ms) {
    return Math.max(0, Math.min(count - 12, (int) ((long) ms * rate / (samples * 1000L))));
  }

  int offset(int frame) {
    return offsets[frame];
  }

  int time(int frame) {
    return (int) Math.round(frame * 1000.0 * samples / rate);
  }

  int duration() {
    return time(count);
  }
}
