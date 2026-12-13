package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class BatchPickupFixtures {
    private static int checks;
    private static final String NAMES = "가나다라마바사아자차카타파하거너더러머버서";

    public static void main(String[] args) throws Exception {
        verifyProvinceSelectionLabels();
        verifyFareAndAddress();
        Path root = Path.of(args[0]);
        var rules = PickupRules.read(Files.readString(root.resolve("parser_rules.json")),
                Files.readString(root.resolve("address_rules.json")));
        var parser = new BatchPickupParser(rules);
        verifyRecipientList(parser);
        verifyPhotoText(rules, parser);
        verifyNames(rules, parser);
        verifyMoneyBoundaries(rules, parser);
        verifyFreightLabels(rules, parser);
        for (int count : new int[]{2, 20, 21}) {
            var shared = parser.parse(group(count, true, false), false);
            check(shared.errors().isEmpty() && shared.items().size() == count && shared.confirmationRequired(), "shared " + count);
            var different = parser.parse(group(count, false, false), false);
            check(different.errors().isEmpty() && different.items().size() == count, "distinct " + count);
            for (int i = 0; i < count; i++) {
                check(shared.items().get(i).shared("s이름").equals("예시송가"), "shared sender isolated");
                check(different.items().get(i).local("s이름").equals("예시송" + NAMES.charAt(i)), "distinct sender isolated");
                check(different.items().get(i).local("r이름").equals("예시수" + NAMES.charAt(i)), "distinct recipient isolated");
                check(different.items().get(i).local("상품명").equals("낚시용품"), "cargo is not name");
            }
            var batch = new PickupBatch();
            check(batch.add(shared.items()) == (count <= 20), "atomic capacity");
            if (count == 21) check(batch.items().isEmpty() && batch.add(shared.items().subList(1, 21)), "manual overflow selection");
            var first = batch.items().get(0);
            var second = batch.items().get(1);
            first.edit("s이름", "직접송하");
            batch.setCommon("s이름", "공통송하");
            check(batch.get(first, "s이름").equals("직접송하") && batch.get(second, "s이름").equals("공통송하"),
                    "common sender override updates inherited records only");
        }
        var reversed = parser.parse(group(2, false, true), false);
        check(reversed.errors().isEmpty() && reversed.items().get(0).local("s이름").equals("예시송가"), "reverse order");
        var mixed = parser.parse(group(2, true, false) + "\n---\n" + sender(2) + receiver(2), false);
        check(mixed.errors().isEmpty() && mixed.items().size() == 3 && mixed.items().get(2).local("s이름").equals("예시송다"), "explicit mixed blocks");
        check(!parser.parse(group(2, true, false) + sender(2) + receiver(2), false).errors().isEmpty(), "ambiguous mixed blocks");
        check(!parser.parse("가상 고객 문구", false).errors().isEmpty(), "bulk missing labels");
        check(!parser.parse(group(2, false, false), true).errors().isEmpty(), "individual input does not merge");
        check(!parser.parse("보내는사람 " + "가".repeat(8_001), true).errors().isEmpty(), "no per-case truncation");
        var recipient = parser.parse(receiver(0), true);
        check(recipient.errors().isEmpty() && recipient.items().size() == 1, "individual recipient");
        var item = recipient.items().get(0);
        var batch = new PickupBatch();
        batch.add(List.of(item));
        check(batch.selectedReady() == 0, "missing sender");
        batch.setCommon("s이름", "예시송가");
        batch.setCommon("s전화번호1", phone(0));
        batch.setCommon("s기본주소", "경기 시흥시 예시로 20");
        batch.setCommon("상품명", "공통 상자");
        check(batch.selectedReady() == 1 && batch.get(item, "상품명").equals("낚시용품"), "common fills missing only");
        item.edit("s이름", "예시송나");
        batch.setCommon("s이름", "예시송다");
        check(batch.get(item, "s이름").equals("예시송나"), "manual override preserved");
        item.edit("s이름", "");
        check(batch.get(item, "s이름").isEmpty() && batch.selectedReady() == 0, "explicit blank stays blank");
        item.inherit("s이름");
        check(batch.get(item, "s이름").equals("예시송다"), "common restored explicitly");
        var duplicate = new PickupBatchItem(item);
        batch.add(List.of(duplicate));
        check(!batch.duplicate(item).isEmpty() && batch.selectedReady() == 0, "duplicate detected");
        item.reviewedDuplicate = batch.duplicate(item);
        check(batch.selectedReady() == 1, "duplicate explicitly acknowledged");
        batch.move(duplicate, -1);
        check(batch.items().get(1).id.equals(item.id) && batch.items().get(0).id.equals(duplicate.id), "stable IDs on reorder");
        batch.remove(duplicate);
        check(batch.items().get(0).id.equals(item.id) && batch.selectedReady() == 1, "deletion isolates records");
        batch.selectAll(false);
        check(batch.selectedReady() == 0, "unselect all");
        batch.selectAll(true);
        check(batch.selectedReady() == 1, "select all");
        check(!parser.parse("알 수 없는 문구", true).errors().isEmpty() && batch.items().size() == 1, "failure preserves list");
        System.out.println(checks + " batch checks passed");
    }

    private static void verifyRecipientList(BatchPickupParser parser) {
        String[] names = {"가상가", "가상나(추가나)", "가상다", "가상라", "가상마",
                "가상바", "가상사", "가상아", "Avery Kim", "남궁가상차"};
        String[] detail = {"101동 201호", "(가상빌라) 102호", "204동502호", "4층 가상상점", "가상건물 501호",
                "(가상아파트) 6층", "701동 702호", "가상빌딩 8층", "901동901호", "지하1층 가상상점"};
        var lines = new java.util.ArrayList<String>();
        var expected = new java.util.ArrayList<String>();
        for (int i = 1; i <= 10; i++) {
            String num = i == 7 ? "0502-000-0007" : String.format(java.util.Locale.ROOT, "010-0000-%04d", i);
            expected.add(PickupText.normalizedPhone(num));
            String address = "경기 시흥시 예시로 " + (100 + i) + " " + detail[i - 1];
            String name = names[i - 1];
            String text = switch (i) {
                case 1 -> name + " 님 (10001) " + address + " " + num;
                case 2 -> name + " 고객님 (10002) " + address + " " + num;
                case 3 -> name + "\t10003\t" + address + "\t" + num.replace('-', '\t');
                case 4 -> name + "   " + num + "   " + address;
                case 5 -> name + "\n(10005)\n" + address + "\n" + num;
                case 8 -> "성명: " + name + "\n주소: " + address + "\n연락처: " + num;
                case 9 -> name + " " + num + "\n" + address;
                case 10 -> name + "\n" + address.substring(0, address.lastIndexOf(detail[i - 1])).trim()
                        + "\n" + detail[i - 1] + "\n" + num;
                default -> name + " " + address + " " + num;
            };
            lines.add(text);
            if (i == 2 || i == 5 || i == 7) lines.add("---");
        }
        String source = "받는 사람\t우편번호\t주소\t전화번호\n" + String.join("\n", lines);
        for (String input : List.of(source, source.replace("\n---", ""), source.replace("\n", "\r\n"))) {
            var list = parser.parse(input, false);
            check(list.items().size() == 10 && list.recipientList() && list.confirmationRequired(), "recipient list exactly ten");
            check(list.errors().isEmpty(), "complete list needs role confirmation only");
            var batch = new PickupBatch();
            check(batch.add(list.items()), "list added");
            check(batch.selectedReady() == 0, "no automated registration with unfilled sender/cargo");
            batch.setCommon("s이름", "예시송가");
            batch.setCommon("s전화번호1", phone(0));
            batch.setCommon("s기본주소", "경기 시흥시 예시로 20");
            batch.setCommon("상품명", "가상상품");
            batch.setCommon(PickupFare.FIELD, "5250");
            for (int i = 0; i < 10; i++) {
                var item = list.items().get(i);
                String expectedName = names[i] + (i == 0 ? " 님" : i == 1 ? " 고객님" : "");
                check(item.local("r이름").equals(expectedName), "recipient name " + i);
                check(item.local("r전화번호1").equals(expected.get(i)), "recipient phone " + i);
                check(item.local("r기본주소").equals("경기 시흥시 예시로 " + (101+i)), "postal excluded " + i);
                check(item.local("r상세주소").equals(detail[i]), "preserved detail " + i);
                check(!item.explicit("상품명") && !item.explicit("s이름") && batch.duplicate(item).isEmpty(), "no fabrication or duplicate " + i);
                check(batch.get(item, "상품명").equals("가상상품") && batch.get(item, PickupFare.FIELD).equals("5250"), "common cargo and fare " + i);
            }
            check(batch.selectedReady() == 10, "common information makes complete rows ready");
        }
        var partial = parser.parse("가상가 경기 시흥시 예시로 101 701호 010-0000-0001\n가상나 경기 시흥시 예시동 012-0123 3층", false);
        check(partial.items().size() == 2 && !partial.errors().isEmpty(), "partial row does not block complete row");
        check(partial.items().get(1).local("r전화번호1").isEmpty(), "parcel number is not a phone");
        check(partial.items().get(1).local("r상세주소").equals("3층"), "partial detail preserved");
        check(parser.parse(receiver(0) + receiver(1), false).items().size() == 2, "explicit recipient-only list");
        var building = parser.parse("가상빌라 (12345) 경기 시흥시 예시로 20 3층 010-0000-0099", false);
        check(building.items().size() == 1 && building.items().get(0).local("r이름").isEmpty(), "building is not a name");
    }

    private static void verifyPhotoText(PickupRules rules, BatchPickupParser parser) {
        String normalized = PickupImportText.normalized("""
                * 12/13 오후 3:50
                받는분: 가상수하 님

                010.0000-0001
                전북 전주시 예시동 123-45 가상부동산 (예시로 84)

                보내는분님 : 가상송하
                010-0000.0002
                택배 메모
                운임: 5,250원
                """);
        var result = PickupText.parse(normalized, rules);
        check("가상수하 님".equals(result.fields().get("r이름")), "photo recipient honorific preserved");
        check("가상송하".equals(result.fields().get("s이름")), "photo sender alias");
        check("01000000001".equals(result.fields().get("r전화번호1"))
                && "01000000002".equals(result.fields().get("s전화번호1")), "photo mixed phone separators");
        check("전북 전주시 예시동 123-45".equals(result.fields().get("r기본주소"))
                && "가상부동산 (예시로 84)".equals(result.fields().get("r상세주소")), "photo preserves alternate address");
        check(!result.fields().containsKey("s기본주소") && !result.fields().containsKey("상품명"), "photo missing fields not invented");
        check("5250".equals(result.fields().get("운임")), "photo explicitly labeled exact fare");
        var singleImageList = parser.parse("가상수하 (12345) 서울 강남구 예시로 13 301호 010-0000-0001\n"
                + "상품명: 가상서류\n운임: 5,250원\n"
                + "가상하나 (12346) 서울 강남구 예시로 14 302호 0502.000-0002", false);
        check(singleImageList.items().size() == 2 && singleImageList.items().get(0).local("운임").equals("5250")
                && singleImageList.items().get(0).local("상품명").equals("가상서류")
                && singleImageList.items().get(1).local("운임").isEmpty(), "photo rows keep individual cargo");
    }

    private static void verifyNames(PickupRules rules, BatchPickupParser parser) {
        for (String name : List.of("가상수 님", "가상수(별칭) 고객님", "남궁가상 귀하", "가상인 씨",
                "Avery  Kim (A. Kim) 님", "(주) 예시 물류", "예시부동산", "Ａｌｅｘ　Ｋｉｍ 고객님")) {
            String body = name + " (12345) 경기 시흥시 예시로 100 2층 010-0000-0007";
            var bulk = parser.parse(body + "\n가상받는 님 경기 시흥시 예시로 101 3층 010-0000-0008", false);
            check(bulk.items().size() == 2 && bulk.items().get(0).local("r이름").equals(name), "preserve bulk name " + name);
            String labeled = "받는 사람: " + body;
            var single = PickupText.parse(labeled, rules);
            check(name.equals(single.fields().get("r이름")), "preserve single name " + name);
            var imported = PickupText.parse(PickupImportText.normalized(labeled), rules);
            check(name.equals(imported.fields().get("r이름")), "preserve photo/shared name " + name);
            check("01000000007".equals(imported.fields().get("r전화번호1")), "phone unchanged " + name);
        }
        var priority = PickupText.parse("받는 사람: 가상  대표 님\n다른이름\n경기 시흥시 예시로 100\n010-0000-0007", rules);
        check("가상  대표 님".equals(priority.fields().get("r이름")), "role name has priority and spaces stay literal");
        var splitLabel = PickupText.parse("받는 사람\n이름: 예시 물류 귀하 (12345) 경기 시흥시 예시로 100\n전화번호: 010-0000-0007", rules);
        check("예시 물류 귀하".equals(splitLabel.fields().get("r이름"))
                && "경기 시흥시 예시로 100".equals(splitLabel.fields().get("r기본주소")), "labeled name before zip with phone on separate line");
    }

    private static void verifyMoneyBoundaries(PickupRules rules, BatchPickupParser parser) {
        String party = "받는 사람: 가상수하 님 010-0000-0007\n";
        String prefix = "전북 전주시 완산구 가상동 ";
        for (String address : List.of("849-75 만주부동산", "123-50 만수빌라", "100-20 천일빌딩",
                "75 만석아파트", "50 만물상회", "100 천사마트", "61 103동 1301호",
                "849-75 가상상호 (가상로 84)")) {
            String raw = party + prefix + address;
            for (String text : List.of(raw, PickupImportText.normalized(raw))) {
                var result = PickupText.parse(text, rules);
                check(!result.fields().containsKey("화물가액") && !result.fields().containsKey("운임")
                        && !result.uncertain().contains("화물가액") && !result.uncertain().contains("운임"), "address is not amount");
                check("가상수하 님".equals(result.fields().get("r이름"))
                        && "01000000007".equals(result.fields().get("r전화번호1"))
                        && result.fields().containsKey("r기본주소"), "contact fields retained");
                var item = parser.parse(text, true).items().get(0);
                var batch = new PickupBatch();
                check(batch.get(item, "화물가액").equals("400000") && batch.get(item, "운임").equals("4000")
                        && batch.origin(item, "화물가액").equals("기본값") && batch.origin(item, "운임").equals("기본값"), "defaults and origins");
                check(PickupText.resolve(result, "화물가액", "222000", true, "400000").equals("222000"), "manual declaration unchanged");
            }
        }
        for (String line : List.of(prefix + "\n849-75 만주부동산 (가상로 84)",
                "서울 중구 가상로 75 만석빌라 (가상동 76-25)",
                "전북 전주시 완산구 가상동 849-75\n75 만수빌라")) {
            var result = PickupText.parse(party + line, rules);
            check(!result.fields().containsKey("화물가액") && !result.fields().containsKey("운임"), "address alternate or continuation protected");
        }
        for (String label : List.of("화물가액 75만", "물품가액 75만원", "상품가격 750,000원", "물건값 75만원")) {
            for (String join : List.of("\n", " ")) {
                var result = PickupText.parse(party + prefix + "849-75 만주부동산 (가상로 84)" + join + label, rules);
                check("750000".equals(result.fields().get("화물가액")), "actual explicit value with address " + label);
            }
        }
        for (String fee : List.of("운임 5,250원", "착불 5천원", "선불 4천원")) {
            String expected = fee.startsWith("운임") ? "5250" : fee.startsWith("착불") ? "5000" : "4000";
            var result = PickupText.parse(party + prefix + "849-75 만주부동산\n" + fee, rules);
            check(expected.equals(result.fields().get("운임")) && !result.fields().containsKey("화물가액"), "freight purpose " + fee);
        }
        var combined = PickupText.parse("운임 5,250원\n화물가액 75만", rules);
        check("5250".equals(combined.fields().get("운임")) && "750000".equals(combined.fields().get("화물가액")), "separate fare and cargo value");
        check(!PickupText.parse("75만", rules).fields().containsKey("화물가액"), "standalone amount purpose unconfirmed");
        check(!PickupText.parse("75만원 선불", rules).fields().containsKey("화물가액"), "amount before payment mode alone not assumed to be cargo");
        var recipients = parser.parse("가상수하 님 (01234) " + prefix + "849-75 만주부동산 010-0000-0007\n"
                + "가상수취 서울 중구 가상로 75 만석빌라 010-0000-0008\n물건값 75만원\n운임 5,250원", false);
        check(recipients.items().size() == 2 && !recipients.items().get(0).explicit("화물가액")
                && "750000".equals(recipients.items().get(1).local("화물가액"))
                && "5250".equals(recipients.items().get(1).local("운임")), "bulk recipient values remain with correct row");
    }

    private static void verifyFreightLabels(PickupRules rules, BatchPickupParser parser) {
        String[][] cases = {
                {"운임: 선불 4,000원", "4000", "선불"}, {"운임: 착불 5,250원", "5250", "착불"},
                {"운임: 선불 4,321원", "4321", "선불"}, {"운임: 착불 6,700원", "6700", "착불"},
                {"운임: 선불 4,500원", "4500", "선불"}, {"운임: 4000원 선불", "4000", "선불"},
                {"택배비: 착불 5000원", "5000", "착불"}, {"배송비: 5천원 착불", "5000", "착불"},
                {"선불 4천원", "4000", "선불"}, {"착불 5천원", "5000", "착불"},
                {"운임구분: 착불", null, "착불"}, {"운임: 5250원", "5250", null},
                {"운임：착불5,251원", "5251", "착불"}, {"배송비: 4,321원착불", "4321", "착불"},
                {"운임: 현불, 4321", "4321", "선불"}, {"운임구분: 착불\n운임: 5251", "5251", "착불"},
                {"배송비: 수취인 부담 5천원", "5000", "착불"}
        };
        for (String[] row : cases) {
            String text = "받는 사람: 가상수하 귀하 010-0000-0006\n"
                    + "전북 전주시 완산구 가상동 849-75 만주부동산 (가상로 84)\n" + row[0];
            for (String source : List.of(text, PickupImportText.normalized(text))) {
                var single = PickupText.parse(source, rules);
                check(java.util.Objects.equals(single.fields().get("운임"), row[1])
                        && java.util.Objects.equals(single.fields().get("운임구분"), row[2])
                        && !single.uncertain().contains("운임") && !single.uncertain().contains("운임구분")
                        && !single.fields().containsKey("화물가액"), "single freight fields " + row[0]);
                var item = parser.parse(source, true).items().get(0);
                var batch = new PickupBatch();
                check(batch.get(item, "운임").equals(row[1] == null ? "4000" : row[1])
                        && batch.get(item, "운임구분").equals(row[2] == null ? "선불" : row[2]),
                        "individual batch freight fields " + row[0]);
            }
        }

        var inline = PickupText.parse("김치10kg 5만원 택배비 착불 5000원", rules);
        check("김치".equals(inline.fields().get("상품명")) && "50000".equals(inline.fields().get("화물가액"))
                && "5000".equals(inline.fields().get("운임")) && "착불".equals(inline.fields().get("운임구분")),
                "cargo, declared value and inline freight stay separate");
        var invalid = PickupText.parse("운임: 착불 5,25원", rules);
        check("착불".equals(invalid.fields().get("운임구분")) && invalid.uncertain().contains("운임")
                && !invalid.fields().containsKey("화물가액"), "bad amount retains independent payment mode");
        var conflicting = PickupText.parse("운임: 선불 5,250원 착불", rules);
        check("5250".equals(conflicting.fields().get("운임")) && conflicting.uncertain().contains("운임구분"),
                "conflicting payment modes never silently default to prepaid");
        var conflictingRows = PickupText.parse("운임: 착불 5,250원\n운임: 착불 5,251원", rules);
        check(conflictingRows.uncertain().contains("운임") && "착불".equals(conflictingRows.fields().get("운임구분")),
                "conflicting amounts stay uncertain");
        for (String badAmount : List.of("운임: -5250원 착불", "운임: 5.25원 착불",
                "운임: (12345) 착불", "운임: 010-0000-1234 착불")) {
            var reviewed = PickupText.parse(badAmount, rules);
            check(!reviewed.fields().containsKey("운임") && reviewed.uncertain().contains("운임"),
                    "unvalidated number cannot become freight");
        }

        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            body.append("가상수하").append(NAMES.charAt(i)).append(" 님 (01234) 서울 중구 가상로 ")
                    .append(101 + i).append(" 102동 201호 ").append(phone(i + 5)).append('\n')
                    .append("상품명: 가상검증서류0").append(i + 1).append('\n');
            if (i < 4) body.append("화물가액: ").append((i + 1) * 5).append("만원\n");
            if (i == 3) body.append("• ");
            body.append(cases[i][0]).append('\n');
            if (i % 2 == 1) body.append("---\n");
        }
        var parsed = parser.parse(body.toString(), false);
        check(parsed.errors().isEmpty() && parsed.items().size() == 5, "five role-free freight cases remain separate");
        var batch = new PickupBatch();
        batch.add(parsed.items());
        batch.setCommon("s이름", "가상송하");
        batch.setCommon("s전화번호1", phone(0));
        batch.setCommon("s기본주소", "경기 시흥시 가상로 20");
        batch.setCommon("운임구분", "선불");
        batch.setCommon("운임", "9999");
        int total = 0;
        for (int i = 0; i < 5; i++) {
            var item = batch.items().get(i);
            check(batch.get(item, "운임").equals(cases[i][1]) && batch.get(item, "운임구분").equals(cases[i][2])
                    && batch.get(item, "화물가액").equals(i == 4 ? "400000" : Integer.toString((i + 1) * 50_000)),
                    "batch fare, COD, and declared amount not overwritten row " + i);
            total += Integer.parseInt(batch.get(item, "운임"));
        }
        check(total == 24_771 && batch.selectedReady() == 5, "five ready items, exact total fare");
        var edited = batch.items().get(1);
        edited.edit("운임", "5261");
        batch.setCommon("운임", "4000");
        check(batch.get(edited, "운임").equals("5261"), "manually edited fare beats common fare");
        check(PickupText.resolve(PickupText.parse(cases[1][0], rules), "운임", "5261", true, "4000").equals("5261"),
                "reanalysis preserves manual single fare");
    }

    private static void verifyFareAndAddress() {
        var batch = new PickupBatch();
        var item = new PickupBatchItem();
        check(batch.get(item, PickupFare.FIELD).equals("4000"), "default fare");
        check(!PickupFare.validDeclaredValue("9,999원"), "declared value below minimum blocked");
        check(PickupFare.validDeclaredValue("10,000원"), "declared value minimum accepted");
        check(PickupFare.cleared(""), "empty base allows new digits");
        check(PickupFare.cleared("0원"), "vendor zero placeholder permits new fare");
        check(!PickupFare.cleared("4,000"), "uncleared base blocks new digits");
        check(!PickupFare.cleared("-"), "non-numeric text is not an empty fare");
        for (String amount : List.of("4300", "4500", "5250", "6700", "1", "12345678901234567890")) {
            check(PickupFare.displayedDigits(PickupFare.display(amount)).equals(amount), "exact fare round trip");
        }
        for (String invalid : List.of("-1", "1.5", "금액", "4,30", "")) {
            check(PickupFare.digits(invalid).isEmpty(), "invalid fare");
        }
        batch.setCommon(PickupFare.FIELD, "4300");
        check(batch.get(item, PickupFare.FIELD).equals("4300"), "common fare");
        item.edit(PickupFare.FIELD, "5250");
        batch.setCommon(PickupFare.FIELD, "6700");
        check(batch.get(item, PickupFare.FIELD).equals("5250"), "manual fare survives common change");
        item.inherit(PickupFare.FIELD);
        check(batch.get(item, PickupFare.FIELD).equals("6700"), "common fare restored");

        String base = "전북 전주시 완산구 예시동";
        String alternateBase = "전북특별자치도 전주시 완산구 예시동";
        var parcel = PickupAddress.parse(base + " 849-75");
        check("849-75 예시 부동산".equals(PickupAddress.merge(parcel, alternateBase, "849-75", "예시 부동산")), "parcel with business");
        check("849-75 예시 부동산".equals(PickupAddress.merge(parcel, alternateBase, "849-75", "849-75 예시 부동산")), "deduplicate hydrated parcel");
        for (String alternate : List.of("예시로 84", "예시 부동산 (예시로 84)", "예시 부동산 (예시로 84", "예시로84")) {
            check(PickupAddress.merge(parcel, base, "849-75", alternate) == null, "unverified alternate is blocked");
        }
        String both = "예시 부동산 (예시로 84";
        check("예시 부동산".equals(PickupAddress.verifiedParcelDetail(parcel, both,
                "전북특별자치도 전주시 완산구 예시로 84")), "confirmed paired road removes only alternate");
        check(both.equals(PickupAddress.verifiedParcelDetail(parcel, both,
                "전북 전주시 완산구 예시로 85")), "different paired number preserves original");
        check(PickupAddress.merge(parcel, base, "849-76", "예시 부동산") == null, "wrong minor parcel");
        var mountain = PickupAddress.parse(base + " 산 23-4");
        check("산 23-4 예시 펜션".equals(PickupAddress.merge(mountain, base, "산 23-4", "산23-4 예시 펜션")),
                "hydrated mountain parcel");
    }

    private static void verifyProvinceSelectionLabels() {
        List<String> choices = List.of("서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기",
                "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주");
        List<String> customerLabels = List.of("서울특별시", "부산광역시", "대구광역시", "인천광역시", "광주광역시",
                "대전광역시", "울산광역시", "세종특별자치시", "경기도", "강원도", "충청북도", "충청남도",
                "전북특별자치도", "전라남도", "경상북도", "경상남도", "제주도");
        for (int i = 0; i < choices.size(); i++) {
            String target = choices.get(i);
            var expected = PickupAddress.parse(customerLabels.get(i) + " 예시시 예시로 10");
            check(expected != null && choices.stream().filter(label -> PickupAddress.provinceLabel(expected, label))
                    .toList().equals(List.of(target)), "exact province option " + target);
        }
    }

    private static String sender(int i) {
        return "보내는사람 예시송" + NAMES.charAt(i) + " " + phone(i) + "\n경기 시흥시 예시로 20\n";
    }
    private static String receiver(int i) {
        return "받는사람 예시수" + NAMES.charAt(i) + " " + phone(i + 100) + "\n서울 강남구 예시로 110\n낚시용품\n";
    }
    private static String group(int count, boolean shared, boolean reversed) {
        var lines = new StringBuilder(shared ? sender(0) : "");
        for (int i = 0; i < count; i++)
            lines.append(shared ? receiver(i) : reversed ? receiver(i) + sender(i) : sender(i) + receiver(i));
        return lines.toString();
    }
    private static String phone(int i) { return "0100000" + (3000 + i); }
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
}
