package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The chat screen's times (ChatLog.listTime, dayLabel, clock, newDay): the list says "2 min" / "1 h" today, then
 * "Yesterday", a weekday, a date; a conversation marks each new day ("Today", "Yesterday", ...) and gives every line
 * its clock time. Days are calendar days on the phone's clock. And the list's last line says "You: " when it is yours.
 */
public class TheChatSaysWhenAsAPhonesChatDoes {

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    /** Wednesday 9 December 2026, at this hour and minute, UTC. */
    private static long dec(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(UTC);
        c.clear();
        c.set(2026, Calendar.DECEMBER, day, hour, minute, 0);
        return c.getTimeInMillis();
    }

    private static final long NOW = dec(9, 20, 30); // a Wednesday evening

    public static void testTodayHowLongAgo() {
        T.eq("now", ChatLog.listTime(NOW - 20_000, NOW, UTC, Locale.US), "under a minute");
        T.eq("2 min", ChatLog.listTime(NOW - 2 * 60_000, NOW, UTC, Locale.US), "minutes");
        T.eq("1 h", ChatLog.listTime(NOW - 75 * 60_000, NOW, UTC, Locale.US), "an hour and a bit");
        T.eq("20 h", ChatLog.listTime(dec(9, 0, 10), NOW, UTC, Locale.US), "early this morning is still today");
        T.eq("now", ChatLog.listTime(NOW + 60_000, NOW, UTC, Locale.US), "a clock a little ahead is not the future");
        T.eq("", ChatLog.listTime(0, NOW, UTC, Locale.US), "no time");
    }

    public static void testOlderDaysByTheCalendar() {
        T.eq("Yesterday", ChatLog.listTime(dec(8, 23, 50), NOW, UTC, Locale.US), "late last night");
        T.eq("Yesterday", ChatLog.listTime(dec(8, 0, 5), NOW, UTC, Locale.US), "early yesterday");
        T.eq("Mon", ChatLog.listTime(dec(7, 12, 0), NOW, UTC, Locale.US), "this past week: the weekday");
        T.eq("Thu", ChatLog.listTime(dec(3, 12, 0), NOW, UTC, Locale.US), "six days back");
        T.eq("Dec 2", ChatLog.listTime(dec(2, 12, 0), NOW, UTC, Locale.US), "a week back: the date");
        Calendar c = Calendar.getInstance(UTC);
        c.clear();
        c.set(2025, Calendar.NOVEMBER, 30, 12, 0, 0);
        T.eq("Nov 30, 2025", ChatLog.listTime(c.getTimeInMillis(), NOW, UTC, Locale.US), "another year says it");
    }

    public static void testADaysMarkAndALinesTime() {
        T.eq("Today", ChatLog.dayLabel(dec(9, 0, 1), NOW, UTC, Locale.US), "today");
        T.eq("Yesterday", ChatLog.dayLabel(dec(8, 20, 2), NOW, UTC, Locale.US), "yesterday");
        T.eq("Monday", ChatLog.dayLabel(dec(7, 9, 0), NOW, UTC, Locale.US), "this past week: the whole weekday");
        T.eq("Nov 25", ChatLog.dayLabel(dec(9, 9, 0) - 14L * 86_400_000L, NOW, UTC, Locale.US), "older: the date");
        T.eq("8:02 PM", ChatLog.clock(dec(8, 20, 2), false, UTC, Locale.US), "a 12-hour phone");
        T.eq("20:02", ChatLog.clock(dec(8, 20, 2), true, UTC, Locale.US), "a 24-hour phone");
        T.eq("Yesterday", ChatLog.dayLabel(dec(8, 22, 0), NOW, TimeZone.getTimeZone("GMT-05:00"), Locale.US),
                "the phone's own zone decides the day (5 pm there)");
    }

    public static void testANewDayStartsAtMidnight() {
        T.yes(ChatLog.newDay(0, dec(8, 20, 2), UTC), "the first line starts its day");
        T.no(ChatLog.newDay(dec(8, 20, 2), dec(8, 23, 59), UTC), "the same evening");
        T.yes(ChatLog.newDay(dec(8, 23, 59), dec(9, 0, 1), UTC), "two minutes later, past midnight");
        T.no(ChatLog.newDay(dec(8, 23, 59), dec(9, 0, 1), TimeZone.getTimeZone("GMT-05:00")), "not yet midnight in that zone");
    }

    public static void testYourLastLineSaysYou() {
        ChatLog.Talk t = new ChatLog.Talk();
        t.key = "p:michael";
        t.title = "michael";
        ChatLog.Line a = new ChatLog.Line();
        a.from = "michael";
        a.text = "GG last night. Rematch?";
        a.at = dec(9, 19, 58);
        a.wid = "a";
        ChatLog.add(t, a);
        ChatLog.Line b = new ChatLog.Line();
        b.text = "Rematch at 9?";
        b.at = dec(9, 20, 1);
        b.mine = true;
        b.wid = "b";
        ChatLog.add(t, b);
        List<ChatLog.Talk> all = new ArrayList<>();
        all.add(t);
        T.eq("You: Rematch at 9?", ChatLog.briefs(all).get(0).last, "yours");
        ChatLog.Line c = new ChatLog.Line();
        c.from = "michael";
        c.text = "Deal. See you at 9";
        c.at = dec(9, 20, 2);
        c.wid = "c";
        ChatLog.add(t, c);
        ChatLog.Brief br = ChatLog.briefs(all).get(0);
        T.eq("Deal. See you at 9", br.last, "theirs as it is");
        T.eq(1, br.unread, "theirs after yours is unread");
    }
}
