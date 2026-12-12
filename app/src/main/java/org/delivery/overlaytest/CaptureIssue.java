package org.delivery.overlaytest;

enum CaptureIssue {
    WINDOW_CAPTURE("스마일 마스터 화면을 캡처하지 못했습니다."),
    OCR("캡처한 화면의 글자를 읽지 못했습니다."),
    ADDRESS("선택 배송지의 동·호수를 찾지 못했습니다."),
    AUTO_CAMERA_BUTTON("사진촬영/서명 화면에서 카메라 버튼을 확인하지 못했습니다. 직접 눌러 주세요."),
    AUTO_CAMERA("카메라 버튼을 자동으로 누르지 못했습니다. 직접 눌러 주세요."),
    CAMERA_LINK("스마일 마스터에서 삼성 카메라로 주소를 넘기지 못했습니다."),
    OVERLAY("카메라 상단에 주소를 표시하지 못했습니다."),
    SCREEN_SPACE("상단 공간에 주소가 모두 들어가지 않았습니다.");

    final String message;

    CaptureIssue(String message) {
        this.message = message;
    }

    static CaptureIssue forCamera(boolean linked, boolean reading, CaptureIssue readerIssue) {
        if (!linked) return CAMERA_LINK;
        if (reading) return null;
        return readerIssue == null ? ADDRESS : readerIssue;
    }
}