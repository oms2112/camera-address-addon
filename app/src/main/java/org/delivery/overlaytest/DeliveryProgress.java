package org.delivery.overlaytest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class DeliveryProgress {
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final long HOUR = 3_600_000, MIN_ETA_WORK = 60_000;
    private static final long STABILITY_MS = 350;
    private static final String KEY = "[0-9a-f]{64}";

    record Zone(int remaining, Integer initial) {
        Zone {
            if (remaining < 0 || remaining > 999_999 || initial != null && (initial < remaining || initial > 999_999))
                throw new IllegalArgumentException("Invalid delivery counts");
        }
    }
    record Sample(Map<String, Zone> zones, boolean allZones, boolean explicitZero) {
        Sample {
            zones = Collections.unmodifiableMap(new LinkedHashMap<>(zones));
            if (zones.size() > 100) throw new IllegalArgumentException("Too many delivery zones");
        }
    }
    record Change(long at, String key, int count, boolean working, int measuredInterval,
                  boolean driverConfirmed,boolean serverConfirmed) {
        Change(long at,String key,int count,boolean working,int measuredInterval,boolean driverConfirmed) {
            this(at,key,count,working,measuredInterval,driverConfirmed,false);
        }
    }
    record Break(long from, long to) {}
    record Metrics(long first, long last, long completed, long workingCompleted, long workMs, long breakMs) {
        double rate() { return workMs == 0 ? 0 : workingCompleted * (double) HOUR / workMs; }
    }
    record Period(long completed, long workingCompleted, long workMs) {
        double rate() { return workMs == 0 ? 0 : workingCompleted * (double) HOUR / workMs; }
    }
    record SpeedSample(long completed, long workMs) {}
    record Scope(int areaCount, long remaining, Long initial, boolean entire) {}
    record RouteStart(int count,boolean fromSweep,boolean referenceOnly,boolean capturedAfterFirst) {}
    record RouteProgress(long total,long remaining,long completed,boolean entire,boolean referenceOnly,boolean complete) {
        long remainingDecrease() { return Math.max(0,total-remaining); }
        Double fraction() { return total <= 0 || remaining > total || completed > total ? null : (double)completed/total; }
    }
    record SavedCompletion(long count,boolean referenceOnly) {}
    record Additional(int unresolved,int remaining) {
        Additional {
            if (unresolved < 1 || unresolved > 999_999 || remaining < 0 || remaining > unresolved)
                throw new IllegalArgumentException("Invalid additional load");
        }
        // Disappearance only offers a manual decision. It proves neither delivery nor cancellation.
        int toReview(boolean missing) { return missing ? unresolved : unresolved-remaining; }
    }
    enum DepartureSource { UNKNOWN, DIRECT, INITIAL_SWEEP }
    record Departure(Integer count,DepartureSource source) {}
    record InitialOffer(int count,long observedAt) {}
    record Comparison(Integer departed, long completed, Long difference, Integer withoutDeparture, boolean partial,
                      DepartureSource departureSource) {}
    record Reduction(int before,int after,boolean recorded) {}
    enum LastCardEvidence { NONE, DISAPPEARED_UNVERIFIED }
    record Observation(boolean stable, boolean changed, Sample sample, long decreased, long completed,
                       List<Reduction> reductions, LastCardEvidence lastCardEvidence, Set<String> recordedKeys) {}

    static LocalDate date(long now) { return Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate(); }
    static LocalDate firstOfWeek(LocalDate day) { return day.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)); }

    record AddedParcel(String prior,String scanned,String name,int remaining) {}

    static final class AddedParcelWatch {
        private AddedParcel pending;
        private long firstSeen;

        void reset() { pending = null; }

        boolean confirmed(AddedParcel sample,long uptime) {
            if (!sample.equals(pending)) {
                pending = sample;
                firstSeen = uptime;
                return false;
            }
            return uptime-firstSeen >= STABILITY_MS;
        }
    }

    /** Identifies a single new scan whose temporary "기타" card is replaced by its assigned zone. */
    static final class FollowupScanWatch {
        private static final long WINDOW_MS = 4_000;
        private static final long TOAST_GRACE_MS = 1_200;
        record Assignment(String temporary,String assigned) {}
        record Read(boolean waiting,Assignment assignment) {
            private static final Read NONE = new Read(false,null);
            private static final Read WAITING = new Read(true,null);
        }
        private long emptyAt = -1, scannedAt = -1, temporaryAt, assignedAt;
        private String temporary, assigned;

        static boolean scanSucceeded(List<CharSequence> texts) {
            return texts.stream().filter(Objects::nonNull).map(CharSequence::toString)
                    .map(value -> value.replaceAll("[\\s\\p{Z}]+",""))
                    .anyMatch(value -> value.equals("스캔성공") || value.equals("스캔성공."));
        }

        void scanned(long uptime) {
            if (scannedAt >= 0 || emptyAt < 0 || uptime-emptyAt > WINDOW_MS
                    || temporary != null && uptime-temporaryAt > TOAST_GRACE_MS) {
                reset();
                return;
            }
            scannedAt = uptime;
        }

        Read observe(Map<String,Zone> cards,String other,Set<String> pending,long uptime) {
            if (cards.isEmpty()) {
                if (temporary != null || scannedAt >= 0 && uptime-scannedAt > WINDOW_MS) reset();
                emptyAt = uptime;
                return Read.NONE;
            }
            if (emptyAt < 0 || uptime-(scannedAt >= 0 ? scannedAt : emptyAt) > WINDOW_MS) return ignore();
            if (temporary != null && scannedAt < 0 && uptime-temporaryAt > TOAST_GRACE_MS) return ignore();
            if (other != null) {
                if (cards.get(other).remaining() != 1) return ignore();
                if (temporary == null && cards.size() == 1 && !pending.contains(other)) {
                    temporary = other;
                    temporaryAt = uptime;
                }
                if (!other.equals(temporary)) return ignore();
                assigned = null;
                if (cards.size() == 1) return Read.NONE;
                if (cards.size() == 2 && cards.entrySet().stream().anyMatch(entry -> !other.equals(entry.getKey())
                        && entry.getValue().remaining() == 1 && !pending.contains(entry.getKey()))) return Read.WAITING;
                return ignore();
            }
            if (temporary == null || cards.size() != 1) return ignore();
            var card = cards.entrySet().iterator().next();
            if (card.getValue().remaining() != 1 || pending.contains(card.getKey())) return ignore();
            if (!card.getKey().equals(assigned)) {
                assigned = card.getKey();
                assignedAt = uptime;
            }
            if (scannedAt < 0 || uptime-assignedAt < STABILITY_MS) return Read.WAITING;
            var assignment = new Assignment(temporary,assigned);
            reset();
            return new Read(false,assignment);
        }

        private Read ignore() {
            reset();
            return Read.NONE;
        }

        void reset() {
            emptyAt = scannedAt = -1;
            temporary = assigned = null;
        }
    }

    /**
     * A parcel scanned before the departure is sent shows as "기타" once and then moves to its own zone.
     * Links scan messages to a settled list, so work added to a finished zone is told from an old reload.
     */
    static final class ScanLoadWatch {
        private static final long WINDOW_MS = 10_000;
        static final long SETTLE_MS = 1_000;
        record Read(String moved,int scans,boolean settled) {
            private static final Read NONE = new Read(null,0,false);
        }
        private int scans;
        private long seenAt = -1, pendingAt;
        private Map<String,Zone> pending, listed, beside;
        private String temporary;
        private int temporaryCount;

        void scanned(long uptime) {
            expire(uptime);
            scans = Math.min(999,scans+1);
            seenAt = -1;
        }

        /** Another read is needed to settle; a "기타" card that simply stays listed is not polled. */
        boolean waiting(long uptime) { return scans > 0 || temporary != null && uptime-pendingAt < SETTLE_MS; }

        void used(int count) { scans = Math.max(0,scans-count); }

        private void expire(long uptime) {
            if (seenAt >= 0 && uptime-seenAt > WINDOW_MS) { scans = 0; seenAt = -1; }
        }

        Read observe(Map<String,Zone> cards,String other,boolean wholeRow,long uptime) {
            expire(uptime);
            boolean onOther = other != null && cards.containsKey(other) && cards.get(other).remaining() > 0;
            if (onOther) {
                if (!other.equals(temporary)) beside = listed != null ? listed : without(cards,other);
                temporary = other;
                temporaryCount = cards.get(other).remaining();
            }
            if (!cards.equals(pending)) {
                pending = Map.copyOf(cards);
                pendingAt = uptime;
                return Read.NONE;
            }
            if (uptime-pendingAt < SETTLE_MS) return Read.NONE;
            if (scans > 0 && seenAt < 0) seenAt = uptime;
            String moved = null;
            if (!onOther && wholeRow) {
                if (temporary != null) {
                    long gained = 0;
                    for (var card : cards.entrySet()) {
                        Zone before = beside.get(card.getKey());
                        gained += Math.max(0,card.getValue().remaining()-(before == null ? 0 : before.remaining()));
                    }
                    if (gained >= temporaryCount) { moved = temporary; temporary = null; }
                }
                listed = pending;
            }
            return new Read(moved,scans,true);
        }

        private static Map<String,Zone> without(Map<String,Zone> cards,String key) {
            var rest = new LinkedHashMap<>(cards);
            rest.remove(key);
            return rest;
        }

        void reset() {
            scans = temporaryCount = 0;
            seenAt = -1;
            pending = listed = beside = null;
            temporary = null;
        }
    }

    /** Pairs an explicit result with an isolated change to one identified zone. */
    static final class ServerDeliveryWatch {
        private static final long WINDOW_MS = 8_000;
        static final long RESULT_SETTLE_MS = 1_200;
        enum Notice { SENT, SCAN_CANCELLED }
        record RowFront(List<String> order,boolean indexedLeft,boolean lastAlreadyKnown,Set<String> knownRemaining) {
            RowFront {
                order = List.copyOf(order);
                knownRemaining = Set.copyOf(knownRemaining);
            }
            RowFront(List<String> order,boolean indexedLeft,boolean lastAlreadyKnown) {
                this(order,indexedLeft,lastAlreadyKnown,Set.of());
            }
            boolean showsAllExcept(String missing) {
                return knownRemaining.size() == order.size()+1 && knownRemaining.contains(missing)
                        && knownRemaining.containsAll(order);
            }
            boolean fourOfFiveKnown() {
                return order.size() == 4 && knownRemaining.size() == 5 && knownRemaining.containsAll(order);
            }
        }
        record Frame(Map<String,Zone> cards,String selected,boolean completeRow,boolean unclipped,RowFront front) {
            Frame { cards = Map.copyOf(cards); }
            Frame(Map<String,Zone> cards,String selected,boolean completeRow) { this(cards,selected,completeRow,true,null); }
            Map<String,Zone> positive() {
                var result = new LinkedHashMap<String,Zone>();
                cards.forEach((key,zone) -> { if (zone.remaining() > 0) result.put(key,zone); });
                return result;
            }
        }
        record Result(String key,int before,int remaining,Notice notice) {}
        private record Transition(String key,int before,int remaining,boolean frontOnly) {}
        private Frame pending, before, settled;
        private long pendingAt, beforeAt, toastAt;
        private Frame toastBaseline;
        private Notice toast;
        private Transition change;

        static Notice notice(List<CharSequence> texts) {
            for (CharSequence text : texts) {
                if (text == null) continue;
                String value = text.toString().replaceAll("[\\s\\p{Z}]+", "");
                if (value.endsWith(".")) value = value.substring(0,value.length()-1);
                switch (value) {
                    case "송장번호와사진을서버로전송했습니다": return Notice.SENT;
                    case "스캔정보가취소되었습니다": return Notice.SCAN_CANCELLED;
                }
            }
            return null;
        }

        static boolean cancellationControl(CharSequence label) {
            if (label == null) return false;
            return switch (label.toString().replaceAll("[\\s\\p{Z}]+", "")) {
                case "취소", "삭제", "삭제하기", "삭제확인", "스캔취소", "배송취소", "완료취소" -> true;
                default -> false;
            };
        }

        static boolean backControl(CharSequence label) {
            if (label == null) return false;
            String value = label.toString().replaceAll("[\\s\\p{Z}]+", "");
            return value.equals("뒤로") || value.equals("뒤로가기");
        }

        void clearNotice() {
            toastBaseline = null;
            toast = null;
        }

        void reset() {
            pending = before = settled = null;
            change = null;
            clearNotice();
        }

        /** The last usable stable reading, kept through later partial frames (a screen changing over it)
         * as long as no card it holds shows a different count. */
        Frame lastSettled() { return settled; }

        private static boolean partOf(Frame frame,Frame whole) {
            for (var e : frame.cards().entrySet()) if (!e.getValue().equals(whole.cards().get(e.getKey()))) return false;
            return true;
        }

        Frame settledFrame(long uptime) {
            if (pending == null || uptime-pendingAt < STABILITY_MS) return null;
            return usable(pending) ? pending : null;
        }

        private static boolean usable(Frame frame) {
            Zone selected = frame.selected() == null ? null : frame.cards().get(frame.selected());
            return selected != null && selected.remaining() > 0
                    || frame.completeRow() && !frame.positive().isEmpty() || unselectedFront(frame);
        }

        /**
         * No card reads as selected, but the four visible cards are the front of the five zones left
         * in a verified full sweep. A receipt may close the front card with all its parcels (one
         * photo can carry several), only when it vanishes with every other zone unchanged.
         */
        private static boolean unselectedFront(Frame frame) {
            var front = frame.front();
            if (frame.selected() != null || front == null || !front.fourOfFiveKnown()) return false;
            Zone first = frame.cards().get(front.order().get(0));
            return first != null && first.remaining() > 0;
        }

        private void resumeWithReceipt(Frame baseline,long receiptAt) {
            reset();
            before = baseline;
            beforeAt = receiptAt;
            received(Notice.SENT,receiptAt);
        }

        boolean received(Notice notice,long uptime) {
            if (notice == Notice.SENT && change != null && toast == Notice.SCAN_CANCELLED
                    && toastBaseline != null && toastAt >= pendingAt-3_000 && uptime-toastAt <= WINDOW_MS) return false;
            toastBaseline = before == null || uptime-beforeAt > WINDOW_MS ? null : before;
            toast = notice;
            toastAt = uptime;
            return toastBaseline != null;
        }

        Result observe(Frame frame,long uptime) {
            if (before != null && uptime-beforeAt > WINDOW_MS) {
                before = null;
                change = null;
                clearNotice();
            }
            if (!frame.equals(pending)) {
                if (change != null) clearNotice();
                if (settled != null && !partOf(frame,settled)) settled = null;
                pending = frame;
                pendingAt = uptime;
                change = transition(frame);
            }
            long age = uptime-pendingAt;
            if (age < STABILITY_MS) return null;
            if (change != null) {
                if (noticeMatches() && (!change.frontOnly() || age >= RESULT_SETTLE_MS)) {
                    return new Result(change.key(),change.before(),change.remaining(),toast);
                }
                if (change.remaining() == 0 || age < RESULT_SETTLE_MS) return null;
                change = null;
            }
            if (before != null && !before.equals(frame)) clearNotice();
            boolean usableBaseline = usable(frame);
            before = usableBaseline ? frame : null;
            beforeAt = uptime;
            if (usableBaseline) settled = frame;
            return null;
        }

        boolean settling(long uptime) {
            return change != null && (uptime-pendingAt < STABILITY_MS
                    || change.remaining() > 0 && uptime-pendingAt < RESULT_SETTLE_MS);
        }

        long rereadDelay(long uptime) {
            if (!noticeMatches()) return 0;
            long settle = change.frontOnly() ? RESULT_SETTLE_MS : STABILITY_MS;
            return Math.max(0,settle-(uptime-pendingAt));
        }

        /** A receipt is tied to a card that is gone while every other zone stayed the same. */
        boolean vanishLinked() { return change != null && change.remaining() == 0 && noticeMatches(); }

        String completionStatus() {
            if (before == null) return "전송 전 카드 미확인";
            if (change == null || change.remaining() != 0) return "카드 사라짐 연결 대기";
            if (toast == Notice.SCAN_CANCELLED) return "스캔 취소 안내 확인";
            if (!noticeMatches()) return "서버 전송 성공 안내 미연결";
            return "전송과 카드 변화 연결 · 새 판독 대기";
        }

        private boolean noticeMatches() {
            return change != null && Objects.equals(before,toastBaseline)
                    && (toast == Notice.SENT && change.remaining() == 0
                        || toast == Notice.SCAN_CANCELLED && !change.frontOnly())
                    && (toastAt >= pendingAt || pendingAt-toastAt <= (toast == Notice.SCAN_CANCELLED ? 3_000 : WINDOW_MS));
        }

        private Transition transition(Frame frame) {
            if (before == null) return null;
            String key = before.selected();
            var others = before.positive();
            if (unselectedFront(before)) key = before.front().order().get(0);
            else if (!others.containsKey(key)) {
                if (!before.completeRow() || !frame.completeRow()) return null;
                key = null;
                for (var entry : others.entrySet()) {
                    var next = frame.cards().get(entry.getKey());
                    if (next != null && next.remaining() >= entry.getValue().remaining()) continue;
                    if (key != null) return null;
                    key = entry.getKey();
                }
                if (key == null) return null;
            }
            Zone previous = others.remove(key);
            var nextOthers = frame.positive();
            Zone next = nextOthers.remove(key);
            if (previous == null) return null;
            if (next == null && !frame.cards().containsKey(key)) {
                if (others.equals(nextOthers) && before.unclipped() && frame.completeRow())
                    return new Transition(key,previous.remaining(),0,false);
                if (frontDisappeared(frame,key,others,nextOthers))
                    return new Transition(key,previous.remaining(),0,true);
                return null;
            }
            if (next == null || !others.equals(nextOthers)) return null;
            boolean sameZone = key.equals(frame.selected())
                    || frame.selected() == null && before.completeRow() && frame.completeRow();
            return sameZone && next.remaining() < previous.remaining()
                    ? new Transition(key,previous.remaining(),next.remaining(),false) : null;
        }

        private boolean frontDisappeared(Frame frame,String key,Map<String,Zone> others,Map<String,Zone> nextOthers) {
            var first = before.front();
            var next = frame.front();
            if (first == null || next == null || first.order().size() < 3 || next.order().isEmpty()
                    || !key.equals(first.order().get(0))) return false;
            boolean unselected = unselectedFront(before);
            if (!unselected && !key.equals(before.selected())) return false;
            int size = first.order().size();
            String nextFirst = next.order().get(0);
            boolean allOtherCards = frame.unclipped() && next.showsAllExcept(key);
            // With no indexed left edge, a real hand-off of selection to the successor is required,
            // unless nothing was selected and every other zone of the full sweep is visible unchanged.
            if (!(next.indexedLeft() && (first.indexedLeft() || allOtherCards)) && !nextFirst.equals(frame.selected())
                    && !(unselected && allOtherCards)) return false;
            var survivors = first.order().subList(1,size);
            if (allOtherCards && survivors.equals(next.order()) && others.equals(nextOthers)) return true;
            if (next.order().size() != size || !next.lastAlreadyKnown()
                    || !survivors.equals(next.order().subList(0,size-1))) return false;
            String entered = next.order().get(size-1);
            return !before.cards().containsKey(entered) && nextOthers.containsKey(entered)
                    && nextOthers.size() == others.size()+1 && nextOthers.entrySet().containsAll(others.entrySet());
        }
    }

    /** Carries one successful photo/sign submission back to the verified delivery list. */
    static final class PhotoCompletionWatch {
        private static final long ENTER_MS = 4_000, PHOTO_MS = 120_000, RETURN_MS = 8_000;
        /** After a verified receipt the driver may visit another app (camera, gallery, navigation)
         * before the list is shown again. Only the card disappearing from that baseline can count. */
        static final long RECEIPT_MS = 600_000;
        private final ServerDeliveryWatch matcher = new ServerDeliveryWatch();
        private ServerDeliveryWatch.Frame candidate, beforePhoto, returning, checked;
        private long candidateAt, openedAt, returningAt, returnedAt = -1, receiptAt = -1;
        /** The list was left while its vanished card was already tied to the receipt but not yet settled. */
        private boolean vanishKept;

        void remember(ServerDeliveryWatch.Frame frame,long uptime) {
            if (frame == null || active(uptime) && returnedAt < 0 && !vanishKept) return;
            candidate = frame;
            candidateAt = uptime;
        }

        /** Why a photo could not link, counts only: no kept reading, or how old it was. */
        String baselineStatus(long uptime) {
            return candidate == null ? "보관된 판독 없음" : "보관 판독 " + (uptime-candidateAt) / 100 / 10.0 + "초 전";
        }

        boolean photoOpened(long uptime) {
            boolean ongoing = active(uptime);
            var baseline = uptime-candidateAt <= ENTER_MS ? candidate : null;
            // A photo for the next parcel, linked to a newer list, takes over from a kept vanish.
            if (ongoing && !(vanishKept && baseline != null)) {
                if (returnedAt < 0 || receiptAt >= 0) return false;
                // The old delivery layout can briefly appear beneath the photo dialog.
                // A single return frame has no settled replacement for the pinned row.
                if (baseline == null) {
                    returnedAt = -1;
                    returning = null;
                    return false;
                }
            }
            reset();
            if (baseline == null) return false;
            beforePhoto = baseline;
            openedAt = uptime;
            return true;
        }

        boolean active(long uptime) {
            if (beforePhoto == null) return false;
            if (receiptAt < 0 && uptime-openedAt > PHOTO_MS || returnedAt >= 0 && uptime-returnedAt > RETURN_MS
                    || receiptAt >= 0 && uptime-receiptAt > RECEIPT_MS) {
                reset();
                return false;
            }
            return true;
        }

        boolean received(ServerDeliveryWatch.Notice notice,long uptime) {
            if (!active(uptime)) return false;
            if (notice == ServerDeliveryWatch.Notice.SCAN_CANCELLED) {
                reset();
                return false;
            }
            // A second receipt before the list proves the first would leave two deliveries on one baseline.
            if (receiptAt >= 0) {
                reset();
                return false;
            }
            receiptAt = uptime;
            return true;
        }

        boolean awaitingReturn(long uptime) { return active(uptime) && receiptAt >= 0; }

        /** The delivery list was left without a result: a later visit is judged afresh against the same baseline. */
        void left(long uptime) {
            if (!active(uptime) || receiptAt < 0) return;
            // A settled list that already differs from the baseline answered the receipt another way
            // (an ordinary decrease is counted by the visible watch): it must not block the next delivery.
            // A vanished card tied to the receipt is counted by nobody else, so keep it for the next visit.
            boolean vanished = matcher.vanishLinked();
            if (checked != null && !checked.equals(beforePhoto) && !vanished) {
                reset();
                return;
            }
            vanishKept = vanished;
            returnedAt = -1;
            returning = checked = null;
            matcher.reset();
        }

        /** Counts only: what the returned list shows next to the kept baseline. */
        String returnStatus() {
            if (beforePhoto == null) return "보관된 판독 없음";
            if (returning == null) return "목록 판독 대기";
            return "앞 " + beforePhoto.positive().size() + "구역" + (beforePhoto.completeRow() ? "(전체 줄)" : "(일부)")
                    + " → 지금 " + returning.positive().size() + "구역" + (returning.completeRow() ? "(전체 줄)" : "(일부)")
                    + (returning.unclipped() ? "" : " · 잘린 카드") + " · " + matcher.completionStatus();
        }

        ServerDeliveryWatch.Result observe(ServerDeliveryWatch.Frame frame,long uptime) {
            if (!active(uptime)) return null;
            if (returnedAt < 0) returnedAt = uptime;
            vanishKept = false;
            if (!frame.equals(returning)) {
                returning = frame;
                returningAt = uptime;
                return null;
            }
            if (receiptAt < 0 || uptime-returningAt < STABILITY_MS) return null;
            if (!frame.equals(checked)) {
                // The receipt is already tied to this baseline; the return can follow other screens.
                matcher.resumeWithReceipt(beforePhoto,returningAt);
                checked = frame;
            }
            return matcher.observe(frame,uptime);
        }

        void reset() {
            candidate = beforePhoto = returning = checked = null;
            returnedAt = receiptAt = -1;
            vanishKept = false;
            matcher.reset();
        }
    }

    /** Visible frames establish a stable count. The durable comparison ledger lives in Day. */
    static final class Watch {
        private record CardReading(Zone zone,long since) {}
        private final Map<String,CardReading> pendingCards = new LinkedHashMap<>();
        private Sample pending, accepted;
        private long pendingAt;
        private boolean comparing = true;

        void suspend() {
            pending = accepted = null;
            pendingCards.clear();
        }

        boolean hasBaseline() { return accepted != null; }

        boolean seedVerifiedViewport(Day day,Sample visible) {
            if (visible.zones().isEmpty() || visible.explicitZero()) return false;
            suspend();
            if (day.followupMode()) return day.observeAdditional(visible.zones(),true);
            return day.refreshRemaining(visible.zones()) | day.seedComparison(visible.zones());
        }

        void rootUnavailable(long uptime) { suspend(); }
        void loading(long uptime) { suspend(); }
        void interruptLastCard(boolean navigation) { if (navigation) suspend(); }

        String precheck(Day day,Sample sample) {
            var lines = new ArrayList<String>();
            for (var entry : sample.zones().entrySet()) {
                var previous = day.comparedZone(entry.getKey());
                if (previous != null && previous.remaining() > entry.getValue().remaining())
                    lines.add(previous.remaining() + "→" + entry.getValue().remaining() + "건 (저장된 같은 구역 기준)");
            }
            return String.join(" · ",lines);
        }

        boolean lostCards(Sample current) {
            return accepted != null && !current.zones().keySet().containsAll(accepted.zones().keySet());
        }

        Observation observe(Day day,Sample raw,long now,long uptime) {
            return observe(day,raw,now,uptime,true);
        }

        Observation observeRetainedCards(Day day,Sample raw,long now,long uptime) {
            return observe(day,new Sample(raw.zones(),false,false),now,uptime,true);
        }

        Observation observe(Day day,Sample raw,long now,long uptime,boolean compare) {
            boolean followup = day.followupMode();
            var sample = followup ? raw : day.applyDriverConfirmations(raw);
            if (!compare) sample = new Sample(sample.zones(),false,false);
            if (comparing != compare) { suspend(); comparing = compare; }
            boolean disappeared = lostCards(sample);
            if (sample.zones().isEmpty()) {
                suspend();
                return waiting(sample,disappeared);
            }
            if (!sample.equals(pending)) {
                pending = sample;
                pendingAt = uptime;
            }
            pendingCards.keySet().retainAll(sample.zones().keySet());
            var independentlyStable = new LinkedHashMap<String,Zone>();
            for (var e : sample.zones().entrySet()) {
                var old = pendingCards.get(e.getKey());
                if (old == null || !old.zone().equals(e.getValue())) pendingCards.put(e.getKey(),new CardReading(e.getValue(),uptime));
                else if (uptime-old.since() >= STABILITY_MS && (followup || !e.getValue().equals(day.zone(e.getKey()))
                        || compare && day.comparedZone(e.getKey()) != null
                        && e.getValue().remaining() < day.comparedZone(e.getKey()).remaining()))
                    independentlyStable.put(e.getKey(),e.getValue());
            }
            if (uptime-pendingAt >= STABILITY_MS) {
                boolean continuous = accepted != null && accepted.zones().keySet().equals(sample.zones().keySet());
                accepted = sample;
                return commit(day,sample,now,compare,continuous,true,disappeared);
            }
            if (independentlyStable.isEmpty()) return waiting(sample,disappeared);
            return commit(day,new Sample(independentlyStable,false,false),now,compare,accepted != null,false,disappeared);
        }

        private Observation commit(Day day,Sample sample,long now,boolean compare,boolean continuous,
                                   boolean stable,boolean disappeared) {
            var oldCounts = new LinkedHashMap<String,Integer>();
            boolean followup = day.followupMode();
            for (var e : sample.zones().entrySet()) {
                var extra = day.additional.get(e.getKey());
                Zone old = followup ? extra == null ? null : new Zone(extra.remaining(),null)
                        : compare ? day.comparedZone(e.getKey()) : day.zone(e.getKey());
                if (old != null && old.remaining() > e.getValue().remaining()) oldCounts.put(e.getKey(),old.remaining());
            }
            int prior = day.changes.size();
            boolean changed = day.accept(sample,continuous,compare,now);
            long completed = 0;
            var recorded = new HashSet<String>();
            for (int i=prior;i<day.changes.size();i++) {
                Change c = day.changes.get(i);
                completed += c.count();
                recorded.add(c.key());
            }
            long decreased = 0;
            var reductions = new ArrayList<Reduction>();
            for (var entry : oldCounts.entrySet()) {
                int next = sample.zones().get(entry.getKey()).remaining();
                decreased += entry.getValue()-next;
                reductions.add(new Reduction(entry.getValue(),next,recorded.contains(entry.getKey())));
            }
            return new Observation(stable,changed,sample,decreased,completed,List.copyOf(reductions),
                    disappeared ? LastCardEvidence.DISAPPEARED_UNVERIFIED : LastCardEvidence.NONE,Set.copyOf(recorded));
        }

        private static Observation waiting(Sample sample,boolean disappeared) {
            return new Observation(false,false,sample,0,0,List.of(),
                    disappeared ? LastCardEvidence.DISAPPEARED_UNVERIFIED : LastCardEvidence.NONE,Set.of());
        }
    }

    static final class Day {
        final LocalDate date;
        private final Map<String, Zone> zones = new LinkedHashMap<>();
        // The last applied count per zone for this day/session. Display values can be refreshed independently.
        private final Map<String, Zone> comparedZones = new LinkedHashMap<>();
        private final Map<String,RouteStart> routeStarts = new LinkedHashMap<>();
        private final Set<String> coveredRoute = new HashSet<>();
        private final List<Change> changes = new ArrayList<>();
        private final List<Break> breaks = new ArrayList<>();
        private final Map<String,String> zoneNames = new LinkedHashMap<>();
        private final Map<String,String> revisedZoneKeys = new LinkedHashMap<>();
        private final Set<String> driverClosed = new HashSet<>();
        private final Set<String> serverClosed = new HashSet<>();
        private final Set<String> discardedLast = new HashSet<>();
        private final Map<String,Additional> additional = new LinkedHashMap<>();
        private int additionalCompleted;
        private DeliveryZoneSweep.Result sweepSnapshot;
        private boolean manualSweepSnapshot;
        private Long lastVisibleRemaining;
        private Set<String> lastVisibleKeys = Set.of();
        private boolean beganAfterDeletion;
        private long pausedAt;
        private boolean started, partial, finished;
        private String partialReason = "";
        /** Why the last entire view could not lift a first-look partial: counts only, for the driver. */
        private String coverageCheck = "";
        // An old transmission total is retained separately for compatibility, never used as load.
        private Integer departed, manualDeparted, initialDeparture, matchedWithoutDeparture;
        private InitialOffer initialOffer;
        private boolean initialOfferDeclined;
        private int measuredInterval;

        Day(LocalDate date) { this.date = date; }
        static Day afterDeletion(LocalDate date) {
            var empty = new Day(date);
            empty.beganAfterDeletion = true;
            empty.markPartial("기록 삭제 후 다시 시작");
            return empty;
        }
        Long lastBannerRemaining() {
            if (!additional.isEmpty()) return additionalRemaining();
            if (followupMode()) return 0L;
            var liveSweep = currentSweep(sweepSnapshot);
            return liveSweep == null ? lastVisibleRemaining : Long.valueOf(liveSweep.remaining());
        }
        Map<String,Zone> lastBannerZones() {
            if (followupMode()) return Map.of(); // Historical sweep is diagnostic only after completion.
            var liveSweep = currentSweep(sweepSnapshot);
            if (liveSweep != null) return liveSweep.zones();
            var scoped = new LinkedHashMap<String,Zone>();
            zones.forEach((key,zone) -> { if (lastVisibleKeys.contains(key)) scoped.put(key,zone); });
            return Collections.unmodifiableMap(scoped);
        }
        boolean rememberVisibleRemaining(Sample sample) {
            if (followupMode() || sample.zones().isEmpty()) return false;
            long remaining = sample.zones().values().stream().mapToLong(Zone::remaining).sum();
            if (Objects.equals(lastVisibleRemaining,remaining) && lastVisibleKeys.equals(sample.zones().keySet())) return false;
            lastVisibleRemaining = remaining;
            lastVisibleKeys = Set.copyOf(sample.zones().keySet());
            return true;
        }
        boolean paused() { return pausedAt != 0; }
        boolean beganAfterDeletion() { return beganAfterDeletion; }
        boolean partial() { return partial; }
        /** Why this day became partial, for the driver; empty for older records. */
        String partialReason() { return partial ? partialReason : ""; }
        /** Deliveries surely happened before the watch began; only these days are shown as incomplete. */
        boolean missedStart() {
            return partial && ("첫 확인 전에 배송한 건 있음".equals(partialReason) || "기록 삭제 후 다시 시작".equals(partialReason));
        }
        String coverageCheck() { return partial && "첫 확인 때 일부 구역만 보임".equals(partialReason) ? coverageCheck : ""; }
        private void markPartial(String reason) {
            if (!partial) partialReason = reason;
            partial = true;
        }
        /** Before the first completion, an entire untouched view proves the whole load. */
        private boolean untouched(Map<String,Zone> view) {
            return !view.isEmpty() && view.values().stream().allMatch(z -> z.initial() != null && z.initial() == z.remaining());
        }
        private void clearScopePartial(Map<String,Zone> entireView) {
            if (partial && !beganAfterDeletion && changes.isEmpty() && untouched(entireView)) {
                partial = false;
                partialReason = "";
            }
        }
        /**
         * A first look that showed only some cards stops mattering once an entire view shows every card's
         * 초기 수량 and the list ledger accounts for each card's whole drop (초기 - 남은) and nothing else.
         */
        private boolean clearCoveredPartial(Map<String,Zone> entireView) {
            if (!partial || entireView.isEmpty() || !"첫 확인 때 일부 구역만 보임".equals(partialReason)) return false;
            String before = coverageCheck;
            if (beganAfterDeletion) coverageCheck = "기록 삭제 후 다시 시작";
            else if (followupMode()) coverageCheck = "추가 배송 확인 중";
            else {
                int noInitial = 0, short_ = 0, extra = 0;
                long gap = 0;
                for (var entry : entireView.entrySet()) {
                    Zone seen = entry.getValue(), kept = zones.get(entry.getKey());
                    Integer initial = seen.initial() != null ? seen.initial() : kept == null ? null : kept.initial();
                    if (initial == null || initial < seen.remaining()) { noInitial++; continue; }
                    long done = changes.stream().filter(change -> change.key().equals(entry.getKey())).mapToLong(Change::count).sum();
                    long dropped = initial - seen.remaining();
                    if (done < dropped) { short_++; gap += dropped - done; }
                    else if (done > dropped) { extra++; gap += done - dropped; }
                }
                long outside = changes.stream().filter(change -> !entireView.containsKey(change.key())).mapToLong(Change::count).sum();
                var parts = new ArrayList<String>();
                if (noInitial > 0) parts.add("초기 수량 안 보임 " + noInitial + "구역");
                if (short_ > 0) parts.add("기록 안 된 완료 있음 " + short_ + "구역");
                if (extra > 0) parts.add("초기보다 많이 셈 " + extra + "구역");
                if (gap > 0) parts.add("차이 " + gap + "건");
                if (outside > 0) parts.add("목록 밖 완료 " + outside + "건");
                if (parts.isEmpty()) {
                    partial = false;
                    partialReason = "";
                    coverageCheck = "";
                    return true;
                }
                coverageCheck = "전체 " + entireView.size() + "구역 중 " + String.join(" · ", parts);
            }
            return !coverageCheck.equals(before);
        }
        boolean finished() { return finished && additional.isEmpty(); }
        boolean observed() { return started || departure().count() != null || paused() || !breaks.isEmpty(); }
        boolean detected() { return started; }
        boolean hasDeliveryRecord() { return started || hasReconciliation(); }
        boolean hasReconciliation() { return departure().count() != null || matchedWithoutDeparture != null; }
        boolean hasFirstDelivery() { return !changes.isEmpty(); }
        boolean hasKnownRemaining() { return additionalRemaining() > 0 || hasOriginalRemaining(); }
        private boolean hasOriginalRemaining() { return zones.values().stream().anyMatch(zone -> zone.remaining() > 0); }

        boolean pause(long when) {
            if (paused() || when <= 0 || !date(when).equals(date)) return false;
            pausedAt = when;
            return true;
        }

        boolean resume(long when) {
            if (!paused() || when < pausedAt) return false;
            if (when > pausedAt) breaks.add(new Break(pausedAt, when));
            pausedAt = 0;
            return true;
        }

        // A parcel sent just before the pause is often confirmed a moment after it.
        private static final long PAUSE_GUARD_MS = 2*60_000;

        /**
         * Ends a forgotten pause at a delivery seen on the list or confirmed by the server. That delivery stays out
         * of the speed like the rest before it. The driver's own confirmation may be about an earlier delivery.
         */
        boolean resumeAfterDelivery() {
            if (!paused() || changes.isEmpty()) return false;
            var last = changes.get(changes.size()-1);
            return !last.driverConfirmed() && last.at()-pausedAt >= PAUSE_GUARD_MS && resume(last.at());
        }

        boolean reconcile(Integer sent, Integer withoutDeparture) {
            boolean changed = false;
            if (sent != null && (departed == null || sent > departed)) {
                departed = sent;
                changed = true;
            }
            if (withoutDeparture != null && !Objects.equals(matchedWithoutDeparture, withoutDeparture)) {
                matchedWithoutDeparture = withoutDeparture;
                changed = true;
            }
            return changed;
        }

        Departure departure() {
            if (initialDeparture != null) return new Departure(initialDeparture,DepartureSource.INITIAL_SWEEP);
            return new Departure(manualDeparted,manualDeparted == null ? DepartureSource.UNKNOWN : DepartureSource.DIRECT);
        }

        Integer departureTransmissions() { return departed; }
        Integer manualDeparture() { return manualDeparted; }
        InitialOffer initialOffer() { return initialOffer; }

        /**
         * Records the departure load from an entire sweep. Every card's 초기 수량 gives it directly; without
         * them only an untouched sweep before the first completion counts. Anything else stays unknown.
         */
        boolean offerInitialSweep(DeliveryZoneSweep.Result sweep,long now) {
            if (!sweep.entire() || sweep.zones().isEmpty() || !date(now).equals(date)) return false;
            boolean changed = false;
            if (!followupMode()) {
                boolean before = partial;
                clearScopePartial(sweep.zones());
                clearCoveredPartial(sweep.zones());
                changed = before != partial;
            }
            if (initialDeparture != null || manualDeparted != null || beganAfterDeletion) return changed;
            long count;
            if (sweep.zones().values().stream().allMatch(z -> z.initial() != null))
                count = sweep.zones().values().stream().mapToLong(z -> z.initial()).sum();
            else if (!hasFirstDelivery() && sweep.zones().values().stream()
                    .allMatch(z -> z.initial() == null || z.initial() == z.remaining()))
                count = sweep.remaining();
            else return changed;
            if (count <= 0 || count > 999_999) return changed;
            initialDeparture = (int)count;
            initialOffer = null;
            return true;
        }

        boolean confirmInitialSweep(InitialOffer shown) {
            if (shown == null || !shown.equals(initialOffer) || initialDeparture != null
                    || manualDeparted != null || initialOfferDeclined
                    || hasFirstDelivery() && changes.get(0).at() <= shown.observedAt()) return false;
            initialDeparture = shown.count();
            initialOffer = null;
            return true;
        }

        boolean declineInitialSweep(InitialOffer shown) {
            if (shown == null || !shown.equals(initialOffer)) return false;
            initialOffer = null;
            initialOfferDeclined = true;
            return true;
        }

        boolean setManualDeparture(Integer count) {
            if (count != null && (count < 0 || count > 999_999)) throw new IllegalArgumentException("Invalid departure count");
            if (initialDeparture != null) return false;
            if (Objects.equals(manualDeparted,count)) return false;
            manualDeparted = count;
            if (count != null && initialOffer != null) {
                initialOffer = null;
                initialOfferDeclined = true;
            }
            return true;
        }

        private boolean accept(Sample sample, boolean continuous, boolean compare, long now) {
            if (!date(now).equals(date)) return false;
            for (String key : sample.zones().keySet()) if (!key.matches(KEY)) return false;
            if (followupMode()) return compare && observeAdditional(sample.zones(),false);
            // An additional statistics-only boundary. Existing completion and pause calculations are unchanged.
            if (!continuous || measuredInterval == 0 || sample.zones().entrySet().stream().anyMatch(entry -> {
                Zone old = zones.get(entry.getKey()), next = entry.getValue();
                return old == null || next.remaining() > old.remaining()
                        || old.initial() != null && next.initial() != null && !old.initial().equals(next.initial());
            })) measuredInterval++;
            boolean changed = !started;
            if (compare) {
                for (var entry : sample.zones().entrySet()) {
                    // A stable, directly visible positive card can be new work. An old sweep cannot reopen it.
                    if (entry.getValue().remaining() > 0) changed |= discardedLast.remove(entry.getKey());
                    changed |= rememberRouteStart(entry.getKey(),entry.getValue(),false);
                }
                if (sample.allZones() && sample.zones().values().stream().anyMatch(z -> z.remaining() > 0))
                    changed |= coverRoute(sample.zones().keySet());
            }
            if (!started) {
                if (beganAfterDeletion) markPartial("기록 삭제 후 다시 시작");
                else if (!sample.allZones()) markPartial("첫 확인 때 일부 구역만 보임");
                else if (sample.zones().values().stream().anyMatch(zone -> zone.initial() == null))
                    markPartial("초기 수량이 보이지 않는 구역");
                else if (sample.zones().values().stream().anyMatch(zone -> zone.initial() != zone.remaining()))
                    markPartial("첫 확인 전에 배송한 건 있음");
            } else if (sample.allZones()) clearScopePartial(sample.zones());
            for (var entry : sample.zones().entrySet()) {
                String key = entry.getKey();
                Zone incoming = entry.getValue(), old = zones.get(key);
                boolean changedInitial = old != null && old.initial() != null && incoming.initial() != null
                        && !old.initial().equals(incoming.initial());
                Integer initial = incoming.initial() != null ? incoming.initial() : old == null ? null : old.initial();
                if (initial != null && initial < incoming.remaining()) initial = null;
                Zone current = new Zone(incoming.remaining(), initial);
                boolean recorded = false;
                if (compare && !closedZone(key)) {
                    Zone compared = comparedZones.get(key);
                    if (compared == null && current.remaining() > 0 && comparedZones.size() < 100) {
                        comparedZones.put(key,current);
                        changed = true;
                    } else if (compared != null && current.remaining() > compared.remaining()
                            && routeStarts.get(key) != null && !routeStarts.get(key).fromSweep()
                            && routeStarts.get(key).count() == current.remaining()
                            && changes.stream().noneMatch(change -> change.key().equals(key))) {
                        // No delivery was seen yet in this unscanned zone. A positively read
                        // increase can still establish its immediate pre-delivery quantity.
                        comparedZones.put(key,current);
                        changed = true;
                    } else if (compared != null && current.remaining() < compared.remaining()
                            && (compared.initial() == null || incoming.initial() == null || compared.initial().equals(incoming.initial()))
                            && (changes.isEmpty() || now >= changes.get(changes.size()-1).at())) {
                        changes.add(new Change(now,key,compared.remaining()-current.remaining(),!paused(),measuredInterval,false));
                        comparedZones.put(key,new Zone(current.remaining(),
                                compared.initial() == null ? current.initial() : compared.initial()));
                        recorded = changed = true;
                    }
                    // A higher reading in this same session can be an outdated reload. Do not
                    // raise the recorded floor and then count the already-applied decrease again.
                }
                if (!current.equals(old)) {
                    changed = true;
                    // Before the first completion, a newly seen card or count is still the starting load.
                    if (!recorded && !changes.isEmpty() && (old == null ? started && current.remaining() > 0
                            : changedInitial || old.remaining() != current.remaining())) {
                        markPartial(old == null ? "배송 중 새 구역이 보임" : "배송 중 남은 수량이 따로 바뀜");
                    }
                    zones.put(key, current);
                }
            }
            started = true;
            if (sample.allZones() && sample.zones().values().stream().anyMatch(z -> z.remaining() > 0)
                    && !sample.zones().keySet().equals(zones.keySet()) && !partial && !changes.isEmpty()) {
                markPartial("전체 목록과 기록된 구역이 다름");
                changed = true;
            }
            if (sample.allZones()) {
                var entire = new LinkedHashMap<String,Zone>();
                for (String key : sample.zones().keySet()) if (zones.containsKey(key)) entire.put(key, zones.get(key));
                if (entire.size() == sample.zones().size()) changed |= clearCoveredPartial(entire);
            }
            boolean noRemaining = routeProgress(Map.of()).complete();
            if (noRemaining && !finished) { finished = true; changed = true; }
            if (finished && sample.zones().values().stream().anyMatch(z -> z.remaining() > 0)) {
                finished = false;
                changed = true;
            }
            return changed;
        }

        RouteStart routeStart(String key) { return routeStarts.get(key); }

        String canonicalZoneKey(String scanned) {
            return zones.containsKey(scanned) ? scanned : revisedZoneKeys.getOrDefault(scanned,scanned);
        }

        AddedParcel missedParcelReading(String scanned,String name,int remaining) {
            if ("기타".equals(name) || revisedZoneKeys.containsKey(scanned)) return null;
            String prior = null;
            for (var entry : zoneNames.entrySet()) {
                String key = entry.getKey();
                Zone zone = zones.get(key);
                if (key.equals(scanned) || !name.equals(entry.getValue()) || zone == null || zone.remaining() == 0) continue;
                if (prior != null) return null;
                prior = key;
            }
            if (prior == null) return null;
            var addition = new AddedParcel(prior,scanned,name,remaining);
            return matchesMissedParcel(addition) ? addition : null;
        }

        private boolean matchesMissedParcel(AddedParcel addition) {
            String key = addition.prior(), scanned = addition.scanned();
            Zone previous = zones.get(key), compared = comparedZones.get(key), duplicate = zones.get(scanned);
            RouteStart start = routeStarts.get(key), duplicateStart = routeStarts.get(scanned);
            if (!scanned.matches(KEY) || revisedZoneKeys.size() >= 100 || followupMode() || compared == null
                    || compared.remaining() != previous.remaining()
                    || addition.remaining() != previous.remaining()+1 || start == null || start.count() >= 999_999
                    || closedZone(key) || discardedLast.contains(key)
                    || closedZone(scanned) || discardedLast.contains(scanned)
                    || lastVisibleKeys.contains(key) && lastVisibleKeys.contains(scanned)
                    || duplicate != null && (duplicate.remaining() != addition.remaining()
                    || !addition.name().equals(zoneNames.get(scanned)))
                    || duplicateStart != null && duplicateStart.count() != addition.remaining()) return false;
            var completed = completedByZone();
            long done = completed.getOrDefault(key,0L);
            return done > 0 && done+previous.remaining() == start.count() && !completed.containsKey(scanned);
        }

        boolean addMissedParcel(AddedParcel addition) {
            if (!addition.equals(missedParcelReading(addition.scanned(),addition.name(),addition.remaining()))) return false;
            String key = addition.prior(), scanned = addition.scanned();
            var start = routeStarts.get(key);
            var updated = new Zone(addition.remaining(),null);
            revisedZoneKeys.put(scanned,key);
            zones.remove(scanned);
            comparedZones.remove(scanned);
            routeStarts.remove(scanned);
            zoneNames.remove(scanned);
            if (coveredRoute.remove(scanned)) coveredRoute.add(key);
            zones.put(key,updated);
            comparedZones.put(key,updated);
            routeStarts.put(key,new RouteStart(start.count()+1,start.fromSweep(),start.referenceOnly(),start.capturedAfterFirst()));
            if (sweepSnapshot != null && (sweepSnapshot.zones().containsKey(key) || sweepSnapshot.zones().containsKey(scanned))) {
                var counts = new LinkedHashMap<>(sweepSnapshot.zones());
                counts.remove(scanned);
                counts.put(key,updated);
                sweepSnapshot = new DeliveryZoneSweep.Result(counts,sweepSnapshot.entire());
            }
            if (lastVisibleKeys.contains(key) || lastVisibleKeys.contains(scanned)) {
                var visible = new HashSet<>(lastVisibleKeys);
                visible.remove(scanned);
                visible.add(key);
                lastVisibleKeys = Set.copyOf(visible);
                lastVisibleRemaining = visible.stream().map(zones::get).filter(Objects::nonNull).mapToLong(Zone::remaining).sum();
            }
            return true;
        }

        private boolean rememberRouteStart(String key,Zone zone,boolean sweep) {
            if (zone.remaining() <= 0 || !key.matches(KEY) || closedZone(key) || discardedLast.contains(key)) return false;
            RouteStart prior = routeStarts.get(key);
            if (prior != null && (prior.fromSweep()
                    || !sweep && zone.remaining() <= prior.count()
                    || changes.stream().anyMatch(change -> change.key().equals(key)))) return false;
            if (prior == null && routeStarts.size() >= 100) return false;
            boolean explicitFirst = !hasFirstDelivery() && !beganAfterDeletion()
                    && Objects.equals(zone.initial(),zone.remaining());
            var start = new RouteStart(zone.remaining(),sweep,!explicitFirst,hasFirstDelivery() || beganAfterDeletion());
            if (start.equals(prior)) return false;
            routeStarts.put(key,start);
            return true;
        }

        private boolean coverRoute(Set<String> keys) {
            boolean changed = false;
            for (String key : keys) if (key.matches(KEY) && coveredRoute.size() < 100) changed |= coveredRoute.add(key);
            return changed;
        }

        boolean rememberSweepStarts(DeliveryZoneSweep.Result result) {
            boolean changed = false;
            for (var entry : result.zones().entrySet())
                changed |= rememberRouteStart(entry.getKey(),entry.getValue(),true);
            if (result.entire() && result.remaining() > 0) changed |= coverRoute(result.zones().keySet());
            // Each sweep entry was read from a settled card. It can establish a missing baseline
            // before a batch is delivered in a zone that is outside the final viewport.
            return seedComparison(result.zones()) | changed;
        }

        /**
         * A zone is accounted for when a complete sweep saw it, or when it is already finished at a
         * verified zero. A finished card leaves the strip, so a later complete sweep cannot see it.
         */
        private boolean routeAccounted(String key) {
            if (coveredRoute.contains(key)) return true;
            Zone zone = zones.get(key), compared = comparedZones.get(key);
            return zone != null && zone.remaining() == 0
                    && (closedZone(key) || compared != null && compared.remaining() == 0);
        }

        RouteProgress routeProgress(Map<String,Zone> scopedCounts) {
            // Some complete sweep must have proven the remaining zones; closed zones alone prove nothing.
            boolean entire = !routeStarts.isEmpty() && !coveredRoute.isEmpty()
                    && routeStarts.keySet().stream().allMatch(this::routeAccounted);
            for (var entry : scopedCounts.entrySet()) if (entry.getValue().remaining() > 0
                    && !routeStarts.containsKey(entry.getKey())) entire = false;
            var keys = entire || scopedCounts.isEmpty() ? routeStarts.keySet() : scopedCounts.keySet();
            long total = 0, remaining = 0;
            boolean reference = false, late = false, allDirectlyZero = true, countsMissing = false;
            for (String key : keys) {
                RouteStart start = routeStarts.get(key);
                Zone zone = scopedCounts.getOrDefault(key,zones.get(key));
                if (start == null || zone == null) {
                    if (zone != null && zone.remaining() > 0) countsMissing = true;
                    continue;
                }
                total += start.count();
                remaining += zone.remaining();
                reference |= start.referenceOnly();
                late |= start.capturedAfterFirst();
                Zone compared = comparedZones.get(key);
                allDirectlyZero &= zone.remaining() == 0 && compared != null && compared.remaining() == 0;
            }
            boolean initialAgrees = entire && initialDeparture != null && initialDeparture.longValue() == total;
            long completed = changes.stream().filter(change -> keys.contains(change.key()))
                    .mapToLong(Change::count).sum();
            if (countsMissing) return new RouteProgress(0,remaining,completed,false,true,false);
            return new RouteProgress(total,remaining,completed,entire,late || reference && !initialAgrees,
                    entire && total > 0 && allDirectlyZero && hasFirstDelivery());
        }

        boolean allPositiveRouteVisible(Map<String,Zone> observed) {
            for (String key : routeStarts.keySet()) {
                Zone zone = zones.get(key), visible = observed.get(key);
                if (zone == null || zone.remaining() > 0 && (visible == null || visible.remaining() != zone.remaining()))
                    return false;
            }
            return true;
        }

        Set<String> positiveKeysFromEntireSweep() {
            if (sweepSnapshot == null || !sweepSnapshot.entire()) return Set.of();
            var positive = new HashSet<String>();
            for (var entry : zones.entrySet()) {
                String key = entry.getKey();
                if (entry.getValue().remaining() <= 0 || closedZone(key) || discardedLast.contains(key)) continue;
                if (!sweepSnapshot.zones().containsKey(key)) return Set.of();
                positive.add(key);
            }
            return positive;
        }

        /** Read-only projection for startup. A generic empty card can never create an entry. */
        SavedCompletion savedCompletion(long now) {
            return date(now).equals(date) && additional.isEmpty() ? originalCompletion() : null;
        }

        private SavedCompletion originalCompletion() {
            if (changes.isEmpty()) return null;
            var route = routeProgress(Map.of());
            if (route.complete()) return new SavedCompletion(changes.stream().mapToLong(Change::count).sum(),route.referenceOnly());
            if (hasOriginalRemaining()) return null;
            Integer initial = departure().count();
            boolean exactEligible = !partial && !beganAfterDeletion && initial != null && initial > 0;
            if (!finished && !exactEligible) return null;
            long delivered = changes.stream().mapToLong(Change::count).sum();
            if (exactEligible && delivered-additionalCompleted == initial) return new SavedCompletion(delivered,false);
            // Older builds also saved a real finished day before the per-zone start table existed.
            // Require the journal and no positive saved zone to avoid trusting an old placeholder.
            if (finished && delivered > 0) return new SavedCompletion(delivered,partial);
            return null;
        }

        boolean followupMode() { return !additional.isEmpty() || originalCompletion() != null; }
        Map<String,Additional> additional() { return Collections.unmodifiableMap(additional); }
        long additionalRemaining() { return additional.values().stream().mapToLong(Additional::remaining).sum(); }

        boolean reassignAdditionalScan(FollowupScanWatch.Assignment assignment,String name) {
            String temporary = assignment.temporary(), assigned = assignment.assigned();
            var load = additional.get(temporary);
            if (load == null || load.unresolved() != 1 || load.remaining() != 1
                    || !"기타".equals(zoneNames.get(temporary)) || additional.containsKey(assigned)
                    || !assigned.matches(KEY) || name == null || name.isBlank() || name.length() > 52 || "기타".equals(name))
                return false;
            additional.remove(temporary);
            if (!zones.containsKey(temporary)) zoneNames.remove(temporary);
            additional.put(assigned,load);
            zoneNames.put(assigned,name);
            return true;
        }

        private static final long ROUND_GUARD_MS = 2*60_000, ROUND_REST_MS = 10*60_000;
        // The way to the next address between two scanned batches is work, so only a long gap is a break there.
        private static final long SCAN_REST_MS = 30*60_000, SCAN_RECENT_MS = 30*60_000, SCAN_GUARD_MS = 30_000;

        /** The time between two rounds is a break. A break the driver already took there is kept as it is. */
        private void restBetweenRounds(long now,long least) {
            long from = changes.get(changes.size()-1).at(), to = paused() ? pausedAt : now;
            if (to-from < least) return;
            if (!breaks.isEmpty()) from = Math.max(from,breaks.get(breaks.size()-1).to());
            if (to > from) breaks.add(new Break(from,to));
        }

        boolean restEndsAt(long now) { return !breaks.isEmpty() && breaks.get(breaks.size()-1).to() == now; }

        private boolean untouchedTemporary(String key) {
            return "기타".equals(zoneNames.get(key)) && changes.stream().noneMatch(change -> change.key().equals(key));
        }

        /** First seen after the first completion and still without one of its own: not part of the first load. */
        private boolean lateLoad(String key) {
            var start = routeStarts.get(key);
            return start != null && start.capturedAfterFirst() && doneIn(key) == 0;
        }

        private long doneIn(String key) { return completedByZone().getOrDefault(key,0L); }

        /** Reopens or raises a zone. Earlier completions stay, and only later decreases can be counted. */
        private void setLoad(String key,Zone load) {
            driverClosed.remove(key);
            serverClosed.remove(key);
            discardedLast.remove(key);
            zones.put(key,load);
            comparedZones.put(key,load);
            routeStarts.put(key,new RouteStart((int)Math.min(999_999,doneIn(key)+load.remaining()),true,false,false));
        }

        /**
         * A whole-list refresh pressed by the driver can bring the next round's load, also in zones already
         * finished. It only adds load, never a completion. Returns the added parcels, or 0 to keep the old rules.
         */
        int startRound(DeliveryZoneSweep.Result sweep,Map<String,String> names,long now) {
            if (!sweep.entire() || !date(now).equals(date) || !hasFirstDelivery() || sweep.zones().size() > 100
                    || sweep.zones().keySet().stream().anyMatch(key -> !key.matches(KEY))) return 0;
            boolean followup = followupMode();
            boolean allDone = followup || zones.entrySet().stream()
                    .allMatch(e -> e.getValue().remaining() == 0 || untouchedTemporary(e.getKey()) || lateLoad(e.getKey()));
            var loads = new LinkedHashMap<String,Zone>();
            long added = 0;
            boolean raised = false;
            for (var entry : sweep.zones().entrySet()) {
                String key = entry.getKey();
                Zone next = entry.getValue();
                if (next.remaining() <= 0) continue;
                var extra = additional.get(key);
                // Parcels that already left this extra load still need the driver's answer first.
                if (extra != null && extra.unresolved() > next.remaining()) return 0;
                Zone known = zones.get(key), compared = comparedZones.get(key);
                int floor = followup || known == null || closedZone(key) || allDone && lateLoad(key) ? 0
                        : compared == null ? known.remaining() : compared.remaining();
                if (next.remaining() <= floor) continue;
                long last = 0, confirmed = 0;
                for (Change change : changes) if (change.key().equals(key)) {
                    last = change.at();
                    confirmed = change.driverConfirmed() ? change.count() : 0;
                }
                // Right after a completion the list can still show the old count.
                if (last > now-ROUND_GUARD_MS) { if (followup) return 0; continue; }
                // The driver's own confirmation is not undone by the same card still being listed.
                if (!followup && driverClosed.contains(key) && next.remaining() <= confirmed) continue;
                loads.put(key,next);
                added += next.remaining()-floor;
                raised |= known != null;
            }
            // One extra parcel after the finish keeps its own confirmation flow.
            if (loads.isEmpty() || followup && added < 2 || !allDone && !raised) return 0;
            var all = new HashSet<>(zones.keySet());
            all.addAll(additional.keySet());
            all.addAll(sweep.zones().keySet());
            if (all.size() > 100) return 0;

            for (String key : List.copyOf(zones.keySet()))
                if (untouchedTemporary(key) && !loads.containsKey(key)) forgetZone(key);
            if (followup) foldAdditional(loads);
            settleFinishedStarts();
            if (allDone) restBetweenRounds(now,ROUND_REST_MS);
            loads.forEach(this::setLoad);
            refreshRemaining(sweep.zones());
            rememberNames(names);
            rememberSweepStarts(sweep);
            setSweepSnapshot(sweep,false);
            finished = false;
            measuredInterval++;
            boolean listed = zones.entrySet().stream().allMatch(e -> e.getValue().remaining() == 0
                    || sweep.zones().containsKey(e.getKey()));
            if (added > 1 && (allDone || initialDeparture != null) && listed && manualDeparted == null
                    && !beganAfterDeletion && !missedStart()) {
                long total = routeStarts.values().stream().mapToLong(RouteStart::count).sum();
                if (total <= 999_999) initialDeparture = (int)total;
                initialOffer = null;
            }
            return (int)Math.min(Integer.MAX_VALUE,added);
        }

        /** Time left before a card of a zone that just finished can be trusted, or 0. */
        long scanGuardLeft(long now) {
            return changes.isEmpty() ? 0 : Math.max(0,changes.get(changes.size()-1).at()+SCAN_GUARD_MS-now);
        }

        /** Cheap check before a copy of the day is made: a listed card holds more than this day counts on. */
        boolean mayAddScans(Map<String,Zone> cards) {
            boolean followup = followupMode();
            return cards.entrySet().stream().anyMatch(card -> card.getValue().remaining() > 0
                    && (followup || card.getValue().remaining() > scanFloor(card.getKey())));
        }

        /** What the ledger still counts on in a known zone. A new zone starts through the ordinary list reading. */
        private int scanFloor(String key) {
            if (zones.containsKey(key) && closedZone(key)) return 0;
            Zone compared = comparedZones.get(key);
            return zones.containsKey(key) && compared != null ? compared.remaining() : Integer.MAX_VALUE;
        }

        /**
         * New scans can raise an open zone, or put parcels back in a finished zone or a finished day. A card is new load when the
         * last scan came after everything recorded in its zone; otherwise the scan messages must cover it.
         * It only adds load, never a completion.
         */
        int addScans(Map<String,Zone> cards,Map<String,String> names,int scans,long scannedAt,long now) {
            boolean recent = scannedAt > 0 && scannedAt <= now && now-scannedAt <= SCAN_RECENT_MS && date(scannedAt).equals(date);
            if (scans < 1 && !recent || !date(now).equals(date)) return 0;
            boolean followup = followupMode();
            var loads = new LinkedHashMap<String,Zone>();
            var unproven = new HashSet<String>();
            long credit = 0, added = 0;
            boolean tooSoon = false;
            for (var entry : cards.entrySet()) {
                String key = entry.getKey();
                int remaining = entry.getValue().remaining();
                int floor = followup ? 0 : scanFloor(key);
                if (remaining <= floor || !key.matches(KEY)) continue;
                var extra = additional.get(key);
                // Parcels that already left this extra load still need the driver's answer first.
                if (extra != null && extra.unresolved() > remaining) return 0;
                long last = 0, confirmed = 0;
                for (Change change : changes) if (change.key().equals(key)) {
                    last = change.at();
                    confirmed = change.driverConfirmed() ? change.count() : 0;
                }
                loads.put(key,entry.getValue());
                boolean soon = last > now-SCAN_GUARD_MS;
                if (recent && last < scannedAt && !soon && !(driverClosed.contains(key) && remaining <= confirmed)) continue;
                unproven.add(key);
                credit += remaining-floor;
                tooSoon |= soon;
            }
            if (credit > scans) {
                if (followup && tooSoon) return 0;
                loads.keySet().removeAll(unproven);
            }
            var all = new HashSet<>(zones.keySet());
            all.addAll(additional.keySet());
            all.addAll(loads.keySet());
            if (loads.isEmpty() || all.size() > 100) return 0;
            for (var load : loads.entrySet())
                added += load.getValue().remaining()-(followup ? 0 : scanFloor(load.getKey()));
            boolean sumIsDeparture = initialDeparture != null && initialDeparture == startedLoad() && manualDeparted == null
                    && !beganAfterDeletion && !missedStart();
            if (hasFirstDelivery() && zones.entrySet().stream()
                    .allMatch(e -> e.getValue().remaining() == 0 || untouchedTemporary(e.getKey())))
                restBetweenRounds(now,SCAN_REST_MS);
            if (followup) {
                foldAdditional(loads);
                settleFinishedStarts();
                coverRoute(loads.keySet());
                measuredInterval++;
            }
            loads.forEach(this::setLoad);
            rememberNames(names);
            if (sweepSnapshot != null) {
                var counts = new LinkedHashMap<>(sweepSnapshot.zones());
                counts.putAll(loads);
                sweepSnapshot = new DeliveryZoneSweep.Result(counts,sweepSnapshot.entire());
            }
            if (sumIsDeparture && startedLoad() <= 999_999) {
                initialDeparture = (int)startedLoad();
                initialOffer = null;
            }
            finished = false;
            return (int)Math.min(Integer.MAX_VALUE,added);
        }

        private long startedLoad() { return routeStarts.values().stream().mapToLong(RouteStart::count).sum(); }

        /** Extra parcels outside the new load stay as an open question in the ordinary list. */
        private void foldAdditional(Map<String,Zone> loads) {
            additional.forEach((key,load) -> { if (!loads.containsKey(key)) setLoad(key,new Zone(load.unresolved(),null)); });
            additional.clear();
            additionalCompleted = 0;
        }

        /** A finished zone starts with at least what was delivered there, extra parcels included. */
        private void settleFinishedStarts() {
            for (var entry : zones.entrySet()) {
                long done = doneIn(entry.getKey());
                if (entry.getValue().remaining() != 0 || done <= 0) continue;
                comparedZones.putIfAbsent(entry.getKey(),entry.getValue());
                var start = routeStarts.get(entry.getKey());
                if (start == null || start.count() < done)
                    routeStarts.put(entry.getKey(),new RouteStart((int)Math.min(999_999,done),true,false,false));
            }
        }

        /** The scanned parcel moved from "기타" to its own zone, so the first card must not count as another one. */
        boolean releaseTemporary(String key) {
            if (followupMode()) {
                var extra = additional.get(key);
                if (extra == null || extra.unresolved() != extra.remaining() || !untouchedTemporary(key)) return false;
                additional.remove(key);
                if (!zones.containsKey(key)) zoneNames.remove(key);
                return true;
            }
            if (!zones.containsKey(key) || !untouchedTemporary(key)) return false;
            forgetZone(key);
            return true;
        }

        private void forgetZone(String key) {
            zones.remove(key);
            comparedZones.remove(key);
            routeStarts.remove(key);
            coveredRoute.remove(key);
            zoneNames.remove(key);
            discardedLast.remove(key);
            revisedZoneKeys.remove(key);
            revisedZoneKeys.values().removeIf(key::equals);
            if (sweepSnapshot != null && sweepSnapshot.zones().containsKey(key)) {
                var counts = new LinkedHashMap<>(sweepSnapshot.zones());
                counts.remove(key);
                sweepSnapshot = counts.isEmpty() ? null : new DeliveryZoneSweep.Result(counts,sweepSnapshot.entire());
            }
            if (lastVisibleKeys.contains(key)) {
                var visible = new HashSet<>(lastVisibleKeys);
                visible.remove(key);
                lastVisibleKeys = Set.copyOf(visible);
                lastVisibleRemaining = visible.isEmpty() ? null
                        : (Long)visible.stream().map(zones::get).filter(Objects::nonNull).mapToLong(Zone::remaining).sum();
            }
        }

        /** The sweep as the ledger shows it: zones already confirmed as finished stay finished. */
        DeliveryZoneSweep.Result confirmedSweep(DeliveryZoneSweep.Result raw) {
            if (followupMode()) return raw;
            var counts = new LinkedHashMap<String,Zone>();
            raw.zones().forEach((key,zone) -> counts.put(key,applyDriverConfirmation(key,zone)));
            return new DeliveryZoneSweep.Result(counts,raw.entire());
        }

        /** A post-close count change has no delivery/cancellation provenance. Keep it out of the journal. */
        boolean observeAdditional(Map<String,Zone> observed,boolean positiveOnly) {
            boolean changed = false;
            for (var entry : observed.entrySet()) {
                String key = entry.getKey();
                int remaining = entry.getValue().remaining();
                var prior = additional.get(key);
                if (!key.matches(KEY) || remaining == 0 && (positiveOnly || prior == null)
                        || prior == null && additional.size() >= 100) continue;
                // A sweep may find a new extra, but aggregate/old sweep values must not reduce it.
                if (positiveOnly && prior != null) continue;
                var next = new Additional(prior == null ? remaining : Math.max(prior.unresolved(),remaining),remaining);
                if (!next.equals(prior)) { additional.put(key,next); changed = true; }
            }
            return changed;
        }

        boolean resolveAdditional(String key,int expected,boolean missing,boolean delivered,long now) {
            return resolveAdditional(key,expected,missing,delivered,false,now);
        }

        boolean confirmServerAdditional(String key,int count,long now) {
            var load = additional.get(key);
            return load != null && load.remaining() == count
                    && resolveAdditional(key,count,true,true,true,now);
        }

        private boolean resolveAdditional(String key,int expected,boolean missing,boolean delivered,boolean server,long now) {
            var current = additional.get(key);
            if (current == null || changes.isEmpty() || expected < 1 || expected != current.toReview(missing) || !date(now).equals(date)
                    || delivered && (now < changes.get(changes.size()-1).at()
                    || (long)additionalCompleted+expected > Integer.MAX_VALUE)) return false;
            int remaining = current.unresolved()-expected;
            if (remaining == 0) additional.remove(key);
            else additional.put(key,new Additional(remaining,remaining));
            if (delivered) {
                zones.putIfAbsent(key,new Zone(0,null)); // Keep the old baseline and exclude extra load from departure.
                changes.add(new Change(now,key,expected,!paused(),++measuredInterval,false,server));
                additionalCompleted += expected;
            } else if (remaining == 0 && !zones.containsKey(key)) zoneNames.remove(key);
            return true;
        }

        Scope scope(Sample current) {
            long left = 0, total = 0;
            boolean allInitial = !current.zones().isEmpty();
            for (var entry : current.zones().entrySet()) {
                Zone zone = zones.getOrDefault(entry.getKey(), entry.getValue());
                left += zone.remaining();
                if (zone.initial() == null) allInitial = false;
                else total += zone.initial();
            }
            return new Scope(current.zones().size(), left, allInitial ? total : null,
                    current.allZones() && allInitial && !partial);
        }

        Zone zone(String key) { return zones.get(key); }

        Zone comparedZone(String key) { return comparedZones.get(key); }

        private boolean seedComparison(Map<String,Zone> visible) {
            boolean changed = false;
            for (var entry : visible.entrySet()) {
                String key = entry.getKey();
                Zone zone = entry.getValue();
                if (!zones.containsKey(key) || zone.remaining() == 0 || closedZone(key) || discardedLast.contains(key)
                        || comparedZones.size() >= 100) continue;
                if (comparedZones.putIfAbsent(key,zone) == null) changed = true;
            }
            return changed;
        }

        Map<String,String> zoneNames() { return Collections.unmodifiableMap(zoneNames); }
        Map<String,Long> completedByZone() {
            var counts = new LinkedHashMap<String,Long>();
            for (var change : changes) counts.merge(change.key(),(long)change.count(),Long::sum);
            return counts;
        }
        boolean driverConfirmed(String key) { return driverClosed.contains(key); }
        boolean serverConfirmed(String key) { return serverClosed.contains(key); }
        private boolean closedZone(String key) { return driverClosed.contains(key) || serverClosed.contains(key); }
        long driverConfirmedCount() {
            return changes.stream().filter(Change::driverConfirmed).mapToLong(Change::count).sum();
        }
        long lastDriverConfirmation() {
            return changes.stream().filter(Change::driverConfirmed).mapToLong(Change::at).max().orElse(0);
        }
        boolean rememberNames(Map<String,String> observed) {
            boolean changed = false;
            for (var entry : observed.entrySet()) {
                String name = entry.getValue();
                if ((!zones.containsKey(entry.getKey()) && !additional.containsKey(entry.getKey()))
                        || name == null || name.isBlank() || name.length() > 52) continue;
                changed |= !name.equals(zoneNames.put(entry.getKey(),name));
            }
            return changed;
        }

        boolean canConfirmLast(String key) {
            Zone zone = zones.get(key);
            return additional.isEmpty() && zoneNames.containsKey(key) && zone != null && zone.remaining() > 0
                    && !closedZone(key) && !discardedLast.contains(key);
        }

        boolean discardLast(String key,long now) {
            if (!date(now).equals(date) || !canConfirmLast(key)) return false;
            var old = zones.get(key);
            cancelOrdinaryScans(key,old,0);
            return true;
        }

        boolean cancelScans(String key,int previous,int remaining,long now) {
            if (!date(now).equals(date) || remaining < 0 || previous <= remaining) return false;
            int count = previous-remaining;
            if (followupMode()) {
                var pending = additional.get(key);
                if (pending == null || pending.remaining() != previous) return false;
                int unresolved = pending.unresolved()-count;
                if (unresolved == 0) {
                    additional.remove(key);
                    if (!zones.containsKey(key)) zoneNames.remove(key);
                } else additional.put(key,new Additional(unresolved,remaining));
                return true;
            }
            var old = zones.get(key);
            var compared = comparedZones.get(key);
            if (old == null || old.remaining() != previous || closedZone(key)
                    || compared != null && compared.remaining() < previous) return false;
            cancelOrdinaryScans(key,old,remaining);
            return true;
        }

        private void cancelOrdinaryScans(String key,Zone old,int remaining) {
            int count = old.remaining()-remaining;
            Integer initial = old.initial();
            if (initial != null && remaining == 0) initial -= count;
            var updated = new Zone(remaining,initial);
            zones.put(key,updated);
            comparedZones.put(key,updated);
            if (remaining == 0) discardedLast.add(key);
            var start = routeStarts.get(key);
            if (start != null) {
                if (start.count() <= count) routeStarts.remove(key);
                else routeStarts.put(key,new RouteStart(Math.max(remaining,start.count()-count),
                        start.fromSweep(),start.referenceOnly(),start.capturedAfterFirst()));
            }
            forgetLastVisibleCount(key,count);
            if (remaining > 0 && sweepSnapshot != null && sweepSnapshot.zones().containsKey(key))
                sweepSnapshot = sweepSnapshot.visibleUpdate(Map.of(key,updated));
            if (routeProgress(Map.of()).complete()) finished = true;
        }

        boolean discardedLast(String key) { return discardedLast.contains(key); }
        DeliveryZoneSweep.Result currentSweep(DeliveryZoneSweep.Result historic) {
            if (historic == null || discardedLast.isEmpty() || historic.zones().keySet().stream().noneMatch(discardedLast::contains))
                return historic;
            var remaining = new LinkedHashMap<>(historic.zones());
            remaining.keySet().removeAll(discardedLast);
            return new DeliveryZoneSweep.Result(remaining,historic.entire());
        }

        boolean confirmLast(String key,long now) {
            return recordFinal(key,now,false);
        }

        boolean confirmServerFinal(String key,int count,long now) {
            return canConfirmLast(key) && zones.get(key).remaining() == count && recordFinal(key,now,true);
        }

        private boolean recordFinal(String key,long now,boolean server) {
            if (!date(now).equals(date) || !canConfirmLast(key)
                    || !changes.isEmpty() && now < changes.get(changes.size()-1).at()) return false;
            var old = zones.get(key);
            int count = old.remaining();
            rememberRouteStart(key,old,false);
            var zero = new Zone(0,old.initial());
            zones.put(key,zero);
            (server ? serverClosed : driverClosed).add(key);
            comparedZones.put(key,zero);
            forgetLastVisibleCount(key,count);
            boolean counted = sweepSnapshot != null && sweepSnapshot.zones().containsKey(key);
            if (counted) sweepSnapshot = sweepSnapshot.visibleUpdate(Map.of(key,zero));
            boolean fullScope = counted && sweepSnapshot.entire() && sweepSnapshot.zones().keySet().containsAll(zones.keySet());
            if (!hasFirstDelivery()) markPartial("첫 배송을 처리 확인으로 기록");
            else if (!fullScope) markPartial("처리 확인 때 전체 목록 확인 안 됨");
            started = true;
            if (fullScope && zones.values().stream().allMatch(zone -> zone.remaining() == 0)) finished = true;
            changes.add(new Change(now,key,count,!paused(),++measuredInterval,!server,server));
            if (routeProgress(Map.of()).complete()) finished = true;
            return true;
        }

        private void forgetLastVisibleCount(String key,int count) {
            if (lastVisibleRemaining != null && lastVisibleKeys.contains(key))
                lastVisibleRemaining = Math.max(0,lastVisibleRemaining-count);
        }

        Zone applyDriverConfirmation(String key,Zone incoming) {
            return closedZone(key) ? zones.get(key) : incoming;
        }

        private Sample applyDriverConfirmations(Sample raw) {
            if (driverClosed.isEmpty() && serverClosed.isEmpty() || raw.zones().keySet().stream().noneMatch(this::closedZone)) return raw;
            var adjusted = new LinkedHashMap<String,Zone>();
            raw.zones().forEach((key,value) -> adjusted.put(key,applyDriverConfirmation(key,value)));
            return new Sample(adjusted,raw.allZones(),raw.explicitZero());
        }

        DeliveryZoneSweep.Result sweepSnapshot() { return sweepSnapshot; }
        boolean manualSweepSnapshot() { return manualSweepSnapshot; }

        boolean confirmManualCoverage(DeliveryZoneSweep.Result reviewed,Map<String,String> names,long now) {
            if (!date(now).equals(date) || reviewed.zones().isEmpty() || followupMode()
                    || reviewed.zones().keySet().stream().anyMatch(key -> !key.matches(KEY))
                    || zones.entrySet().stream().anyMatch(entry -> entry.getValue().remaining() > 0
                    && !reviewed.zones().containsKey(entry.getKey()))) return false;

            var counts = new LinkedHashMap<>(reviewed.zones());
            boolean hasRecordedEmptyZone = false;
            // Already closed cards can disappear from the source list while the driver is browsing.
            for (String key : routeStarts.keySet()) {
                Zone zone = zones.get(key), compared = comparedZones.get(key);
                if (zone != null && zone.remaining() == 0 && compared != null && compared.remaining() == 0) {
                    counts.putIfAbsent(key,zone);
                    hasRecordedEmptyZone = true;
                }
            }
            // A generic empty screen cannot create a completed route without prior work.
            if (counts.size() > 100 || reviewed.remaining() == 0 && (!hasFirstDelivery() || !hasRecordedEmptyZone)) return false;
            var full = new DeliveryZoneSweep.Result(counts,true);
            offerInitialSweep(full,now);
            refreshRemaining(full.zones());
            rememberNames(names);
            rememberSweepStarts(full);
            coveredRoute.retainAll(routeStarts.keySet());
            coverRoute(full.zones().keySet());
            setSweepSnapshot(full,true);
            if (routeProgress(Map.of()).complete()) finished = true;
            return true;
        }

        boolean acceptSweepSnapshot(DeliveryZoneSweep.Result result,boolean manual) {
            // A repeat scan can refresh previously verified coverage even if it cannot prove both edges again.
            if (sweepSnapshot != null && !result.entire()) {
                var refreshed = DeliveryManualZoneScan.refreshKnown(sweepSnapshot,result.zones());
                if (refreshed.entire()) return setSweepSnapshot(refreshed,manualSweepSnapshot);
                if (sweepSnapshot.zones().size() > result.zones().size()
                        && sweepSnapshot.zones().keySet().containsAll(result.zones().keySet()))
                    return setSweepSnapshot(refreshed,manualSweepSnapshot);
            }
            return setSweepSnapshot(result,manual);
        }
        boolean setSweepSnapshot(DeliveryZoneSweep.Result result,boolean manual) {
            if (result == null || result.zones().isEmpty()) return false;
            if (!driverClosed.isEmpty() || !serverClosed.isEmpty()) {
                var normalized = new LinkedHashMap<String,Zone>();
                result.zones().forEach((key,zone) -> normalized.put(key,applyDriverConfirmation(key,zone)));
                result = new DeliveryZoneSweep.Result(normalized,result.entire());
            }
            if (result.equals(sweepSnapshot) && manual == manualSweepSnapshot) return false;
            sweepSnapshot = result;
            manualSweepSnapshot = manual;
            return true;
        }

        /** A manual sweep is a new count baseline, never a delivery-completion event. */
        boolean refreshRemaining(Map<String, Zone> confirmed) {
            boolean changed = false;
            for (var entry : confirmed.entrySet()) {
                if (!entry.getKey().matches(KEY) || discardedLast.contains(entry.getKey())) continue;
                var next = applyDriverConfirmation(entry.getKey(),entry.getValue());
                var old = zones.get(entry.getKey());
                if (old != null && old.initial() != null && next.initial() == null && old.initial() >= next.remaining())
                    next = new Zone(next.remaining(), old.initial());
                if (old == null && zones.size() >= 100) continue;
                if (old != null && old.equals(next)) continue;
                // A lower count the list ledger has not counted yet is still counted on the next list view.
                Zone compared = comparedZones.get(entry.getKey());
                boolean ledgerPending = old != null && compared != null && next.remaining() <= compared.remaining()
                        && Objects.equals(old.initial(), next.initial());
                if (started && !changes.isEmpty() && !ledgerPending)
                    markPartial(old == null ? "갱신에서 새 구역이 보임" : "갱신에서 남은 수량이 따로 바뀜");
                zones.put(entry.getKey(), next);
                changed = true;
            }
            return changed;
        }

        Long lastConfirmedRemaining(Sample visible) {
            if (visible.zones().isEmpty()) return null;
            long remaining = 0;
            for (String key : visible.zones().keySet()) {
                Zone confirmed = zones.get(key);
                if (confirmed == null) return null;
                remaining += confirmed.remaining();
            }
            return remaining;
        }

        Metrics metrics(long now, boolean live) {
            if (changes.isEmpty()) return new Metrics(0, 0, 0, 0, 0, 0);
            long first = changes.get(0).at(), last = changes.get(changes.size() - 1).at();
            long end = live && !finished ? Math.max(now, last) : last;
            long rest = 0, completed = 0, working = 0;
            for (Break stop : breaks) rest += intersection(first, end, stop.from(), stop.to());
            if (paused()) rest += intersection(first, end, pausedAt, end);
            for (Change change : changes) {
                completed += change.count();
                if (change.working()) working += change.count();
            }
            return new Metrics(first, last, completed, working, Math.max(0, end - first - rest), rest);
        }

        long recent(long now) {
            return changes.stream().filter(c -> c.at() > now - HOUR && c.at() <= now).mapToLong(Change::count).sum();
        }

        Long eta(Sample current, long now) {
            var scope = scope(current);
            if (paused() || finished || scope.remaining() == 0) return null;
            var metrics = metrics(now, true);
            long active = 0, previousAt = Long.MIN_VALUE;
            int distinct = 0;
            for (Change change : changes) {
                if (!change.working() || !current.zones().containsKey(change.key())) continue;
                active += change.count();
                if (previousAt != change.at()) distinct++;
                previousAt = change.at();
            }
            if (distinct < 2 || metrics.workMs() < MIN_ETA_WORK) return null;
            return finishAt(scope.remaining(),now,metrics.workMs(),active);
        }

        Long estimatedFinish(long remaining,long now,Metrics metrics) {
            if (paused() || finished || remaining <= 0 || !speedReady(now)) return null;
            return finishAt(remaining,now,metrics.workMs(),metrics.workingCompleted());
        }

        private static Long finishAt(long remaining,long now,long workMs,long completed) {
            if (completed <= 0) return null;
            double duration = remaining * (double)workMs / completed;
            if (!Double.isFinite(duration) || duration < 0 || duration > 7 * 24 * HOUR) return null;
            return now + (long)Math.ceil(duration);
        }

        boolean speedReady(long now) {
            return changes.stream().filter(Change::working).map(Change::at).distinct().limit(2).count() >= 2
                    && metrics(now, true).workMs() >= MIN_ETA_WORK;
        }

        SpeedSample verifiedWeekdaySpeed(long now) {
            if (!partial) {
                var metrics = metrics(now, false);
                return speedReady(metrics.last()) ? new SpeedSample(metrics.workingCompleted(), metrics.workMs())
                        : new SpeedSample(0, 0);
            }
            // Older partial records have totals and timestamps but no evidence that the
            // gap between them was monitored. Do not treat those times as continuous.
            var groups = new LinkedHashMap<Integer, List<Change>>();
            for (Change change : changes) if (change.working() && change.measuredInterval() > 0)
                groups.computeIfAbsent(change.measuredInterval(), key -> new ArrayList<>()).add(change);
            long count = 0, duration = 0;
            for (var group : groups.values()) {
                long first = group.get(0).at(), last = group.get(group.size() - 1).at();
                long work = last - first;
                for (Break stop : breaks) work -= intersection(first, last, stop.from(), stop.to());
                if (paused()) work -= intersection(first, last, pausedAt, last);
                if (work < MIN_ETA_WORK) continue;
                count += group.stream().mapToLong(Change::count).sum();
                duration += work;
            }
            return new SpeedSample(count, duration);
        }

        Comparison comparison() {
            long complete = changes.stream().mapToLong(Change::count).sum();
            var departure = departure();
            Long difference = finished() && !missedStart() && departure.count() != null ? complete - departure.count() : null;
            return new Comparison(departure.count(),complete,difference,finished() ? matchedWithoutDeparture : null,partial,departure.source());
        }

        JSONObject json() throws JSONException {
            var counts = new JSONObject();
            for (var e : zones.entrySet()) counts.put(e.getKey(), new JSONObject().put("left", e.getValue().remaining())
                    .put("initial", e.getValue().initial()));
            var compared = new JSONObject();
            for (var e : comparedZones.entrySet()) compared.put(e.getKey(),new JSONObject().put("left",e.getValue().remaining())
                    .put("initial",e.getValue().initial()));
            var starts = new JSONObject();
            for (var e : routeStarts.entrySet()) starts.put(e.getKey(),new JSONArray().put(e.getValue().count())
                    .put(e.getValue().fromSweep()).put(e.getValue().referenceOnly()).put(e.getValue().capturedAfterFirst()));
            var done = new JSONArray();
            for (Change c : changes) {
                var row = new JSONArray().put(c.at()).put(c.key()).put(c.count()).put(c.working());
                if (c.measuredInterval() > 0 || c.driverConfirmed() || c.serverConfirmed()) row.put(c.measuredInterval());
                if (c.driverConfirmed() || c.serverConfirmed()) row.put(c.driverConfirmed());
                if (c.serverConfirmed()) row.put(true);
                done.put(row);
            }
            var rest = new JSONArray();
            for (Break b : breaks) rest.put(new JSONArray().put(b.from()).put(b.to()));
            var labels = new JSONArray();
            for (var e : zoneNames.entrySet()) labels.put(new JSONArray().put(e.getKey()).put(e.getValue()));
            var revisedKeys = new JSONObject();
            for (var e : revisedZoneKeys.entrySet()) revisedKeys.put(e.getKey(),e.getValue());
            var snapshot = new JSONArray();
            if (sweepSnapshot != null) for (var e : sweepSnapshot.zones().entrySet())
                snapshot.put(new JSONArray().put(e.getKey()).put(e.getValue().remaining())
                        .put(e.getValue().initial() == null ? JSONObject.NULL : e.getValue().initial()));
            var extra = new JSONObject();
            for (var e : additional.entrySet()) extra.put(e.getKey(),new JSONArray()
                    .put(e.getValue().unresolved()).put(e.getValue().remaining()));
            return new JSONObject().put("v", 1).put("date", date.toString()).put("zones", counts).put("changes", done)
                    .put("zoneNames",labels).put("revisedZoneKeys",revisedKeys).put("sweep",snapshot).put("comparedZones",compared)
                    .put("routeStarts",starts).put("coveredRoute",new JSONArray(coveredRoute))
                    .put("lastVisibleRemaining",lastVisibleRemaining).put("lastVisibleKeys",new JSONArray(lastVisibleKeys))
                    .put("beganAfterDeletion",beganAfterDeletion)
                    .put("additional",extra).put("additionalCompleted",additionalCompleted)
                    .put("discardedLast",new JSONArray(discardedLast))
                    .put("sweepEntire",sweepSnapshot != null && sweepSnapshot.entire()).put("sweepManual",manualSweepSnapshot)
                    .put("breaks", rest).put("paused", pausedAt).put("started", started).put("partial", partial).put("partialReason", partialReason).put("coverageCheck", coverageCheck)
                    .put("finished", finished).put("departed", departed).put("withoutDeparture", matchedWithoutDeparture)
                    .put("manualDeparted",manualDeparted).put("initialDeparture",initialDeparture)
                    .put("initialOfferAt",initialOffer == null ? null : initialOffer.observedAt())
                    .put("initialOfferCount",initialOffer == null ? null : initialOffer.count())
                    .put("initialOfferDeclined",initialOfferDeclined);
        }

        static Day read(LocalDate date, JSONObject value) throws JSONException {
            if (value.getInt("v") != 1 || !date.toString().equals(value.getString("date")))
                throw new IllegalArgumentException("Invalid delivery day");
            var day = new Day(date);
            day.beganAfterDeletion = value.optBoolean("beganAfterDeletion",false);
            long lastVisible = value.optLong("lastVisibleRemaining",-1);
            if (lastVisible >= 0 && lastVisible <= 99_999_900) day.lastVisibleRemaining = lastVisible;
            var zones = value.getJSONObject("zones");
            for (var keys = zones.keys(); keys.hasNext();) {
                String key = keys.next();
                if (!key.matches(KEY)) throw new IllegalArgumentException("Invalid zone key");
                var z = zones.getJSONObject(key);
                day.zones.put(key, new Zone(z.getInt("left"), z.has("initial") ? z.getInt("initial") : null));
            }
            var compared = value.optJSONObject("comparedZones");
            if (compared != null) for (var keys = compared.keys(); keys.hasNext() && day.comparedZones.size()<100;) {
                String key = keys.next();
                var z = compared.optJSONObject(key);
                if (!day.zones.containsKey(key) || z == null) continue;
                int left = z.optInt("left",-1), initialCount = z.optInt("initial",-1);
                if (left >= 0 && left <= 999_999 && (initialCount == -1 || initialCount >= left && initialCount <= 999_999))
                    day.comparedZones.put(key,new Zone(left,initialCount < 0 ? null : initialCount));
            }
            var starts = value.optJSONObject("routeStarts");
            if (starts != null) for (var keys = starts.keys();keys.hasNext() && day.routeStarts.size()<100;) {
                String key = keys.next();
                var row = starts.optJSONArray(key);
                if (!day.zones.containsKey(key) || row == null) continue;
                int n = row.optInt(0,0);
                if (n > 0 && n <= 999_999) day.routeStarts.put(key,new RouteStart(n,row.optBoolean(1,false),
                        row.optBoolean(2,true),row.optBoolean(3,false)));
            }
            var covered = value.optJSONArray("coveredRoute");
            if (covered != null && covered.length() <= 100) {
                var keys = new HashSet<String>();
                for (int i=0;i<covered.length();i++) keys.add(covered.optString(i,""));
                day.coverRoute(keys);
            }
            var lastKeys = value.optJSONArray("lastVisibleKeys");
            if (lastKeys != null && lastKeys.length() <= 100) {
                var known = new HashSet<String>();
                for (int i=0;i<lastKeys.length();i++) {
                    String key = lastKeys.optString(i,"");
                    if (day.zones.containsKey(key)) known.add(key);
                }
                day.lastVisibleKeys = Set.copyOf(known);
            }
            var changes = value.getJSONArray("changes");
            long previous = 0;
            boolean validIntervals = true;
            for (int i = 0; i < changes.length(); i++) {
                var c = changes.getJSONArray(i);
                long at = c.getLong(0);
                int n = c.getInt(2);
                String key = c.getString(1);
                if (at < previous || !date(at).equals(date) || n < 1 || n > 999_999 || !day.zones.containsKey(key))
                    throw new IllegalArgumentException("Invalid delivery observation");
                int interval = c.length() > 4 ? c.optInt(4, -1) : 0;
                if (interval < 0 || interval > 1_000_000_000 || interval < day.measuredInterval) validIntervals = false;
                day.measuredInterval = interval;
                boolean driver = c.optBoolean(5,false);
                boolean server = c.optBoolean(6,false);
                day.changes.add(new Change(at, key, n, c.getBoolean(3), interval,driver,server));
                // A zone with parcels left was reopened by a later scan or round.
                if (driver && day.zones.get(key).remaining() == 0) day.driverClosed.add(key);
                if (server && day.zones.get(key).remaining() == 0) day.serverClosed.add(key);
                previous = at;
            }
            if (!validIntervals) {
                // Missing or invalid optional provenance must never discard an existing delivery record.
                day.measuredInterval = 0;
                day.changes.replaceAll(c -> new Change(c.at(),c.key(),c.count(),c.working(),0,c.driverConfirmed(),c.serverConfirmed()));
            }
            if (compared == null) {
                // Upgrade only keys with a previous journal entry. An old sweep-only count is
                // not promoted to evidence and today’s already saved completions are not replayed.
                for (Change c : day.changes) if (day.comparedZones.size() < 100)
                    day.comparedZones.putIfAbsent(c.key(),day.zones.get(c.key()));
            }
            var saved = value.optJSONArray("sweep");
            if (saved != null && saved.length() <= 100) {
                var snapshot = new LinkedHashMap<String,Zone>();
                for (int i=0;i<saved.length();i++) {
                    var row = saved.optJSONArray(i);
                    if (row == null) continue;
                    String key = row.optString(0,"");
                    int left = row.optInt(1,-1), initialCount = row.optInt(2,-1);
                    if (day.zones.containsKey(key) && left >= 0 && left <= 999_999
                            && (initialCount == -1 || initialCount >= left && initialCount <= 999_999))
                        snapshot.put(key,new Zone(left,initialCount < 0 ? null : initialCount));
                }
                if (!snapshot.isEmpty()) day.setSweepSnapshot(new DeliveryZoneSweep.Result(snapshot,
                        snapshot.size() == saved.length() && value.optBoolean("sweepEntire",false)),
                        value.optBoolean("sweepManual",false));
            }
            var rest = value.getJSONArray("breaks");
            long lastRest = 0;
            for (int i = 0; i < rest.length(); i++) {
                var b = rest.getJSONArray(i);
                long from = b.getLong(0), to = b.getLong(1);
                if (from < lastRest || !date(from).equals(date) || from >= to)
                    throw new IllegalArgumentException("Invalid break");
                day.breaks.add(new Break(from, to));
                lastRest = to;
            }
            day.pausedAt = value.getLong("paused");
            if (day.pausedAt != 0 && (day.pausedAt < lastRest || !date(day.pausedAt).equals(date)))
                throw new IllegalArgumentException("Invalid pause");
            day.started = value.getBoolean("started");
            day.partial = value.getBoolean("partial");
            day.partialReason = day.partial ? value.optString("partialReason","") : "";
            if (day.partialReason.length() > 40) day.partialReason = "";
            day.coverageCheck = day.partial ? value.optString("coverageCheck","") : "";
            if (day.coverageCheck.length() > 120) day.coverageCheck = "";
            day.finished = value.getBoolean("finished");
            day.departed = value.has("departed") ? value.getInt("departed") : null;
            int manual = value.optInt("manualDeparted",-1);
            if (manual >= 0 && manual <= 999_999) day.manualDeparted = manual;
            int initial = value.optInt("initialDeparture",-1);
            if (initial > 0 && initial <= 999_999) day.initialDeparture = initial;
            day.initialOfferDeclined = value.optBoolean("initialOfferDeclined",false);
            int offer = value.optInt("initialOfferCount",-1);
            long offeredAt = value.optLong("initialOfferAt",0);
            if (day.initialDeparture == null && day.manualDeparted == null && !day.initialOfferDeclined
                    && offer > 0 && offer <= 999_999 && offeredAt > 0 && date(offeredAt).equals(date)
                    && (!day.hasFirstDelivery() || day.changes.get(0).at() > offeredAt))
                day.initialOffer = new InitialOffer(offer,offeredAt);
            day.matchedWithoutDeparture = value.has("withoutDeparture") ? value.getInt("withoutDeparture") : null;
            int extraDone = value.optInt("additionalCompleted",0);
            if (extraDone > 0 && extraDone <= day.changes.stream().mapToLong(Change::count).sum())
                day.additionalCompleted = extraDone;
            var discarded = value.optJSONArray("discardedLast");
            if (discarded != null && discarded.length() <= 100) for (int i=0;i<discarded.length();i++) {
                String key = discarded.optString(i,"");
                if (day.zones.containsKey(key) && day.zones.get(key).remaining() == 0) day.discardedLast.add(key);
            }
            var extra = value.optJSONObject("additional");
            if (extra != null && extra.length() <= 100 && day.originalCompletion() != null) {
                for (var it = extra.keys(); it.hasNext();) {
                    String key = it.next();
                    var row = extra.optJSONArray(key);
                    if (!key.matches(KEY) || row == null) continue;
                    int count = row.optInt(0,0), left = row.optInt(1,-1);
                    if (count > 0 && count <= 999_999 && left >= 0 && left <= count)
                        day.additional.put(key,new Additional(count,left));
                }
            }
            var labels = value.optJSONArray("zoneNames");
            if (labels != null) for (int i=0;i<labels.length() && i<200;i++) {
                var row = labels.optJSONArray(i);
                if (row != null) day.rememberNames(Map.of(row.optString(0,""),row.optString(1,"")));
            }
            var revisedKeys = value.optJSONObject("revisedZoneKeys");
            if (revisedKeys != null && revisedKeys.length() <= 100) for (var it = revisedKeys.keys(); it.hasNext();) {
                String scanned = it.next(), canonical = revisedKeys.optString(scanned,"");
                if (scanned.matches(KEY) && !scanned.equals(canonical) && day.zones.containsKey(canonical))
                    day.revisedZoneKeys.put(scanned,canonical);
            }
            return day;
        }
    }

    static Period aggregate(List<Day> days, long now) {
        long complete = 0, working = 0, duration = 0;
        for (Day day : days) {
            var metrics = day.metrics(now, day.date.equals(date(now)));
            complete += metrics.completed();
            working += metrics.workingCompleted();
            duration += metrics.workMs();
        }
        return new Period(complete, working, duration);
    }

    private static long intersection(long from, long to, long begin, long end) {
        return Math.max(0, Math.min(to, end) - Math.max(from, begin));
    }
    private DeliveryProgress() {}
}
