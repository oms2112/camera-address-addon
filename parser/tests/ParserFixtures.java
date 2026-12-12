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
        for (int i = 0; i < tests.length(); i++) {
            var fixture = tests.getJSONObject(i);
            var result = PickupText.parse(fixture.getString("text"), rules);
            var expected = fixture.getJSONObject("fields");
            for (String name : PickupRules.keys(expected)) {
                check(expected.getString(name).equals(result.fields().get(name)), fixture, name);
            }
            if (fixture.optBoolean("exact")) check(result.fields().size() == expected.length(), fixture, "field count");
            var uncertain = fixture.optJSONArray("uncertain");
            if (uncertain != null) {
                for (int u = 0; u < uncertain.length(); u++) {
                    check(result.uncertain().contains(uncertain.getString(u)), fixture, "uncertainty");
                }
            }
        }
        var corrupt = parser.clone();
        corrupt[0] ^= 1;
        rejects(() -> manifest.verify(PickupRuleManifest.PARSER, corrupt));
        rejects(() -> new PickupRuleManifest(Files.readString(root.resolve(PickupRuleManifest.MANIFEST)), "0.0.1"));
        var altered = new JSONObject(Files.readString(root.resolve(PickupRuleManifest.PARSER)));
        altered.getJSONObject("patterns").put("PHONE", "(a+)+$");
        rejects(() -> PickupRules.read(altered.toString(), Files.readString(root.resolve(PickupRuleManifest.ADDRESS))));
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

    private static void check(boolean ok, JSONObject fixture, String field) throws Exception {
        if (!ok) throw new AssertionError(fixture.getString("id") + ": " + field);
    }
}
