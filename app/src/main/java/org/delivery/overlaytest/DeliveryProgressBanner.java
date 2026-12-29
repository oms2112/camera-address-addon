package org.delivery.overlaytest;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Non-modal companion overlay. The initial anchor protects the source controls; saved anchors use the screen. */
final class DeliveryProgressBanner {
    private static final int TRACK = 0xFF66696E;
    private static final int WHITE = 0xFFF9FAFB, MUTED = 0xFFD6D8DD, DONE_ROW = 0xFFADB2BA;
    private static final int YELLOW = 0xFFFFD34E, MINT = 0xFF82F5B7;
    private final Context context;
    private final WindowManager manager;
    private final android.content.SharedPreferences placementPrefs;
    private final android.content.SharedPreferences settings;
    private final Runnable refreshAction, cancelAction, diagnosticAction, detailedDiagnosticAction, manualDiagnosticAction;
    private final java.util.function.Supplier<DeliveryProgressDashboard.Action> pauseState;
    private final Runnable pauseToggle;
    private final Consumer<Boolean> manualAction;
    interface ReviewAction { void resolve(LocalDate date,String key,int amount,boolean additional,boolean delivered); }
    private final ReviewAction reviewAction;
    private final BooleanSupplier hideCompleted;
    private final DeliveryProgressPlacement.Expansion expansion = new DeliveryProgressPlacement.Expansion();
    private final java.util.ArrayDeque<String> placements = new java.util.ArrayDeque<>();
    private LinearLayout window, header, body, summary, rows;
    private TextView percent, headline, speed, detail, scope, menu;
    private ImageView arrow;
    private View divider;
    private ScrollView bodyScroll, rowScroll;
    private Ring ring;
    private Track track;
    private GradientDrawable background;
    private WindowManager.LayoutParams params;
    private DeliveryProgressReader.Box safe, screenSafe, defaultViewport, defaultGap, scanGap, position;
    private DeliveryProgressText.Banner data;
    private DeliveryProgressText.Overview overview;
    private DeliveryProgressText.ZoneRow confirming;
    private LocalDate confirmationDate;
    private Object rendered;
    private int renderedWidth;
    private int returnScroll;
    private Integer pendingRowScroll;
    private float renderedFont;
    private Integer x, y;
    private boolean installed, outside, expandable, refreshing, manualBrowsing, menuOpened, bodyOverflow;

    DeliveryProgressBanner(Context context,Runnable refreshAction,Runnable cancelAction,Runnable diagnosticAction,
                           Runnable detailedDiagnosticAction,Runnable manualDiagnosticAction,Consumer<Boolean> manualAction,
                           ReviewAction reviewAction,BooleanSupplier hideCompleted,
                           java.util.function.Supplier<DeliveryProgressDashboard.Action> pauseState,Runnable pauseToggle) {
        this.context = context;
        this.pauseState = pauseState;
        this.pauseToggle = pauseToggle;
        this.refreshAction = refreshAction;
        this.cancelAction = cancelAction;
        this.diagnosticAction = diagnosticAction;
        this.detailedDiagnosticAction = detailedDiagnosticAction;
        this.manualDiagnosticAction = manualDiagnosticAction;
        this.manualAction = manualAction;
        this.reviewAction = reviewAction;
        this.hideCompleted = hideCompleted;
        manager = context.getSystemService(WindowManager.class);
        settings = AddonState.preferences(context);
        placementPrefs = context.getSharedPreferences("delivery_banner_placement",Context.MODE_PRIVATE);
        if (placementPrefs.contains("x") && placementPrefs.contains("y")) {
            x = placementPrefs.getInt("x",0);
            y = placementPrefs.getInt("y",0);
        }
    }

    void setRefreshing(boolean refreshing) {
        if (this.refreshing != refreshing) { menuOpened = false; rendered = null; }
        this.refreshing = refreshing;
    }
    void setManualBrowsing(boolean browsing) {
        if (manualBrowsing != browsing) { menuOpened = browsing; rendered = null; }
        manualBrowsing = browsing;
    }

    void updateAppearance() { apply(); }

    boolean isOutside() { return outside && window != null; }

    boolean showsDelivery() { return !outside && window != null; }

    void show(DeliveryProgressText.Banner data,DeliveryProgressReader.Box viewport,int headerBottom,int controlsTop) {
        show(data,viewport,headerBottom,controlsTop,null);
    }

    void show(DeliveryProgressText.Banner data,DeliveryProgressReader.Box viewport,int headerBottom,int controlsTop,
              DeliveryProgressText.Overview overview) {
        screenSafe = DeliveryProgressPlacement.screenBounds(viewport,dp(4));
        if (!viewport.equals(defaultViewport)) {
            defaultViewport = viewport;
            defaultGap = null;
        }
        boolean scanning = refreshing || manualBrowsing;
        boolean needsDefault = defaultGap == null && x == null && y == null;
        if (scanning || needsDefault) {
            var gap = DeliveryProgressPlacement.bannerBounds(viewport,headerBottom,controlsTop,dp(4));
            if (scanning) scanGap = gap;
            if (needsDefault && fitsCompact(gap)) defaultGap = gap;
        }
        if (expansion.showDelivery()) collapse();
        outside = false;
        safe = permittedBounds();
        if (!fitsCompact(safe)) { hide(); return; }
        this.data = data;
        this.overview = overview;
        if (confirming != null && (overview == null || !overview.date().equals(confirmationDate)
                || overview.rows().stream().noneMatch(row -> row.key().equals(confirming.key()) && row.hasReviewAction()
                    && row.singleParcelReview() == confirming.singleParcelReview()
                    && row.additionalReview() == confirming.additionalReview() && row.reviewCount() == confirming.reviewCount())))
            clearConfirmation();
        apply();
    }

    void showOutside(Long remaining,DeliveryProgressText.Overview snapshot,
                     DeliveryProgressReader.Box viewport,int windowId) {
        if (expansion.showOutside(windowId)) collapse();
        outside = true;
        screenSafe = DeliveryProgressPlacement.screenBounds(viewport,dp(4));
        safe = permittedBounds();
        if (!fitsCompact(safe)) { hide(); return; }
        data = DeliveryProgressText.outside(remaining);
        overview = snapshot;
        apply();
    }

    void collapse() {
        expansion.leaveScreen();
        menuOpened = false;
        clearConfirmation();
    }

    void leaveScreen() { expansion.reset(); collapse(); hide(); }

    void hide() {
        placement("숨김 · 표시 영역 미확인");
        safe = screenSafe = scanGap = position = null;
        data = null;
        overview = null;
        clearConfirmation();
        removeWindow();
    }

    private void removeWindow() {
        if (window != null) {
            window.setVisibility(View.GONE);
            try { if (installed) manager.removeViewImmediate(window); }
            catch (RuntimeException ignored) { /* Restore on the next available frame. */ }
        }
        window = null;
        installed = false;
        position = null;
    }

    String placementDiagnostic() { return String.join("\n",placements); }

    private void placement(String line) {
        if (!"parser-staging".equals(BuildConfig.PARSER_RULES_REF) || line.equals(placements.peekLast())) return;
        if (placements.size() == 8) placements.removeFirst();
        placements.addLast(line);
    }

    private void clearConfirmation() {
        confirming = null;
        confirmationDate = null;
        rendered = null;
    }

    private void makeView() {
        rendered = null;
        pendingRowScroll = null;
        window = column();
        background = shape(backgroundColor(),14);
        window.setBackground(background);
        window.setElevation(dp(3));
        ring = new Ring();
        window.addView(ring,new LinearLayout.LayoutParams(-1,-1));
        ring.setOnClickListener(v -> { if (refreshing) cancelAction.run(); else toggle(); });
        ring.setOnTouchListener(new Drag());

        header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(48));
        header.setPadding(dp(11),0,dp(2),0);
        window.addView(header,new LinearLayout.LayoutParams(-1,-2));
        percent = label(23,YELLOW,true);
        header.addView(percent,new LinearLayout.LayoutParams(-2,-2));
        headline = label(14,WHITE,true);
        headline.setPadding(dp(7),0,dp(3),0);
        header.addView(headline,new LinearLayout.LayoutParams(0,-2,1));
        menu = label(19,WHITE,true);
        menu.setText("⋯");
        menu.setGravity(Gravity.CENTER);
        menu.setContentDescription("배송 보조 메뉴");
        menu.setOnClickListener(v -> {
            if (outside) return;
            if (refreshing) { cancelAction.run(); return; }
            menuOpened = !menuOpened;
            clearConfirmation();
            apply();
        });
        header.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));
        arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ui_chevron);
        arrow.setColorFilter(WHITE);
        arrow.setPadding(dp(15),dp(15),dp(15),dp(15));
        arrow.setRotation(180);
        arrow.setContentDescription("배송 배너 접기");
        arrow.setOnClickListener(v -> toggle());
        header.addView(arrow,new LinearLayout.LayoutParams(dp(48),dp(48)));
        header.setOnTouchListener(new Drag());

        bodyScroll = new ScrollView(context) {
            @Override public boolean onInterceptTouchEvent(MotionEvent event) {
                return bodyOverflow && super.onInterceptTouchEvent(event);
            }
            @Override public boolean onTouchEvent(MotionEvent event) {
                return bodyOverflow && super.onTouchEvent(event);
            }
        };
        window.addView(bodyScroll,new LinearLayout.LayoutParams(-1,-2));
        body = column();
        body.setPadding(dp(11),0,dp(11),dp(8));
        bodyScroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        summary = column();
        body.addView(summary,new LinearLayout.LayoutParams(-1,-2));
        track = new Track();
        summary.addView(track,new LinearLayout.LayoutParams(-1,dp(6)));
        speed = label(13,WHITE,false);
        speed.setPadding(0,dp(5),0,0);
        summary.addView(speed,new LinearLayout.LayoutParams(-1,-2));
        detail = label(13,WHITE,false);
        summary.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        scope = label(11,MUTED,false);
        scope.setPadding(0,dp(2),0,0);
        summary.addView(scope,new LinearLayout.LayoutParams(-1,-2));
        divider = new View(context);
        divider.setBackgroundColor(0x52666A71);
        var line = new LinearLayout.LayoutParams(-1,dp(1));
        line.topMargin = dp(6);
        line.bottomMargin = dp(4);
        summary.addView(divider,line);
        rowScroll = new ScrollView(context) {
            @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
                super.onLayout(changed,left,top,right,bottom);
                if (pendingRowScroll == null) return;
                scrollTo(0,pendingRowScroll);
                pendingRowScroll = null;
            }
        };
        rowScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        rows = column();
        rowScroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        body.addView(rowScroll,new LinearLayout.LayoutParams(-1,0));

        params = new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.LEFT | Gravity.TOP;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
    }

    private void toggle() {
        if (!expandable) return;
        expansion.toggle();
        menuOpened = !outside && manualBrowsing;
        clearConfirmation();
        apply();
    }

    private final class Drag implements View.OnTouchListener {
        private float downX, downY;
        private int left, top;
        private boolean dragging;
        @Override public boolean onTouch(View view,MotionEvent event) {
            if (position == null || safe == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    left = position.left();
                    top = position.top();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=event.getRawX()-downX,dy=event.getRawY()-downY;
                    int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                    dragging |= Math.abs(dx)>slop || Math.abs(dy)>slop;
                    if (dragging) { x=left+Math.round(dx); y=top+Math.round(dy); apply(); }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        if (view == ring) ring.performClick();
                        else if (!outside && refreshing) cancelAction.run();
                    } else {
                        safe = permittedBounds();
                        if (safe == null) return true;
                        int diameter = diameter();
                        var anchor = DeliveryProgressPlacement.place(safe,diameter,diameter,x,y);
                        if (anchor != null) {
                            x=anchor.left(); y=anchor.top();
                            placementPrefs.edit().putInt("x",x).putInt("y",y).apply();
                            apply();
                        }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL: return true;
                default: return false;
            }
        }
    }

    private record MenuState(boolean refresh,boolean browsing,boolean refreshing) {}

    private void renderRows(int width) {
        Object content = !outside && confirming != null ? confirming : !outside && menuOpened
                ? new MenuState(data.needsRefresh(),manualBrowsing,refreshing)
                : overview == null ? data.expandedDetails() : overview.rows();
        float font = context.getResources().getConfiguration().fontScale;
        if (Objects.equals(content,rendered) && renderedWidth == width && renderedFont == font) return;
        boolean preserveScroll = content instanceof java.util.List<?> && rendered instanceof java.util.List<?>;
        pendingRowScroll = preserveScroll ? rowScroll.getScrollY() : 0;
        rendered=content;
        renderedWidth=width;
        renderedFont=font;
        rows.removeAllViews();
        if (!outside && confirming != null) {
            var prompt = label(14,WHITE,true);
            boolean additional = confirming.additionalReview() > 0;
            int count = confirming.reviewCount();
            prompt.setText(confirming.singleParcelReview() ? confirming.name()+"의 마지막 1건을 실제로 배송했나요? "
                    + "카드 줄을 끝까지 확인해 해당 카드가 사라졌을 때만 기록해 주세요."
                    : additional ? confirming.name()+" 추가 "+count+"건은 어떻게 처리됐나요?"
                    : confirming.name()+"의 마지막 확인 수량은 "+count+"건입니다. 카드 줄을 끝까지 확인한 뒤 처리해 주세요.");
            prompt.setPadding(dp(2),dp(3),dp(2),dp(6));
            rows.addView(prompt,new LinearLayout.LayoutParams(-1,-2));
            String all = count > 1 ? count+"건 모두 " : "";
            addAction(all+"실제 배송 완료로 기록",() -> resolveReview(true));
            if (confirming.canConfirm()) addAction(all+"오스캔·취소 · 기록 안 함",() -> resolveReview(false));
            addAction("닫기",this::returnToZoneList);
        } else if (!outside && menuOpened) {
            if (manualBrowsing) {
                addAction("전체 구역 확인 · 끝내기",() -> manualAction.accept(true));
                addAction("읽은 구역만 저장",() -> manualAction.accept(false));
            }
            else if (refreshing) addAction("확인 취소",cancelAction);
            else {
                var refresh = addAction("배송 전 확인",() -> { menuOpened=false; rendered=null; refreshAction.run(); apply(); });
                if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) refresh.setOnLongClickListener(v -> {
                    detailedDiagnosticAction.run(); return true;
                });
                addAction("수동으로 구역 훑기",() -> manualAction.accept(false));
                var pause = pauseState.get();
                if (pause != DeliveryProgressDashboard.Action.NONE)
                    addAction(pause == DeliveryProgressDashboard.Action.RESUME ? "재개 · 휴식 끝" : "일시정지 · 휴식 시작",
                            () -> { menuOpened=false; rendered=null; pauseToggle.run(); apply(); });
            }
            if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                var copy = addAction("카드 진단 복사",diagnosticAction);
                copy.setOnLongClickListener(v -> { manualDiagnosticAction.run(); return true; });
                addAction("상세 진단 복사",detailedDiagnosticAction);
            }
        } else if (overview != null) {
            String current = DeliveryProgressText.currentZone(overview.rows());
            // Dim zones off screen only while some zone is on screen; away from the list every row is a last reading.
            boolean anyVisible = overview.rows().stream().anyMatch(row -> !row.lastKnown());
            for (var item : DeliveryProgressText.bannerRows(overview.rows()))
                addZone(item,width,item.key().equals(current),anyVisible && item.lastKnown());
        } else {
            for (String copy : data.expandedDetails()) {
                var row=label(13,WHITE,false);
                row.setText(copy);
                rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
            }
        }
    }

    private TextView addAction(String text,Runnable run) {
        var v = action(text,false,run);
        var layout = new LinearLayout.LayoutParams(-1,-2);
        layout.bottomMargin=dp(4);
        rows.addView(v,layout);
        return v;
    }

    private void addZone(DeliveryProgressText.ZoneRow item,int available,boolean current,boolean offScreen) {
        var row=column();
        row.setPadding(0,dp(current ? 4 : 2),0,dp(current ? 4 : 2));
        boolean finished=item.finished();
        var name=label(current ? 15 : 13,finished ? DONE_ROW : current ? YELLOW : WHITE,true);
        if (offScreen) name.setAlpha(0.55f);
        String text=(current ? "▶ " : finished ? "✓ " : "")+item.name()+" · "+item.rowStatus();
        if (!item.hasReviewAction() && !item.reviewDeferred()) {
            name.setText(text);
            if (finished) name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            row.addView(name,new LinearLayout.LayoutParams(-1,-2));
        } else {
            name.setText(text);
            row.addView(name,new LinearLayout.LayoutParams(-1,-2));
            if (item.hasReviewAction()) {
                String label = item.singleParcelReview() ? "마지막 1건 확인" : "처리 확인";
                var button=action(label,true,() -> {
                    returnScroll=rowScroll.getScrollY();
                    confirming=item;
                    confirmationDate=overview.date();
                    rendered=null;
                    apply();
                });
                button.setContentDescription(item.name()+" "+(item.singleParcelReview() ? label : item.reviewCount()+"건 처리 확인"));
                var layout=new LinearLayout.LayoutParams(Math.min(available,dp(132)),-2);
                layout.gravity=Gravity.END;
                layout.topMargin=dp(3);
                row.addView(button,layout);
            }
        }
        rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }

    private void returnToZoneList() {
        int previous = returnScroll;
        clearConfirmation();
        apply();
        pendingRowScroll = previous;
    }

    private void resolveReview(boolean delivered) {
        if (outside || confirming == null) return;
        var row = confirming;
        var date = confirmationDate;
        returnToZoneList();
        reviewAction.resolve(date,row.key(),row.reviewCount(),row.additionalReview() > 0,delivered);
    }

    private void apply() {
        if (data == null) return;
        safe = permittedBounds();
        if (safe == null) return;
        if (hideCompleted.getAsBoolean()) {
            placement("숨김 · 배송 완료 설정");
            collapse();
            expansion.present(false);
            removeWindow();
            return;
        }
        if (window == null) makeView();
        var panel = overview == null ? null : overview.panel();
        boolean done = panel != null && panel.complete();
        expansion.present(done);
        expandable = DeliveryProgressPlacement.canExpand(safe,dp(48),dp(done ? 49 : 75));
        boolean expanded = expandable && (expansion.shownExpanded() || !outside && manualBrowsing);
        int accent = done ? MINT : YELLOW;
        int size = diameter();
        int width = expanded ? Math.min(safe.width(),dp(310)) : size;
        background.setColor(backgroundColor());
        background.setCornerRadius(dp(expanded ? 13 : 80));
        background.setStroke(dp(1),0x566A6D72);
        ring.setVisibility(expanded ? View.GONE : View.VISIBLE);
        String value = panel == null ? "–" : panel.percent();
        Double f = panel == null ? null : panel.fraction();
        ring.update(value,f,accent);
        String spokenProgress = f == null ? "" : " · 진행률 " + value
                + (panel.scope().isEmpty() ? "" : " · " + panel.scope());
        ring.setContentDescription((done ? panel.headline() : data.compact()) + spokenProgress
                + (expandable ? " · 배너 펼치기" : ""));
        header.setVisibility(expanded ? View.VISIBLE : View.GONE);
        bodyScroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
        int height = size;
        if (expanded) {
            percent.setVisibility(panel == null || panel.fraction() == null ? View.GONE : View.VISIBLE);
            percent.setText(value);
            percent.setTextColor(accent);
            headline.setText(panel == null ? data.compact() : panel.headline());
            menu.setVisibility(done || outside ? View.GONE : View.VISIBLE);
            arrow.setVisibility(View.VISIBLE);
            track.update(panel == null ? null : panel.fraction(),accent);
            track.setVisibility(panel == null ? View.GONE : View.VISIBLE);
            speed.setText(panel == null ? "" : done ? panel.detail() : panel.speed());
            detail.setText(panel == null ? "" : done ? panel.speed() : panel.detail());
            scope.setText(panel == null ? "" : panel.scope());
            speed.setVisibility(panel == null ? View.GONE : View.VISIBLE);
            detail.setVisibility(panel == null ? View.GONE : View.VISIBLE);
            scope.setVisibility(panel == null || panel.scope().isEmpty() ? View.GONE : View.VISIBLE);
            // A finished day keeps its zone list, so the driver can still see each zone's final count.
            if (done && menuOpened && !manualBrowsing) { menuOpened = false; rendered = null; }
            boolean hasZones = overview != null && !overview.rows().isEmpty();
            boolean showRows = done ? hasZones : !outside || hasZones;
            int inner = Math.max(1,width-dp(22));
            if (showRows) renderRows(inner);
            int rowHeight = 0;
            if (showRows) {
                measureContent(rows,inner);
                rowHeight = rows.getMeasuredHeight();
            }
            divider.setVisibility(rowHeight > 0 ? View.VISIBLE : View.GONE);
            rowScroll.setVisibility(rowHeight > 0 ? View.VISIBLE : View.GONE);
            measureContent(header,width);
            measureContent(summary,inner);
            int head=header.getMeasuredHeight();
            int available=Math.max(0,safe.height()-head);
            var layout = DeliveryProgressPlacement.expandedBody(available,
                    summary.getMeasuredHeight()+body.getPaddingBottom(),rowHeight,dp(36));
            bodyOverflow = layout.scrollBody();
            // Commit final viewport sizes through Android's layout API, including same-size overlay updates.
            setHeight(rowScroll,layout.listHeight());
            setHeight(bodyScroll,layout.bodyHeight());
            if (!bodyOverflow && bodyScroll.getScrollY() != 0) bodyScroll.scrollTo(0,0);
            height=Math.min(safe.height(),head+layout.bodyHeight());
        }
        var target=DeliveryProgressPlacement.anchored(safe,defaultGap,width,height,x,y);
        if (target == null) { hide(); return; }
        placement("표시 · " + (expanded && done ? "배송 완료" : outside ? expanded ? "외부 마지막 확인" : "외부 원형"
                : expanded ? "펼침" : "접힘")
                +" · x "+target.left()+"–"+target.right()+" / y "+target.top()+"–"+target.bottom());
        if (target.equals(position) && installed) { window.requestLayout(); return; }
        position=target;
        params.x=target.left(); params.y=target.top(); params.width=target.width(); params.height=target.height();
        try {
            if (installed) manager.updateViewLayout(window,params);
            else { manager.addView(window,params); installed=true; }
        } catch (RuntimeException unavailable) { hide(); }
    }

    private void measureContent(View view,int width) {
        view.forceLayout();
        view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    }

    private static void setHeight(View view,int height) {
        var layout = view.getLayoutParams();
        if (layout.height == height) return;
        layout.height = height;
        view.setLayoutParams(layout);
    }

    private LinearLayout column() {
        var v=new LinearLayout(context); v.setOrientation(LinearLayout.VERTICAL); return v;
    }
    private TextView label(int size,int color,boolean bold) {
        var v=new TextView(context);
        v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private TextView action(String text,boolean primary,Runnable run) {
        var v=label(13,primary ? 0xFF232524 : WHITE,true);
        v.setText(text);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(48));
        v.setPadding(dp(6),0,dp(6),0);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF),shape(primary ? YELLOW : 0xFF41444A,8),null));
        v.setOnClickListener(view -> run.run());
        return v;
    }
    private GradientDrawable shape(int color,int radius) {
        var s=new GradientDrawable(); s.setColor(color); s.setCornerRadius(dp(radius)); return s;
    }
    private int diameter() { return Math.min(dp(60),Math.min(safe.width(),safe.height())); }
    private DeliveryProgressReader.Box permittedBounds() {
        boolean scanning = manualBrowsing || refreshing;
        var gap = scanning && !outside ? scanGap : defaultGap;
        return DeliveryProgressPlacement.movementBounds(screenSafe,gap,x != null && y != null,outside,scanning);
    }

    private boolean fitsCompact(DeliveryProgressReader.Box bounds) {
        return bounds != null && bounds.height() >= dp(48) && bounds.width() >= dp(48);
    }
    private int backgroundColor() {
        return DeliveryProgressText.bannerBackground(settings.getInt(DeliveryProgressStore.BACKGROUND_TRANSPARENCY,
                DeliveryProgressText.DEFAULT_TRANSPARENCY));
    }
    private int dp(int n) { return Math.round(n*context.getResources().getDisplayMetrics().density); }

    private final class Ring extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private String text="–";
        private Double fraction;
        private int accent=YELLOW;
        Ring() { super(context); }
        void update(String value,Double progress,int foreground) { text=value; fraction=progress; accent=foreground; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float margin=dp(5);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(TRACK);
            canvas.drawOval(margin,margin,getWidth()-margin,getHeight()-margin,paint);
            if (fraction != null) {
                paint.setColor(accent);
                canvas.drawArc(margin,margin,getWidth()-margin,getHeight()-margin,-90,(float)(fraction*360),false,paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(Math.min(getWidth()*.30f,android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP,15,context.getResources().getDisplayMetrics())));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            float textWidth=paint.measureText(text);
            float maxWidth=getWidth()*.72f;
            if (textWidth > maxWidth) paint.setTextSize(paint.getTextSize()*maxWidth/textWidth);
            paint.setColor(fraction == null ? MUTED : accent);
            canvas.drawText(text,getWidth()/2f,(getHeight()-paint.ascent()-paint.descent())/2f,paint);
        }
    }

    private final class Track extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private Double fraction;
        private int accent=YELLOW;
        Track() { super(context); }
        void update(Double f,int color) { fraction=f; accent=color; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float radius=getHeight()/2f;
            paint.setColor(TRACK);
            canvas.drawRoundRect(0,0,getWidth(),getHeight(),radius,radius,paint);
            if (fraction != null && fraction > 0) {
                paint.setColor(accent);
                canvas.drawRoundRect(0,0,(float)(getWidth()*fraction),getHeight(),radius,radius,paint);
            }
        }
    }
}
