package org.delivery.overlaytest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.delivery.overlaytest.CodLedger.*;

public final class CodLedgerFixtures {
    public static void main(String[] args) throws Exception {
        // 화물추적 page as laid out on a 1080-wide screen (made-up customer).
        var page = new ArrayList<Item>();
        page.add(new Item("화물추적", 400, 60, 680, 140));
        page.add(new Item("운송장번호", 30, 220, 200, 270));
        page.add(new Item("1234-5678-9012", 260, 200, 930, 290));
        page.add(new Item("보내는 사람", 30, 400, 240, 460));
        page.add(new Item("보내는상회", 300, 400, 500, 460));
        page.add(new Item("전화번호1", 30, 520, 200, 570));
        page.add(new Item("010-1111-2222", 300, 520, 600, 570));
        page.add(new Item("원본", 30, 700, 120, 750));
        page.add(new Item("서울 중구 보내는길 1", 300, 700, 860, 750));
        page.add(new Item("받는사람", 30, 1050, 200, 1110));
        page.add(new Item("홍길동", 290, 1050, 400, 1110));
        page.add(new Item("전화번호1", 30, 1170, 200, 1220));
        page.add(new Item("0502-1234-5678", 290, 1170, 600, 1220));
        page.add(new Item("전화번호2", 30, 1270, 200, 1320));
        page.add(new Item("0502-8765-4321", 290, 1270, 600, 1320));
        page.add(new Item("원본", 30, 1370, 120, 1420));
        page.add(new Item("경기 시흥시 월곶동 1-2 101동 501호", 290, 1370, 860, 1470));
        page.add(new Item("주소 번역", 880, 1370, 1050, 1420));
        page.add(new Item("지번", 30, 1500, 120, 1550));
        page.add(new Item("경기 시흥시 월곶동 1-2", 290, 1500, 860, 1550));
        page.add(new Item("상품명", 30, 1830, 160, 1880));
        page.add(new Item("[브랜드]참깨 드레싱[1개]", 290, 1830, 900, 1880));
        page.add(new Item("수량", 30, 1920, 120, 1970));
        page.add(new Item("1", 290, 1920, 320, 1970));
        page.add(new Item("운임구분", 30, 2010, 200, 2060));
        page.add(new Item("착불", 290, 2010, 380, 2060));
        page.add(new Item("운임", 30, 2100, 120, 2150));
        page.add(new Item("2,500원", 290, 2100, 450, 2150));
        page.add(new Item("요청사항", 30, 2260, 200, 2310));
        page.add(new Item("문 앞", 290, 2260, 400, 2310));
        // 배달 상세정보 (from the delivery list), 1080 wide, made-up customer: plain 전화번호 labels,
        // 수량 and 운임구분 on one row, map icons beside the addresses, a bare 운임 amount.
        var detail = new ArrayList<Item>();
        detail.add(new Item("배달 상세정보", 370, 50, 710, 130));
        detail.add(new Item("송장번호", 30, 200, 190, 260));
        detail.add(new Item("9876-5432-1098", 300, 200, 610, 260));
        detail.add(new Item("보내는사람", 30, 340, 210, 400));
        detail.add(new Item("가상상회", 280, 340, 480, 400));
        detail.add(new Item("전화번호", 30, 450, 165, 500));
        detail.add(new Item("02-111-2222", 280, 450, 510, 500));
        detail.add(new Item("전화번호", 980, 440, 1050, 510));
        detail.add(new Item("전화번호", 30, 550, 165, 600));
        detail.add(new Item("원본", 30, 640, 100, 690));
        detail.add(new Item("서울 중구 보내는길 1", 280, 640, 900, 690));
        detail.add(new Item("지도", 980, 630, 1050, 700));
        detail.add(new Item("받는사람", 30, 1080, 180, 1140));
        detail.add(new Item("김가상", 280, 1080, 400, 1140));
        detail.add(new Item("전화번호", 30, 1200, 165, 1250));
        detail.add(new Item("010-0000-1234", 280, 1200, 540, 1250));
        detail.add(new Item("전화번호", 980, 1190, 1050, 1260));
        detail.add(new Item("전화번호", 30, 1300, 165, 1350));
        detail.add(new Item("원본", 30, 1390, 100, 1440));
        detail.add(new Item("경기 가상시 가상동 1-2 (가상빌딩) 2층", 280, 1390, 930, 1460));
        detail.add(new Item("지도", 980, 1380, 1050, 1450));
        detail.add(new Item("지번", 30, 1510, 100, 1560));
        detail.add(new Item("경기 가상시 가상동 (가상빌딩) 2층", 280, 1510, 930, 1560));
        detail.add(new Item("상품명", 30, 1800, 140, 1850));
        detail.add(new Item("가상 미스트 200ml", 280, 1800, 930, 1850));
        detail.add(new Item("수량운임", 30, 1910, 175, 1960));
        detail.add(new Item("수량", 30, 2020, 100, 2070));
        detail.add(new Item("1", 280, 2020, 300, 2070));
        detail.add(new Item("운임구분", 540, 2020, 680, 2070));
        detail.add(new Item("착불", 790, 2020, 860, 2070));
        detail.add(new Item("운임", 30, 2120, 100, 2170));
        detail.add(new Item("2,550", 280, 2120, 380, 2170));
        detail.add(new Item("인수자", 30, 2220, 130, 2270));
        detail.add(new Item("배송요청사항", 30, 2400, 245, 2450));
        var fromDetail = parse(detail);
        equal("1", fromDetail.quantity());
        equal("9876-5432-1098", fromDetail.waybill());
        equal("김가상", fromDetail.name());
        equal("010-0000-1234", fromDetail.phone1());
        equal("", fromDetail.phone2());
        equal("경기 가상시 가상동 1-2 (가상빌딩) 2층", fromDetail.address());
        equal("가상 미스트 200ml", fromDetail.product());
        equal(true, fromDetail.cod());
        equal(2550, fromDetail.fare());

        // Field 12-22 (화물추적 scrolled to the top): rows below the view report one zero-height box.
        var collapsed = new ArrayList<Item>(page.subList(0, 22));
        collapsed.add(new Item("수량", 25, 2171, 284, 2205));
        collapsed.add(new Item("1", 292, 2171, 1051, 2205));
        collapsed.add(new Item("운임구분", 25, 2205, 284, 2205));
        collapsed.add(new Item("착불", 292, 2205, 1051, 2205));
        collapsed.add(new Item("운임", 25, 2205, 284, 2205));
        collapsed.add(new Item("2,550원", 292, 2205, 1051, 2205));
        collapsed.add(new Item("요청사항", 25, 2205, 284, 2205));
        collapsed.add(new Item("인수자", 25, 2205, 284, 2205));
        collapsed.add(new Item("화물정보", 0, 1926, 1080, 2070));
        var folded = parse(collapsed);
        equal(true, folded.cod());
        equal(2550, folded.fare());
        equal("1", folded.quantity());
        equal("홍길동", folded.name());

        // Field 12-22 structure of 배달 상세정보: each row arrives as one joined text.
        var joined = new ArrayList<Item>();
        joined.add(new Item("배달 상세정보", 25, 141, 1054, 222));
        joined.add(new Item("닫기", 978, 135, 1054, 239));
        joined.add(new Item("송장번호", 25, 290, 196, 354));
        joined.add(new Item("9876-5432-1098", 194, 290, 610, 354));
        joined.add(new Item("보내는사람가상상회", 25, 411, 1054, 503));
        joined.add(new Item("전화번호", 25, 543, 163, 599));
        joined.add(new Item("02-111-2222", 278, 543, 511, 599));
        joined.add(new Item("전화번호", 978, 534, 1054, 607));
        joined.add(new Item("전화번호", 25, 613, 1054, 714));
        joined.add(new Item("원본", 25, 726, 98, 782));
        joined.add(new Item("서울 중구 보내는길 1", 278, 726, 874, 782));
        joined.add(new Item("받는사람김가상", 25, 1091, 1054, 1184));
        joined.add(new Item("전화번호", 25, 1223, 163, 1280));
        joined.add(new Item("0502-1234-5678", 278, 1223, 551, 1280));
        joined.add(new Item("전화번호", 978, 1212, 1054, 1288));
        joined.add(new Item("전화번호", 25, 1322, 163, 1378));
        joined.add(new Item("0502-8765-4321", 278, 1322, 551, 1378));
        joined.add(new Item("전화번호", 978, 1313, 1054, 1386));
        joined.add(new Item("원본", 25, 1403, 98, 1460));
        joined.add(new Item("경기 가상시 가상동 1-2 101동 501호", 278, 1403, 942, 1516));
        joined.add(new Item("지도", 978, 1409, 1054, 1485));
        joined.add(new Item("지번", 25, 1527, 98, 1583));
        joined.add(new Item("경기 가상시 가상동 1-2", 278, 1527, 942, 1637));
        joined.add(new Item("상품명가상 미스트 200ml", 25, 1842, 1054, 1935));
        joined.add(new Item("수량운임", 25, 1946, 1054, 2039));
        joined.add(new Item("수량1", 25, 2050, 540, 2151));
        joined.add(new Item("운임구분착불", 540, 2050, 1054, 2151));
        joined.add(new Item("운임2,550", 25, 2149, 540, 2205));
        joined.add(new Item("배송요청사항", 25, 2205, 1054, 2205));
        joined.add(new Item("기사메모", 25, 2205, 1054, 2205));
        var fromJoined = parse(joined);
        equal("9876-5432-1098", fromJoined.waybill());
        equal("김가상", fromJoined.name());
        equal("0502-1234-5678", fromJoined.phone1());
        equal("0502-8765-4321", fromJoined.phone2());
        equal("경기 가상시 가상동 1-2 101동 501호", fromJoined.address());
        equal("가상 미스트 200ml", fromJoined.product());
        equal("1", fromJoined.quantity());
        equal(true, fromJoined.cod());
        equal(2550, fromJoined.fare());
        var oddProduct = new ArrayList<>(detail);
        oddProduct.set(24, new Item("도로표지 미니어처", 280, 1800, 930, 1850));
        equal("도로표지 미니어처", parse(oddProduct).product());
        var joinedPrepaid = new ArrayList<>(joined);
        joinedPrepaid.set(26, new Item("운임구분선불", 540, 2050, 1054, 2151));
        equal(false, parse(joinedPrepaid).cod());

        var parcel = parse(page);
        equal("1234-5678-9012", parcel.waybill());
        equal("홍길동", parcel.name());
        equal("0502-1234-5678", parcel.phone1());
        equal("0502-8765-4321", parcel.phone2());
        equal("경기 시흥시 월곶동 1-2 101동 501호", parcel.address());
        equal("[브랜드]참깨 드레싱[1개]", parcel.product());
        equal("1", parcel.quantity());
        equal(true, parcel.cod());
        equal(2500, parcel.fare());

        // A row wrapper repeating its parts, and 선불.
        var prepaid = new ArrayList<>(page);
        prepaid.set(25, new Item("선불", 290, 2010, 380, 2060));
        prepaid.add(11, new Item("홍길동", 290, 1050, 400, 1110));
        equal(false, parse(prepaid).cod());
        equal("홍길동", parse(prepaid).name());

        // Not loaded yet: no receiver section or no fare type.
        equal(null, parse(page.subList(0, 9)));
        equal(null, parse(page.subList(0, 22)));

        // The heading node spans the row, and the call icon describes itself as 전화번호.
        var wide = new ArrayList<>(page);
        wide.set(9, new Item("받는사람", 0, 1040, 1080, 1120));
        wide.add(13, new Item("전화번호", 930, 1160, 1000, 1230));
        var read = parse(wide);
        equal("홍길동", read.name());
        equal("0502-1234-5678", read.phone1());
        equal("0502-8765-4321", read.phone2());

        equal(12000, money("12,000원"));
        equal(0, money("무료"));

        // Ledger: register, re-register, collect erases contact details, reopen.
        var today = LocalDate.parse("2026-12-19");
        var a = Entry.of(parcel, LocalDate.parse("2026-12-15"));
        var list = register(List.of(), a);
        list = register(list, Entry.of(parcel, today));
        equal(1, list.size());
        equal("2026-12-15", list.get(0).registered());
        var second = new Entry("1234-5678-9013", "홍길동", "0502-1234-5678", "", "주소", "물건", 3000, "2026-12-15", "");
        list = register(list, second);
        var groups = groups(list);
        equal(1, groups.size());
        equal(2, groups.get(0).entries().size());
        equal(5500, groups.get(0).total());
        equal("2026-12-15", groups.get(0).oldest());
        equal(4L, age(groups.get(0), today));
        equal(true, overdue(groups.get(0), today, 3));
        equal(false, overdue(groups.get(0), today, 5));
        equal(true, matches(groups.get(0), "월곶동"));
        equal(true, matches(groups.get(0), "567890"));
        equal(true, matches(groups.get(0), "12345678"));
        equal(false, matches(groups.get(0), "김철수"));

        // The same customer on another day is a separate card; a known waybill is not added again.
        var later = new Entry("1234-5678-9014", "홍길동", "0502-1234-5678", "", "주소", "물건", 2000, "2026-12-18", "");
        equal(2, groups(register(list, later)).size());
        equal(list, register(list, new Entry("123456789013", "다른이름", "", "", "", "", 1, "2026-12-19", "")));
        equal(true, registered(list, "123456789012"));
        var edited = second.edit(" 홍길순 ", "010-9999-0000", "", "새 주소", "새 물건", 3500);
        equal("홍길순", edited.name());
        equal(3500, edited.fare());
        equal(second.waybill(), edited.waybill());
        equal(second.registered(), edited.registered());

        String text = reminder(groups.get(0), "국민은행", "123-45-678", "");
        equal("[롯데택배] 안녕하세요? 홍길동 고객님, 12월 15일 [브랜드]참깨 드레싱[1개] 외 1건 착불비 2건 5,500원이 "
                + "입금되지 않고 있습니다. 국민은행 123-45-678로 입금 부탁드립니다.\n송장번호 : 1234-5678-9012, 1234-5678-9013", text);

        equal(second, list.get(0));
        var paid = list.get(1).collect(today);
        // Collecting keeps the details for later questions from the customer.
        equal("0502-1234-5678", paid.phone1());
        equal("0502-8765-4321", paid.phone2());
        equal("경기 시흥시 월곶동 1-2 101동 501호", paid.address());
        equal("[브랜드]참깨 드레싱[1개]", paid.product());
        equal("2026-12-19", paid.collected());
        equal("홍길동", paid.name());
        equal(2500, paid.fare());
        equal(true, paid.paid());
        equal(false, overdue(groups(List.of(paid)).get(0), today, 0));
        equal(paid, register(List.of(paid), Entry.of(parcel, today)).get(0));
        equal(false, paid.reopen().paid());
        equal(paid, Entry.fromJson(paid.toJson()));
        equal(second, Entry.fromJson(second.toJson()));
        equal(java.time.LocalDateTime.parse("2026-12-19T18:00"), nextAlarm(java.time.LocalDateTime.parse("2026-12-19T09:30"), 18));
        equal(java.time.LocalDateTime.parse("2026-12-20T18:00"), nextAlarm(java.time.LocalDateTime.parse("2026-12-19T18:00"), 18));
        equal(java.time.LocalDateTime.parse("2027-01-01T07:00"), nextAlarm(java.time.LocalDateTime.parse("2026-12-31T23:10"), 7));
        var months = months(List.of(
                new Entry("1", "가", "", "", "", "", 4000, "2026-12-01", "2026-12-02"),
                new Entry("2", "나", "", "", "", "", 2500, "2026-12-18", ""),
                new Entry("3", "다", "", "", "", "", 3000, "2026-11-30", "2026-12-01")));
        equal(new Month("2026-12", 6500, 4000, 2500), months.get(0));
        equal(new Month("2026-11", 3000, 3000, 0), months.get(1));
        System.out.println("COD ledger checks passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual))
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }
}
