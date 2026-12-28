package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** A one-shot, local report. Raw nodes are counters only; accepted upper cards can be listed separately. */
final class DeliveryCardDiagnostic {
    private static final Pattern TIME = Pattern.compile("^(\\d{1,2})(시|:\\d{2})~(\\d{1,2})(시|:\\d{2})$");
    private static final Pattern IDENTIFIER = Pattern.compile("(?<!\\d)(?:\\d[\\h.\\-–−]*){7,}\\d|(?:전화번호|운송장번호|배송지 주소)");

    record ZoneLabel(String name,String schedule) {
        static ZoneLabel fromCard(DeliveryProgressReader.Card card,DeliveryProgressReader.Box upperRow) {
            var box = card.box();
            // Never fall back to a text node from the delivery list or an unbounded screenshot.
            if (upperRow == null || !box.visibleIn(upperRow) || box.left() < upperRow.left()
                    || box.right() > upperRow.right() || box.top() < upperRow.top()
                    || box.bottom() > upperRow.bottom()) return null;
            return fromText(card);
        }

        /** A card clipped at a side of the row: its parsed text only, never its box. */
        static ZoneLabel fromText(DeliveryProgressReader.Card card) {
            String name = card.name().replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+"," ").strip();
            if (name.isBlank() || IDENTIFIER.matcher(name).find()) return null;
            var time = TIME.matcher(card.schedule());
            if (!time.matches()) return null;
            return new ZoneLabel(name,pad(time.group(1)) + ("시".equals(time.group(2)) ? "" : time.group(2))
                    + "~" + pad(time.group(3)) + time.group(4));
        }

        private static String pad(String hour) { return hour.length() == 1 ? "0" + hour : hour; }
    }

    static String zoneLists(Map<String,DeliveryProgress.Zone> current, Map<String,ZoneLabel> currentLabels,
                            DeliveryZoneSweep.Result manual, Map<String,ZoneLabel> manualLabels) {
        var out = new StringBuilder();
        appendZones(out,"현재 화면에서 읽은 카드",current,currentLabels,"");
        Map<String,DeliveryProgress.Zone> accumulated = manual == null ? Map.of() : manual.zones();
        String scope = manual == null || accumulated.isEmpty() ? ""
                : manual.entire() ? "전체 확인" : "확인한 구역 기준";
        appendZones(out,"수동 훑기로 누적한 카드",accumulated,manualLabels,scope);
        return out.toString();
    }

    private static void appendZones(StringBuilder out,String title,Map<String,DeliveryProgress.Zone> zones,
                                    Map<String,ZoneLabel> labels,String scope) {
        out.append("\n\n").append(title);
        if (zones.isEmpty()) { out.append("\n확인된 구역 없음"); return; }
        long sum = zones.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum();
        out.append(" · ").append(zones.size()).append("개 구역 · 남은 ").append(sum).append("건");
        if (!scope.isEmpty()) out.append(" · ").append(scope);
        zones.forEach((key,zone) -> {
            var label = labels.get(key);
            out.append('\n').append(label == null ? "구역명 확인 불가 / 예정시간 확인 불가"
                    : label.name() + " / " + label.schedule()).append(" / 남은 ").append(zone.remaining()).append("건");
        });
    }

    private final int[] text = new int[3], description = new int[3], input = new int[3], excluded = new int[3];
    private int visits, emptyChildren, clipped;
    private boolean limited;

    void missingChild() { emptyChildren++; }
    void clipped() { clipped++; }
    void limited() { limited = true; }

    void node(CharSequence originalText, CharSequence originalDescription, boolean visible) {
        int a = DeliveryProgressReader.diagnosticFields(originalText);
        int b = DeliveryProgressReader.diagnosticFields(originalDescription);
        nodeMasks(a,b,visible,originalText == null || originalText.length() == 0);
    }

    void nodeMasks(int a,int b,boolean visible,boolean usesDescription) {
        visits++;
        increment(text,a);
        increment(description,b);
        if (visible) increment(input,usesDescription ? b : a);
        else increment(excluded,a | b);
    }

    private static void increment(int[] counts,int mask) {
        for (int i=0;i<counts.length;i++) if ((mask & (1 << i)) != 0) counts[i]++;
    }

    private static String fields(int[] c) {
        return "이름 후보 " + c[0] + " / 예정시간 " + c[1] + " / 수량 " + c[2];
    }

    String report(String build, boolean bandVerified, DeliveryProgressReader.Trace trace,
                  DeliveryProgressReader.Reading reading, long sum, int accepted, String stage) {
        var out = new StringBuilder("배송 카드 진단 · ").append(build);
        out.append("\n① 배달완료 화면 감지 · ").append(bandVerified ? "카드 영역 경계 확인" : "카드 영역 경계 미확인");
        if (bandVerified) {
            out.append("\n② 접근성 노드 ").append(visits).append("개 · 원문 대신 필드 패턴 수");
            out.append("\n텍스트 · ").append(fields(text));
            out.append("\n내용 설명 · ").append(fields(description));
            out.append("\n파서 입력 후보 · ").append(fields(input));
            out.append("\n비가시 노드 후보 · ").append(fields(excluded));
            out.append("\n노드 누락 ").append(emptyChildren).append(" · 경계 밖 ").append(clipped);
            if (limited) out.append(" · 수집 한도 도달");
        } else out.append("\n② 검증된 영역이 없어 원본 필드를 수집하지 않았어요.");
        out.append("\n③ 카드 묶기 · 가로 ").append(trace.horizontalCandidates)
                .append(" / 형제 ").append(trace.siblingCandidates)
                .append(" / 위치 기반 시간 ").append(trace.spatialTimeCandidates)
                .append(" / 위치 기반 묶음 ").append(trace.spatialMatched);
        if (trace.horizontalClipped != 0) out.append("\n가로 줄에서 잘린 후보 ").append(trace.horizontalClipped);
        if (trace.siblingCandidates > 0) {
            out.append("\n형제 후보는 이름·시간·수량을 해석한 카드 · 화면 안 ")
                    .append(trace.siblingVisible).append(" / 잘린 후보 ").append(trace.siblingClipped);
            out.append("\n행 정렬 제외 ").append(trace.siblingMisaligned).append(" / 헤더 조건 제외 ")
                    .append(trace.siblingFilterRejected).append(" / 중복 키 제외 ").append(trace.siblingDuplicate);
        }
        out.append("\n카드 필터 결과 · ").append(trace.path).append(" · ")
                .append(reading.cards().size()).append("개");
        if (trace.conflictingStrips != 0) out.append(" · 줄 충돌 ").append(trace.conflictingStrips);
        out.append("\n④ 집계 · ").append(stage);
        if (accepted > 0) out.append(" · 보이는 ").append(accepted).append("개 구역 · 남은 ").append(sum).append("건");
        else out.append(" · 읽은 수량 미확인");
        out.append("\n자동 스크롤·카드 선택·전송 없음");
        return out.toString();
    }

    /**
     * Whether Smile Master also lists the cards beside the screen. Diagnostic only: nothing here reaches a count.
     * Fed the card row's texts in page order (name, time, quantity); keeps places and quantities, never a name.
     */
    static final class RowCards {
        enum Place { INSIDE, CUT, OUTSIDE }
        private record Card(Place place, boolean named, int quantity) {}
        private final List<Card> cards = new ArrayList<>();
        private boolean text, named, timed;
        private int unsized, hidden;
        private boolean limited;

        void limited() { limited = true; }

        void text(CharSequence raw, DeliveryProgressReader.Box box, DeliveryProgressReader.Box row, boolean visible) {
            if (raw == null || raw.toString().isBlank()) return;
            int fields = DeliveryProgressReader.diagnosticFields(raw);
            if (fields == 2) {
                named = text;
                timed = true;
            } else if (timed && fields == 4 || fields == 7) {
                var place = place(box,row);
                cards.add(new Card(place,fields == 7 || named,quantity(raw.toString())));
                if (place == Place.OUTSIDE) {
                    if (box.width() <= 0 || box.height() <= 0) unsized++;
                    if (!visible) hidden++;
                }
                timed = false;
                text = false;
            } else {
                timed = false;
                text = true;
            }
        }

        private static Place place(DeliveryProgressReader.Box box, DeliveryProgressReader.Box row) {
            if (!box.visibleIn(row)) return Place.OUTSIDE;
            return box.left() < row.left() || box.right() > row.right() ? Place.CUT : Place.INSIDE;
        }

        private static int quantity(String raw) {
            var digits = Pattern.compile("(\\d{1,4})\\D*$").matcher(raw.strip());
            return digits.find() ? Integer.parseInt(digits.group(1)) : -1;
        }

        String report() {
            var out = new StringBuilder("\n\n화면 밖 카드 확인");
            if (cards.isEmpty()) return out.append(" · 읽힌 카드 없음").append(limited ? " · 수집 한도 도달" : "").toString();
            line(out,"화면 안",Place.INSIDE);
            line(out,"끝에 걸침",Place.CUT);
            line(out,"화면 밖",Place.OUTSIDE);
            out.append("\n합계 · ").append(cards.size()).append("개 · ")
                    .append(cards.stream().mapToInt(card -> Math.max(0,card.quantity())).sum()).append("건");
            long unnamed = cards.stream().filter(card -> !card.named()).count();
            long unread = cards.stream().filter(card -> card.quantity() < 0).count();
            out.append("\n이름 없음 ").append(unnamed).append(" · 건수 없음 ").append(unread)
                    .append(" · 화면 밖 크기 없음 ").append(unsized).append(" · 화면 밖 비표시 ").append(hidden);
            if (limited) out.append(" · 수집 한도 도달");
            return out.toString();
        }

        private void line(StringBuilder out, String title, Place place) {
            var found = cards.stream().filter(card -> card.place() == place).toList();
            out.append('\n').append(title).append(" · ").append(found.size()).append("개");
            if (!found.isEmpty()) out.append(" · 건수 ").append(found.stream()
                    .map(card -> card.quantity() < 0 ? "?" : String.valueOf(card.quantity()))
                    .collect(java.util.stream.Collectors.joining(", ")));
        }
    }

    /**
     * Completion decisions (recorded, excluded, cancelled, photo links, driver confirmations) are kept apart
     * from routine reads, so a long run of reads cannot push the deciding line out before the driver copies it.
     * The copy still lists both in the order they happened.
     */
    static final class CompletionLog {
        static final int DECISIONS = 24, READS = 8;
        private record Entry(String line,boolean read) {}
        private final List<Entry> entries = new ArrayList<>();

        void decision(String line) { add(line,false); }
        void read(String line) { add(line,true); }

        private void add(String line,boolean read) {
            if (!entries.isEmpty() && entries.get(entries.size()-1).line().equals(line)) return;
            if (entries.stream().filter(e -> e.read() == read).count() >= (read ? READS : DECISIONS)) {
                for (int i = 0; i < entries.size(); i++) {
                    if (entries.get(i).read() == read) { entries.remove(i); break; }
                }
            }
            entries.add(new Entry(line,read));
        }

        boolean isEmpty() { return entries.isEmpty(); }
        void clear() { entries.clear(); }
        List<String> lines() { return entries.stream().map(Entry::line).toList(); }
    }
}
