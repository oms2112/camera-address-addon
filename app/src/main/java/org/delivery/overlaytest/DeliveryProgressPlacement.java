package org.delivery.overlaytest;

import java.util.List;

final class DeliveryProgressPlacement {
    record Swipe(DeliveryProgressReader.Box passage,int leftX,int rightX,int y) {}

    /** Both endpoints and the straight line connecting them must stay inside the live card row. */
    static boolean swipeInsideRow(Swipe gesture, DeliveryProgressReader.Box liveRow,
                                  DeliveryProgressReader.Box livePassage) {
        return gesture != null && gesture.leftX() < gesture.rightX()
                && containsStroke(gesture.passage(),gesture) && containsStroke(liveRow,gesture)
                && containsStroke(livePassage,gesture);
    }

    private static boolean containsStroke(DeliveryProgressReader.Box box, Swipe gesture) {
        return box != null && gesture.leftX() > box.left() && gesture.rightX() < box.right()
                && gesture.y() > box.top() && gesture.y() < box.bottom();
    }

    static Swipe cardSwipe(DeliveryProgressReader.Box band, List<DeliveryProgressReader.Card> cards,
                          int inset, int minimumTravel) {
        if (band == null || cards.size() < 2) return null;
        int top = band.top(), bottom = band.bottom();
        int left = Integer.MAX_VALUE,right = Integer.MIN_VALUE;
        var widths = new java.util.ArrayList<Integer>();
        for (var card : cards) {
            var box = card.box();
            if (!box.visibleIn(band) || box.width() <= 0 || box.height() <= 0) return null;
            top = Math.max(top,box.top());
            bottom = Math.min(bottom,box.bottom());
            left = Math.min(left,box.left());
            right = Math.max(right,box.right());
            widths.add(box.width());
        }
        left = Math.max(left,band.left())+inset;
        right = Math.min(right,band.right())-inset;
        if (bottom-top < inset*3 || right-left < minimumTravel+inset*2) return null;
        widths.sort(Integer::compare);
        int travel = Math.min(right-left-inset*2, Math.max(minimumTravel,widths.get(widths.size()/2)*3/2));
        int y = top+(bottom-top)/2, mid = left+(right-left)/2;
        return new Swipe(new DeliveryProgressReader.Box(left,y-inset,right,y+inset),
                mid-travel/2,mid+(travel+1)/2,y);
    }

    /**
     * A quick stroke across the whole safe passage. Some strips spring back after a slow drag of
     * about one and a half cards, and only page on a fast flick or a drag past half the row.
     */
    static Swipe flingSwipe(Swipe drag) {
        return flingSwipe(drag,Integer.MIN_VALUE,Integer.MAX_VALUE);
    }

    /**
     * The flick stays between safeLeft and safeRight: with gesture navigation a stroke that starts
     * at a screen edge is taken as the system back gesture and leaves the delivery list.
     */
    static Swipe flingSwipe(Swipe drag, int safeLeft, int safeRight) {
        if (drag == null) return null;
        var passage = drag.passage();
        int margin = Math.max(1,passage.height()/2);
        int left = Math.max(passage.left()+margin,safeLeft), right = Math.min(passage.right()-margin,safeRight);
        if (right-left <= drag.rightX()-drag.leftX()) return null;
        return new Swipe(passage,left,right,drag.y());
    }

    /**
     * The same whole-row rule the review uses: the first card at the left edge, no clipped card,
     * no hole, and an empty tail of at least half a card. Such a row needs no swipe to be complete.
     */
    static boolean wholeRowInView(List<DeliveryProgressReader.Card> cards, List<DeliveryProgressReader.Card> clipped,
                                  DeliveryProgressReader.Box rail) {
        if (rail == null || cards.isEmpty() || !clipped.isEmpty()) return false;
        if (cards.size() > 1 && !rowHasNoHole(cards)) return false;
        var first = cards.get(0).box();
        var last = cards.get(cards.size()-1).box();
        return first.left() >= rail.left() && first.left()-rail.left() <= first.width()/3
                && rail.right()-last.right() >= last.width()/2;
    }

    /** Distance between the left edges of neighbouring cards, or 0 when it cannot be measured. */
    static int cardPitch(List<DeliveryProgressReader.Card> cards) {
        var lefts = cards.stream().map(card -> card.box().left()).sorted().toList();
        var steps = new java.util.ArrayList<Integer>();
        for (int i=1;i<lefts.size();i++) steps.add(lefts.get(i)-lefts.get(i-1));
        if (steps.isEmpty()) return 0;
        steps.sort(Integer::compare);
        return steps.get(steps.size()/2);
    }

    /**
     * After a drag stopped short, the row end must also be in view on that side: no clipped card
     * beyond the outermost card, and on the right an empty tail of at least half a card.
     */
    static boolean endInView(List<DeliveryProgressReader.Card> cards, List<DeliveryProgressReader.Card> clipped,
                             DeliveryProgressReader.Box rail, DeliveryZoneSweep.Move side, int tolerance) {
        if (rail == null || cards.isEmpty()) return false;
        var boxes = cards.stream().map(DeliveryProgressReader.Card::box).toList();
        if (side == DeliveryZoneSweep.Move.RIGHT) {
            var last = boxes.stream().max(java.util.Comparator.comparingInt(DeliveryProgressReader.Box::right)).get();
            return clipped.stream().noneMatch(card -> card.box().left() >= last.left())
                    && rail.right()-last.right() >= last.width()/2;
        }
        if (side == DeliveryZoneSweep.Move.LEFT) {
            var first = boxes.stream().min(java.util.Comparator.comparingInt(DeliveryProgressReader.Box::left)).get();
            return clipped.stream().noneMatch(card -> card.box().right() <= first.right())
                    && Math.abs(first.left()-rail.left()) <= tolerance;
        }
        return false;
    }

    /**
     * After a flick across the row left every card in place, the side flicked toward is the end when
     * its outermost card sits flush with the rail and no clipped card lies beyond it. A strip that is
     * not at its end moves under a flick; a flush card alone is never enough.
     */
    static boolean flushEnd(List<DeliveryProgressReader.Card> cards, List<DeliveryProgressReader.Card> clipped,
                            DeliveryProgressReader.Box rail, DeliveryZoneSweep.Move side, int tolerance) {
        if (rail == null || cards.isEmpty()) return false;
        var boxes = cards.stream().map(DeliveryProgressReader.Card::box).toList();
        if (side == DeliveryZoneSweep.Move.RIGHT) {
            var last = boxes.stream().max(java.util.Comparator.comparingInt(DeliveryProgressReader.Box::right)).get();
            return clipped.stream().noneMatch(card -> card.box().left() >= last.left())
                    && Math.abs(rail.right()-last.right()) <= tolerance;
        }
        if (side == DeliveryZoneSweep.Move.LEFT) {
            var first = boxes.stream().min(java.util.Comparator.comparingInt(DeliveryProgressReader.Box::left)).get();
            return clipped.stream().noneMatch(card -> card.box().right() <= first.right())
                    && Math.abs(first.left()-rail.left()) <= tolerance;
        }
        return false;
    }

    /**
     * With today's whole zone list known from a complete sweep, a row that starts at the left edge,
     * has no clipped card and leaves a tail wider than a peeking card would need shows every
     * remaining zone, even when the tail is narrower than half a card.
     */
    static boolean knownRowInView(List<DeliveryProgressReader.Card> cards, List<DeliveryProgressReader.Card> clipped,
                                  DeliveryProgressReader.Box viewport, java.util.Set<String> known,
                                  java.util.Collection<String> visible, int minimumTail) {
        if (known.isEmpty() || cards.isEmpty() || !clipped.isEmpty() || !known.containsAll(visible)) return false;
        if (cards.size() > 1 && !rowHasNoHole(cards)) return false;
        var first = cards.get(0).box();
        var last = cards.get(cards.size()-1).box();
        return first.left()-viewport.left() <= first.width()/3 && viewport.right()-last.right() >= minimumTail;
    }

    static List<DeliveryProgressReader.Box> touchGuardPieces(DeliveryProgressReader.Box view, DeliveryProgressReader.Box hole) {
        if (hole.left() <= view.left() || hole.top() <= view.top() || hole.right() >= view.right()
                || hole.bottom() >= view.bottom() || hole.width() <= 0 || hole.height() <= 0) return List.of();
        return List.of(new DeliveryProgressReader.Box(view.left(),view.top(),view.right(),hole.top()),
                new DeliveryProgressReader.Box(view.left(),hole.bottom(),view.right(),view.bottom()),
                new DeliveryProgressReader.Box(view.left(),hole.top(),hole.left(),hole.bottom()),
                new DeliveryProgressReader.Box(hole.right(),hole.top(),view.right(),hole.bottom()));
    }

    static boolean rowHasNoHole(List<DeliveryProgressReader.Card> cards) {
        if (cards.size() < 2) return false;
        var sorted = cards.stream().map(DeliveryProgressReader.Card::box)
                .sorted(java.util.Comparator.comparingInt(DeliveryProgressReader.Box::left)).toList();
        var widths = sorted.stream().map(DeliveryProgressReader.Box::width).sorted().toList();
        int width = widths.get(widths.size()/2);
        if (width <= 0 || widths.get(0)*3L < width*2L) return false;
        for (int i=1;i<sorted.size();i++)
            if ((sorted.get(i).left()-sorted.get(i-1).right())*3L > width) return false;
        return true;
    }

    /** Visibility and expansion belong to the overlay visit, not to today's delivery ledger. */
    static final class Expansion {
        private boolean expanded;
        private boolean outside;
        private int windowId = -1;
        private boolean complete;
        boolean shownExpanded() { return expanded; }
        void toggle() { expanded = !expanded; }
        void leaveScreen() { expanded = false; }
        boolean showOutside(int nextWindowId) {
            boolean moved = !outside || nextWindowId >= 0 && windowId >= 0 && nextWindowId != windowId;
            outside = true;
            if (nextWindowId >= 0) windowId = nextWindowId;
            if (moved) leaveScreen();
            return moved;
        }
        boolean showDelivery() {
            if (!outside) return false;
            outside = false;
            windowId = -1;
            leaveScreen();
            return true;
        }
        void present(boolean done) {
            if (done && !complete) expanded = true;
            complete = done;
        }
        void reset() {
            outside = false;
            windowId = -1;
            complete = false;
            leaveScreen();
        }
    }

    static boolean coversDelivery(DeliveryProgressReader.Box delivery, DeliveryProgressReader.Box other) {
        int width = Math.min(delivery.right(), other.right()) - Math.max(delivery.left(), other.left());
        int height = Math.min(delivery.bottom(), other.bottom()) - Math.max(delivery.top(), other.top());
        return width > 0 && height > 0 && width * 2L >= delivery.width() && height * 4L >= delivery.height();
    }

    static boolean isForegroundCover(DeliveryProgressReader.Box delivery, DeliveryProgressReader.Box other,
                                     boolean active, boolean focused) {
        return (active || focused) && coversDelivery(delivery, other);
    }

    static boolean isInsetDialog(DeliveryProgressReader.Box screen,DeliveryProgressReader.Box other) {
        return other.width() > 0 && other.height() > 0
                && other.left() >= screen.left() && other.top() >= screen.top()
                && other.right() <= screen.right() && other.bottom() <= screen.bottom()
                && (long)other.width()*other.height()*5 < (long)screen.width()*screen.height()*4;
    }

    /** Keep the banner above the middle of the screen when footer labels are not exposed. */
    static int compactFallbackBottom(DeliveryProgressReader.Box screen, int headerBottom) {
        int mid = screen.top() + screen.height() / 2;
        return headerBottom >= screen.top() && headerBottom < mid ? mid : -1;
    }

    static DeliveryProgressReader.Box safe(DeliveryProgressReader.Box screen, int cardBottom, int controlsTop, int gap) {
        if (cardBottom < 0 || controlsTop < 0) return null;
        int top = Math.max(screen.top(), cardBottom) + gap;
        int bottom = Math.min(screen.bottom(), controlsTop) - gap;
        int left = screen.left() + gap, right = screen.right() - gap;
        return right > left && bottom > top ? new DeliveryProgressReader.Box(left, top, right, bottom) : null;
    }

    static DeliveryProgressReader.Box bannerBounds(DeliveryProgressReader.Box screen,int headerBottom,int controlsTop,int gap) {
        return safe(screen,headerBottom,controlsTop >= 0 ? controlsTop : compactFallbackBottom(screen,headerBottom),gap);
    }

    static DeliveryProgressReader.Box screenBounds(DeliveryProgressReader.Box screen,int gap) {
        return safe(screen,screen.top(),screen.bottom(),gap);
    }

    static DeliveryProgressReader.Box movementBounds(DeliveryProgressReader.Box screenSafe,
                                                      DeliveryProgressReader.Box initialGap,
                                                      boolean userPosition,boolean outside,boolean scanning) {
        if (scanning && !outside) return initialGap;
        return userPosition || outside || initialGap == null ? screenSafe : initialGap;
    }

    /** Use the delivery gap as the initial anchor, not as a limit on dragging or expansion. */
    static DeliveryProgressReader.Box anchored(DeliveryProgressReader.Box screen,DeliveryProgressReader.Box initial,
                                              int width,int height,Integer savedX,Integer savedY) {
        Integer firstY = savedY != null ? savedY : initial == null ? null : initial.top();
        return place(screen,width,height,savedX,firstY);
    }

    static int listViewport(int bodyHeight,int fixedHeight,int margin,int contentHeight) {
        return Math.max(0,Math.min(contentHeight,bodyHeight-fixedHeight-margin));
    }

    record ExpandedBody(int bodyHeight,int listHeight,boolean scrollBody) {}

    static ExpandedBody expandedBody(int available,int summaryHeight,int rowHeight,int minimumListHeight) {
        int viewport = listViewport(available,summaryHeight,0,rowHeight);
        // With large fonts or a short window, keep all content reachable by scrolling the body.
        boolean scrollBody = summaryHeight > available || viewport < Math.min(minimumListHeight,rowHeight);
        int listHeight = scrollBody ? rowHeight : viewport;
        return new ExpandedBody(Math.min(available,summaryHeight+listHeight),listHeight,scrollBody);
    }

    enum ZoneRowLayout { INLINE, ACTION_BELOW, STACKED }

    static ZoneRowLayout zoneRowLayout(int available,int nameWidth,int statusWidth,int actionWidth,int gap) {
        long titleAndStatus = (long)nameWidth+gap+statusWidth;
        if (titleAndStatus > available) return ZoneRowLayout.STACKED;
        return actionWidth == 0 || titleAndStatus+gap+actionWidth <= available
                ? ZoneRowLayout.INLINE : ZoneRowLayout.ACTION_BELOW;
    }

    static boolean canExpand(DeliveryProgressReader.Box safe,int headerHeight,int minDetailHeight) {
        return safe != null && safe.height() >= headerHeight + minDetailHeight;
    }

    static int reserveRefreshWidth(int width,int wanted,int minTouch,int fixedHeaderWidth) {
        return Math.min(Math.max(wanted,minTouch),Math.max(minTouch,width-fixedHeaderWidth));
    }

    static DeliveryProgressReader.Box place(DeliveryProgressReader.Box safe, int width, int height,
                                           Integer requestedX, Integer requestedY) {
        if (safe == null || width < 1 || height < 1 || width > safe.width() || height > safe.height()) return null;
        int maxX = safe.right() - width, maxY = safe.bottom() - height;
        int x = requestedX == null ? maxX : Math.max(safe.left(), Math.min(maxX, requestedX));
        int y = requestedY == null ? safe.top() : Math.max(safe.top(), Math.min(maxY, requestedY));
        return new DeliveryProgressReader.Box(x, y, x + width, y + height);
    }

    private DeliveryProgressPlacement() {}
}
