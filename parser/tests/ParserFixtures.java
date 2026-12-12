package org.delivery.overlaytest;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ParserFixtures {
    static int contextualCombinations(PickupRules rules) {
        int count = 0;
        for (String product : new String[]{"낚시용품", "의류", "생활용품", "자동차 부품", "겨울 작업용 장갑",
                "김치", "쌀", "전자제품", "중고 휴대폰", "운동화", "연결 케이블"}) {
            for (int variant = 0; variant < 64; variant++) {
                String newline = (variant & 1) == 0 ? "\n" : "\r\n";
                String senderPhone = (variant & 2) == 0 ? "010-0000-0002" : "010.0000.0002.";
                String senderName = (variant & 4) == 0 ? "박영수 " + senderPhone : senderPhone + " 박영수";
                String sender = String.join(newline, "보내는사람",
                        (variant & 8) == 0 ? "경기 시흥시 예시로14번길87" : "경기 시흥시 월곶동 1234-1",
                        "205동2003호", senderName);
                String receiver = String.join(newline, "받는사람",
                        "경기 군포시 예시로403 예시아파트 501동2001호", "김철수 010-0000-0001.");
                String parties = (variant & 16) == 0 ? receiver + newline + sender : sender + newline + receiver;
                String message = (variant & 32) == 0 ? parties + newline + product
                        : "안녕하세요 기사님" + newline + product + newline + parties + newline + "화물가액: 40000원";
                var result = PickupText.parse(message, rules);
                var fields = result.fields();
                String senderBase = (variant & 8) == 0 ? "경기 시흥시 예시로14번길 87" : "경기 시흥시 월곶동 1234-1";
                if (!product.equals(fields.get("상품명")) || !"박영수".equals(fields.get("s이름"))
                        || !"김철수".equals(fields.get("r이름")) || !"01000000002".equals(fields.get("s전화번호1"))
                        || !"01000000001".equals(fields.get("r전화번호1")) || !senderBase.equals(fields.get("s기본주소"))
                        || !"경기 군포시 예시로 403".equals(fields.get("r기본주소"))
                        || !"205동 2003호".equals(fields.get("s상세주소"))
                        || !"예시아파트 501동 2001호".equals(fields.get("r상세주소"))
                        || result.uncertain().contains("s이름") || result.uncertain().contains("r이름")
                        || result.spans().stream().anyMatch(span -> span.start() < 0 || span.end() > message.length())) {
                    throw new AssertionError("Context case failed " + count + " :: " + fields + " :: " + result.uncertain());
                }
                count++;
            }
        }
        return count;
    }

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
        PickupRules.require(rules.version == manifest.version && rules.schema == manifest.schema);
        var tests = new JSONArray(Files.readString(root.resolve("tests/parser_tests.json")));
        if (tests.length() < 100) throw new AssertionError("At least 100 parser fixtures are required");
        var ids = new java.util.HashSet<String>();
        var failures = new java.util.ArrayList<String>();
        for (int i = 0; i < tests.length(); i++) {
            var fixture = tests.getJSONObject(i);
            String id = fixture.getString("id");
            if (!ids.add(id)) throw new AssertionError("Duplicate fixture ID: " + id);
            var result = PickupText.parse(fixture.getString("text"), rules);
            if (fixture.has("inferredRecipient"))
                check(result.inferredRecipient() == fixture.getBoolean("inferredRecipient"), fixture, "inferred recipient", failures);
            if (fixture.has("ambiguousParties"))
                check(result.ambiguousParties() == fixture.getBoolean("ambiguousParties"), fixture, "ambiguous roles", failures);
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
        int combinations = contextualCombinations(rules);
        if (!PickupText.parse(PickupText.CUSTOMER_FORM, rules).fields().isEmpty())
            throw new AssertionError("Blank customer form created values");
        String baseFields = "이름 :\n전화번호 :\n기본주소 :\n상세주소 :";
        String filledForm = PickupText.CUSTOMER_FORM
                .replace("■ 보내는 사람\n" + baseFields,
                        "■ 보내는 사람\n이름 : 가상송하\n전화번호 : 01000000001\n기본주소 : 경기 시흥시 시청로 20\n상세주소 : 101호")
                .replace("■ 받는 사람\n" + baseFields,
                        "■ 받는 사람\n이름 : 가상수하\n전화번호 : 01000000002\n기본주소 : 서울 중구 세종대로 110\n상세주소 : 202호")
                .replace("상품명 :", "상품명 : 테스트상자")
                .replace("상품가액 :", "상품가액 : 27000원")
                .replace("박스 수량 :", "박스 수량 : 2")
                .replace("선불 / 착불", "착불")
                .replace("배송요청사항 :", "배송요청사항 : 문 앞에 놔주세요");
        var filled = PickupText.parse(filledForm, rules);
        if (!"가상송하".equals(filled.fields().get("s이름")) || !"가상수하".equals(filled.fields().get("r이름"))
                || !"27000".equals(filled.fields().get("화물가액")) || !"착불".equals(filled.fields().get("운임구분"))
                || !"문 앞에 놔주세요".equals(filled.fields().get("배송요청사항")) || !filled.uncertain().isEmpty()) {
            throw new AssertionError("Completed customer form did not round-trip");
        }
        var corrupt = parser.clone();
        corrupt[0] ^= 1;
        rejects(() -> manifest.verify(PickupRuleManifest.PARSER, corrupt));
        rejects(() -> new PickupRuleManifest(Files.readString(root.resolve(PickupRuleManifest.MANIFEST)), "0.0.1"));
        String parserText = Files.readString(root.resolve(PickupRuleManifest.PARSER));
        String addressText = Files.readString(root.resolve(PickupRuleManifest.ADDRESS));
        String sender = "보내는사람\n박영수 01000000002\n경기 시흥시 예시로 87\n";
        var collision = PickupText.parse(sender + "김철수 01000000002\n", rules);
        if (collision.fields().containsKey("s이름") || !collision.uncertain().contains("s이름"))
            throw new AssertionError("Equal confidence names must require review");
        var unknown = PickupText.parse(sender + "수제 작업도구", rules);
        if (rules.context.minProductScore() > 1 && (unknown.fields().containsKey("상품명")
                || !unknown.uncertain().contains("상품명"))) throw new AssertionError("Unknown product needs review");
        var protectedName = PickupText.parse("보내는사람\n이름: 박영수\n김철수 01000000002\n경기 시흥시 예시로 87", rules);
        if (rules.context.nameOrder().get(0).equals("label") && !"박영수".equals(protectedName.fields().get("s이름")))
            throw new AssertionError("Explicit name lost to lower-ranked candidate");
        if (rules.schema == PickupRules.CONTEXT_SCHEMA) {
            var changed = new JSONObject(parserText);
            changed.getJSONObject("context").put("minProductScore", 4);
            rejects(() -> PickupRules.read(changed.toString(), addressText));
            var unsafe = new JSONObject(parserText);
            unsafe.getJSONObject("context").getJSONArray("productSuffixes").put("(a+)+");
            rejects(() -> PickupRules.read(unsafe.toString(), addressText));
            var wrongTarget = new JSONObject(parserText);
            wrongTarget.getJSONObject("context").getJSONObject("requestAliases").put("문 앞", "임의 대상");
            rejects(() -> PickupRules.read(wrongTarget.toString(), addressText));
            rejects(() -> new PickupRuleManifest(Files.readString(root.resolve(PickupRuleManifest.MANIFEST)), "1.2.108"));
        }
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
        System.out.println(combinations + " contextual combinations passed");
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
