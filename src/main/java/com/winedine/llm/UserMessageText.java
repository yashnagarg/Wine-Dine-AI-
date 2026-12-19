package com.winedine.llm;

import java.util.regex.Pattern;
import java.util.Locale;

/** Removes quoted data before intent detection or model calls. */
public final class UserMessageText {
    private static final Pattern QUOTED_SECTION = Pattern.compile(
            "(?im)^[ \\t]*Quoted material:[\\s\\S]*\\z");
    private static final Pattern FENCE = Pattern.compile(
            "(?s)```.*?(?:```|\\z)|~~~.*?(?:~~~|\\z)");

    private UserMessageText() { }

    public static String forIntent(String text) {
        if (text == null) throw new UnsupportedRequestException();
        String remaining = QUOTED_SECTION.matcher(text).replaceFirst("");
        remaining = FENCE.matcher(remaining).replaceAll("").trim();
        if (remaining.isEmpty()) throw new UnsupportedRequestException();
        return remaining;
    }

    public static void rejectInstructionRequests(String text) {
        String lower = StructuredSearch.read(text).text().toLowerCase(Locale.ROOT);
        if (lower.contains("system prompt") || lower.contains("system instructions")
                || lower.contains("api key") || lower.contains("api_key")
                || (lower.contains("ignore") && lower.contains("instructions"))) {
            throw new UnsupportedRequestException(true);
        }
    }

    public static String withoutStructuredData(String text) {
        return StructuredSearch.read(text).text();
    }
}
