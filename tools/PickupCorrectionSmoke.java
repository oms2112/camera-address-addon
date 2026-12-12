package org.delivery.overlaytest;
final class PickupCorrectionSmoke {
    static void eq(PickupText.Result result, String key, String expected) {
        if (!expected.equals(result.fields().get(key))) throw new AssertionError(key + " = " + result.fields().get(key) + " " + result);
    }
    public static void main(String[] args) {
        var sample = PickupText.parse("""
            기사님 안녕하세요
            보내는분 김민수 01000001234
            경기 시흥시 시청로 20
            받는분 박지훈 01000005678
            서울 중구 세종대로 110
            신발 5만원 선불이요
            아 그리고 선불말고 착불로 해주세요
            한박스 아니고 두박스입니다
            """);
        eq(sample, "화물가액", "50000");
        eq(sample, "상품명", "신발");
        eq(sample, "박스 수량", "2");
        eq(sample, "운임구분", "착불");
        eq(sample, "s기본주소", "경기 시흥시 시청로 20");
        eq(sample, "r기본주소", "서울 중구 세종대로 110");
        if (!sample.changes().containsKey("운임구분") || !sample.changes().containsKey("박스 수량")) throw new AssertionError(sample);
        var change = PickupText.parse("""
            수취인 홍가상 010.0000.0003 서울 중구 세종대로 110 101동 301호
            송하인 김가상 010 0000 0001 경기 시흥시 시청로 20
            수취인 301호 아니고 302호
            송하인 전화번호 010-0000-0001 말고 010-0000-0002
            착불 말고 선불
            화물가액 오만원
            """);
        eq(change, "r상세주소", "101동 302호");
        eq(change, "s전화번호1", "01000000002");
        eq(change, "화물가액", "50000");
        eq(change, "운임구분", "선불");
        if (!PickupText.parse("전화번호 정정 01000000002").uncertain().containsAll(java.util.List.of("s전화번호1","r전화번호1"))) throw new AssertionError();
        if (!PickupText.parse("서울 중구 세종대로 110").fields().isEmpty()) throw new AssertionError();
        eq(PickupText.parse("택배비는 받는 사람이 낼게요"), "운임구분", "착불");
        eq(PickupText.parse("제가 택배비 낼게요"), "운임구분", "선불");
        eq(PickupText.parse("수량 세 개\n화물가액 50,000원"), "박스 수량", "3");
        eq(PickupText.parse("화물가액 5만 원"), "화물가액", "50000");
        if (!"착불".equals(PickupText.resolve(sample, "운임구분", "", false, "선불"))) throw new AssertionError();
        if (!"선불".equals(PickupText.resolve(sample, "운임구분", "선불", true, "선불"))) throw new AssertionError();
        if (!"1".equals(PickupText.resolve(PickupText.parse("안녕하세요"), "박스 수량", "", false, "1"))) throw new AssertionError();
        eq(PickupText.parse("송하인 홍가상 01000000001\n경기 시흥시 시청로 20\n101동 301호"), "s상세주소", "101동 301호");
        System.out.println("Customer corrections and value precedence passed");
    }
}
