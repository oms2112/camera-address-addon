package org.delivery.overlaytest;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ParserFixtures {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        String appVersion = args[1];
        byte[] parser = Files.readAllBytes(root.resolve(PickupRuleManifest.PARSER));
        byte[] address = Files.readAllBytes(root.resolve(PickupRuleManifest.ADDRESS));
        var manifest = new PickupRuleManifest(Files.readString(root.resolve(PickupRuleManifest.MANIFEST)), appVersion);
        manifest.verify(PickupRuleManifest.PARSER, parser);
        manifest.verify(PickupRuleManifest.ADDRESS, address);
        var rules = PickupRules.read(new String(parser, java.nio.charset.StandardCharsets.UTF_8),
                new String(address, java.nio.charset.StandardCharsets.UTF_8));
        PickupRules.require(rules.version == manifest.version);
        var tests = new JSONArray(Files.readString(root.resolve("tests/parser_tests.json")));
        if (tests.length() < 100) throw new AssertionError("At least 100 parser fixtures are required");
        var ids = new java.util.HashSet<String>();
        var failures = new java.util.ArrayList<String>();
        for (int i = 0; i < tests.length(); i++) {
            var fixture = tests.getJSONObject(i);
            String id = fixture.getString("id");
            if (!ids.add(id)) throw new AssertionError("Duplicate fixture ID: " + id);
            var result = PickupText.parse(fixture.getString("text"), rules);
            var expected = fixture.getJSONObject("fields");
            for (String name : PickupRules.keys(expected)) {
                check(expected.getString(name).equals(result.fields().get(name)), fixture, name, failures);
            }
            if (fixture.optBoolean("exact")) check(result.fields().size() == expected.length(), fixture, "field count", failures);
            var uncertain = fixture.optJSONArray("uncertain");
            if (uncertain != null) {
                for (int u = 0; u < uncertain.length(); u++) {
                    check(result.uncertain().contains(uncertain.getString(u)), fixture, "uncertainty " + uncertain.getString(u), failures);
                }
            }
            var absent = fixture.optJSONArray("absent");
            if (absent != null) {
                for (int n = 0; n < absent.length(); n++) {
                    String field = absent.getString(n);
                    check(!result.fields().containsKey(field), fixture, "unexpected " + field, failures);
                }
            }
        }
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        var corrupt = parser.clone();
        corrupt[0] ^= 1;
        rejects(() -> manifest.verify(PickupRuleManifest.PARSER, corrupt));
        rejects(() -> new PickupRuleManifest(Files.readString(root.resolve(PickupRuleManifest.MANIFEST)), "0.0.1"));
        String parserText = Files.readString(root.resolve(PickupRuleManifest.PARSER));
        String addressText = Files.readString(root.resolve(PickupRuleManifest.ADDRESS));
        for (String invalid : new String[]{"(", "(a+)+$", "(.+)\\1", "(?<=.*)126", "x".repeat(4097)}) {
            var altered = new JSONObject(parserText);
            altered.getJSONObject("patterns").put("PHONE", invalid);
            rejects(() -> PickupRules.read(altered.toString(), addressText));
        }
        for (String pattern : new String[]{"ADDRESS", "DETAIL", "DETAIL_LINE", "ROOM"}) {
            var altered = new JSONObject(addressText);
            altered.getJSONObject("patterns").put(pattern, "(a|aa)+$");
            rejects(() -> PickupRules.read(parserText, altered.toString()));
        }
        var wrongSchema = new JSONObject(addressText).put("schema", 999);
        rejects(() -> PickupRules.read(parserText, wrongSchema.toString()));
        PickupText.parse("송하인\n" + "가".repeat(9000), rules);
        var tokens = new JSONObject(Files.readString(root.resolve(PickupRuleManifest.PARSER)));
        tokens.getJSONObject("tokens").getJSONArray("sender").put("발송 담당자");
        var revised = PickupRules.read(tokens.toString(), Files.readString(root.resolve(PickupRuleManifest.ADDRESS)));
        var text = "발송담당자 김가상 01000000001\n경기 시흥시 시청로 20";
        if (PickupText.parse(text, rules).fields().containsKey("s이름")
                || !"김가상".equals(PickupText.parse(text, revised).fields().get("s이름"))) {
            throw new AssertionError("Rule-only parser change");
        }
        var result = PickupText.parse("착불", rules);
        if (!"착불".equals(PickupText.resolve(result, "운임구분", "", false, "선불"))
                || !"선불".equals(PickupText.resolve(result, "운임구분", "선불", true, "착불"))) {
            throw new AssertionError("Value preference");
        }
        System.out.println(tests.length() + " fixtures, compatibility, integrity, regex safety and rule-only change passed");
    }

    private interface CheckedAction { void run() throws Exception; }
    private static void rejects(CheckedAction action) throws Exception {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid bundle was accepted");
    }

    private static void check(boolean ok, JSONObject fixture, String field, java.util.List<String> failures) throws Exception {
        if (!ok) failures.add(fixture.getString("id") + ": " + field);
    }
}
