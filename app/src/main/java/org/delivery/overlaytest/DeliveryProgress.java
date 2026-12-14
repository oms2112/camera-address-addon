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
    record Change(long at, String key, int count, boolean working, int measuredInterval, boolean driverConfirmed) {}
    record Break(long from, long to) {}
    record Metrics(long first, long last, long completed, long workingCompleted, long workMs, long breakMs) {
        double rate() { return workMs == 0 ? 0 : workingCompleted * (double) HOUR / workMs; }
    }
    record Period(long completed, long workingCompleted, long workMs) {
        double rate() { return workMs == 0 ? 0 : workingCompleted * (double) HOUR / workMs; }
    }
    record SpeedSample(long completed, long workMs) {}
    record Scope(int areaCount, long remaining, Long initial, boolean entire) {}
    enum DepartureSource { UNKNOWN, DIRECT, INITIAL_SWEEP }
    record Departure(Integer count,DepartureSource source) {}
    record InitialOffer(int count,long observedAt) {}
    record Comparison(Integer departed, long completed, Long difference, Integer withoutDeparture, boolean partial,
                      DepartureSource departureSource) {}
    record Reduction(int before,int after,boolean recorded) {}
    enum LastCardEvidence { NONE, CARD_ZERO, DAY_ZERO, DISAPPEARED_UNVERIFIED }
    record Observation(boolean stable, boolean changed, Sample sample, long decreased, long completed,
                       List<Reduction> reductions, LastCardEvidence lastCardEvidence, Set<String> recordedKeys) {}

    static LocalDate date(long now) { return Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate(); }
    static LocalDate firstOfWeek(LocalDate day) { return day.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)); }

    /** A read-only receipt for a driver's actual send tap. A missing card, a click, a cleared
     * badge or a partial total alone is never evidence of completion. */
    static final class SendReceipt {
        private static final long LIMIT_MS = 20_000;
        enum State { NONE, WAITING, VERIFIED, REJECTED }
        record Result(State state, Sample before,String reason) {}
        private LocalDate date;
        private Sample before, candidate;
        private String selected;
        private int queued;
        private long armedAt, candidateAt;
        private boolean left;

        boolean arm(Day day,Sample frame,String selected,int queued,long uptime) {
            clear();
            if (queued <= 0 || frame.zones().isEmpty() || frame.explicitZero()
                    || frame.zones().values().stream().noneMatch(z -> z.remaining() >= queued)) return false;
            for (var entry : frame.zones().entrySet()) {
                Zone saved = day.zone(entry.getKey());
                if (saved == null || saved.remaining() != entry.getValue().remaining()) return false;
            }
            this.date = day.date;
            this.before = frame;
            this.selected = selected;
            this.queued = queued;
            this.armedAt = uptime;
            return true;
        }

        void leftScreen() { if (before != null) left = true; }
        void clear() { before = candidate = null; left = false; }

        Result observe(Day day,Sample after,Integer queueNow,long uptime) {
            if (before == null) return new Result(State.NONE,null,"");
            if (!day.date.equals(date) || uptime-armedAt > LIMIT_MS)
                return end(State.REJECTED,null,"전송 전후 재확인 시간 초과");
            if (!left) return new Result(State.NONE,null,"");
            if (queueNow == null || queueNow != 0 || after.zones().isEmpty() || after.explicitZero()) {
                candidate = null;
                return new Result(State.WAITING,null,"전송 배지 해제·같은 구역 재확인 대기");
            }
            if (!after.equals(candidate)) {
                candidate = after;
                candidateAt = uptime;
                return new Result(State.WAITING,null,"전송 후 수량 안정화 대기");
            }
            if (uptime-candidateAt < STABILITY_MS) return new Result(State.WAITING,null,"전송 후 수량 안정화 대기");
            if (!new ArrayList<>(before.zones().keySet()).equals(new ArrayList<>(after.zones().keySet())))
                return end(State.REJECTED,null,"전송 전후 구역이 달라 마지막 카드 또는 숨은 구역 제외");
            String matched = null;
            for (var entry : before.zones().entrySet()) {
                var prior = entry.getValue();
                Zone current = after.zones().get(entry.getKey());
                Zone stored = day.zone(entry.getKey());
                if (prior.remaining() == current.remaining()) continue;
                if (matched != null || current.remaining() <= 0 || prior.remaining()-current.remaining() != queued
                        || stored == null || stored.remaining() != prior.remaining() || day.driverConfirmed(entry.getKey())
                        || selected != null && !selected.equals(entry.getKey())
                        || prior.initial() != null && current.initial() != null && !prior.initial().equals(current.initial()))
                    return end(State.REJECTED,null,"전송 수량·구역 근거 불일치 또는 이미 기록한 수량");
                matched = entry.getKey();
            }
            if (matched == null) {
                candidate = null; // Badge may clear just before the zone list refreshes.
                return new Result(State.WAITING,null,"전송 배지 해제 · 구역 수량 갱신 대기");
            }
            return end(State.VERIFIED,before,"기사 전송·배지 해제·같은 구역 수량 일치");
        }

        private Result end(State state,Sample anchor,String reason) {
            clear();
            return new Result(state,anchor,reason);
        }
    }

    /** Holds a verified delivery viewport across only the driver's photo/signature workflow.
     * The camera itself supplies no delivery data; only the settled return frame can count. */
    static final class PhotoReturn {
        enum State { NONE, WAITING, VERIFIED, REJECTED }
        record Result(State state,Sample before,String reason) {}
        private static final long ENTRY_MS = 10_000, PHOTO_LIMIT_MS = 5 * 60_000, RETURN_SETTLE_LIMIT_MS = 6_000;
        private LocalDate date;
        private Sample before, candidate;
        private String selected;
        private long seenAt,cameraExpectedAt = -1,photoAt = -1,firstReturnAt = -1,candidateAt;

        void remember(Day day,Sample frame,String selected,long uptime) {
            if (photoAt >= 0 || frame.zones().isEmpty() || frame.explicitZero()) return;
            for (var entry : frame.zones().entrySet()) {
                Zone saved = day.zone(entry.getKey());
                if (saved == null || saved.remaining() != entry.getValue().remaining()) return;
            }
            this.before = frame;
            this.date = day.date;
            this.selected = selected;
            seenAt = uptime;
        }

        void photoTapped(long uptime) { if (before != null && uptime-seenAt <= ENTRY_MS) cameraExpectedAt = uptime; }
        boolean active() { return photoAt >= 0; }

        boolean openPhoto(LocalDate today,long uptime) {
            if (active() || before == null || !today.equals(date) || uptime-seenAt > ENTRY_MS) return false;
            photoAt = uptime;
            return true;
        }

        boolean openCamera(LocalDate today,long uptime) {
            return cameraExpectedAt >= 0 && uptime-cameraExpectedAt <= ENTRY_MS && openPhoto(today,uptime);
        }

        void clear() {
            before = candidate = null;
            cameraExpectedAt = photoAt = firstReturnAt = -1;
        }

        Result observe(Day day,Sample after,boolean stableRead,Integer queued,long uptime) {
            if (!active()) return new Result(State.NONE,null,"");
            if (!day.date.equals(date) || uptime-photoAt > PHOTO_LIMIT_MS)
                return end(State.REJECTED,null,"사진 복귀 기준 만료");
            if (firstReturnAt < 0) firstReturnAt = uptime;
            if (uptime-firstReturnAt > RETURN_SETTLE_LIMIT_MS)
                return end(State.REJECTED,null,"복귀한 구역 수량이 안정되지 않음");
            if (!stableRead || after.zones().isEmpty() || after.explicitZero()) {
                candidate = null;
                return new Result(State.WAITING,null,"사진 복귀 · 구역 판독 대기");
            }
            if (!after.equals(candidate)) {
                candidate = after;
                candidateAt = uptime;
                return new Result(State.WAITING,null,"사진 복귀 · 구역 수량 안정화 대기");
            }
            if (uptime-candidateAt < STABILITY_MS) return new Result(State.WAITING,null,"사진 복귀 · 구역 수량 안정화 대기");
            if (!new ArrayList<>(before.zones().keySet()).equals(new ArrayList<>(after.zones().keySet())))
                return end(State.REJECTED,null,"촬영 전후 구역이 다름 · 사라진 구역 또는 화면 밖 구역 제외");
            String matched = null;
            for (var entry : before.zones().entrySet()) {
                String key = entry.getKey();
                Zone prior = entry.getValue(), current = after.zones().get(key), saved = day.zone(key);
                if (saved == null || saved.remaining() != prior.remaining()
                        || prior.initial() != null && current.initial() != null && !prior.initial().equals(current.initial()))
                    return end(State.REJECTED,null,"촬영 전 구역과 저장 기준이 다름");
                if (prior.remaining() == current.remaining()) continue;
                if (matched != null || current.remaining() == 0 || current.remaining() > prior.remaining()
                        || day.driverConfirmed(key) || selected != null && !selected.equals(key))
                    return end(State.REJECTED,null,"촬영 전후 감소가 같은 구역의 완료로 확인되지 않음");
                matched = key;
            }
            if (matched != null && queued != null && queued > 0) {
                candidate = null;
                return new Result(State.WAITING,null,"사진 복귀 · 전송 대기 표시 유지");
            }
            return end(State.VERIFIED,before,matched == null ? "같은 구역·수량으로 복귀 · 완료 추가 없음"
                    : "같은 구역 수량 감소 확인");
        }

        private Result end(State state,Sample anchor,String reason) {
            clear();
            return new Result(state,anchor,reason);
        }
    }

    /** Stable readings record reductions only for individually continuous zone identities. */
    static final class Watch {
        private static final long LOADING_GRACE_MS = 2_000;
        private static final long ROOT_GAP_MS = 6_000;
        private static final long LAST_CARD_GRACE_MS = 2_000;
        private Sample pending, accepted;
        private final Set<String> continuouslyVisible = new HashSet<>();
        private record CardReading(Zone zone,long since) {}
        private final Map<String,CardReading> cardReadings = new LinkedHashMap<>();
        private final Map<String,CardReading> firstCardReadings = new LinkedHashMap<>();
        private record LastZero(String key,Zone zero,Set<String> neighbors,long at) {}
        private LastZero lastZero;
        private long pendingAt, loadingAt = -1, missingAt = -1, rootGapAt = -1;
        private boolean connected, navigationPending, needsScopeCommit;

        // Drop only volatile evidence. A Day owns all saved totals, timestamps and manual breaks.
        void suspend() {
            pending = accepted = null;
            connected = false;
            continuouslyVisible.clear();
            cardReadings.clear();
            firstCardReadings.clear();
            needsScopeCommit = false;
            loadingAt = -1;
            missingAt = -1;
            rootGapAt = -1;
            lastZero = null;
            navigationPending = false;
        }

        boolean hasBaseline() { return accepted != null; }

        Observation recordVerifiedReturn(Day day,Sample before,Sample after,long now,long uptime) {
            suspend();
            accepted = before;
            continuouslyVisible.addAll(before.zones().keySet());
            connected = true;
            pending = after;
            pendingAt = uptime-STABILITY_MS;
            return observe(day,after,now,uptime);
        }

        /** Adopt only the last settled on-screen frame of a finished sweep, not the aggregate.
         * The controller calls this after stopping all gesture/scan work on that same window. */
        boolean seedVerifiedViewport(Day day,Sample visible) {
            if (visible.zones().isEmpty() || visible.explicitZero()) return false;
            boolean changed = day.refreshRemaining(visible.zones());
            suspend();
            accepted = day.applyDriverConfirmations(visible);
            continuouslyVisible.addAll(accepted.zones().keySet());
            connected = true;
            // The next normal sample must still stabilize before it can record any decrease.
            needsScopeCommit = true;
            return changed;
        }

        // A null root is not a confirmed window switch. Hold only the same delivery window's
        // ordinary positive-quantity baseline, never evidence for a disappearing/zero card.
        void rootUnavailable(long uptime) {
            firstCardReadings.clear();
            if (accepted == null) return;
            if (rootGapAt < 0) rootGapAt = uptime;
            if (uptime-rootGapAt > ROOT_GAP_MS) { suspend(); return; }
            pending = null;
            lastZero = null;
            missingAt = -1;
            cardReadings.clear();
        }

        Observation observeRetainedCards(Day day,Sample sample,long now,long uptime) {
            if (rootGapAt < 0) rootUnavailable(uptime);
            else if (uptime-rootGapAt > ROOT_GAP_MS) suspend();
            return confirmStableCards(day,day.applyDriverConfirmations(sample),now,uptime,LastCardEvidence.NONE);
        }

        String precheck(Day day,Sample sample) {
            var lines = new ArrayList<String>();
            for (var entry : sample.zones().entrySet()) {
                var old = day.zone(entry.getKey());
                if (old == null || old.remaining() <= entry.getValue().remaining()) continue;
                var anchor = accepted == null ? null : accepted.zones().get(entry.getKey());
                String state = navigationPending ? "화면 조작 후 기준 필요" : anchor == null
                        || !continuouslyVisible.contains(entry.getKey()) ? "연속 판독 기준 없음"
                        : anchor.remaining() != old.remaining() ? "판독·저장 기준 불일치" : "같은 구역 기준 사용";
                lines.add(old.remaining() + "→" + entry.getValue().remaining() + "건 (" + state + ")");
            }
            return String.join(" · ",lines);
        }

        boolean lostCards(Sample current) {
            return accepted != null && continuouslyVisible.stream().anyMatch(key -> !current.zones().containsKey(key));
        }

        /** Generic taps cannot prove completion. Scrolling/filter changes also block a pending
         * disappearance comparison until the next stable visible baseline. */
        void interruptLastCard(boolean navigation) {
            if (!navigation && lastZero == null && missingAt < 0) return;
            if (missingAt >= 0) suspend();
            lastZero = null;
            pending = null;
            cardReadings.clear();
            firstCardReadings.clear();
            navigationPending = true;
        }

        /** The caller must still see the same verified delivery header and evidence of a reload. */
        void loading(long uptime) {
            firstCardReadings.clear();
            if (accepted == null) return;
            cardReadings.clear();
            if (loadingAt < 0) loadingAt = uptime;
            if (uptime-loadingAt > LOADING_GRACE_MS) suspend();
            else pending = null;
        }

        Observation observe(Day day, Sample raw, long now, long uptime) {
            raw = day.applyDriverConfirmations(raw);
            if (rootGapAt >= 0 && uptime-rootGapAt > ROOT_GAP_MS) suspend();
            if (loadingAt >= 0 && uptime-loadingAt > LOADING_GRACE_MS) suspend();
            if (missingAt >= 0 && uptime-missingAt > LAST_CARD_GRACE_MS) suspend();
            if (lastZero != null && uptime-lastZero.at() > LAST_CARD_GRACE_MS) {
                lastZero = null;
                pending = null;
            }
            Sample sample = raw;
            LastCardEvidence evidence = LastCardEvidence.NONE;
            // A vanished card is not zero. A separately confirmed whole-day zero can
            // close just the last outstanding zone of an uninterrupted, fully visible scope.
            if (raw.explicitZero() && raw.zones().isEmpty() && canConfirmDayZero()) {
                var last = new LinkedHashMap<String, Zone>();
                accepted.zones().forEach((key, zone) -> last.put(key, new Zone(0, zone.initial())));
                sample = new Sample(last, true, true);
                evidence = LastCardEvidence.DAY_ZERO;
            } else if (lastZero != null && !navigationPending && raw.zones().keySet().equals(lastZero.neighbors())) {
                // The ID already had a directly read zero. Stabilize its disappearance
                // alongside the same neighbors, without marking the entire route complete.
                var last = new LinkedHashMap<>(raw.zones());
                last.put(lastZero.key(),lastZero.zero());
                sample = new Sample(last,false,false);
                evidence = LastCardEvidence.CARD_ZERO;
            } else {
                // If the viewport returned after an empty gap without an explicit zero,
                // take a new baseline rather than guessing a delivery across the gap.
                if (missingAt >= 0 && !raw.zones().isEmpty()) suspend();
                rememberLastZero(raw,uptime);
            }
            if (sample.zones().isEmpty()) {
                boolean cardWasVisible = accepted != null && !accepted.zones().isEmpty();
                if (canConfirmDayZero() && !raw.explicitZero()) {
                    // Wait briefly for the application's explicit day-zero status. Missing
                    // cards alone do not update the ledger, even if one remained before.
                    if (missingAt < 0) missingAt = uptime;
                    pending = null;
                } else suspend();
                return waiting(sample,cardWasVisible ? LastCardEvidence.DISAPPEARED_UNVERIFIED : LastCardEvidence.NONE);
            }
            if (evidence == LastCardEvidence.NONE && accepted != null
                    && !raw.zones().keySet().containsAll(accepted.zones().keySet()))
                evidence = LastCardEvidence.DISAPPEARED_UNVERIFIED;
            // A neighboring card can vanish when its list row is refreshed. Only the
            // card that vanished loses eligibility, not a different card still on screen.
            continuouslyVisible.retainAll(sample.zones().keySet());
            if (pending != null && (!pending.zones().keySet().equals(sample.zones().keySet())
                    || pending.allZones() != sample.allZones())) connected = false;
            if (accepted != null && (!accepted.zones().keySet().equals(sample.zones().keySet())
                    || accepted.allZones() != sample.allZones())) connected = false;
            if (!sample.equals(pending)) {
                pending = sample;
                pendingAt = uptime;
                if (accepted == null) return primeFirstCards(day,sample,now,uptime,evidence);
                return confirmStableCards(day,sample,now,uptime,evidence);
            }
            if (uptime - pendingAt < STABILITY_MS) {
                if (accepted == null) return primeFirstCards(day,sample,now,uptime,evidence);
                return confirmStableCards(day,sample,now,uptime,evidence);
            }
            boolean changed = false;
            long decreased = 0, completed = 0;
            var reductions = new ArrayList<Reduction>();
            var recorded = new HashSet<String>();
            if (!sample.equals(accepted) || !connected || needsScopeCommit) {
                var eligible = new HashSet<String>();
                var oldCounts = new LinkedHashMap<String,Integer>();
                for (var entry : sample.zones().entrySet()) {
                    String key = entry.getKey();
                    Zone old = day.zone(key);
                    if (old == null || old.remaining() <= entry.getValue().remaining()) continue;
                    decreased += old.remaining() - entry.getValue().remaining();
                    oldCounts.put(key,old.remaining());
                    Zone seen = accepted == null ? null : accepted.zones().get(key);
                    if (!navigationPending
                            && (rootGapAt < 0 || entry.getValue().remaining() > 0)
                            && continuouslyVisible.contains(key) && seen != null && seen.remaining() == old.remaining())
                        eligible.add(key);
                }
                int prior = day.changes.size();
                changed = day.accept(sample, connected, eligible, now);
                for (int i=prior;i<day.changes.size();i++) {
                    completed += day.changes.get(i).count();
                    recorded.add(day.changes.get(i).key());
                }
                for (var entry : oldCounts.entrySet())
                    reductions.add(new Reduction(entry.getValue(),sample.zones().get(entry.getKey()).remaining(),
                            recorded.contains(entry.getKey())));
            }
            loadingAt = -1;
            missingAt = -1;
            rootGapAt = -1;
            lastZero = null;
            navigationPending = false;
            cardReadings.clear();
            firstCardReadings.clear();
            needsScopeCommit = false;
            accepted = sample;
            connected = true;
            continuouslyVisible.clear();
            continuouslyVisible.addAll(sample.zones().keySet());
            return new Observation(true,changed,sample,decreased,completed,List.copyOf(reductions),evidence,Set.copyOf(recorded));
        }

        private static Observation waiting(Sample sample,LastCardEvidence evidence) {
            return new Observation(false,false,sample,0,0,List.of(),evidence,Set.of());
        }

        /** A neighbor's count changing need not starve the first baseline after reset. */
        private Observation primeFirstCards(Day day,Sample sample,long now,long uptime,LastCardEvidence evidence) {
            if (navigationPending || sample.explicitZero()) return waiting(sample,evidence);
            firstCardReadings.keySet().retainAll(sample.zones().keySet());
            var settled = new LinkedHashMap<String,Zone>();
            for (var entry : sample.zones().entrySet()) {
                String key = entry.getKey();
                Zone next = entry.getValue();
                if (next.remaining() == 0) { firstCardReadings.remove(key); continue; }
                var previous = firstCardReadings.get(key);
                if (previous == null || !previous.zone().equals(next)) firstCardReadings.put(key,new CardReading(next,uptime));
                else if (uptime-previous.since() >= STABILITY_MS) settled.put(key,next);
            }
            if (settled.isEmpty()) return waiting(sample,evidence);
            var base = new Sample(settled,false,false);
            boolean changed = day.accept(base,false,Set.of(),now);
            accepted = base;
            continuouslyVisible.addAll(settled.keySet());
            connected = true;
            needsScopeCommit = true;
            firstCardReadings.clear();
            return new Observation(false,changed,sample,0,0,List.of(),evidence,Set.of());
        }

        /** Keep normal per-card evidence independent of unrelated viewport changes. The special
         * vanishing-card proofs still go through whole-frame stabilization. */
        private Observation confirmStableCards(Day day,Sample sample,long now,long uptime,LastCardEvidence evidence) {
            if (accepted == null || navigationPending || evidence == LastCardEvidence.CARD_ZERO
                    || evidence == LastCardEvidence.DAY_ZERO) {
                cardReadings.clear();
                return waiting(sample,evidence);
            }
            cardReadings.keySet().retainAll(continuouslyVisible);
            var settled = new LinkedHashMap<String,Zone>();
            for (var entry : sample.zones().entrySet()) {
                String key = entry.getKey();
                Zone old = accepted.zones().get(key), ledger = day.zone(key), next = entry.getValue();
                if (rootGapAt >= 0 && next.remaining() == 0 || !continuouslyVisible.contains(key) || old == null || ledger == null
                        || ledger.remaining() != old.remaining() || next.remaining() >= old.remaining()
                        || ledger.initial() != null && next.initial() != null && !ledger.initial().equals(next.initial())) {
                    cardReadings.remove(key);
                    continue;
                }
                var previous = cardReadings.get(key);
                if (previous == null || !previous.zone().equals(next)) cardReadings.put(key,new CardReading(next,uptime));
                else if (uptime-previous.since() >= STABILITY_MS) settled.put(key,next);
            }
            if (settled.isEmpty()) return waiting(sample,evidence);
            int start = day.changes.size();
            boolean changed = day.accept(new Sample(settled,false,false),connected,settled.keySet(),now);
            var recorded = new HashSet<String>();
            var reductions = new ArrayList<Reduction>();
            var acceptedNow = new LinkedHashMap<>(accepted.zones());
            long completed = 0;
            for (int index=start;index<day.changes.size();index++) {
                Change change = day.changes.get(index);
                String key = change.key();
                Zone next = settled.get(key);
                recorded.add(key);
                reductions.add(new Reduction(acceptedNow.get(key).remaining(),next.remaining(),true));
                acceptedNow.put(key,next);
                cardReadings.remove(key);
                completed += change.count();
            }
            if (!recorded.isEmpty()) {
                accepted = new Sample(acceptedNow,accepted.allZones(),accepted.explicitZero());
                needsScopeCommit = true;
            }
            return new Observation(false,changed,sample,completed,completed,List.copyOf(reductions),evidence,Set.copyOf(recorded));
        }

        private boolean canConfirmDayZero() {
            return rootGapAt < 0 && !navigationPending && accepted != null && accepted.allZones() && connected
                    && accepted.zones().values().stream().filter(z -> z.remaining() != 0).count() == 1;
        }

        private void rememberLastZero(Sample raw,long uptime) {
            var existing = lastZero;
            lastZero = null;
            if (rootGapAt >= 0 || navigationPending || accepted == null || !raw.zones().keySet().equals(accepted.zones().keySet())) return;
            for (var entry : raw.zones().entrySet()) {
                String key = entry.getKey();
                Zone old = accepted.zones().get(key), zero = entry.getValue();
                if (old.remaining() != 1 || zero.remaining() != 0 || !continuouslyVisible.contains(key)
                        || old.initial() != null && zero.initial() != null && !old.initial().equals(zero.initial())) continue;
                if (lastZero != null) { lastZero = null; return; } // Ambiguous multiple disappearing cards.
                var neighbors = new HashSet<>(raw.zones().keySet());
                neighbors.remove(key);
                lastZero = existing != null && existing.key().equals(key) ? existing
                        : new LastZero(key,zero,Set.copyOf(neighbors),uptime);
            }
        }
    }

    static final class Day {
        final LocalDate date;
        private final Map<String, Zone> zones = new LinkedHashMap<>();
        private final List<Change> changes = new ArrayList<>();
        private final List<Break> breaks = new ArrayList<>();
        private final Map<String,String> zoneNames = new LinkedHashMap<>();
        private final Set<String> driverClosed = new HashSet<>();
        private DeliveryZoneSweep.Result sweepSnapshot;
        private boolean manualSweepSnapshot;
        private Long lastVisibleRemaining;
        private Set<String> lastVisibleKeys = Set.of();
        private boolean beganAfterDeletion;
        private long pausedAt;
        private boolean started, partial, finished;
        // An old transmission total is retained separately for compatibility, never used as load.
        private Integer departed, manualDeparted, initialDeparture, matchedWithoutDeparture;
        private InitialOffer initialOffer;
        private boolean initialOfferDeclined;
        private int measuredInterval;

        Day(LocalDate date) { this.date = date; }
        static Day afterDeletion(LocalDate date) {
            var empty = new Day(date);
            empty.beganAfterDeletion = true;
            empty.partial = true;
            return empty;
        }
        Long lastBannerRemaining() {
            return sweepSnapshot == null ? lastVisibleRemaining : Long.valueOf(sweepSnapshot.remaining());
        }
        boolean rememberVisibleRemaining(Sample sample) {
            if (sample.zones().isEmpty()) return false;
            long remaining = sample.zones().values().stream().mapToLong(Zone::remaining).sum();
            if (Objects.equals(lastVisibleRemaining,remaining) && lastVisibleKeys.equals(sample.zones().keySet())) return false;
            lastVisibleRemaining = remaining;
            lastVisibleKeys = Set.copyOf(sample.zones().keySet());
            return true;
        }
        boolean paused() { return pausedAt != 0; }
        boolean beganAfterDeletion() { return beganAfterDeletion; }
        boolean partial() { return partial; }
        boolean finished() { return finished; }
        boolean observed() { return started || departure().count() != null || paused() || !breaks.isEmpty(); }
        boolean detected() { return started; }
        boolean hasDeliveryRecord() { return started || hasReconciliation(); }
        boolean hasReconciliation() { return departure().count() != null || matchedWithoutDeparture != null; }
        boolean hasFirstDelivery() { return !changes.isEmpty(); }
        boolean hasKnownRemaining() { return zones.values().stream().anyMatch(zone -> zone.remaining() > 0); }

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

        boolean offerInitialSweep(DeliveryZoneSweep.Result sweep,long now) {
            if (beganAfterDeletion || !sweep.entire() || sweep.zones().isEmpty() || sweep.remaining() <= 0 || sweep.remaining() > 999_999
                    || initialDeparture != null || manualDeparted != null || initialOffer != null || initialOfferDeclined
                    || hasFirstDelivery() || !date(now).equals(date)) return false;
            // No local completion history is not proof that the driver has not started.
            initialOffer = new InitialOffer((int)sweep.remaining(),now);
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

        private boolean accept(Sample sample, boolean continuous, Set<String> eligible, long now) {
            if (!date(now).equals(date)) return false;
            for (String key : sample.zones().keySet()) if (!key.matches(KEY)) return false;
            // An additional statistics-only boundary. Existing completion and pause calculations are unchanged.
            if (!continuous || measuredInterval == 0 || sample.zones().entrySet().stream().anyMatch(entry -> {
                Zone old = zones.get(entry.getKey()), next = entry.getValue();
                return old == null || next.remaining() > old.remaining()
                        || old.initial() != null && next.initial() != null && !old.initial().equals(next.initial());
            })) measuredInterval++;
            boolean changed = !started;
            if (!started) {
                partial = beganAfterDeletion || !sample.allZones() || sample.zones().values().stream()
                        .anyMatch(zone -> zone.initial() == null || zone.initial() != zone.remaining());
            }
            for (var entry : sample.zones().entrySet()) {
                String key = entry.getKey();
                Zone incoming = entry.getValue(), old = zones.get(key);
                boolean changedInitial = old != null && old.initial() != null && incoming.initial() != null
                        && !old.initial().equals(incoming.initial());
                Integer initial = incoming.initial() != null ? incoming.initial() : old == null ? null : old.initial();
                if (initial != null && initial < incoming.remaining()) initial = null;
                Zone current = new Zone(incoming.remaining(), initial);
                if (!current.equals(old)) {
                    changed = true;
                    if (old != null && old.remaining() > current.remaining() && eligible.contains(key) && !changedInitial) {
                        if (changes.isEmpty() || now >= changes.get(changes.size() - 1).at()) {
                            changes.add(new Change(now, key, old.remaining() - current.remaining(), !paused(), measuredInterval,false));
                        } else partial = true;
                    } else if (old == null ? started : changedInitial || old.remaining() != current.remaining()) {
                        partial = true;
                    }
                    zones.put(key, current);
                }
            }
            started = true;
            if (sample.allZones() && !sample.zones().keySet().equals(zones.keySet()) && !partial) {
                partial = true;
                changed = true;
            }
            boolean noRemaining = sample.allZones() && sample.zones().values().stream().allMatch(z -> z.remaining() == 0);
            if (noRemaining && !finished) { finished = true; changed = true; }
            if (finished && sample.zones().values().stream().anyMatch(z -> z.remaining() > 0)) {
                finished = false;
                changed = true;
            }
            return changed;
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

        Map<String,String> zoneNames() { return Collections.unmodifiableMap(zoneNames); }
        boolean driverConfirmed(String key) { return driverClosed.contains(key); }
        long driverConfirmedCount() { return driverClosed.size(); }
        long lastDriverConfirmation() {
            return changes.stream().filter(Change::driverConfirmed).mapToLong(Change::at).max().orElse(0);
        }
        boolean rememberNames(Map<String,String> observed) {
            boolean changed = false;
            for (var entry : observed.entrySet()) {
                String name = entry.getValue();
                if (!zones.containsKey(entry.getKey()) || name == null || name.isBlank() || name.length() > 52) continue;
                changed |= !name.equals(zoneNames.put(entry.getKey(),name));
            }
            return changed;
        }

        boolean canConfirmLast(String key) {
            Zone zone = zones.get(key);
            return zoneNames.containsKey(key) && zone != null && zone.remaining() == 1 && !driverClosed.contains(key);
        }

        boolean confirmLast(String key,long now) {
            if (!date(now).equals(date) || !canConfirmLast(key)
                    || !changes.isEmpty() && now < changes.get(changes.size()-1).at()) return false;
            var old = zones.get(key);
            var zero = new Zone(0,old.initial());
            zones.put(key,zero);
            driverClosed.add(key);
            if (lastVisibleRemaining != null && lastVisibleRemaining > 0 && lastVisibleKeys.contains(key))
                lastVisibleRemaining--;
            boolean counted = sweepSnapshot != null && sweepSnapshot.zones().containsKey(key);
            if (counted) sweepSnapshot = sweepSnapshot.visibleUpdate(Map.of(key,zero));
            boolean fullScope = counted && sweepSnapshot.entire() && sweepSnapshot.zones().keySet().containsAll(zones.keySet());
            if (!hasFirstDelivery() || !fullScope) partial = true;
            started = true;
            if (fullScope && zones.values().stream().allMatch(zone -> zone.remaining() == 0)) finished = true;
            changes.add(new Change(now,key,1,!paused(),++measuredInterval,true));
            return true;
        }

        Zone applyDriverConfirmation(String key,Zone incoming) {
            return driverClosed.contains(key) ? zones.get(key) : incoming;
        }

        private Sample applyDriverConfirmations(Sample raw) {
            if (driverClosed.isEmpty() || raw.zones().keySet().stream().noneMatch(driverClosed::contains)) return raw;
            var adjusted = new LinkedHashMap<String,Zone>();
            raw.zones().forEach((key,value) -> adjusted.put(key,applyDriverConfirmation(key,value)));
            return new Sample(adjusted,raw.allZones(),raw.explicitZero());
        }

        DeliveryZoneSweep.Result sweepSnapshot() { return sweepSnapshot; }
        boolean manualSweepSnapshot() { return manualSweepSnapshot; }
        boolean acceptSweepSnapshot(DeliveryZoneSweep.Result result,boolean manual) {
            // A shorter repeat scan can update its known rows, not drop the unseen rows.
            if (sweepSnapshot != null && !result.entire()
                    && sweepSnapshot.zones().size() > result.zones().size()
                    && sweepSnapshot.zones().keySet().containsAll(result.zones().keySet()))
                return setSweepSnapshot(sweepSnapshot.visibleUpdate(result.zones()),manualSweepSnapshot);
            return setSweepSnapshot(result,manual);
        }
        boolean setSweepSnapshot(DeliveryZoneSweep.Result result,boolean manual) {
            if (result == null || result.zones().isEmpty()) return false;
            if (!driverClosed.isEmpty()) {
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
                if (!entry.getKey().matches(KEY)) continue;
                var next = applyDriverConfirmation(entry.getKey(),entry.getValue());
                var old = zones.get(entry.getKey());
                if (old != null && old.initial() != null && next.initial() == null && old.initial() >= next.remaining())
                    next = new Zone(next.remaining(), old.initial());
                if (old == null && zones.size() >= 100) continue;
                if (old != null && old.equals(next)) continue;
                zones.put(entry.getKey(), next);
                changed = true;
            }
            if (changed && started) partial = true;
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
            double duration = scope.remaining() * (double) metrics.workMs() / active;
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
            Long difference = finished && !partial && departure.count() != null ? complete - departure.count() : null;
            return new Comparison(departure.count(),complete,difference,finished ? matchedWithoutDeparture : null,partial,departure.source());
        }

        JSONObject json() throws JSONException {
            var counts = new JSONObject();
            for (var e : zones.entrySet()) counts.put(e.getKey(), new JSONObject().put("left", e.getValue().remaining())
                    .put("initial", e.getValue().initial()));
            var done = new JSONArray();
            for (Change c : changes) {
                var row = new JSONArray().put(c.at()).put(c.key()).put(c.count()).put(c.working());
                if (c.measuredInterval() > 0 || c.driverConfirmed()) row.put(c.measuredInterval());
                if (c.driverConfirmed()) row.put(true);
                done.put(row);
            }
            var rest = new JSONArray();
            for (Break b : breaks) rest.put(new JSONArray().put(b.from()).put(b.to()));
            var labels = new JSONArray();
            for (var e : zoneNames.entrySet()) labels.put(new JSONArray().put(e.getKey()).put(e.getValue()));
            var snapshot = new JSONArray();
            if (sweepSnapshot != null) for (var e : sweepSnapshot.zones().entrySet())
                snapshot.put(new JSONArray().put(e.getKey()).put(e.getValue().remaining())
                        .put(e.getValue().initial() == null ? JSONObject.NULL : e.getValue().initial()));
            return new JSONObject().put("v", 1).put("date", date.toString()).put("zones", counts).put("changes", done)
                    .put("zoneNames",labels).put("sweep",snapshot)
                    .put("lastVisibleRemaining",lastVisibleRemaining).put("lastVisibleKeys",new JSONArray(lastVisibleKeys))
                    .put("beganAfterDeletion",beganAfterDeletion)
                    .put("sweepEntire",sweepSnapshot != null && sweepSnapshot.entire()).put("sweepManual",manualSweepSnapshot)
                    .put("breaks", rest).put("paused", pausedAt).put("started", started).put("partial", partial)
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
                boolean driver = n == 1 && c.optBoolean(5,false);
                day.changes.add(new Change(at, key, n, c.getBoolean(3), interval,driver));
                if (driver) day.driverClosed.add(key);
                previous = at;
            }
            if (!validIntervals) {
                // Missing or invalid optional provenance must never discard an existing delivery record.
                day.measuredInterval = 0;
                day.changes.replaceAll(c -> new Change(c.at(), c.key(), c.count(), c.working(), 0,c.driverConfirmed()));
            }
            var labels = value.optJSONArray("zoneNames");
            if (labels != null) for (int i=0;i<labels.length() && i<100;i++) {
                var row = labels.optJSONArray(i);
                if (row != null) day.rememberNames(Map.of(row.optString(0,""),row.optString(1,"")));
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
