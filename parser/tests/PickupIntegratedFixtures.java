package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Host-only integration checks. All contact names and phone numbers are synthetic. */
public final class PickupIntegratedFixtures {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static final String BASE = "서울 중구 예시로 110";
    private static final String SENDER = "보내는 사람은 가상송민수입니다.\n연락처 010 - 0000 - 7100\n경기 시흥시 예시로 20";
    private static final String NAME = "가상수하(가상별칭) 님";
    private static final String PHONE = "010-0000-7200";
    private static final String RECIPIENT = NAME + "\n" + PHONE + "\n" + BASE;
    private static PickupRules rules;
    private static BatchPickupParser parser;

    public static void main(String[] args) throws Exception {
        Path at = Path.of(args[0]);
        rules = PickupRules.read(Files.readString(at.resolve("parser_rules.json")), Files.readString(at.resolve("address_rules.json")));
        parser = new BatchPickupParser(rules);
        contacts();
        batches();
        details();
        cargo();
        readiness();
        if (!failures.isEmpty()) throw new AssertionError(failures.size() + " failed checks:\n"
                + String.join("\n---\n", failures.subList(0, Math.min(failures.size(), 28))));
        System.out.println(checks + " integrated field, isolation, fare and model checks passed");
    }

    private static void contacts() {
        String[] lines = { NAME, "☎ 010 - 0000 - 7200", BASE };
        for (int[] order : new int[][]{{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}}) {
            String input = lines[order[0]] + "\n" + lines[order[1]] + "\n" + lines[order[2]] + "\n2층 201호";
            parity(input, Map.of("r이름", NAME, "r전화번호1", "01000007200", "r기본주소", BASE, "r상세주소", "2층 201호"));
        }
        for (String[] pair : new String[][]{{"★ 가상박준호","가상박준호"},{"[가상최민호]","가상최민호"},{"가상서민정♡","가상서민정"},
                {"배 성 민","배 성 민"},{"Avery Kim", "Avery Kim"},{"가상국제유통 주식회사","가상국제유통 주식회사"},
                {"가상임수현(가상임수민) 님","가상임수현(가상임수민) 님"},{"가상윤정희(가상윤정미) 고객님","가상윤정희(가상윤정미) 고객님"}})
            for (String join : List.of(" / ", ", ", "\n"))
                parity(pair[0] + join + PHONE + "\n" + BASE, Map.of("r이름", pair[1], "r전화번호1", "01000007200"));
        parity(BASE + " 가상정민수 귀하 " + PHONE, Map.of("r이름", "가상정민수 귀하", "r기본주소", BASE, "r전화번호1", "01000007200"));
        parity(BASE + "\n가상한정민 귀하\n" + PHONE, Map.of("r이름","가상한정민 귀하","r기본주소",BASE));
        for (String prefix : List.of("연락처 ", "휴대폰 ", "전화 ", "☎ ", "전화번호1: "))
            parity(NAME + "\n" + prefix + PHONE + "\n" + BASE, Map.of("r이름", NAME, "r전화번호1", "01000007200"));
        for (String lines2 : List.of(PHONE + "\n010-0000-7299", PHONE + " / 010-0000-7299",
                "전화번호1: " + PHONE + "\n전화번호2: 010-0000-7299")) {
            parity(NAME + "\n" + lines2 + "\n" + BASE,
                    Map.of("r이름",NAME,"r전화번호1","01000007200","r전화번호2","01000007299"));
        }
        parity(NAME + "\n" + PHONE + " / 02-000-7299\n" + BASE, Map.of("r전화번호2","020007299"));
        parity(NAME + "\n" + PHONE + "\n0502-0000-7299\n" + BASE, Map.of("r전화번호2","050200007299"));
        var doubleAtEnd = parser.parse(NAME + "\n" + BASE + "\n" + PHONE + "\n02-000-7299", false);
        check(doubleAtEnd.items().size() == 1 && "020007299".equals(doubleAtEnd.items().get(0).local("r전화번호2")), "adjacent numbers after address");
        parity(SENDER.replace("\n경기","\n전화번호2: 02-000-7199\n경기")
                + "\n받는분은 가상한수진 님입니다.\n" + PHONE + "\n전화번호2: 0502-0000-7299\n" + BASE,
                Map.of("s이름","가상송민수","s전화번호1","01000007100","s전화번호2","020007199",
                        "r이름","가상한수진 님","r전화번호1","01000007200","r전화번호2","050200007299"));
        parity(SENDER.replace("보내는 사람은","발송인은") + "\n수하인은 가상수민이에요.\n" + PHONE + "\n" + BASE,
                Map.of("s이름","가상송민수","r이름","가상수민"));
    }

    private static void batches() {
        String letters = "가나다라마바사아자차카타파하거너더러머버서";
        for (int count : new int[]{1, 2, 5, 10, 20, 21}) {
            for (String separator : List.of("\n", "\n\n", "\n---\n")) {
                var source = new StringBuilder("안녕하세요 기사님.\n오늘 택배 " + count + "건 부탁드립니다.\n");
                for (int i = 0; i < count; i++) {
                    String mark = letters.substring(i, i + 1);
                    String from = "보내는 사람: 가상발송" + mark + " 님\n010-0000-" + (7100+i) + "\n경기 시흥시 예시로 " + (50+i);
                    String to = (i % 3 == 0 ? "" : "받는 사람: ") + "가상받는" + mark + " 님\n010-0000-" + (7200+i)
                            + "\n서울 중구 예시로 " + (110+i);
                    if (i > 0) source.append(separator);
                    source.append(from).append("\n").append(to).append("\n상품명 휴대폰 케이스 2종 세트");
                }
                source.append("\n감사합니다.\n이상 ").append(count).append("건입니다.\n오늘도 수고하세요 기사님!");
                var result = parser.parse(source.toString(), false);
                check(result.items().size() == count && result.expectedCount() == count && result.errors().isEmpty(),
                        "isolated role blocks and metadata: "+count+"/"+separator.length()+" got "+result.items().size()+" "+result.errors());
                for (int i = 0; i < Math.min(count, result.items().size()); i++) {
                    var item = result.items().get(i);
                    String mark = letters.substring(i, i + 1);
                    check(item.local("s이름").equals("가상발송" + mark + " 님")
                            && item.local("s전화번호1").equals("0100000" + (7100+i))
                            && item.local("s기본주소").equals("경기 시흥시 예시로 " + (50+i))
                            && item.local("r이름").equals("가상받는" + mark + " 님")
                            && item.local("r전화번호1").equals("0100000" + (7200+i))
                            && item.local("r기본주소").equals("서울 중구 예시로 " + (110+i))
                            && item.local("상품명").equals("휴대폰 케이스 2종 세트"), "no field crosses a range " + i);
                }
                var model = new PickupBatch();
                check(model.add(result.items()) == (count <= 20), "atomic overflow " + count);
            }
        }
        var mixed = parser.parse(NAME + "\n" + PHONE + "\n" + BASE + "\n"
                + "010-0000-7211\n경기 시흥시 예시로 121\n가상경계\n010-0000-7212\n대전 서구 예시로 122", false);
        check(mixed.boundaryReview() && mixed.items().size() == 1
                && mixed.items().get(0).local("r이름").equals(NAME) && !mixed.excluded().isEmpty(), "ambiguous middle never merges two customers");
        check(parser.parse(PHONE, false).items().isEmpty(), "phone by itself is not an order");
    }

    private static void details() {
        String[][] unit = {{"102~1441","102동 1441호"},{"102/201","102동 201호"},{"103-1204","103동 1204호"},
                {"104 - 1502","104동 1502호"},{"105.703","105동 703호"},{"106,902","106동 902호"},{"107 1103","107동 1103호"},
                {"102-1203","102동 1203호"},{"108동1205","108동 1205호"},{"109 1301호","109동 1301호"},
                {"110동/1402호","110동 1402호"},{"111동~1503호","111동 1503호"},{"112동-1604호","112동 1604호"},
                {"113동.1705호","113동 1705호"},{"(114-1806)","114동 1806호"},{"115 동 1907 호","115동 1907호"},
                {"116동 0201호","116동 0201호"},{"117/0302호","117동 0302호"},{"118동 4층 403호","118동 4층 403호"},
                {"A동/502호","A동 502호"},{"B-603","B동 603호"},{"1층 안내실","1층 안내실"},
                {"2층 사무실","2층 사무실"},{"3층 사무실","3층 사무실"},{"/ 2층 201호","2층 201호"}};
        for (String[] pair : unit) {
            var result = parity(RECIPIENT + "\n" + pair[0], Map.of("r상세주소",pair[1]));
            check(!result.uncertain().contains("r상세주소"), "confident unit " + pair[0]);
        }
        for (String[] pair : new String[][]{unit[0], unit[2], unit[12], unit[17]})
            parity(RECIPIENT + " " + pair[0], Map.of("r기본주소",BASE,"r상세주소",pair[1]));
        for (String street : List.of("수원시 팔달구 효원로 241", "안양시 동안구 시민대로 235", "부천시 원미구 길주로 210"))
            parity(NAME + "\n" + PHONE + "\n" + street, Map.of("r기본주소", "경기 " + street));
        parity(NAME + "\n" + PHONE + "\n서울 강남구 학동로 426번지", Map.of("r기본주소","서울 강남구 학동로 426"));
        parity(NAME + "\n" + PHONE + "\n(14547) 서울 중구 세종대로110 (가상동, 가상건물)",
                Map.of("r기본주소","서울 중구 세종대로 110","r상세주소","(가상동, 가상건물)"));
        parity(NAME + "\n" + PHONE + "\n우편번호 14547 서울 중구 세종대로110",
                Map.of("r기본주소","서울 중구 세종대로 110"));
        parity(NAME + "\n" + PHONE + "\n서울 중구 세종대로110 우편번호 14547",
                Map.of("r기본주소","서울 중구 세종대로 110"));
        var parcel = PickupText.parse(NAME + "\n" + PHONE + "\n경기 시흥시 예시동 12-3\n103-1204", rules);
        check(parcel.uncertain().contains("r상세주소") && "103-1204".equals(parcel.fields().get("r상세주소")),
                "ambiguous parcel-adjacent pair preserved and not ready");
        var ambiguousRegion = PickupText.parse(NAME + "\n" + PHONE + "\n중구 예시로 110", rules);
        check(ambiguousRegion.uncertain().contains("r기본주소") && !"서울 중구 예시로 110".equals(ambiguousRegion.fields().get("r기본주소")),
                "district alone must not choose a province");
        var store = parity(BASE + " 가상약국 " + PHONE, Map.of("r기본주소",BASE,"r상세주소","가상약국"));
        check(!store.fields().containsKey("r이름"), "building/business suffix is not a recipient");
    }

    private static void cargo() {
        for (String[] pair : new String[][]{{"낚시용품 보내주세요.","낚시용품"},{"겨울옷입니다.","겨울옷"},
                {"휴대폰 케이스 2개 보내주세요.","휴대폰 케이스 2개"},{"상품명 의류","의류"},
                {"상품명 휴대폰 케이스 10개","휴대폰 케이스 10개"},{"상품명 휴대폰 케이스 블랙/화이트","휴대폰 케이스 블랙/화이트"},
                {"상품명 휴대폰 케이스 2종 세트","휴대폰 케이스 2종 세트"},{"상품명 아이폰 17 Pro Max 케이스","아이폰 17 Pro Max 케이스"},
                {"상품명 갤럭시 S26 케이스 (투명)","갤럭시 S26 케이스 (투명)"},{"상품명 강화유리 필름 3매","강화유리 필름 3매"},
                {"상품명 USB-C 케이블 1.5m","USB-C 케이블 1.5m"},{"상품명 충전기 2개 + 케이블 3개","충전기 2개 + 케이블 3개"},
                {"상품명 A4 복사용지 2500매","A4 복사용지 2500매"},{"상품명 생수 2L 6개","생수 2L 6개"},
                {"상품명 겨울 작업용 장갑 10켤레","겨울 작업용 장갑 10켤레"}}) {
            var result = parity(RECIPIENT + "\n" + pair[0], Map.of("상품명",pair[1]));
            check(!result.fields().containsKey("박스 수량"), "product constituent quantity is not packaging");
        }
        for (String[] price : new String[][]{{"3만 5천원","35000"},{"3.5만원","35000"},{"35천원","35000"},{"35000","35000"},
                {"1만5천원","15000"},{"12만5천원","125000"},{"9만9천9백원","99900"},{"5천5백원","5500"}})
            parity(RECIPIENT + "\n화물가액 " + price[0], Map.of("화물가액",price[1]));
        var noise = parity("안녕하세요 기사님.\n" + RECIPIENT + "\n주문번호 20261213001\n주문번호 A2026-0156\n"
                + "주문일 12월 13일\n우편번호 14547\n결제완료\n입금완료 35000원\n주문수량 3개\n"
                + "오후 3시 이전 발송 요청\n오늘 발송 부탁드립니다.\n감사합니다.",
                Map.of("r이름",NAME,"r전화번호1","01000007200","r기본주소",BASE));
        for (String field : List.of("상품명","화물가액","박스 수량","운임","r상세주소"))
            check(!noise.fields().containsKey(field), "metadata never becomes " + field);
        for (String[] request : new String[][]{{"문 앞에 놔주세요","집 앞에 놔주세요"},{"집 앞에 놓아주세요","집 앞에 놔주세요"},
                {"배송 전에 연락 부탁드립니다.","배송 전 연락바랍니다."},{"부재시 경비실에 맡겨주세요.","부재시 경비실에 맡겨주세요."},
                {"택배함에 넣어주세요.","택배함에 놔주세요"},{"부재시 문 앞에 부탁드려요.","부재시 집 앞에 놔주세요."},
                {"파손주의 부탁드립니다.","파손주의 부탁드립니다."}})
            parity(RECIPIENT + "\n2층 201호\n" + request[0], Map.of("r상세주소","2층 201호","배송요청사항",request[1]));
        parity(RECIPIENT + "\n상품명 쌀 20kg\n25kg 160cm 이하\n운임 8500원",
                Map.of("상품명","쌀 20kg","화물중량","20","박스 규격","25kg 160cm 이하","운임","8500"));
        for (String key : List.of("신선식품","신선식품 켜짐","신선식품 예","신선식품 O","신선식품 ON"))
            parity(RECIPIENT + "\n사과 + " + key, Map.of("상품명","사과","신선식품","예"));
        for (String key : List.of("신선식품 아님","신선식품 아니오","신선식품 꺼짐","신선식품 X","신선식품 OFF"))
            parity(RECIPIENT + "\n냉동식품 + " + key, Map.of("상품명","냉동식품","신선식품","아니오"));
        for (String key : List.of("특화 배송","특화배송","특화배송 켜짐","특화 배송 ON"))
            parity(RECIPIENT + "\n낚싯대 + " + key, Map.of("상품명","낚싯대","배송 유형","특화"));
        for (String key : List.of("일반 배송","특화 배송 아님","특화배송 꺼짐","특화 배송 OFF"))
            parity(RECIPIENT + "\n낚싯대 + " + key, Map.of("상품명","낚싯대","배송 유형","일반"));
        check(!PickupText.parse(RECIPIENT + "\n상품명 사과", rules).fields().containsKey("신선식품"), "never infer fresh flag from product");
        var common = parser.parse(RECIPIENT + "\n---\n공통 정보\n" + SENDER
                .replace("\n경기", "\n전화번호2: 02-000-7199\n경기") + "\n1층 관리실\n"
                + "상품명 겨울 작업용 장갑 10켤레\n화물가액은 건당 9만9천9백원입니다.\n"
                + "각 2박스입니다.\n공통 운임 착불 6700원\n공통 박스 규격: 25kg 160cm 이하\n"
                + "배송요청사항은 모두 경비실에 맡겨주세요.\n신선식품은 모두 예입니다.\n배송 유형은 모두 특화입니다.", false);
        var complete = new PickupBatch();
        check(common.errors().isEmpty() && common.items().size() == 1 && complete.add(common.items()),
                "common cargo and sender phone2 after recipient " + common.common() + " " + common.errors());
        if (!complete.items().isEmpty()) {
            var order = complete.items().get(0);
            for (var field : Map.ofEntries(Map.entry("s이름","가상송민수"), Map.entry("s전화번호1","01000007100"),
                    Map.entry("s전화번호2","020007199"), Map.entry("s기본주소","경기 시흥시 예시로 20"),
                    Map.entry("s상세주소","1층 관리실"), Map.entry("r이름",NAME), Map.entry("r전화번호1","01000007200"),
                    Map.entry("r기본주소",BASE), Map.entry("상품명","겨울 작업용 장갑 10켤레"), Map.entry("화물가액","99900"),
                    Map.entry("박스 수량","2"), Map.entry("운임구분","착불"), Map.entry("운임","6700"), Map.entry("박스 규격",PickupFare.SIZES[2]),
                    Map.entry("배송요청사항","경비실에 맡겨주세요."), Map.entry("신선식품","예"), Map.entry("배송 유형","특화")).entrySet()) {
                check(field.getValue().equals(complete.get(order, field.getKey())), "shared/local complete contract " + field.getKey());
                check(complete.origin(order, field.getKey()).equals(field.getKey().startsWith("r") ? "개별 · 문자 분석" : "공통 · 문자 분석"),
                        "shared/local exact origin " + field.getKey());
            }
            check(complete.selectedReady() == 1, "complete inherited fare and stock are eligible");
            order.edit("상품명","직접 수정"); complete.setCommon("상품명","공통 변경");
            check(complete.get(order, "상품명").equals("직접 수정"), "common change does not replace direct edit");
        }
    }

    private static void readiness() {
        var result = PickupText.parse(SENDER + "\n받는 사람:\n" + RECIPIENT + "\n상품명 서류", rules);
        var item = new PickupBatchItem(result, false);
        var model = new PickupBatch();
        model.add(List.of(item));
        check(model.issues(item).isEmpty(), "optional weight is not required");
        for (int i = 0; i < PickupFare.SIZES.length; i++) {
            int minimum = 4000 + i * 1000;
            model.setCommon("박스 규격", PickupFare.SIZES[i]);
            check(model.get(item, "운임").equals(Integer.toString(minimum)) && model.origin(item, "운임").equals("기본값"), "size-derived fare");
            item.edit("운임", Integer.toString(minimum - 1));
            check(model.issues(item).contains("운임") && model.get(item, "운임").equals(Integer.toString(minimum-1)), "below minimum remains explicit");
            item.edit("운임", Integer.toString(minimum + 1));
            check(!model.issues(item).contains("운임") && model.origin(item,"운임").equals("개별 · 직접 수정"), "exact won override");
            item.inherit("운임");
        }
        item.edit("박스 규격", PickupFare.SIZES[0]);
        item.edit("화물중량","20");
        check(model.issues(item).contains("박스 규격"), "overweight cannot become ready");
        item.inherit("화물중량");
        for (String falseName : List.of("주문번호 20261213001","휴대폰","전화","연락처","결제완료")) {
            item.edit("r이름", falseName);
            check(model.issues(item).contains("수하인 이름") && !model.missing(item,"수하인 이름"), "false name blocked: " + falseName);
        }
        item.edit("r이름","");
        check(model.missing(item,"수하인 이름"), "missing is not the same as uncertain");
        var sibling = new PickupBatchItem();
        sibling.selected = false;
        model.add(List.of(sibling));
        check(model.removeSelected() == 1 && model.items().equals(List.of(sibling)) && model.common("박스 규격").equals(PickupFare.SIZES[2]),
                "selected deletion preserves other entries and common values");
    }

    private static PickupText.Result parity(String input, Map<String, String> expected) {
        var direct = PickupText.parse(input, rules);
        var list = parser.parse(input, true);
        check(list.items().size() == 1, "single batch entry remains one: " + input + " -> " + direct.fields() + " " + list.errors());
        for (var entry : expected.entrySet()) {
            check(entry.getValue().equals(direct.fields().get(entry.getKey())) && !list.items().isEmpty()
                            && entry.getValue().equals(list.items().get(0).local(entry.getKey())),
                    "field " + entry.getKey() + " expected " + entry.getValue() + " but got " + direct.fields().get(entry.getKey()) + ": " + input);
        }
        return direct;
    }

    private static void check(boolean condition, String message) {
        if (!condition) failures.add(message);
        checks++;
    }
}
