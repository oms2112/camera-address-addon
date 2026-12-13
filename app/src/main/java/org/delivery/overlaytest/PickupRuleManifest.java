package org.delivery.overlaytest;

import org.json.JSONObject;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;

final class PickupRuleManifest {
    static final String PARSER = "parser_rules.json";
    static final String ADDRESS = "address_rules.json";
    static final String MANIFEST = "manifest.json";
    static final int MAX_BYTES = 16384;

    final int version;
    final int schema;
    final String date;
    final String changes;
    private final JSONObject files;

    PickupRuleManifest(String text, String appVersion) throws Exception {
        JSONObject json = new JSONObject(text);
        PickupRules.require(PickupRules.keys(json).equals(new HashSet<>(Arrays.asList(
                "version", "schema", "minAppVersion", "updatedAt", "changes", "files"))));
        schema = PickupRules.integer(json, "schema");
        PickupRules.require(schema == PickupRules.SCHEMA || schema == PickupRules.CONTEXT_SCHEMA);
        version = PickupRules.integer(json, "version");
        PickupRules.require(version > 0 && compatible(appVersion, json.getString("minAppVersion")));
        date = json.getString("updatedAt");
        PickupRules.require(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"));
        LocalDate.parse(date);
        var entries = json.getJSONArray("changes");
        PickupRules.require(entries.length() > 0 && entries.length() <= 12);
        var summary = new StringBuilder();
        for (int i = 0; i < entries.length(); i++) {
            Object item = entries.get(i);
            PickupRules.require(item instanceof String && !((String) item).isEmpty() && ((String) item).length() <= 180);
            if (i > 0) summary.append('\n');
            summary.append((String) item);
        }
        changes = summary.toString();
        files = json.getJSONObject("files");
        PickupRules.require(PickupRules.keys(files).equals(new HashSet<>(Arrays.asList(PARSER, ADDRESS))));
        for (String name : Arrays.asList(PARSER, ADDRESS)) {
            JSONObject file = files.getJSONObject(name);
            PickupRules.require(PickupRules.keys(file).equals(new HashSet<>(Arrays.asList("path", "sha256"))));
            PickupRules.require(name.equals(file.getString("path")) && file.getString("sha256").matches("[0-9a-f]{64}"));
        }
    }

    String displayFingerprint() throws Exception {
        return files.getJSONObject(PARSER).getString("sha256").substring(0, 12) + " / "
                + files.getJSONObject(ADDRESS).getString("sha256").substring(0, 12);
    }

    void verify(String name, byte[] bytes) throws Exception {
        PickupRules.require(bytes.length <= PickupRules.MAX_FILE_BYTES);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte part : digest) {
            hex.append(Character.forDigit((part & 255) >>> 4, 16));
            hex.append(Character.forDigit(part & 15, 16));
        }
        PickupRules.require(files.getJSONObject(name).getString("sha256").equals(hex.toString()));
    }

    static boolean acceptsRemoteVersion(int candidate, int current, int highestAccepted) {
        return candidate > current && candidate >= highestAccepted;
    }

    private static boolean compatible(String installed, String required) {
        String format = "[0-9]{1,6}(\\.[0-9]{1,6}){2}";
        if (!installed.matches(format) || !required.matches(format)) return false;
        String[] a = installed.split("\\."), b = required.split("\\.");
        for (int i = 0; i < a.length; i++) {
            int comparison = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
            if (comparison != 0) return comparison > 0;
        }
        return true;
    }
}
