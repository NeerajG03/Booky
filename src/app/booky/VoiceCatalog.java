package app.booky;

/** Keep IDs stable. They identify both the saved narrator and prepared audio. */
final class VoiceCatalog {
  static final int GOOGLE = -2;
  static final String[] NAMES = {
    "Heart · US", "Emma · UK", "Michael · US", "George · UK", "Bella · US", "Liam · US",
    "Daniel · UK", "Nicole · US", "Sarah · US", "Adam · US", "Eric · US",
    "Alice · UK", "Isabella · UK", "Fable · UK", "Lewis · UK"
  };
  static final int[] SPEAKERS = {3, 21, 16, 26, 2, 15, 24, 6, 9, 11, 13, 20, 22, 25, 27};
  private static final int[][] GROUPS = {
    {0, 4, 7, 8}, {2, 5, 9, 10}, {1, GOOGLE}, {3, 6}
  };

  // Relative pitch, pitch variation and pace in the Alice preview at normal speed.
  private static final String[] STYLE = {
    "Bright, flowing", "Brisk, even", "Low, measured", "Relaxed, varied",
    "Higher, steady", "Lively, varied", "Lower, even", "Low, unhurried",
    "Quick, expressive", "Low, brisk", "Higher, quick"
  };

  static String style(int id) {
    return id == GOOGLE ? "Medium-low pitch" : STYLE[id];
  }

  static int group(int voice) {
    for (int i = 0; i < GROUPS.length; i++)
      for (int id : GROUPS[i]) if (id == voice) return i;
    return -1;
  }

  static int[] choices(int group) {
    return GROUPS[group].clone();
  }
}
