package org.delivery.overlaytest;

import java.util.Objects;

import static org.delivery.overlaytest.PickupCompletionText.*;

public final class PickupCompletionFixtures {
    public static void main(String[] args) {
        equal(1, confirmCount("스캔된 데이터 1건\n집하완료를 전송합니다."));
        equal(12, confirmCount("스캔된 데이터 12건 집하완료를 전송합니다."));
        equal(-1, confirmCount("집하완료 전송"));
        equal(-1, confirmCount(null));
        equal(true, sentToast("집하완료를 전송하였습니다."));
        equal(true, sentToast(" 집하완료를  전송하였습니다. "));
        equal(false, sentToast("배송완료를 전송하였습니다."));

        equal("전산집하", sanitize("전산집하"));
        equal("3", sanitize("3"));
        equal("스캔된 데이터 3건 집하완료를 전송합니다.", sanitize("스캔된 데이터 3건\n집하완료를 전송합니다."));
        equal("스캔된 데이터 3건 [이후 4자]", sanitize("스캔된 데이터 3건 홍길동님"));
        equal("[송장]", sanitize("2611-0036-9165"));
        equal("[송장]", sanitize("261100369165"));
        equal("[날짜]", sanitize("2026.12.19"));
        // Names, phones and addresses keep only their length.
        equal("[글자 3자]", sanitize("홍길동"));
        equal("[글자 13자]", sanitize("010-1234-5678"));
        equal("[글자 11자]", sanitize("서울시 중구 세종대로"));
        equal("", sanitize("  "));
        // Smile Master's web ids carry the waybill and the business name.
        equal("[번호]", sanitizeId("261100369176"));
        equal("[번호]_chk", sanitizeId("261100369176_chk"));
        equal("subBoxBtnDiv_[번호]", sanitizeId("subBoxBtnDiv_261100369176"));
        equal("timeCnt_P_[글자]", sanitizeId("timeCnt_P_\uD48D\uB9BC2\uCC28(2)"));
        equal("cmptTrsmYesBtn", sanitizeId("com.ldcc.lemp.smapp:id/cmptTrsmYesBtn"));
        equal("CLDL0301", sanitizeId("CLDL0301"));
        equal(null, sanitizeId(null));
        System.out.println("Pickup completion checks passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual))
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }
}
