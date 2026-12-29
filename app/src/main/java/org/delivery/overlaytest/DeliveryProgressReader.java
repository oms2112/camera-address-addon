package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds the zone-card strip, never counts the selected delivery list or toolbar badges. */
final class DeliveryProgressReader {
    record Box(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
        boolean visibleIn(Box other) {
            return width() > 0 && height() > 0 && left < other.right && right > other.left
                    && top < other.bottom && bottom > other.top;
        }
    }
    /**
     * Whether the 배달완료 heading is the page on top. Smile Master is a web page: after the driver
     * goes back to its home or opens another menu, the old 배달완료 page can stay in the tree and
     * report itself visible. A wide title drawn later over the same header row (롯데택배, 집하완료 ...)
     * is the page actually shown.
     */
    static boolean deliveryHeading(Node root, Box viewport) {
        var nodes = new java.util.ArrayList<Node>();
        flatten(root, nodes);
        int limit = viewport.top() + viewport.height() / 4;
        int heading = -1;
        for (int i = 0; i < nodes.size(); i++) {
            var n = nodes.get(i);
            if (n.box().top() < limit && n.text().replaceAll("\\s+", "").equals("배달완료")) heading = i;
        }
        if (heading < 0) return false;
        Box title = nodes.get(heading).box();
        for (int i = heading + 1; i < nodes.size(); i++) {
            var n = nodes.get(i);
            Box b = n.box();
            if (n.text().isBlank() || n.text().replaceAll("\\s+", "").equals("배달완료")) continue;
            if (b.top() >= limit || b.width() < viewport.width() / 2) continue;
            if (b.top() < title.bottom() && b.bottom() > title.top()) return false;
        }
        return true;
    }

    private static void flatten(Node node, java.util.List<Node> out) {
        out.add(node);
        for (var child : node.children()) flatten(child, out);
    }

    record Node(String text, Box box, boolean selected, boolean horizontal,
                int columns, int column, List<Node> children) {}
    record Card(String name, String schedule, int remaining, Integer initial, boolean selected, Box box, int column) {}
    record Reading(List<Card> cards, boolean allZones, boolean explicitZero, int headerBottom, int controlsTop,
                   List<Card> clippedCards) {
        Reading(List<Card> cards,boolean allZones,boolean explicitZero,int headerBottom,int controlsTop) {
            this(cards,allZones,explicitZero,headerBottom,controlsTop,List.of());
        }
    }
    static boolean allowsLastReview(Reading reading,boolean missingNodes,boolean loading) {
        // Explicit driver confirmation only. A good upper row remains usable when, for example,
        // a list-row child below it is missing. An empty, incomplete tree is not usable.
        return reading.headerBottom() >= 0 && !loading
                && (!reading.cards().isEmpty() || !missingNodes);
    }

    record FilterControl(Box row,boolean all) {
        boolean containsEvent(Box source) {
            return source != null && source.width() > 0 && source.width() <= row.width()
                    && source.height() > 0 && source.height() <= row.height()*2
                    && centerX(source) >= row.left() && centerX(source) < row.right()
                    && centerY(source) >= row.top() && centerY(source) < row.bottom();
        }
    }

    static boolean defaultFilterVisible(Node tree,Box viewport,Reading reading,Box cardBand) {
        var filter = deliveryFilter(tree,viewport,reading,cardBand);
        return filter != null && filter.all();
    }

    /** Read the header's own filter row, allowing a dropdown node wider than a card text cell. */
    static FilterControl deliveryFilter(Node tree,Box viewport,Reading reading,Box cardBand) {
        int floor = reading.cards().stream().mapToInt(card -> centerY(card.box())).max()
                .orElse(cardBand == null ? -1 : cardBand.bottom()-1);
        if (floor < viewport.top() || reading.headerBottom() <= floor) return null;
        // Virtual card/dropdown bounds can overlap vertically. Identify the filter by its label
        // center below the cards and keep the search above the delivery list.
        int limit = Math.min(reading.headerBottom(),viewport.top()+viewport.height()*2/5);
        var area = new Box(viewport.left(),floor,viewport.left()+viewport.width()*3/5,limit);
        var parts = new ArrayList<Cell>();
        collectFilterCells(tree,area,viewport.height()/10,parts);
        FilterControl control = null;
        for (var label : parts) {
            String text = compactFilterText(label.text());
            if (text.equals("구분전체") && label.box().left() < viewport.left()+viewport.width()/4)
                return new FilterControl(filterRow(area,label.box()),true);
            if (!text.equals("구분") || label.box().left() >= viewport.left()+viewport.width()/4) continue;
            var row = filterRow(area,label.box());
            control = new FilterControl(row,false);
            for (var value : parts) {
                if (compactFilterText(value.text()).equals("전체") && centerX(value.box()) > centerX(label.box())
                        && value.box().left() >= centerX(label.box())
                        && Math.abs(centerY(value.box())-centerY(label.box())) <= label.box().height()/2)
                    return new FilterControl(new Box(row.left(),Math.min(row.top(),value.box().top()),
                            row.right(),Math.max(row.bottom(),value.box().bottom())),true);
            }
        }
        return control;
    }

    private static Box filterRow(Box area,Box label) {
        return new Box(area.left(),Math.max(area.top(),label.top()-label.height()/2),
                area.right(),Math.min(area.bottom(),label.bottom()+label.height()/2));
    }

    private static void collectFilterCells(Node node,Box area,int maxHeight,List<Cell> out) {
        var box = node.box();
        if (box.width() > 0 && box.height() > 0 && !box.visibleIn(area)) return;
        if (box.width() > 0 && box.height() > 0 && box.height() <= maxHeight && box.left() >= area.left()
                && box.right() <= area.right() && centerY(box) > area.top() && box.bottom() <= area.bottom()
                && !node.text().isBlank()) out.add(new Cell(clean(node.text()),box,false));
        for (var child : node.children()) collectFilterCells(child,area,maxHeight,out);
    }

    private static String compactFilterText(String text) {
        return text.replaceAll("[\\s\\p{Z}]+","").replaceFirst("[▼▽▾⌄]+$","");
    }
    record Reconciliation(Integer departed, Integer matchedWithoutDeparture) {}
    static final class ReportWatch {
        private Reconciliation candidate;
        private long seenAt;
        void reset() { candidate = null; }
        boolean observe(DeliveryProgress.Day day,Reconciliation reading,long uptime) {
            if (reading == null || reading.departed() == null && reading.matchedWithoutDeparture() == null) {
                reset();
                return false;
            }
            if (!reading.equals(candidate)) { candidate = reading; seenAt = uptime; return false; }
            return uptime-seenAt >= 350 && day.reconcile(reading.departed(),reading.matchedWithoutDeparture());
        }
    }
    private record Cell(String text, Box box, boolean selected) {}
    static final class Trace {
        int horizontalCandidates, siblingCandidates, spatialTimeCandidates, spatialMatched, conflictingStrips;
        int horizontalClipped, siblingVisible, siblingClipped, siblingMisaligned, siblingFilterRejected, siblingDuplicate;
        String path = "미결정";
        final List<Card> beforeFilters = new ArrayList<>();

        void candidates(List<Card> cards) {
            for (var card : cards)
                if (beforeFilters.size() < 64 && !beforeFilters.contains(card)) beforeFilters.add(card);
        }
    }

    private static final String CLOCK = "[0-9]{1,2}(?::[0-5][0-9]|\\h*시)?";
    private static final String TIME = "(" + CLOCK + ")\\h*[~～–−-]\\h*(" + CLOCK + ")";
    private static final String NUMBER = "([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,6})";
    private static final String QTY = NUMBER + "\\h*건";
    private static final String CARD_QTY = NUMBER + "(?:\\h*건)?";
    private static final String LEFT = "(?:(?:남은(?:\\h*건수)?|잔여(?:\\h*건수)?)\\h*[:：]?\\h*)?";
    private static final Pattern SCHEDULE = Pattern.compile("^(?:배달\\h*예정\\h*시간\\h*[:：]?\\h*)?" + TIME + "$");
    private static final Pattern REMAINING = Pattern.compile("^" + LEFT + CARD_QTY + "$");
    private static final Pattern INITIAL = Pattern.compile("^(?:초기(?:\\h*수량)?|최초\\h*등록\\h*수량)\\h*[:：]?\\h*" + QTY + "$");
    /** A zone named only with digits, such as 101, 3-1 or 7(2): accepted only in the name's position. */
    private static final Pattern NUMBER_NAME = Pattern.compile("^[0-9][0-9\\h()\\-–~.,/]{0,19}$");
    private static final String FIELD_GAP = "(?:\\h*[,，;；]\\h*|\\h+)";
    private static final Pattern ONE_LINE = Pattern.compile("^(.{1,52}?)" + FIELD_GAP
            + "(?:배달\\h*예정\\h*시간\\h*[:：]?\\h*)?" + TIME + FIELD_GAP + LEFT + CARD_QTY + "$");
    private static final Pattern HEADER_CONTROL = Pattern.compile("^(?:구분|전체|인수자|문앞\\+?|구역|수동"
            + "|일반정렬[▼▽▾]?|20[0-9]{2}[./-][0-9]{1,2}[./-][0-9]{1,2})$");
    private static final Pattern ZERO = Pattern.compile("^(?:금일|당일)\\h*전체\\h*배송\\h*완료\\h*[·,/ ]+남은\\h*0\\h*건$");
    private static final Pattern LOADING = Pattern.compile("^(?:로딩(?:\\h*중)?|불러오는\\h*중|조회\\h*중)(?:입니다)?[. …]*$");
    private static final Pattern EMPTY_DELIVERIES = Pattern.compile("^조회된\\h*결과가\\h*없습니다[.]?$");
    // A scan or per-press success count is not a day-to-date count of actual transmissions.
    private static final Pattern DEPARTED = Pattern.compile("^(?:금일|당일)\\h*(?:실제\\h*전송된\\h*배송출발\\h*누계"
            + "|배송출발\\h*전송(?:\\h*(?:완료|성공))?\\h*누계)\\h*[:：]?\\h*" + QTY + "$");
    private static final Pattern WITHOUT_DEPARTURE = Pattern.compile("^(?:금일|당일)\\h*건별\\h*확인\\h*[·,:： ]+"
            + "배송출발\\h*미전송\\h*상태로\\h*완료\\h*" + QTY + "$");
    private static final Pattern OFFICIAL_REPORT = Pattern.compile("^(?:배송출발\\h*전송\\h*(?:내역|결과)"
            + "|(?:금일|당일)\\h*배송\\h*(?:집계|실적))$");

    static Reading read(Node root, Box viewport) {
        return read(root,viewport,null);
    }

    static boolean reloadVisible(Node root, Box viewport) {
        return containsAbove(root,LOADING,viewport.top()+viewport.height()/2);
    }

    static boolean emptyDeliveryList(Node root,Box viewport,Reading reading) {
        var cards = reading.cards();
        return reading.clippedCards().isEmpty() && (cards.isEmpty()
                || cards.size() == 1 && cards.get(0).remaining() == 0 && "기타".equals(cards.get(0).name()))
                && containsAbove(root,EMPTY_DELIVERIES,viewport.bottom());
    }

    static boolean wholeCardRowVisible(Node root,Box viewport,Reading reading) {
        if (reading.headerBottom() < 0 || !reading.clippedCards().isEmpty()) return false;
        if (reading.allZones()) return true;
        var cards = reading.cards();
        if (cards.isEmpty()) return containsAbove(root,EMPTY_DELIVERIES,viewport.bottom());
        var first = cards.get(0).box();
        var last = cards.get(cards.size()-1).box();
        if (cards.size() > 1 && !DeliveryProgressPlacement.rowHasNoHole(cards)) return false;
        return first.left()-viewport.left() <= first.width()/3 && viewport.right()-last.right() >= last.width()/2;
    }

    static Reading read(Node root, Box viewport, Trace trace) {
        var strips = new ArrayList<Strip>();
        findStrips(root, viewport, strips,trace);
        if (!strips.isEmpty() && trace != null) trace.path = "가로 카드 묶음";
        if (strips.isEmpty()) {
            findHeaderCards(root, root, viewport, strips,trace);
            if (!strips.isEmpty() && trace != null) trace.path = "헤더 형제 카드";
        }
        if (strips.isEmpty()) {
            var spatial = spatialCards(root, viewport,trace);
            if (!spatial.isEmpty()) {
                strips.add(new Strip(spatial,false));
                if (trace != null) trace.path = "위치 기반 카드";
            }
        }
        strips.sort(Comparator.comparingInt(s -> s.cards().get(0).box().top()));
        boolean explicitZero = containsAbove(root, ZERO, viewport.top() + viewport.height() / 3);
        if (strips.isEmpty()) {
            if (trace != null) trace.path = "카드 묶기 미통과";
            return unreadable(root, viewport, explicitZero);
        }
        Strip strip = strips.get(0);
        var cards = strip.cards();
        int bottom = cards.stream().mapToInt(c -> c.box().bottom()).max().orElse(-1);
        // If two independent strips compete for the same position, neither owns the aggregate.
        if (strips.size() > 1 && strips.get(1).cards().get(0).box().top() <= bottom
                && !cards.equals(strips.get(1).cards())) {
            if (trace != null) { trace.conflictingStrips++; trace.path = "카드 줄 충돌로 제외"; }
            return unreadable(root, viewport, false);
        }
        var controlKinds = new HashSet<Integer>();
        int top = controlsTop(root, null, bottom, viewport, controlKinds);
        var filters = new HashSet<String>();
        int header = Math.max(bottom,headerBottom(root,bottom,viewport,filters));
        if (!structuralHeader(filters)) header = Math.max(header,verifiedHeaderBottom(root,viewport,cards));
        return new Reading(cards.stream().sorted(Comparator.comparingInt(card -> card.box().left())).toList(),
                strip.entire(), explicitZero, header, controlKinds.size() == 3 ? top : -1,strip.clippedCards());
    }

    private static Reading unreadable(Node root, Box viewport, boolean explicitZero) {
        // Recognize the filter/sort block without treating unparsed cards or list rows as quantities.
        var controls = new HashSet<String>();
        int minTop = viewport.top() + viewport.height() / 9;
        int maxBottom = viewport.top() + viewport.height() * 2 / 5;
        int header = headerControls(root, viewport, minTop, maxBottom, controls);
        if (!controls.contains("구분") || !controls.contains("구역") || controls.size() < 3)
            return new Reading(List.of(), false, explicitZero, -1, -1);
        var footer = new HashSet<Integer>();
        int top = controlsTop(root, null, header, viewport, footer);
        return new Reading(List.of(), false, explicitZero, header, footer.size() == 3 ? top : -1);
    }

    static Reconciliation reconciliation(Node root) {
        int top = root.box().top(), height = root.box().height();
        if (!containsAbove(root, OFFICIAL_REPORT, top + height / 4)) return new Reconciliation(null, null);
        int limit = top + height / 2;
        return new Reconciliation(uniqueAmount(root, DEPARTED, limit), uniqueAmount(root, WITHOUT_DEPARTURE, limit));
    }

    private record Strip(List<Card> cards, boolean entire,List<Card> clippedCards) {
        Strip(List<Card> cards,boolean entire) { this(cards,entire,List.of()); }
    }

    /**
     * WebViews can publish all titles, times, and numbers as flat siblings or row groups.
     * Match columns only in the band bounded by the official heading and filter controls.
     */
    private static List<Card> spatialCards(Node root, Box viewport, Trace trace) {
        var signature = new HashSet<String>();
        int from = viewport.top() + viewport.height() / 9, to = viewport.top() + viewport.height() * 2 / 5;
        headerControls(root, viewport, from, to, signature);
        if (!signature.contains("구분") || !signature.contains("구역") || signature.size() < 3) return List.of();
        int titleBottom = headingBottom(root, viewport.top() + viewport.height() / 5);
        int filterTop = filterTop(root, from, to);
        if (titleBottom < 0 || filterTop <= titleBottom) return List.of();
        int maxHeight = Math.max(12, (filterTop - titleBottom) / 2);
        var band = new Box(viewport.left(), titleBottom, viewport.right(), filterTop);
        var cells = new ArrayList<Cell>();
        gatherCells(root, band, maxHeight, false, cells);
        int tolerance = Math.max(7, viewport.width() / 15);
        // A name written like a time (1-2) sits directly above the card's real time in the same column.
        var ordered = cells.stream().filter(c -> SCHEDULE.matcher(c.text()).matches()
                        && cells.stream().noneMatch(below -> below != c && SCHEDULE.matcher(below.text()).matches()
                                && Math.abs(centerX(below.box()) - centerX(c.box())) <= tolerance
                                && below.box().top() >= c.box().bottom() && below.box().top() - c.box().bottom() <= maxHeight))
                .sorted(Comparator.comparingInt(c -> centerX(c.box()))).toList();
        if (trace != null) trace.spatialTimeCandidates = ordered.size();
        var cards = new ArrayList<Card>();
        var used = new HashSet<Cell>();
        var identities = new HashSet<String>();
        for (Cell time : ordered) {
            int x = centerX(time.box());
            // Two competing time labels in one column are not safe to pair.
            if (ordered.stream().filter(c -> Math.abs(centerX(c.box()) - x) <= tolerance).count() != 1) continue;
            var names = cells.stream().filter(c -> Math.abs(centerX(c.box()) - x) <= tolerance
                    && c.box().bottom() <= time.box().top()
                    && time.box().top() - c.box().bottom() <= maxHeight
                    && !HEADER_CONTROL.matcher(c.text().replaceAll("\\s+", "")).matches()
                    && !INITIAL.matcher(c.text()).matches()
                    && (validName(c.text()) && !SCHEDULE.matcher(c.text()).matches() && !REMAINING.matcher(c.text()).matches()
                        || NUMBER_NAME.matcher(c.text()).matches())).toList();
            var counts = cells.stream().filter(c -> Math.abs(centerX(c.box()) - x) <= tolerance
                    && c.box().top() >= time.box().bottom() && c.box().top() - time.box().bottom() <= maxHeight
                    && REMAINING.matcher(c.text()).matches()).toList();
            if (names.size() != 1 || counts.size() != 1) continue;
            var name = names.get(0);
            var count = counts.get(0);
            var tm = SCHEDULE.matcher(time.text());
            var qty = REMAINING.matcher(count.text());
            if (!tm.matches() || !qty.matches()) continue;
            String schedule = schedule(tm.group(1), tm.group(2));
            if (schedule.isEmpty() || used.contains(name) || used.contains(count)
                    || !identities.add(name.text() + "\n" + schedule)) continue;
            used.add(name);
            used.add(count);
            cards.add(new Card(name.text(), schedule, quantity(qty.group(1)), null,
                    name.selected() || time.selected() || count.selected(),
                    new Box(Math.min(name.box().left(), Math.min(time.box().left(), count.box().left())),
                            name.box().top(), Math.max(name.box().right(), Math.max(time.box().right(), count.box().right())),
                            count.box().bottom()), -1));
        }
        if (trace != null) {
            trace.spatialMatched = cards.size();
            trace.candidates(cards);
        }
        return !cards.isEmpty() && aligned(cards) ? List.copyOf(cards) : List.of();
    }

    private static int centerX(Box box) { return box.left() + box.width() / 2; }

    private static void gatherCells(Node node, Box band, int maxHeight, boolean inheritedSelection, List<Cell> cells) {
        var box = node.box();
        if (box.width() > 0 && box.height() > 0 && !box.visibleIn(band)) return;
        boolean selected = node.selected() && box.width() <= band.width() / 3 || inheritedSelection;
        if (!node.text().isBlank() && box.top() >= band.top() && box.bottom() <= band.bottom()
                && box.left() >= band.left() && box.right() <= band.right() && box.width() <= band.width() / 2
                && box.width() > 0 && box.height() > 0 && box.height() <= maxHeight) {
            String label = clean(node.text());
            var value = new Cell(label, box, selected);
            int same = -1;
            for (int i = 0; i < cells.size(); i++) {
                var old = cells.get(i);
                if (old.text().equals(label) && old.box().visibleIn(box)
                        && Math.abs(centerX(old.box()) - centerX(box)) <= 5) { same = i; break; }
            }
            if (same < 0 && !label.isEmpty()) cells.add(value);
            else if (same >= 0 && selected && !cells.get(same).selected()) {
                var old = cells.get(same);
                cells.set(same, new Cell(old.text(), old.box(), true));
            }
        }
        for (Node child : node.children()) gatherCells(child, band, maxHeight, selected, cells);
    }

    private static String clean(String value) {
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
                .replaceAll("\\p{Cf}", "").strip();
    }

    private static int headingBottom(Node node, int limit) {
        int bottom = node.box().bottom() <= limit && clean(node.text()).replaceAll("\\s+", "").equals("배달완료")
                ? node.box().bottom() : -1;
        for (Node child : node.children()) bottom = Math.max(bottom, headingBottom(child, limit));
        return bottom;
    }

    private static int filterTop(Node node, int minTop, int maxBottom) {
        int top = node.box().top() >= minTop && node.box().bottom() <= maxBottom
                && clean(node.text()).replaceAll("\\s+", "").equals("구분") ? node.box().top() : Integer.MAX_VALUE;
        for (Node child : node.children()) {
            int childTop = filterTop(child, minTop, maxBottom);
            if (childTop >= 0) top = Math.min(top, childTop);
        }
        return top == Integer.MAX_VALUE ? -1 : top;
    }

    /** Some WebViews expose sibling cards but omit the horizontal collection metadata. */
    private static void findHeaderCards(Node node, Node root, Box viewport, List<Strip> strips, Trace trace) {
        int upperLimit = viewport.top() + viewport.height() / 3;
        if (node.box().top() >= upperLimit) return;
        var candidates = new ArrayList<Card>();
        for (Node child : node.children()) {
            if (!child.box().visibleIn(viewport) || child.box().bottom() > upperLimit) continue;
            Card candidate = card(child, child.selected(), child.column());
            if (candidate != null) candidates.add(candidate);
        }
        if (trace != null) {
            trace.siblingCandidates = Math.max(trace.siblingCandidates,candidates.size());
            trace.candidates(candidates);
        }
        var visible = visibleSiblings(candidates, node.box(), viewport);
        if (trace != null && candidates.size() >= 2) {
            trace.siblingVisible = Math.max(trace.siblingVisible,visible.size());
            trace.siblingClipped = Math.max(trace.siblingClipped,candidates.size()-visible.size());
        }
        if (visible.size() >= 2 && aligned(visible,true)) {
            var ids = new HashSet<String>();
            var controls = new HashSet<String>();
            int bottom = visible.stream().mapToInt(c -> c.box().bottom()).max().orElse(-1);
            headerBottom(root, bottom, viewport, controls);
            boolean filters = structuralHeader(controls) || verifiedHeaderBottom(root, viewport, visible) >= 0;
            if (filters && visible.stream().allMatch(c -> ids.add(c.name() + "\n" + c.schedule()))) {
                visible.sort(Comparator.comparingInt(c -> c.box().left()));
                strips.add(new Strip(List.copyOf(visible),false,candidates.stream().filter(card -> !visible.contains(card)).toList()));
                return;
            }
            if (trace != null) {
                if (!filters) trace.siblingFilterRejected++;
                else trace.siblingDuplicate++;
            }
        } else if (trace != null && visible.size() >= 2) {
            trace.siblingMisaligned++;
        }
        for (Node child : node.children()) findHeaderCards(child, root, viewport, strips,trace);
    }

    private static ArrayList<Card> visibleSiblings(List<Card> candidates, Box parent, Box viewport) {
        var result = new ArrayList<Card>();
        boolean useParent = parent.width() * 2L >= viewport.width();
        int left = useParent ? Math.max(parent.left(),viewport.left()) : viewport.left();
        int right = useParent ? Math.min(parent.right(),viewport.right()) : viewport.right();
        if (right <= left) return result;
        // Accessibility sometimes clips a partly visible end card to the strip's bounds.
        // Use the middle card width to identify a clipped sliver, not counts or names.
        var widths = candidates.stream().map(c -> c.box().width()).sorted().toList();
        int typical = widths.isEmpty() ? 0 : widths.get(widths.size()/2);
        int edge = Math.max(2,(right-left)/100);
        for (Card card : candidates) {
            Box box = card.box();
            if (box.left() < left || box.right() > right) continue;
            boolean atEdge = box.left()-left <= edge || right-box.right() <= edge;
            if (widths.size() >= 3 && atEdge && box.width()*3L < typical*2L) continue;
            result.add(card);
        }
        return result;
    }

    private static boolean structuralHeader(Set<String> controls) {
        return controls.contains("구분") && controls.contains("구역") && controls.size() >= 3;
    }

    private static int verifiedHeaderBottom(Node root, Box viewport, List<Card> cards) {
        // Some virtual card rectangles include padding into the filter row. Prove the
        // screen and both filter labels independently instead of requiring every
        // filter rectangle to begin after the deepest virtual card rectangle.
        int title = headingBottom(root,viewport.top()+viewport.height()/5);
        if (title < viewport.top()) return -1;
        int centerFloor = cards.stream().mapToInt(c -> centerY(c.box())).max().orElse(Integer.MAX_VALUE);
        if (cards.stream().anyMatch(card -> centerY(card.box()) <= title)) return -1;
        int limit = viewport.top()+viewport.height()*2/5;
        var controls = new HashSet<String>();
        int bottom = collectControlCenters(root,viewport,centerFloor,limit,controls);
        return structuralHeader(controls) ? bottom : -1;
    }

    private static int centerY(Box box) { return box.top()+box.height()/2; }

    private static int collectControlCenters(Node node, Box viewport, int floor, int limit, Set<String> controls) {
        int bottom = -1;
        Box box = node.box();
        if (box.visibleIn(viewport) && centerY(box) > floor && box.bottom() <= limit) {
            String label = clean(node.text()).replaceAll("\\s+", "");
            if (HEADER_CONTROL.matcher(label).matches()) {
                controls.add(label);
                bottom = box.bottom();
            }
        }
        for (Node child : node.children()) bottom = Math.max(bottom,collectControlCenters(child,viewport,floor,limit,controls));
        return bottom;
    }

    private static void findStrips(Node node, Box viewport, List<Strip> strips, Trace trace) {
        if (node.horizontal() && node.box().visibleIn(viewport)) {
            var candidates = new ArrayList<Card>();
            for (Node child : node.children()) findCards(child, viewport, candidates, false, -1);
            var visible = visibleSiblings(candidates,node.box(),viewport);
            if (trace != null) {
                trace.candidates(candidates);
                trace.horizontalCandidates = Math.max(trace.horizontalCandidates,candidates.size());
                trace.horizontalClipped = Math.max(trace.horizontalClipped,candidates.size()-visible.size());
            }
            if (!visible.isEmpty() && aligned(visible)) {
                visible.sort(Comparator.comparingInt(c -> c.box().left()));
                Set<String> identities = new HashSet<>();
                if (visible.stream().anyMatch(card -> !identities.add(card.name() + "\n" + card.schedule()))) return;
                Set<Integer> columns = new HashSet<>();
                boolean all = visible.size() == candidates.size() && visible.size() == node.columns() && node.columns() > 0
                        && visible.stream().allMatch(c -> c.column() >= 0 && c.column() < node.columns()
                        && columns.add(c.column()));
                strips.add(new Strip(List.copyOf(visible),all,candidates.stream().filter(card -> !visible.contains(card)).toList()));
                return;
            }
        }
        for (Node child : node.children()) findStrips(child, viewport, strips,trace);
    }

    static Box diagnosticBand(Node root, Box viewport) {
        int title = headingBottom(root,viewport.top() + viewport.height()/5);
        int filter = filterTop(root,viewport.top() + viewport.height()/9,viewport.top() + viewport.height()*2/5);
        return title >= viewport.top() && filter > title ? new Box(viewport.left(),title,viewport.right(),filter) : null;
    }

    /** Diagnostic only. Inspect raw upper-window card groups before visibility and strip filters. */
    static List<Card> diagnosticRawCards(Node header, Box band) {
        if (header == null || band == null) return List.of();
        var found = new ArrayList<Card>();
        rawCards(header,band,found);
        return found.stream().sorted(Comparator.comparingInt(card -> card.box().left())).toList();
    }

    private static void rawCards(Node node, Box band, List<Card> output) {
        Box box = node.box();
        int center = centerY(box);
        if (box.width() > 0 && box.width()*2L <= band.width() && box.height() > 0
                && center >= band.top() && center < band.bottom()) {
            Card candidate = card(node,node.selected(),node.column());
            if (candidate != null) {
                if (output.size() < 64) output.add(candidate);
                return;
            }
        }
        for (var child : node.children()) rawCards(child,band,output);
    }

    /** Classify without retaining or returning text, numbers, zone labels, or other input strings. */
    static int diagnosticFields(CharSequence raw) {
        if (raw == null || raw.length() == 0 || raw.length() > 160) return 0;
        String value = clean(raw.toString());
        int direct = diagnosticPart(value);
        if (direct == 2 || direct == 4 || direct == 7) return direct;
        int bits = 0;
        for (String part : value.split("\\R|\\h*[/|·]\\h*")) bits |= diagnosticPart(part.strip());
        return bits;
    }

    private static int diagnosticPart(String value) {
        if (value.isBlank()) return 0;
        if (SCHEDULE.matcher(value).matches()) return 2;
        if (REMAINING.matcher(value).matches()) return 4;
        if (ONE_LINE.matcher(value).matches()) return 7;
        return !value.matches(".*[0-9]{2,4}[- .][0-9]{3,4}[- .][0-9]{3,4}.*")
                && !value.matches(".*(?:로|길|동)\\s*[0-9]+(?:번지|호)?.*")
                && !HEADER_CONTROL.matcher(value.replaceAll("\\s+", "")).matches()
                && validName(value) ? 1 : 0;
    }

    private static boolean aligned(List<Card> cards) {
        return aligned(cards,false);
    }

    private static boolean aligned(List<Card> cards, boolean allowVirtualPadding) {
        int low = cards.stream().mapToInt(c -> c.box().top()).max().orElse(0);
        int high = cards.stream().mapToInt(c -> c.box().bottom()).min().orElse(0);
        if (high <= low) return false;
        var sorted = cards.stream().sorted(Comparator.comparingInt(c -> c.box().left())).toList();
        for (int i = 1; i < sorted.size(); i++) {
            Box previous = sorted.get(i-1).box(), current = sorted.get(i).box();
            int allowed = allowVirtualPadding ? Math.min(previous.width(),current.width())/10 : 0;
            if (previous.right()-current.left() > allowed) return false;
        }
        return true;
    }

    private static void findCards(Node node, Box viewport, List<Card> cards, boolean inheritedSelection, int inheritedColumn) {
        if (!node.box().visibleIn(viewport)) return;
        int column = node.column() >= 0 ? node.column() : inheritedColumn;
        boolean selected = inheritedSelection || node.selected();
        if (node.children().size() <= 12) {
            Card card = card(node, selected, column);
            if (card != null) { cards.add(card); return; }
        }
        for (Node child : node.children()) findCards(child, viewport, cards, selected, column);
    }

    private static Card card(Node node, boolean selected, int column) {
        var labels = new ArrayList<String>();
        Card content = cells(node, labels, 0) ? parseCard(node, selected, column, labels) : null;
        if (content != null || node.text().isBlank() || labels.stream().map(DeliveryProgressReader::clean)
                .anyMatch(label -> REMAINING.matcher(label).matches() || ONE_LINE.matcher(label).matches())) return content;
        // Some widgets expose the complete card as a parent description while children have only icons or hints.
        var parent = List.of(node.text().split("\\R|\\h*[/|·]\\h*"));
        return parseCard(node, selected, column, parent);
    }

    /** One card of the row by its texts alone, for a card beside the screen that has no box of its own. */
    static Card rowCard(List<String> texts) {
        var labels = new ArrayList<String>();
        for (String text : texts) for (String part : text.split("\\R|\\h*[/|·]\\h*")) if (!part.isBlank()) labels.add(part.strip());
        return parseCard(new Node("",new Box(0,0,0,0),false,false,-1,-1,List.of()),false,-1,labels);
    }

    private static Card parseCard(Node node, boolean selected, int column, List<String> labels) {
        var parts = labels.stream().map(DeliveryProgressReader::clean).filter(label -> !label.isEmpty()).toList();
        Card card = parseCard(node, selected, column, parts, null);
        // Zones named only with digits read as a count or a time; the card's first label is still its name.
        if (card != null || parts.size() < 3 || !NUMBER_NAME.matcher(parts.get(0)).matches()) return card;
        return parseCard(node, selected, column, parts.subList(1, parts.size()), parts.get(0).strip());
    }

    private static Card parseCard(Node node, boolean selected, int column, List<String> labels, String numberName) {
        var names = new ArrayList<String>();
        int timeAt = -1, countAt = -1;
        var times = new ArrayList<String>();
        var counts = new ArrayList<Integer>();
        Integer initial = null;
        for (int index = 0; index < labels.size(); index++) {
            String label = clean(labels.get(index));
            if (label.isEmpty()) continue;
            var pair = SCHEDULE.matcher(label);
            var count = REMAINING.matcher(label);
            var original = INITIAL.matcher(label);
            var merged = ONE_LINE.matcher(label);
            if (pair.matches()) {
                times.add(schedule(pair.group(1), pair.group(2)));
                timeAt = index;
            } else if (count.matches()) {
                counts.add(quantity(count.group(1)));
                countAt = index;
            } else if (original.matches()) {
                if (initial != null) return null;
                initial = quantity(original.group(1));
            } else if (merged.matches() && (validName(merged.group(1))
                    || numberName == null && NUMBER_NAME.matcher(merged.group(1).strip()).matches())) {
                names.add(merged.group(1).strip());
                times.add(schedule(merged.group(2), merged.group(3)));
                counts.add(quantity(merged.group(4)));
            } else if (validName(label)) names.add(label.strip());
            else return null;
        }
        if (numberName != null) {
            if (!names.isEmpty() || timeAt < 0 || countAt < timeAt) return null;
            names.add(numberName);
        }
        if (names.size() != 1 || times.size() != 1 || times.get(0).isEmpty() || counts.size() != 1) return null;
        if (initial != null && initial < counts.get(0)) initial = null;
        return new Card(names.get(0), times.get(0), counts.get(0), initial, selected || selectedChild(node), node.box(), column);
    }

    private static boolean selectedChild(Node node) {
        if (node.selected()) return true;
        for (Node child : node.children()) if (selectedChild(child)) return true;
        return false;
    }

    private static boolean cells(Node node, List<String> labels, int depth) {
        if (depth > 5 || labels.size() > 12) return false;
        if (node.children().isEmpty() || node.children().stream().noneMatch(c -> !c.text().isBlank() || !c.children().isEmpty())) {
            for (String part : node.text().split("\\R|\\h*[/|·]\\h*")) {
                if (!part.isBlank()) labels.add(part.strip());
            }
        } else {
            for (Node child : node.children()) if (!cells(child, labels, depth + 1)) return false;
        }
        return labels.size() <= 12;
    }

    private static boolean validName(String label) {
        return label.length() > 0 && label.length() <= 52 && label.matches(".*[가-힣A-Za-z].*")
                && !label.matches(".*[0-9]{7,}.*|.*(?:운송장|전화번호|배송지 주소).*")
                && !label.matches("선택(?:됨)?|배달완료|배송완료|등록 이름|새로고침|필터|전송.*|스캔.*|사진.*");
    }

    private static String schedule(String start, String end) {
        String a = start.replaceAll("[\\h시]", ""), b = end.replaceAll("[\\h시]", "");
        int hourA = Integer.parseInt(a.split(":")[0]), hourB = Integer.parseInt(b.split(":")[0]);
        if (hourA > 23 || hourB > 24 || hourB == 24 && b.contains(":") && !b.endsWith(":00")) return "";
        return hourA + (a.contains(":") ? a.substring(a.indexOf(':')) : "시") + "~"
                + hourB + (b.contains(":") ? b.substring(b.indexOf(':')) : "시");
    }

    private static int quantity(String text) { return Integer.parseInt(text.replace(",", "")); }

    private static int headerBottom(Node node, int after, Box viewport, Set<String> found) {
        int limit = Math.min(viewport.top() + viewport.height() / 2, after + viewport.height() / 6);
        return headerControls(node, viewport, after, limit, found);
    }

    private static int headerControls(Node node, Box viewport, int minTop, int maxBottom, Set<String> found) {
        String label = node.text().replaceAll("\\s+", "");
        int result = minTop;
        if (node.box().top() >= minTop && node.box().bottom() <= maxBottom
                && node.box().visibleIn(viewport) && HEADER_CONTROL.matcher(label).matches()) {
            if (found != null) found.add(label);
            result = node.box().bottom();
        }
        for (Node child : node.children())
            result = Math.max(result, headerControls(child, viewport, minTop, maxBottom, found));
        return result;
    }

    private static int controlKind(String label) {
        return label.matches("사진(?:촬영)?[/·]?서명|사진촬영") ? 1 : label.matches("(?:바코드)?스캔") ? 2
                : label.matches("전송(?:\\(?[0-9]+(?:건)?\\)?)?|배달완료전송") ? 3 : 0;
    }

    private static int controlsTop(Node node, Box parent, int after, Box viewport, Set<Integer> kinds) {
        String label = node.text().replaceAll("\\s+", "");
        int kind = controlKind(label);
        // A WebView may expose the bottom bar's whole content description as one node.
        boolean merged = label.matches("(?:지도[·,|]?문자[·,|]?)?사진(?:촬영)?[/·]?서명[·,|]?"
                + "(?:바코드)?스캔[·,|]?(?:배달완료)?전송(?:\\(?[0-9]+(?:건)?\\)?)?")
                && node.box().width() * 2L > viewport.width()
                && node.box().top() >= viewport.top() + viewport.height() * 3 / 4;
        int result = Integer.MAX_VALUE;
        if ((kind != 0 || merged) && node.box().top() > after && node.box().top() >= viewport.top() + viewport.height() / 2
                && node.box().visibleIn(viewport)) {
            if (merged) { kinds.add(1); kinds.add(2); kinds.add(3); }
            else kinds.add(kind);
            result = node.box().top();
            if (parent != null && parent.height() <= viewport.height() / 8 && parent.top() > after
                    && parent.top() <= result && parent.bottom() >= node.box().bottom()
                    && parent.top() >= viewport.top() + viewport.height() / 2) {
                result = parent.top();
            } else if (node.box().height() < viewport.height() / 30) {
                // Some views expose only the caption below the icon. Reserve the icon space.
                result = Math.max(after + 1, result - viewport.height() / 18);
            }
        }
        for (Node child : node.children()) result = Math.min(result, controlsTop(child, node.box(), after, viewport, kinds));
        return result;
    }

    private static boolean containsAbove(Node node, Pattern label, int bottom) {
        if (node.box().bottom() <= bottom && label.matcher(node.text()).matches()) return true;
        for (Node child : node.children()) if (containsAbove(child, label, bottom)) return true;
        return false;
    }

    private static Integer uniqueAmount(Node root, Pattern pattern, int bottom) {
        var counts = new HashSet<Integer>();
        amounts(root, pattern, counts, bottom);
        return counts.size() == 1 && !counts.contains(-1) ? counts.iterator().next() : null;
    }

    private static void amounts(Node node, Pattern pattern, Set<Integer> counts, int bottom) {
        var match = pattern.matcher(node.text());
        if (node.box().bottom() <= bottom && match.matches()) {
            String digits = match.group(1).replace(",","");
            counts.add(digits.length() <= 6 ? Integer.parseInt(digits) : -1);
        }
        for (Node child : node.children()) amounts(child, pattern, counts, bottom);
    }

    private DeliveryProgressReader() {}
}
