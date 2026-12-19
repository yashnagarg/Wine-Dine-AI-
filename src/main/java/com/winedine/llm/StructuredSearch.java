package com.winedine.llm;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.winedine.model.SearchConstraints;
import java.io.IOException;
import java.io.StringReader;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reads supported JSON values as data. The object is never sent to the model. */
final class StructuredSearch {
    private static final Set<String> DRINKS = Set.of("beer", "wine", "cocktail", "cocktails", "cider",
            "whisky", "whiskey", "lager", "pint", "negroni", "margarita", "sake");
    private static final Set<String> FOODS = Set.of("wings", "tacos", "pizza", "nachos", "sushi",
            "burger", "burgers", "fries", "oysters", "poutine", "vegetarian");

    record Input(String text, SearchConstraints values, List<String> preferences, boolean found) {
        SearchConstraints merge(SearchConstraints model) {
            SearchConstraints result = model.copy();
            if (!found) return result;
            // Only these fields are read from input JSON. Never merge defaults for
            // fields such as happyHourRequired or rankingProfile.
            if (values.getLocation() != null) {
                if (!values.getLocation().equalsIgnoreCase(result.getLocation())) {
                    result.setSearchLatitude(null).setSearchLongitude(null);
                }
                result.setLocation(values.getLocation());
            }
            if (values.getDay() != null) result.setDay(values.getDay());
            if (values.getStartTime() != null) result.setStartTime(values.getStartTime());
            if (values.getEndTime() != null) result.setEndTime(values.getEndTime());
            if (values.getMaxBudgetPerPerson() != null) result.setMaxBudgetPerPerson(values.getMaxBudgetPerPerson());
            if (values.getMaxDistanceKm() != null) result.setMaxDistanceKm(values.getMaxDistanceKm());
            List<String> drinks = classify(preferences, DRINKS);
            List<String> foods = classify(preferences, FOODS);
            if (!drinks.isEmpty()) result.setDrinkPreferences(drinks);
            if (!foods.isEmpty()) result.setFoodPreferences(foods);
            return result;
        }
    }

    private StructuredSearch() { }

    static Input read(String text) {
        for (int start = text.indexOf('{'); start >= 0; start = text.indexOf('{', start + 1)) {
            int end = closingBrace(text, start);
            if (end < 0) continue;
            try {
                JsonReader reader = new JsonReader(new StringReader(text.substring(start, end + 1)));
                JsonElement element = new Gson().getAdapter(JsonElement.class).read(reader);
                if (!element.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) continue;
                JsonObject obj = element.getAsJsonObject();
                SearchConstraints c = new SearchConstraints();
                c.setLocation(string(obj, "location"));
                String day = string(obj, "day");
                if (day != null) {
                    try { c.setDay(DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT))); }
                    catch (IllegalArgumentException ignored) { }
                }
                String window = string(obj, "time_window");
                if (window != null) {
                    String[] times = window.split("-", -1);
                    if (times.length == 2) {
                        try {
                            LocalTime from = LocalTime.parse(times[0].trim());
                            LocalTime to = LocalTime.parse(times[1].trim());
                            c.setStartTime(from).setEndTime(to);
                        } catch (java.time.DateTimeException ignored) { }
                    }
                }
                c.setMaxBudgetPerPerson(number(obj, "budget", "budget_per_person", "maxBudgetPerPerson"));
                c.setMaxDistanceKm(number(obj, "max_distance_km", "maxDistanceKm"));
                List<String> prefs = new ArrayList<>();
                if (obj.has("preferences") && obj.get("preferences").isJsonArray()) {
                    for (JsonElement item : obj.getAsJsonArray("preferences")) {
                        if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                            String value = item.getAsString().trim().toLowerCase(Locale.ROOT);
                            if (value.matches("[a-z][a-z -]{0,38}")) prefs.add(value);
                        }
                    }
                }
                return new Input(stripObjects(text.substring(0, start) + " " + text.substring(end + 1)),
                        c, prefs, true);
            } catch (IOException | JsonParseException | IllegalStateException ignored) {
                // Try the next object.
            }
        }
        return new Input(stripObjects(text), new SearchConstraints(), List.of(), text.indexOf('{') >= 0);
    }

    private static String stripObjects(String text) {
        StringBuilder remaining = new StringBuilder();
        int cursor = 0;
        while (cursor < text.length()) {
            int start = text.indexOf('{', cursor);
            if (start < 0) return remaining.append(text.substring(cursor)).toString().trim();
            remaining.append(text, cursor, start).append(' ');
            int end = closingBrace(text, start);
            if (end < 0) break;
            cursor = end + 1;
        }
        return remaining.toString().trim();
    }

    private static int closingBrace(String text, int start) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') quoted = false;
            } else if (ch == '"') quoted = true;
            else if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return i;
        }
        return -1;
    }

    private static String string(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()
                || !obj.getAsJsonPrimitive(key).isString()) return null;
        String value = obj.get(key).getAsString().trim();
        return value.isEmpty() || value.length() > 120 ? null : value;
    }

    private static Double number(JsonObject obj, String... keys) {
        for (String key : keys) {
            if (obj.has(key) && obj.get(key).isJsonPrimitive() && obj.getAsJsonPrimitive(key).isNumber()) {
                double value = obj.get(key).getAsDouble();
                if (Double.isFinite(value) && value > 0) return value;
            }
        }
        return null;
    }

    private static List<String> classify(List<String> prefs, Set<String> words) {
        return prefs.stream().filter(p -> java.util.Arrays.stream(p.split(" "))
                .anyMatch(words::contains)).toList();
    }
}
