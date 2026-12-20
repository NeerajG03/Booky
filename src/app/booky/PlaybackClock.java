package app.booky;

/** Reconcile media samples with the display clock. All timestamps use System.nanoTime. */
final class PlaybackClock {
  private double origin, velocity, last;
  private long sample, advanced;
  private int position;
  private float speed;

  void reset(int ms, float rate, long nanos) {
    position = ms;
    origin = last = ms;
    sample = advanced = nanos;
    velocity = speed = rate;
  }

  private double project(long nanos) {
    return origin
        + Math.max(0, Math.min(nanos, advanced + 130_000_000L) - sample) * 1e-6 * velocity;
  }

  void observe(int ms, float rate, long nanos) {
    if (sample == 0 || nanos - sample > 400_000_000L || Math.abs(ms - position) > 600) {
      reset(ms, rate, nanos);
      return;
    }
    double now = project(nanos);
    if (ms > position) advanced = nanos;
    // A repeated/quantized sample must not rewind or jump the next frame.
    double correction = Math.max(-.12, Math.min(.12, (ms - now) / 240.0));
    speed = rate;
    velocity = speed * (1 + correction);
    sample = nanos;
    origin = now;
    position = ms;
  }

  double frame(long nanos) {
    return last = Math.max(last, project(nanos));
  }
}
