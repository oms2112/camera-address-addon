package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

/** Opt-in exact replay. Inputs stay out of Git and APKs. Only ordinals and failing field names are printed. */
public final class PickupReviewReplay {
    private static final List<String> DIFFERENCES = new ArrayList<>();
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path ruleDir = Path.of(args[0]);
        byte[] source = Files.readAllBytes(Path.of(args[1]));
        String raw = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .decode(java.nio.ByteBuffer.wrap(source)).toString();
        var expected = new JSONObject(Files.readString(Path.of(args[2])));
        String digest = hex(java.security.MessageDigest.getInstance("SHA-256").digest(source));
        if (!digest.equals(expected.getString("sourceSha256"))) throw new AssertionError("원문 SHA-256이 기준표와 다릅니다.");

        var manifest = new PickupRuleManifest(Files.readString(ruleDir.resolve(PickupRuleManifest.MANIFEST)), "1.3.0");
        var parser = ruleDir.resolve(PickupRuleManifest.PARSER);
        var address = ruleDir.resolve(PickupRuleManifest.ADDRESS);
        manifest.verify(PickupRuleManifest.PARSER, Files.readAllBytes(parser));
        manifest.verify(PickupRuleManifest.ADDRESS, Files.readAllBytes(address));
        PickupRules rules = PickupRules.read(Files.readString(parser), Files.readString(address));
        if (rules.version != manifest.version || rules.schema != manifest.schema)
            throw new AssertionError("규칙 버전 또는 스키마가 매니페스트와 다릅니다.");
        var result = new BatchPickupParser(rules).parse(raw, false);
        var batch = new PickupBatch();
        var orders = expected.getJSONArray("orders");
        check("전체 건수", orders.length(), result.items().size());
        check("선언 건수", expected.getInt("declaredCount"), result.expectedCount());
        check("검토 범위", expected.getInt("excludedRanges"), result.excluded().size());
        check("경계 확인 필요", expected.getBoolean("boundaryReview"), result.boundaryReview());
        check("최대 20건 목록", true, batch.add(result.items()));
        check("모델 입력 가능 건수", expected.getInt("ready"), (int) batch.selectedReady());
        var common = expected.getJSONObject("common");
        check("공통 정의 목록", keys(common), result.common().keySet());
        for (String key : keys(common)) check("공통 " + key, common.getString(key), result.common().get(key));

        var fields = new HashSet<String>();
        for (String field : PickupText.PARTY_FIELDS) for (String side : List.of("s", "r")) fields.add(side + field);
        fields.addAll(List.of(PickupBatch.CARGO));
        var orderTotal = java.math.BigInteger.ZERO;
        int previousEnd = 0;
        for (int i=0; i < Math.min(orders.length(), result.items().size()); i++) {
            var order = orders.getJSONObject(i);
            var item = result.items().get(i);
            String row = String.format("%02d ", i+1);
            if (order.has("anchorStart")) {
                var range = item.sourceRange;
                check(row + "원문 소속/중복 사용 금지", true, range != null
                        && range.start() >= previousEnd && range.end() <= raw.length()
                        && range.start() <= order.getInt("anchorStart") && range.end() >= order.getInt("anchorEnd"));
                if (range != null) previousEnd = range.end();
            }
            var effective = order.getJSONObject("fields");
            check(row + "정답 필드 목록", fields, keys(effective));
            for (String key : keys(effective).stream().sorted().toList())
                check(row + key, effective.getString(key), batch.get(item, key));
            var issueRows = order.getJSONArray("issues");
            var issues = new HashSet<String>();
            for (int j=0; j<issueRows.length(); j++) issues.add(issueRows.getString(j));
            check(row + "확인 필요 항목", issues, Set.copyOf(batch.issues(item)));
            var expectedSource = order.optJSONObject("origins");
            if (expectedSource != null)
                for (String key : keys(expectedSource).stream().sorted().toList())
                    check(row + key + " 출처", expectedSource.getString(key), batch.origin(item, key));
            var fare = batch.fares(item);
            check(row + "정산 운임", order.getString("settlement"), fare.total());
            if (!fare.total().isEmpty()) orderTotal = orderTotal.add(new java.math.BigInteger(fare.total()));
        }
        check("전체 운임(검토 대상의 원문 운임 포함)", expected.getString("orderTotal"), orderTotal.toString());
        if (expected.has("prepaid")) {
            var target = expected.getJSONObject("prepaid");
            var prepaid = batch.prepaid(item -> true);
            check("선불 건수", target.getInt("orders"), prepaid.orders());
            check("선불 박스 수", target.getInt("boxes"), prepaid.boxes());
            check("선불 정산 합계", target.getString("won"), prepaid.won());
            System.out.println("선불 정산 "+prepaid.orders()+"건 / "+prepaid.boxes()+"박스 / "+prepaid.won()+"원");
        }
        String summary = Path.of(args[1]).getFileName() + " · 규칙 v" + manifest.version + " / " + manifest.displayFingerprint()
                + " · 전체 " + result.items().size() + " · 입력 가능 " + batch.selectedReady()
                + " · 전체 운임 " + orderTotal + " · " + (checks-DIFFERENCES.size()) + "/" + checks + " 일치";
        System.out.println(summary);
        DIFFERENCES.forEach(diff -> System.out.println("  불일치 · " + diff));
        if (!DIFFERENCES.isEmpty()) throw new AssertionError(DIFFERENCES.size() + " exact replay checks failed");
    }

    private static Set<String> keys(JSONObject json) {
        var keys = new ArrayList<String>();
        json.keys().forEachRemaining(keys::add);
        return Set.copyOf(keys);
    }

    private static String hex(byte[] bytes) {
        var result = new StringBuilder();
        for(byte value: bytes) {
            result.append(Character.forDigit((value & 255) >>> 4, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }

    private static void check(String key, Object expected, Object actual) {
        checks++;
        if (!java.util.Objects.equals(expected, actual)) DIFFERENCES.add(key);
    }

    private PickupReviewReplay() {}
}
