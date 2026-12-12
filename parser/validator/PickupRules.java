package org.delivery.overlaytest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PickupRules {
    static final int SCHEMA = 1;
    static final int MAX_FILE_BYTES = 32768;
    private static final Set<String> ADDRESS_PATTERNS = new HashSet<>(Arrays.asList("ADDRESS", "ROOM", "DETAIL", "DETAIL_LINE"));
    private static final Set<String> ADDRESS_TOKENS = new HashSet<>(Arrays.asList("road", "parcel", "detail"));
    private static final Set<String> PARSER_TOKENS = new HashSet<>(Arrays.asList("sender", "receiver", "payments",
            "quantityWords", "quantityUnits", "corrections", "nameSuffixes", "phoneSeparators",
            "companyLabels", "senderPays", "receiverPays"));
    private static final Pattern SLOT = Pattern.compile("\\{\\{([A-Za-z]+)\\}\\}");
    private final Map<String, Pattern> patterns;
    private final Map<String, String> normalization;
    private final Set<String> ignore;
    private final List<String> quantityWords;
    private final Pattern quantityUnit;
    private final boolean inferredFirst;
    private final Map<String, List<String>> tokens;
    final int version;

    private PickupRules(Map<String, Pattern> patterns, Map<String, String> normalization, Set<String> ignore,
                        List<String> quantityWords, Pattern quantityUnit, boolean inferredFirst, int version, Map<String, List<String>> tokens) {
        this.patterns = patterns;
        this.normalization = normalization;
        this.ignore = ignore;
        this.quantityWords = quantityWords;
        this.quantityUnit = quantityUnit;
        this.inferredFirst = inferredFirst;
        this.version = version;
        this.tokens = tokens;
    }

    static PickupRules read(String parser, String address) throws JSONException {
        require(parser.length() <= MAX_FILE_BYTES && address.length() <= MAX_FILE_BYTES);
        JSONObject a = new JSONObject(parser);
        JSONObject b = new JSONObject(address);
        require(keys(a).equals(new HashSet<>(Arrays.asList("schema", "version", "patterns", "tokens", "ignoreLines", "priority"))));
        require(keys(b).equals(new HashSet<>(Arrays.asList("schema", "version", "patterns", "tokens", "normalization"))));
        require(integer(a, "schema") == SCHEMA && integer(b, "schema") == SCHEMA);
        int version = integer(a, "version");
        require(version > 0 && version == integer(b, "version"));

        Map<String, List<String>> tokens = new LinkedHashMap<>();
        readTokens(a.getJSONObject("tokens"), PARSER_TOKENS, tokens);
        readTokens(b.getJSONObject("tokens"), ADDRESS_TOKENS, tokens);
        require(tokens.get("quantityWords").size() == 10);
        require(new HashSet<>(tokens.get("payments")).equals(new HashSet<>(Arrays.asList("선불", "현불", "착불"))));
        require(java.util.Collections.disjoint(tokens.get("sender"), tokens.get("receiver")));
        for (String separator : tokens.get("phoneSeparators")) require(separator.matches("[ .-]"));

        JSONObject pa = a.getJSONObject("patterns"), pb = b.getJSONObject("patterns");
        Set<String> parserKeys = new HashSet<>(PickupRulePatterns.TEMPLATES.keySet());
        parserKeys.removeAll(ADDRESS_PATTERNS);
        require(keys(pa).equals(parserKeys) && keys(pb).equals(ADDRESS_PATTERNS));
        Map<String, String> regex = new HashMap<>();
        for (var entry : PickupRulePatterns.TEMPLATES.entrySet()) {
            String name = entry.getKey();
            Object expression = (ADDRESS_PATTERNS.contains(name) ? pb : pa).get(name);
            require(entry.getValue().equals(expression));
            // Only quoted, length-limited data can be substituted into the vetted templates.
            regex.put(name, expand(entry.getValue(), tokens));
        }
        require(java.util.Collections.disjoint(tokens.get("senderPays"), tokens.get("receiverPays")));
        regex.put("PAY_CHANGE", regex.get("PAYMENT_TOKEN") + regex.get("REPLACE") + regex.get("PAYMENT_TOKEN"));
        regex.put("COUNT_CHANGE", regex.get("COUNT") + regex.get("REPLACE") + regex.get("COUNT"));
        regex.put("PAYMENT_SUFFIX", "(?<![가-힣])" + regex.get("PAYMENT_TOKEN") + "(?=\\s|[.,!?]|$|이요|입니다|로|으로|요)");
        Map<String, Pattern> compiled = new HashMap<>();
        for (var entry : regex.entrySet()) {
            require(entry.getValue().length() <= 4096);
            compiled.put(entry.getKey(), Pattern.compile(entry.getValue()));
        }

        Set<String> ignored = new HashSet<>(strings(a.getJSONArray("ignoreLines"), 64, 80));
        List<String> priority = strings(a.getJSONArray("priority"), 2, 16);
        require(priority.size() == 2 && priority.contains("explicit") && priority.contains("inferred"));
        JSONObject replacements = b.getJSONObject("normalization");
        require(replacements.length() <= 40);
        Map<String, String> normalization = new HashMap<>();
        for (String label : keys(replacements)) {
            String replacement = replacements.getString(label);
            require(label.matches("[가-힣]{1,16}") && replacement.matches("[가-힣]{1,16}"));
            normalization.put(label, replacement);
        }
        return new PickupRules(compiled, normalization, ignored, tokens.get("quantityWords"),
                Pattern.compile("(?:" + alternatives("quantityUnits", tokens.get("quantityUnits")) + ")$"),
                priority.get(0).equals("inferred"), version, tokens);
    }

    private static void readTokens(JSONObject object, Set<String> expected,
                                   Map<String, List<String>> out) throws JSONException {
        require(keys(object).equals(expected));
        for (String key : expected) {
            List<String> values = strings(object.getJSONArray(key), 32, 24);
            require(!values.isEmpty() || key.equals("nameSuffixes"));
            for (String text : values) {
                if (!key.equals("phoneSeparators")) require(text.matches("[가-힣A-Za-z0-9]+(?: [가-힣A-Za-z0-9]+){0,2}"));
            }
            out.put(key, values);
        }
    }

    private static String expand(String template, Map<String, List<String>> tokens) {
        Matcher slots = SLOT.matcher(template);
        StringBuffer result = new StringBuffer();
        while (slots.find()) {
            String key = slots.group(1);
            String expression = alternatives(key, tokens.get(key));
            if (key.equals("nameSuffixes") && !expression.isEmpty()) expression = "(?:" + expression + ")?";
            slots.appendReplacement(result, Matcher.quoteReplacement(expression));
        }
        slots.appendTail(result);
        return result.toString();
    }

    private static String alternatives(String key, List<String> values) {
        var result = new ArrayList<String>();
        for (String value : values) {
            if (key.equals("phoneSeparators")) result.add(Pattern.quote(value));
            else {
                var words = new ArrayList<String>();
                for (String word : value.split(" ")) words.add(Pattern.quote(word));
                result.add(String.join("\\s{0,3}", words));
            }
        }
        return String.join("|", result);
    }

    static Set<String> keys(JSONObject object) {
        var result = new HashSet<String>();
        var iterator = object.keys();
        while (iterator.hasNext()) result.add(iterator.next());
        return result;
    }

    static int integer(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        require(value instanceof Integer);
        return (int) value;
    }

    private static List<String> strings(JSONArray array, int count, int length) throws JSONException {
        require(array.length() <= count);
        var values = new ArrayList<String>();
        for (int i = 0; i < array.length(); i++) {
            Object value = array.get(i);
            require(value instanceof String);
            String text = (String) value;
            require(!text.isEmpty() && text.length() <= length && !values.contains(text));
            values.add(text);
        }
        return values;
    }

    static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Unsupported parser rules");
    }

    Pattern pattern(String name) { return patterns.get(name); }
    Pattern quantityUnit() { return quantityUnit; }
    int quantityIndex(String word) { return quantityWords.indexOf(word); }
    boolean ignored(String line) { return ignore.contains(line); }
    boolean inferredFirst() { return inferredFirst; }

    boolean companyLabel(String label) {
        for (String alias : tokens.get("companyLabels")) {
            if (alias.replace(" ", "").equals(label)) return true;
        }
        return false;
    }

    String paymentPhrase(String line) {
        String value = line.replaceAll("[.!?。]+$", "").trim().replaceAll(" +", " ");
        if (tokens.get("senderPays").contains(value)) return "선불";
        if (tokens.get("receiverPays").contains(value)) return "착불";
        return null;
    }

    String normalizeAddress(String value) {
        int split = value.indexOf(' ');
        if (split < 0) return value;
        String region = value.substring(0, split);
        return normalization.getOrDefault(region, region) + value.substring(split);
    }
}
