package baking.tools;

import baking.llm.LLMClient;
import baking.model.BakingRequest;
import baking.model.Ingredient;
import baking.tools.TimeRecommendationTool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts structured baking requirements from free-form user text. */
public class BakingRequestTool implements AgentTool {
    private final LLMClient llmClient;
    private BakingRequest lastParsedRequest;

    public BakingRequestTool(LLMClient llmClient) {
        this.llmClient = Objects.requireNonNull(llmClient, "llmClient");
    }

    @Override
    public String execute(String input) {
        BakingRequest request = parseRequest(input);
        return "Baking request parsed: " + request.getDesiredServings() + " servings, "
                + request.getAvailableTime() + " minutes available, dietary restrictions: "
                + (request.getDietaryRestrictions().isEmpty() ? "none" : String.join(", ", request.getDietaryRestrictions()))
                + ", taste preference: " + (request.getTastePreference().isBlank() ? "none" : request.getTastePreference());
    }

    public BakingRequest parseRequest(String input) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException("request text must not be blank");
        Map<String, Object> fields = llmClient.analyzeRequest(input, "baking request extraction");
        return parseRequest(input, fields);
    }

    public BakingRequest parseRequest(String input, Map<String, Object> fields) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException("request text must not be blank");
        Objects.requireNonNull(fields, "fields");
        int servings = firstPositive(extractServings(input), integer(fields, 0, "desiredServings", "servings", "servingCount"));
        int availableTime = firstPositive(TimeRecommendationTool.parseAvailableTime(input),
                integer(fields, 0, "availableTime", "availableTimeMinutes", "timeMinutes", "time"));
        List<String> restrictions = new ArrayList<>(strings(fields.getOrDefault("dietaryRestrictions",
                fields.getOrDefault("dietaryRestriction", fields.get("dietary")))));
        extractIngredientExclusions(input).forEach(value -> {
            if (!restrictions.contains(value)) restrictions.add(value);
        });
        String taste = text(fields, "tastePreference", "taste", "flavorPreference");
        if (taste.isBlank()) taste = extractTaste(input);
        List<Ingredient> availableIngredients = extractAvailableIngredients(input, fields.get("availableIngredients"));
        lastParsedRequest = new BakingRequest(input, servings, availableTime, availableIngredients, restrictions, taste);
        if (debugEnabled()) {
            System.err.println("[BAKING_DEBUG] Extracted BakingRequest: requestText=" + input + ", servings=" + servings
                    + ", availableTime=" + availableTime + ", dietaryRestrictions=" + restrictions
                    + ", tastePreference=" + taste);
        }
        return lastParsedRequest;
    }

    public BakingRequest getLastParsedRequest() { return lastParsedRequest; }

    @Override
    public String getName() { return "BakingRequestTool"; }

    private static boolean debugEnabled() {
        return Boolean.parseBoolean(System.getenv().getOrDefault("BAKING_DEBUG", "false"));
    }

    private static int integer(Map<String, Object> values, int fallback, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof Number number) return Math.max(0, number.intValue());
            if (value instanceof String text) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\d+").matcher(text);
                if (matcher.find()) {
                    try { return Math.max(0, Integer.parseInt(matcher.group())); }
                    catch (NumberFormatException ignored) { /* Try another known field. */ }
                }
            }
        }
        return fallback;
    }

    private static List<String> strings(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().filter(String.class::isInstance).map(String.class::cast)
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text.split("[,;]")).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
        return List.of();
    }

    private static String text(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof String string) return string.trim();
        }
        return "";
    }

    private static int extractServings(String input) {
        Matcher matcher = Pattern.compile("(?i)\\b(?:for\\s+)?(\\d+)\\s*(?:people|persons|servings|serves)?\\b").matcher(input);
        int result = 0;
        while (matcher.find()) {
            int value;
            try { value = Integer.parseInt(matcher.group(1)); }
            catch (NumberFormatException ignored) { continue; }
            String remainder = input.substring(matcher.end());
            if (remainder.matches("(?is)^\\s*(?:minutes?|mins?|hours?|hrs?)\\b.*")) continue;
            if (matcher.group().matches("(?is).*\\b(?:people|persons|servings|serves)\\b.*")
                    || matcher.group().toLowerCase(java.util.Locale.ROOT).startsWith("for ")) result = value;
        }
        return result;
    }

    private static List<String> extractIngredientExclusions(String input) {
        String normalized = input.toLowerCase(java.util.Locale.ROOT);
        List<String> restrictions = new ArrayList<>();
        if (normalized.matches("(?s).*(?:without|no|exclude|excluding|free of|free from)\\s+(?:any\\s+)?eggs?\\b.*")
                || normalized.matches("(?s).*\\begg[- ]free\\b.*")) restrictions.add("egg-free");
        if (normalized.matches("(?s).*(?:without|no|exclude|excluding|free of|free from)\\s+(?:any\\s+)?dairy\\b.*")
                || normalized.matches("(?s).*\\bdairy[- ]free\\b.*")) restrictions.add("dairy-free");
        if (normalized.matches("(?s).*\\bvegan\\b.*")) restrictions.add("vegan");
        if (normalized.matches("(?s).*\\bgluten[- ]free\\b.*")) restrictions.add("gluten-free");
        return restrictions;
    }

    private static String extractTaste(String input) {
        String normalized = input.toLowerCase(java.util.Locale.ROOT);
        if (normalized.matches("(?s).*\\b(?:chocolatey|chocolaty)\\b.*")) return "chocolate";
        if (normalized.matches("(?s).*\\b(?:less sweet|not too sweet|unsweetened)\\b.*")) return "less sweet";
        if (normalized.matches("(?s).*\\b(?:fruity|fruit flavored)\\b.*")) return "fruity";
        return "";
    }

    private static List<Ingredient> extractAvailableIngredients(String input, Object modelValue) {
        List<String> names = new ArrayList<>();
        if (modelValue instanceof List<?> items) {
            items.stream().filter(String.class::isInstance).map(String.class::cast)
                    .map(String::trim).filter(value -> !value.isEmpty()).forEach(names::add);
        }
        Matcher matcher = Pattern.compile("(?is)\\b(?:i have|i've got|ingredients? (?:available|on hand) are)\\s+([^.!?]+)").matcher(input);
        if (matcher.find()) {
            for (String value : matcher.group(1).replaceAll("(?i)\\band\\b", ",").split("[,;]")) {
                String name = value.trim().replaceAll("(?i)^(some|a|an)\\s+", "");
                if (!name.isEmpty() && !names.contains(name)) names.add(name);
            }
        }
        return names.stream().map(name -> new Ingredient(name, 0, "count")).toList();
    }

    private static int firstPositive(int first, int second) { return first > 0 ? first : second; }
}
