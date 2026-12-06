package io.github.christian8799.lgamarket;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and formats durations like "30d", "12h", "1d12h" or "permanent" (= 0).
 */
public final class Durations {

  public static final long MAX_MILLIS = TimeUnit.DAYS.toMillis(3650);
  private static final Pattern FULL = Pattern.compile("(?:\\d{1,6}\\s*[wdhms]\\s*)+");
  private static final Pattern PART = Pattern.compile("(\\d{1,6})\\s*([wdhms])");

  private Durations() {
  }

  /** Returns the duration in milliseconds; 0 means permanent. Throws IllegalArgumentException if invalid. */
  public static long parse(final String input) {

    final String text = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
    if(text.equals("0") || text.equals("permanent") || text.equals("perm") || text.equals("never") || text.equals("lifetime")) {
      return 0L;
    }
    if(!FULL.matcher(text).matches()) {
      throw new IllegalArgumentException("Invalid duration '" + input + "' (examples: 30d, 12h, 1d12h, permanent)");
    }
    long total = 0;
    final Matcher matcher = PART.matcher(text);
    while(matcher.find()) {
      final long amount = Long.parseLong(matcher.group(1));
      total += switch(matcher.group(2).charAt(0)) {
        case 'w' -> TimeUnit.DAYS.toMillis(amount * 7);
        case 'd' -> TimeUnit.DAYS.toMillis(amount);
        case 'h' -> TimeUnit.HOURS.toMillis(amount);
        case 'm' -> TimeUnit.MINUTES.toMillis(amount);
        default -> TimeUnit.SECONDS.toMillis(amount);
      };
      if(total > MAX_MILLIS) {
        throw new IllegalArgumentException("Duration must not exceed 3650d");
      }
    }
    return total;
  }

  /** Formats a duration, e.g. "30d" or "1d 12h"; 0 or less is "permanent". */
  public static String format(final long millis) {

    if(millis <= 0) {
      return "permanent";
    }
    return formatRemaining(millis);
  }

  /** Formats a remaining time span, e.g. "2d 3h". Never returns "permanent". */
  public static String formatRemaining(final long millis) {

    long rest = Math.max(0, millis) / 1000;
    final long days = rest / 86_400;
    rest %= 86_400;
    final long hours = rest / 3_600;
    rest %= 3_600;
    final long minutes = rest / 60;
    final long seconds = rest % 60;
    final StringBuilder out = new StringBuilder();
    if(days > 0) {
      out.append(days).append("d ");
    }
    if(hours > 0) {
      out.append(hours).append("h ");
    }
    if(minutes > 0 && days == 0) {
      out.append(minutes).append("m ");
    }
    if(out.isEmpty()) {
      out.append(seconds).append("s ");
    }
    return out.toString().trim();
  }
}
