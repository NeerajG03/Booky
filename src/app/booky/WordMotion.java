package app.booky;

/**
 * Continuous travel through a word. Adjacent intervals share the same derivative in real time even
 * when the two words have very different lengths.
 */
final class WordMotion {
  static float phase(double elapsed, int previous, int duration, int next) {
    float x = (float) Math.max(0, Math.min(1, elapsed / duration));
    float start = 2f * duration / (duration + previous);
    float end = 2f * duration / (duration + next);
    return x * (start + x * (3 - 2 * start - end + x * (start + end - 2)));
  }

  static float previous(float phase) {
    return .5f * (1 - phase) * (1 - phase);
  }

  static float next(float phase) {
    return .5f * phase * phase;
  }

  static float center(float phase) {
    return .5f + phase * (1 - phase);
  }
}
