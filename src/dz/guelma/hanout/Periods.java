package dz.guelma.hanout;

import java.util.Calendar;

/** Pure calendar period math for statistics. Periods: 0 today,
 *  1 rolling last 7 days incl. today, 2 this month, 3 this year.
 *  All ranges half-open [from, to) in the device timezone. */
public final class Periods {
    private Periods() {}

    public static final int DAY = 0, WEEK = 1, MONTH = 2, YEAR = 3;

    private static Calendar startOfDay(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    /** [from, to) of the current period containing {@code now}. */
    public static long[] range(int period, long now) {
        Calendar d = startOfDay(now);
        if (period == DAY) {
            long from = d.getTimeInMillis();
            d.add(Calendar.DAY_OF_MONTH, 1);
            return new long[]{from, d.getTimeInMillis()};
        }
        if (period == WEEK) {
            d.add(Calendar.DAY_OF_MONTH, -6);
            long from = d.getTimeInMillis();
            d.add(Calendar.DAY_OF_MONTH, 7);
            return new long[]{from, d.getTimeInMillis()};
        }
        if (period == MONTH) {
            d.set(Calendar.DAY_OF_MONTH, 1);
            long from = d.getTimeInMillis();
            d.add(Calendar.MONTH, 1);
            return new long[]{from, d.getTimeInMillis()};
        }
        d.set(Calendar.DAY_OF_YEAR, 1);
        long from = d.getTimeInMillis();
        d.add(Calendar.YEAR, 1);
        return new long[]{from, d.getTimeInMillis()};
    }

    /** End of the elapsed part of the current period: min(to, now),
     *  never before from. Future-dated sales stay out of comparisons. */
    public static long elapsedEnd(long from, long to, long now) {
        return Math.max(from, Math.min(to, now));
    }

    /** Like-for-like previous window: the previous calendar period
     *  (yesterday / previous 7 days / previous month / previous year,
     *  calendar-aligned, not span-shifted) truncated to the same
     *  elapsed duration as the current period so far, and capped at
     *  the current period start (a 31-day month vs February compares
     *  against the whole of February, never into March). */
    public static long[] previousLikeForLike(int period, long from, long to, long now) {
        Calendar prev = startOfDay(from);
        if (period == DAY) prev.add(Calendar.DAY_OF_MONTH, -1);
        else if (period == WEEK) prev.add(Calendar.DAY_OF_MONTH, -7);
        else if (period == MONTH) prev.add(Calendar.MONTH, -1);
        else prev.add(Calendar.YEAR, -1);
        long prevFrom = prev.getTimeInMillis();
        long elapsed = elapsedEnd(from, to, now) - from;
        long prevTo = Math.min(prevFrom + elapsed, from);
        return new long[]{prevFrom, Math.max(prevFrom, prevTo)};
    }
}
