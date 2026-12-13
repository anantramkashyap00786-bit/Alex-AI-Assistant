package com.alexai;

import java.text.Normalizer;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PhoneControlParser {

    private static final Pattern TIME_PATTERN = Pattern.compile(
        "(?:(\\b(?:at|for|around|ko)\\s+)?"
            + "(?:(subah|morning|raat|night|shaam|evening|afternoon)\\s+)?)"
            + "(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?(?:\\s*(baje))?\\b"
    );
    private static final Pattern VOLUME_PERCENT_PATTERN = Pattern.compile(
        "\\b(?:media\\s+)?(?:volume|awaz)\\s*(?:to|at|ko)?\\s*"
            + "(\\d{1,3})\\s*(?:(?:%|percent|percentage|per\\s+cent|pratishat))?"
            + "(?=\\s|$)"
    );
    private static final Pattern NUMERIC_DATE_PATTERN = Pattern.compile(
        "\\b(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{4}))?\\b"
    );
    private static final Pattern DAY_MONTH_PATTERN = Pattern.compile(
        "\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+"
            + "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|"
            + "jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|"
            + "oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
            + "(?:\\s+(\\d{4}))?\\b"
    );
    private static final Pattern MONTH_DAY_PATTERN = Pattern.compile(
        "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|"
            + "jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|"
            + "oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+"
            + "(\\d{1,2})(?:st|nd|rd|th)?(?:\\s+(\\d{4}))?\\b"
    );
    private static final Map<String, String> APP_ALIASES;

    static {
        Map<String, String> aliases = new HashMap<>();
        addAliases(aliases, "whatsapp",
            "what's app", "whats app", "watsapp", "whatsap");
        addAliases(aliases, "instagram",
            "insta", "insta gram", "instagran", "instaram", "ig");
        addAliases(aliases, "youtube", "you tube", "u tube", "youtub");
        addAliases(aliases, "google maps",
            "maps", "google map", "g maps", "gmap");
        addAliases(aliases, "play store",
            "playstore", "google play", "google play store");
        addAliases(aliases, "facebook", "fb");
        addAliases(aliases, "gmail", "g mail");
        addAliases(aliases, "chrome", "google chrome", "chrome browser");
        APP_ALIASES = Collections.unmodifiableMap(aliases);
    }

    private PhoneControlParser() {}

    static IdentityQuestion classifyIdentityQuestion(String command) {
        if (command == null || command.trim().isEmpty()) {
            return IdentityQuestion.NONE;
        }
        String normalized = command.toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}]+", " ")
            .trim()
            .replaceAll("\\s+", " ");
        if (containsAny(normalized,
                "who is your owner", "who s your owner", "who owns you",
                "your owner", "owner name", "owner kon", "owner kaun",
                "tumhara owner", "aapka owner", "tera malik",
                "tumhara malik", "aapka malik", "मालिक कौन",
                "तुम्हारा मालिक", "आपका मालिक", "तुम्हारा ओनर",
                "आपका ओनर")) {
            return IdentityQuestion.OWNER;
        }
        if (containsAny(normalized,
                "who made you", "who created you", "who built you",
                "who developed you", "who is your creator",
                "who s your creator", "kisne banaya", "tumhe kisne banaya",
                "tumko kisne banaya", "aapko kisne banaya",
                "kisne create kiya", "तुम्हें किसने बनाया",
                "आपको किसने बनाया", "किसने बनाया")) {
            return IdentityQuestion.CREATED_BY;
        }
        return IdentityQuestion.NONE;
    }

    enum IdentityQuestion {
        NONE,
        CREATED_BY,
        OWNER
    }

    static TimeResult parseTime(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}:]+", " ")
            .trim()
            .replaceAll("\\s+", " ");
        Matcher matcher = TIME_PATTERN.matcher(normalized);
        while (matcher.find()) {
            String prefix = matcher.group(1);
            String dayPart = matcher.group(2);
            int hour = Integer.parseInt(matcher.group(3));
            int minute = matcher.group(4) == null
                ? 0
                : Integer.parseInt(matcher.group(4));
            String meridiem = matcher.group(5);
            boolean hasBaje = matcher.group(6) != null;
            boolean hasContext = prefix != null || dayPart != null
                || meridiem != null || matcher.group(4) != null || hasBaje;
            if (!hasContext) {
                continue;
            }
            if (minute > 59 || hour > 23) {
                return new TimeResult(
                    false, true, false, 0, 0, matcher.group()
                );
            }

            boolean morning = "subah".equals(dayPart)
                || "morning".equals(dayPart);
            boolean evening = "raat".equals(dayPart)
                || "night".equals(dayPart)
                || "shaam".equals(dayPart)
                || "evening".equals(dayPart)
                || "afternoon".equals(dayPart);
            boolean explicitAm = "am".equals(meridiem);
            boolean explicitPm = "pm".equals(meridiem);
            if ((morning && explicitPm) || (evening && explicitAm)) {
                return new TimeResult(
                    false, true, false, 0, 0, matcher.group()
                );
            }

            boolean usePm = explicitPm || (!explicitAm && evening);
            if (meridiem != null || dayPart != null) {
                if (hour < 1 || hour > 12) {
                    if (hour <= 23 && meridiem == null && dayPart == null) {
                        return new TimeResult(
                            true, false, false, hour, minute, matcher.group()
                        );
                    }
                    return new TimeResult(
                        false, true, false, 0, 0, matcher.group()
                    );
                }
                if (hour == 12) {
                    hour = usePm ? 12 : 0;
                } else if (usePm) {
                    hour += 12;
                }
            }
            boolean ambiguous = meridiem == null && dayPart == null
                && hour >= 1 && hour <= 12;
            return new TimeResult(
                true,
                false,
                ambiguous,
                hour,
                minute,
                matcher.group()
            );
        }
        return null;
    }

    static Calendar parseDate(String text, Calendar now) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}/-]+", " ")
            .trim()
            .replaceAll("\\s+", " ");
        Calendar result = (Calendar) now.clone();
        result.set(Calendar.HOUR_OF_DAY, 0);
        result.set(Calendar.MINUTE, 0);
        result.set(Calendar.SECOND, 0);
        result.set(Calendar.MILLISECOND, 0);

        Matcher numericDate = NUMERIC_DATE_PATTERN.matcher(normalized);
        if (numericDate.find()) {
            int year = numericDate.group(3) == null
                ? result.get(Calendar.YEAR)
                : Integer.parseInt(numericDate.group(3));
            Calendar explicit = buildDate(
                result,
                year,
                Integer.parseInt(numericDate.group(2)) - 1,
                Integer.parseInt(numericDate.group(1))
            );
            return moveImplicitDateToNextYear(explicit, numericDate.group(3), result);
        }

        Matcher dayMonth = DAY_MONTH_PATTERN.matcher(normalized);
        if (dayMonth.find()) {
            Calendar explicit = buildDate(
                result,
                dayMonth.group(3) == null
                    ? result.get(Calendar.YEAR)
                    : Integer.parseInt(dayMonth.group(3)),
                monthIndex(dayMonth.group(2)),
                Integer.parseInt(dayMonth.group(1))
            );
            return moveImplicitDateToNextYear(explicit, dayMonth.group(3), result);
        }

        Matcher monthDay = MONTH_DAY_PATTERN.matcher(normalized);
        if (monthDay.find()) {
            Calendar explicit = buildDate(
                result,
                monthDay.group(3) == null
                    ? result.get(Calendar.YEAR)
                    : Integer.parseInt(monthDay.group(3)),
                monthIndex(monthDay.group(1)),
                Integer.parseInt(monthDay.group(2))
            );
            return moveImplicitDateToNextYear(explicit, monthDay.group(3), result);
        }

        if (containsWord(normalized, "tomorrow", "kal")) {
            result.add(Calendar.DAY_OF_YEAR, 1);
            return result;
        }
        if (containsWord(normalized, "today", "aaj")) {
            return result;
        }

        String[][] aliases = {
            {"sunday", "ravivar", "raviwar"},
            {"monday", "somvar", "somvaar"},
            {"tuesday", "mangalvar", "mangalvaar"},
            {"wednesday", "budhvar", "budhvaar"},
            {"thursday", "guruvar", "guruvaar"},
            {"friday", "shukravar", "shukravaar"},
            {"saturday", "shanivar", "shanivaar"}
        };
        for (int day = 0; day < aliases.length; day++) {
            if (!containsWord(normalized, aliases[day])) {
                continue;
            }
            int requestedDay = day + Calendar.SUNDAY;
            int daysToAdd = (requestedDay - result.get(Calendar.DAY_OF_WEEK) + 7) % 7;
            if (daysToAdd == 0 || containsWord(normalized, "next")) {
                daysToAdd += 7;
            }
            result.add(Calendar.DAY_OF_YEAR, daysToAdd);
            return result;
        }
        return null;
    }

    private static Calendar buildDate(
            Calendar base, int year, int month, int day) {
        Calendar result = (Calendar) base.clone();
        result.setLenient(false);
        result.set(Calendar.YEAR, year);
        result.set(Calendar.MONTH, month);
        result.set(Calendar.DAY_OF_MONTH, day);
        try {
            result.getTimeInMillis();
            return result;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Calendar moveImplicitDateToNextYear(
            Calendar date, String explicitYear, Calendar today) {
        if (date == null || explicitYear != null
                || !date.before(today)) {
            return date;
        }
        date.add(Calendar.YEAR, 1);
        return date;
    }

    private static int monthIndex(String value) {
        String month = value.substring(0, Math.min(3, value.length()));
        String[] months = {
            "jan", "feb", "mar", "apr", "may", "jun",
            "jul", "aug", "sep", "oct", "nov", "dec"
        };
        for (int i = 0; i < months.length; i++) {
            if (months[i].equals(month)) {
                return i;
            }
        }
        return -1;
    }

    static int parseVolumePercentage(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}%]+", " ")
            .trim()
            .replaceAll("\\s+", " ");
        Matcher matcher = VOLUME_PERCENT_PATTERN.matcher(normalized);
        if (!matcher.find()) {
            return -1;
        }
        int percentage = Integer.parseInt(matcher.group(1));
        return percentage <= 100 ? percentage : -1;
    }

    static CommandKind classifyCommand(String command) {
        String normalized = normalizeName(command)
            .replaceFirst("^(?:hey|hello|hi) alex\\s+", "")
            .replaceFirst("^alex\\s+", "");
        if (containsAny(normalized, "stop listening", "pause listening")) {
            return CommandKind.STOP_LISTENING;
        }
        if (containsAny(normalized, "start listening", "resume listening")) {
            return CommandKind.RESUME_LISTENING;
        }
        if (containsAny(normalized, "go back", "wapas jao")
                || "back".equals(normalized)) {
            return CommandKind.GO_BACK;
        }
        if (containsAny(normalized, "go home", "home screen", "home kholo")) {
            return CommandKind.GO_HOME;
        }
        if (containsAny(normalized, "navigate home", "take me home",
                "directions home", "ghar chalo", "ghar le chalo")) {
            return CommandKind.NAVIGATE_HOME;
        }
        if (containsAny(normalized, "send sms", "send message", "send a text",
                "sms to", "text to", "message to", " bhejo")) {
            return CommandKind.SEND_SMS;
        }
        if (containsAny(normalized, "battery", "charge", "charging",
                "charging status",
                "phone charging", "phone ki battery")) {
            return CommandKind.BATTERY_STATUS;
        }
        if (containsAny(normalized, "call ", "dial ", "phone ", "phone karo",
                "phone lagao") || "call".equals(normalized)
                || "dial".equals(normalized)) {
            return CommandKind.CALL;
        }
        if (containsAny(normalized, "find contact", "search contact",
                "look up contact", "contacts mein")
                || (normalized.contains("find ")
                    && (normalized.contains(" contact")
                        || normalized.contains(" contacts")))) {
            return CommandKind.FIND_CONTACT;
        }
        if (containsAny(normalized, "create event", "add event",
                "calendar event", "schedule meeting", "schedule event",
                "event banao", "meeting banao")) {
            return CommandKind.CREATE_CALENDAR_EVENT;
        }
        if (containsAny(normalized, "set alarm", "alarm laga", "alarm set",
                "alarm for")) {
            return CommandKind.SET_ALARM;
        }
        if (containsAny(normalized, "navigate to", "directions to",
                "raasta", "navigation", "nearest", "nearby", "near me")) {
            return CommandKind.NAVIGATE;
        }
        if (containsAny(normalized, "search maps", "search google maps",
                "find on maps", "maps mein search")) {
            return CommandKind.SEARCH_MAPS;
        }
        if (containsAny(normalized, "open maps", "open google maps",
                "maps kholo", "google maps")) {
            return CommandKind.OPEN_MAPS;
        }
        if (containsAny(normalized, "increase volume", "increase the volume",
                "volume increase", "raise volume", "volume up",
                "volume badhao", "awaz badhao", "turn volume up",
                "turn up volume",
                "turn up the volume")) {
            return CommandKind.INCREASE_VOLUME;
        }
        if (containsAny(normalized, "decrease volume", "decrease the volume",
                "volume decrease", "lower volume", "lower the volume",
                "volume down", "volume kam", "awaz kam", "turn volume down",
                "turn down volume",
                "turn down the volume")) {
            return CommandKind.DECREASE_VOLUME;
        }
        if (parseVolumePercentage(normalized) >= 0
                || containsAny(normalized, "set volume", "volume to",
                    "volume at", "volume ko", "awaz ko")) {
            return CommandKind.SET_VOLUME;
        }
        if (containsAny(normalized, "what time", "current time", "samay",
                "kitne baje") || normalized.matches(".*\\btime\\b.*")) {
            return CommandKind.CURRENT_TIME;
        }
        if (containsAny(normalized, "what date", "current date", "tareekh",
                "tarikh", "aaj kya date") || normalized.matches(".*\\bdate\\b.*")) {
            return CommandKind.CURRENT_DATE;
        }
        if (containsAny(normalized, "wifi", "wi fi", "bluetooth",
                "display settings", "screen settings", "sound settings",
                "location settings", "open settings", "settings kholo")) {
            return CommandKind.OPEN_SETTINGS;
        }
        if (containsAny(normalized, "current volume", "volume level",
                "volume kitna", "awaz kitni", "awaz ka level")) {
            return CommandKind.GET_VOLUME;
        }
        if (containsAny(normalized, "open ", "launch ", "start ", "kholo",
                "khol do", "chalao", "chala do")) {
            return CommandKind.OPEN_APP;
        }
        return CommandKind.UNKNOWN;
    }

    enum CommandKind {
        UNKNOWN,
        OPEN_APP,
        OPEN_SETTINGS,
        BATTERY_STATUS,
        GET_VOLUME,
        CURRENT_TIME,
        CURRENT_DATE,
        INCREASE_VOLUME,
        DECREASE_VOLUME,
        SET_VOLUME,
        SET_ALARM,
        OPEN_MAPS,
        SEARCH_MAPS,
        NAVIGATE,
        NAVIGATE_HOME,
        CREATE_CALENDAR_EVENT,
        FIND_CONTACT,
        CALL,
        SEND_SMS,
        GO_BACK,
        GO_HOME,
        STOP_LISTENING,
        RESUME_LISTENING
    }

    static String normalizeName(String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "");
        return decomposed.toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}]+", " ")
            .trim()
            .replaceAll("\\s+", " ");
    }

    static boolean isAlexWakeWord(String keyword) {
        if (keyword == null) {
            return false;
        }
        String normalized = keyword.replaceAll("[^A-Za-z]", "")
            .toUpperCase(Locale.ROOT);
        return "ALEX".equals(normalized)
            || "HEYALEX".equals(normalized)
            || "HELLOALEX".equals(normalized);
    }

    static int appNameScore(String requested, String installedLabel) {
        String query = canonicalAppName(requested);
        String label = canonicalAppName(installedLabel);
        if (query.isEmpty() || label.isEmpty()) {
            return 0;
        }
        if (query.equals(label)) {
            return 100;
        }
        if (label.startsWith(query + " ") || label.contains(" " + query + " ")) {
            return 88;
        }
        String[] queryWords = query.split(" ");
        boolean allWordsPresent = true;
        for (String word : queryWords) {
            if (!label.contains(word)) {
                allWordsPresent = false;
                break;
            }
        }
        if (allWordsPresent) {
            return 82;
        }
        int maximumLength = Math.max(query.length(), label.length());
        if (maximumLength < 5) {
            return 0;
        }
        int distance = levenshteinDistance(query, label);
        return Math.round(100f * (maximumLength - distance) / maximumLength);
    }

    static boolean contactNameMatches(String requested, String contactName) {
        String query = normalizeName(requested);
        String name = normalizeName(contactName);
        if (query.isEmpty() || name.isEmpty()) {
            return false;
        }
        if (name.equals(query) || name.contains(query)) {
            return true;
        }
        String[] queryWords = query.split(" ");
        String[] contactWords = name.split(" ");
        for (String queryWord : queryWords) {
            boolean found = false;
            for (String contactWord : contactWords) {
                if (contactWord.equals(queryWord)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static String canonicalAppName(String value) {
        String normalized = normalizeName(value);
        return APP_ALIASES.containsKey(normalized)
            ? APP_ALIASES.get(normalized)
            : normalized;
    }

    private static int levenshteinDistance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        int[] current = new int[right.length() + 1];
        for (int column = 0; column <= right.length(); column++) {
            previous[column] = column;
        }
        for (int row = 1; row <= left.length(); row++) {
            current[0] = row;
            for (int column = 1; column <= right.length(); column++) {
                int substitution = previous[column - 1]
                    + (left.charAt(row - 1) == right.charAt(column - 1) ? 0 : 1);
                current[column] = Math.min(
                    Math.min(previous[column] + 1, current[column - 1] + 1),
                    substitution
                );
            }
            int[] temporary = previous;
            previous = current;
            current = temporary;
        }
        return previous[right.length()];
    }

    private static void addAliases(
            Map<String, String> aliases, String canonical, String... values) {
        for (String value : values) {
            aliases.put(normalizeName(value), canonical);
        }
    }

    private static boolean containsAny(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsWord(String value, String... words) {
        for (String word : words) {
            if (Pattern.compile(
                    "(?:^|\\s)" + Pattern.quote(word) + "(?:$|\\s)")
                    .matcher(value).find()) {
                return true;
            }
        }
        return false;
    }

    static final class TimeResult {
        final boolean valid;
        final boolean invalid;
        final boolean ambiguous;
        final int hour;
        final int minute;
        final String matchedText;

        TimeResult(
                boolean valid,
                boolean invalid,
                boolean ambiguous,
                int hour,
                int minute,
                String matchedText) {
            this.valid = valid;
            this.invalid = invalid;
            this.ambiguous = ambiguous;
            this.hour = hour;
            this.minute = minute;
            this.matchedText = matchedText;
        }

        int hourWithPeriod(boolean pm) {
            int twelveHour = hour % 12;
            return pm ? twelveHour + 12 : twelveHour;
        }
    }
}
