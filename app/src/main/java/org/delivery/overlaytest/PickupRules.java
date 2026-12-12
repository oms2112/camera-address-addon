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
    static final int CONTEXT_SCHEMA = 2;
    final int schema;
    final ContextPolicy context;
    record ContextPolicy(List<String> nameOrder, List<String> nameInclude, List<String> nameExclude,
                         List<String> products, List<String> productSuffixes, List<String> productExclude,
                         List<String> conversationSuffixes, List<String> addressTerms,
                         List<String> kilos, List<String> grams, List<String> moneyUnits,
                         int minProductScore, Map<String, String> requestAliases) {
        static ContextPolicy defaults() {
            return new ContextPolicy(List.of("label", "role", "phoneLine", "adjacentPhone", "standalone"),
                    List.of(), List.of(), List.of("낚시용품", "의류", "생활용품", "자동차 부품", "겨울 작업용 장갑",
                    "김치", "쌀", "전자제품", "중고 휴대폰", "운동화"),
                    List.of("용품", "부품", "제품", "장갑", "신발", "의류", "가방", "케이블"),
                    List.of(), List.of("부탁드립니다", "부탁해요", "보낼게요", "수고하세요", "감사합니다"),
                    List.of("번지", "지번", "우편번호"), List.of("kg", "키로", "킬로", "킬로그램"),
                    List.of("g", "그램"), List.of("원"), 2, Map.of());
        }

        static ContextPolicy read(JSONObject json) throws JSONException {
            Set<String> keys = Set.of("nameOrder", "nameInclude", "nameExclude", "products", "productSuffixes",
                    "productExclude", "conversationSuffixes", "addressTerms", "kilos", "grams", "moneyUnits",
                    "minProductScore", "requestAliases");
            require(PickupRules.keys(json).equals(keys));
            List<String> order = terms(json, "nameOrder");
            require(order.size() == 5 && new HashSet<>(order).equals(new HashSet<>(defaults().nameOrder())));
            int score = integer(json, "minProductScore");
            require(score >= 1 && score <= 3);
            var aliases = new LinkedHashMap<String, String>();
            JSONObject map = json.getJSONObject("requestAliases");
            require(map.length() <= 32);
            for (String key : PickupRules.keys(map)) {
                String value = map.getString(key);
                require(key.length() <= 48 && key.matches("[가-힣A-Za-z0-9 .!]+") && !key.isBlank());
                require(REQUEST_PRESETS.contains(value));
                require(aliases.put(requestKey(key), value) == null);
            }
            var kilos = terms(json, "kilos");
            var grams = terms(json, "grams");
            require(!kilos.isEmpty() && !grams.isEmpty() && java.util.Collections.disjoint(kilos, grams));
            var moneyUnits = terms(json, "moneyUnits");
            require(!moneyUnits.isEmpty());
            return new ContextPolicy(order, terms(json, "nameInclude"), terms(json, "nameExclude"),
                    terms(json, "products"), terms(json, "productSuffixes"), terms(json, "productExclude"),
                    terms(json, "conversationSuffixes"), terms(json, "addressTerms"), kilos, grams,
                    moneyUnits, score, Map.copyOf(aliases));
        }

        private static List<String> terms(JSONObject json, String key) throws JSONException {
            var values = strings(json.getJSONArray(key), 64, 40);
            for (String value : values) require(value.matches("[가-힣A-Za-z][가-힣A-Za-z0-9 ]{0,39}"));
            return List.copyOf(values);
        }
    }

    static final List<String> REQUEST_PRESETS = List.of("없음", "배송 전 연락바랍니다.", "집 앞에 놔주세요",
            "부재시 집 앞에 놔주세요.", "경비실에 맡겨주세요.", "부재시 경비실에 맡겨주세요.", "택배함에 놔주세요");

    static String requestKey(String text) { return text.replaceAll("\\s+", "").replaceFirst("[.!]$", ""); }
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
                        List<String> quantityWords, Pattern quantityUnit, boolean inferredFirst, int version, Map<String, List<String>> tokens,
                        int schema, ContextPolicy context) {
        this.patterns = patterns;
        this.normalization = normalization;
        this.ignore = ignore;
        this.quantityWords = quantityWords;
        this.quantityUnit = quantityUnit;
        this.inferredFirst = inferredFirst;
        this.version = version;
        this.tokens = tokens;
        this.schema = schema;
        this.context = context;
    }

    static PickupRules read(String parser, String address) throws JSONException {
        require(parser.length() <= MAX_FILE_BYTES && address.length() <= MAX_FILE_BYTES);
        JSONObject a = new JSONObject(parser);
        JSONObject b = new JSONObject(address);
        int schema = integer(a, "schema");
        var parserFields = new HashSet<>(Arrays.asList("schema", "version", "patterns", "tokens", "ignoreLines", "priority"));
        if (schema == CONTEXT_SCHEMA) parserFields.add("context");
        require(keys(a).equals(parserFields));
        require(keys(b).equals(new HashSet<>(Arrays.asList("schema", "version", "patterns", "tokens", "normalization"))));
        require((schema == SCHEMA || schema == CONTEXT_SCHEMA) && integer(b, "schema") == schema);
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
                priority.get(0).equals("inferred"), version, tokens, schema,
                schema == CONTEXT_SCHEMA ? ContextPolicy.read(a.getJSONObject("context")) : ContextPolicy.defaults());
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
    String roleAlternatives(boolean sender) {
        String key = sender ? "sender" : "receiver";
        var values = new java.util.LinkedHashSet<>(tokens.get(key));
        if (sender) values.addAll(Arrays.asList("보내는 사람", "보내는 분", "송하인", "송화인", "발송인",
                "발송자", "보낸 사람", "보내실 분", "보내실 사람"));
        else values.addAll(Arrays.asList("받는 사람", "받는 분", "수하인", "수화인", "수취인", "수신인",
                "수령인", "받으실 분", "받으실 사람"));
        var ordered = new ArrayList<>(values);
        ordered.sort(java.util.Comparator.comparingInt(String::length).reversed());
        return alternatives(key, ordered);
    }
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
