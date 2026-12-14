package org.delivery.overlaytest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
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
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/** A non-modal overlay anchored independently of its temporary expanded bounds. */
final class DeliveryProgressBanner {
    private static final int INK = 0xFF1F2937, MUTED = 0xFF4B5563, RED = 0xFFC91D2E;
    private static final int OUTLINE = 0xFFE5E7EB, WAITING = 0xFF4B5563,
            PAUSED = 0xFF9A430B, COMPLETE = 0xFF166534;
    private final Context context;
    private final WindowManager manager;
    private LinearLayout window, header, details;
    private ScrollView scroll;
    private TextView compact, detail, zoneTitle, schedule;
    private TextView refresh, manual;
    private TextView amount, coverage, stats, eta;
    private LinearLayout overviewBody, rows;
    private ScrollView rowScroll;
    private DeliveryProgressText.Overview overview;
    private List<DeliveryProgressText.ZoneRow> renderedRows;
    private int renderedRowsWidth;
    private float renderedRowsFont;
    private DeliveryProgressText.ZoneRow confirming;
    private DeliveryProgressText.ZoneRow renderedConfirmation;
    private LocalDate confirmationDate;
    private final BiConsumer<LocalDate,String> confirmAction;
    private final Runnable refreshAction;
    private final Runnable cancelAction;
    private final Runnable diagnosticAction;
    private final Runnable detailedDiagnosticAction;
    private final Runnable manualDiagnosticAction;
    private final Runnable manualAction;
    private ImageView arrow;
    private Gauge gauge;
    private GradientDrawable background;
    private ProgressBar zoneProgress;
    private WindowManager.LayoutParams params;
    private DeliveryProgressReader.Box safe, initial, position;
    private DeliveryProgressText.Banner data;
    private Integer x, y;
    private boolean outside;
    private final android.content.SharedPreferences placementPrefs;
    private final DeliveryProgressPlacement.Expansion expansion = new DeliveryProgressPlacement.Expansion();
    private boolean installed;
    private boolean footerFallback, expandable;
    private boolean refreshing;
    private boolean manualBrowsing;
    private boolean bodyOverflow;
    private final java.util.ArrayDeque<String> placements = new java.util.ArrayDeque<>();

    DeliveryProgressBanner(Context context, Runnable refreshAction, Runnable cancelAction, Runnable diagnosticAction,
                           Runnable detailedDiagnosticAction,Runnable manualDiagnosticAction,Runnable manualAction,
                           BiConsumer<LocalDate,String> confirmAction) {
        this.context = context;
        this.refreshAction = refreshAction;
        this.cancelAction = cancelAction;
        this.diagnosticAction = diagnosticAction;
        this.detailedDiagnosticAction = detailedDiagnosticAction;
        this.manualDiagnosticAction = manualDiagnosticAction;
        this.manualAction = manualAction;
        this.confirmAction = confirmAction;
        manager = context.getSystemService(WindowManager.class);
        placementPrefs = context.getSharedPreferences("delivery_banner_placement",Context.MODE_PRIVATE);
        if (placementPrefs.contains("x") && placementPrefs.contains("y")) {
            x = placementPrefs.getInt("x",0);
            y = placementPrefs.getInt("y",0);
        }
    }

    void setRefreshing(boolean refreshing) { this.refreshing = refreshing; }
    void setManualBrowsing(boolean manualBrowsing) { this.manualBrowsing = manualBrowsing; }

    void show(DeliveryProgressText.Banner data, DeliveryProgressReader.Box viewport, int headerBottom, int controlsTop) {
        show(data,viewport,headerBottom,controlsTop,null);
    }

    void show(DeliveryProgressText.Banner data, DeliveryProgressReader.Box viewport, int headerBottom, int controlsTop,
              DeliveryProgressText.Overview overview) {
        footerFallback = controlsTop < 0;
        initial = DeliveryProgressPlacement.bannerBounds(viewport,headerBottom,controlsTop,dp(6));
        safe = DeliveryProgressPlacement.screenBounds(viewport,dp(6));
        if (safe == null || safe.height() < dp(48) || safe.width() < dp(130)) {
            hide("안전한 표시 공간 부족");
            return;
        }
        outside = false;
        this.data = data;
        this.overview = overview;
        if (confirming != null && (overview == null || !overview.date().equals(confirmationDate)
                || overview.rows().stream().noneMatch(row -> row.key().equals(confirming.key()) && row.canConfirm())))
            clearConfirmation();
        if (window == null) makeView();
        apply();
    }

    void showOutside(Long remaining,DeliveryProgressReader.Box viewport) {
        if (!outside) collapse();
        outside = true;
        safe = DeliveryProgressPlacement.screenBounds(viewport,dp(6));
        if (safe == null || safe.height() < dp(48) || safe.width() < dp(130)) { hide(); return; }
        data = DeliveryProgressText.outside(remaining);
        overview = null;
        if (window == null) makeView();
        apply();
    }

    void hide() {
        hide("배달완료 화면 또는 카드 경계 미확인");
    }

    private void hide(String reason) {
        placement("숨김 · " + reason);
        safe = null;
        expandable = false;
        position = null;
        data = null;
        overview = null;
        clearConfirmation();
        if (window != null) {
            window.setVisibility(View.GONE);
            try { if (installed) manager.removeViewImmediate(window); }
            catch (RuntimeException ignored) { /* Hidden view does not receive touches. */ }
            window = null;
            installed = false;
        }
    }

    void leaveScreen() {
        collapse();
        hide("배달완료 화면 이탈");
    }

    void collapse() {
        if (expansion.shownExpanded()) {
            expansion.leaveScreen();
            clearConfirmation();
        }
    }

    String placementDiagnostic() { return String.join("\n",placements); }

    private void placement(String line) {
        if (!"parser-staging".equals(BuildConfig.PARSER_RULES_REF) || line.equals(placements.peekLast())) return;
        if (placements.size() == 8) placements.removeFirst();
        placements.addLast(line);
    }

    private String boundsSource() { return footerFallback ? "하단 버튼 미판독 · 화면 중간까지만 사용" : "하단 버튼 경계 확인"; }

    private void makeView() {
        window = new LinearLayout(context);
        window.setOrientation(LinearLayout.VERTICAL);
        background = new GradientDrawable();
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), OUTLINE);
        window.setBackground(background);
        window.setElevation(dp(3));
        header = new LinearLayout(context);
        header.setPadding(dp(12), 0, dp(10), 0);
        header.setGravity(Gravity.CENTER_VERTICAL);
        window.addView(header, new LinearLayout.LayoutParams(-1, dp(48)));
        gauge = new Gauge();
        header.addView(gauge, new LinearLayout.LayoutParams(dp(16), dp(16)));
        compact = label(14, INK);
        compact.setPadding(dp(8), 0, dp(6), 0);
        compact.setTypeface(null, android.graphics.Typeface.BOLD);
        compact.setSingleLine(true);
        compact.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(compact, new LinearLayout.LayoutParams(0, -2, 1));
        refresh = label(13, RED);
        refresh.setText("갱신");
        refresh.setSingleLine(true);
        refresh.setEllipsize(android.text.TextUtils.TruncateAt.END);
        refresh.setGravity(Gravity.CENTER);
        refresh.setContentDescription("배송 현황 갱신");
        refresh.setTypeface(null, android.graphics.Typeface.BOLD);
        refresh.setOnClickListener(view -> { if (manualBrowsing) manualAction.run(); else refreshAction.run(); });
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) refresh.setOnLongClickListener(view -> {
            detailedDiagnosticAction.run();
            return true;
        });
        header.addView(refresh, new LinearLayout.LayoutParams(dp(52), -1));
        arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ui_chevron);
        arrow.setColorFilter(INK);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(18), dp(18)));
        header.setOnClickListener(view -> {
            if (!expandable) return;
            expansion.toggle();
            if (!expansion.shownExpanded()) clearConfirmation();
            apply();
        });
        header.setOnTouchListener(new View.OnTouchListener() {
            float startX, startY;
            int left, top;
            boolean dragging;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (position == null) return false;
                if (refreshing) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) cancelAction.run();
                    return true;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        left = position.left();
                        top = position.top();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
                        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                        dragging |= Math.abs(dx) > slop || Math.abs(dy) > slop;
                        if (dragging) {
                            x = left + Math.round(dx);
                            y = top + Math.round(dy);
                            apply();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) view.performClick();
                        else if (x != null && y != null && position != null) {
                            // Keep a compact anchor. Layout may clamp the expanded rectangle without changing it.
                            var anchor = DeliveryProgressPlacement.place(safe,Math.min(dp(146),safe.width()),
                                    Math.min(dp(48),safe.height()),x,y);
                            if (anchor != null) {
                                x = anchor.left(); y = anchor.top();
                                placementPrefs.edit().putInt("x",x).putInt("y",y).apply();
                                apply();
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL: return true;
                    default: return false;
                }
            }
        });
        scroll = new ScrollView(context) {
            @Override public boolean onInterceptTouchEvent(MotionEvent event) {
                return (overview == null || bodyOverflow) && super.onInterceptTouchEvent(event);
            }
            @Override public boolean onTouchEvent(MotionEvent event) {
                return (overview == null || bodyOverflow) && super.onTouchEvent(event);
            }
        };
        scroll.setFillViewport(false);
        details = new LinearLayout(context);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(dp(14), 0, dp(14), dp(12));
        overviewBody = new LinearLayout(context);
        overviewBody.setOrientation(LinearLayout.VERTICAL);
        details.addView(overviewBody,new LinearLayout.LayoutParams(-1,-2));
        amount = label(23,INK);
        amount.setTypeface(null,android.graphics.Typeface.BOLD);
        overviewBody.addView(amount,new LinearLayout.LayoutParams(-1,-2));
        coverage = label(12,MUTED);
        coverage.setPadding(0,0,0,dp(3));
        overviewBody.addView(coverage,new LinearLayout.LayoutParams(-1,-2));
        stats = label(13,MUTED);
        overviewBody.addView(stats,new LinearLayout.LayoutParams(-1,-2));
        eta = label(13,MUTED);
        eta.setPadding(0,dp(3),0,0);
        overviewBody.addView(eta,new LinearLayout.LayoutParams(-1,-2));
        rowScroll = new ScrollView(context);
        rowScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        rowScroll.setNestedScrollingEnabled(false);
        rowScroll.setClipToPadding(true);
        rowScroll.setFillViewport(false);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rowScroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        var rowParams = new LinearLayout.LayoutParams(-1,0);
        rowParams.topMargin = dp(8);
        overviewBody.addView(rowScroll,rowParams);
        renderedRows = null;
        zoneTitle = label(15, INK);
        zoneTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        details.addView(zoneTitle, new LinearLayout.LayoutParams(-1, -2));
        zoneProgress = new ProgressBar();
        var bar = new LinearLayout.LayoutParams(-1, Math.max(dp(24), (int)Math.ceil(zoneProgress.textSize() * 1.55)));
        bar.topMargin = dp(6);
        details.addView(zoneProgress, bar);
        schedule = label(12, MUTED);
        schedule.setPadding(0, dp(5), 0, 0);
        details.addView(schedule, new LinearLayout.LayoutParams(-1, -2));
        detail = label(13, MUTED);
        detail.setPadding(0, dp(8), 0, 0);
        detail.setLineSpacing(dp(3), 1f);
        details.addView(detail, new LinearLayout.LayoutParams(-1, -2));
        var actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        details.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        manual = label(14, RED);
        manual.setGravity(Gravity.CENTER_VERTICAL);
        manual.setMinHeight(dp(48));
        manual.setTypeface(null, android.graphics.Typeface.BOLD);
        manual.setOnClickListener(view -> manualAction.run());
        actions.addView(manual,new LinearLayout.LayoutParams(0,-2,1));
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
            var diagnostic = label(13, RED);
            diagnostic.setText("카드 진단 복사");
            diagnostic.setGravity(Gravity.CENTER_VERTICAL);
            diagnostic.setMinHeight(dp(48));
            diagnostic.setTypeface(null, android.graphics.Typeface.BOLD);
            diagnostic.setOnClickListener(view -> diagnosticAction.run());
            diagnostic.setOnLongClickListener(view -> {
                manualDiagnosticAction.run();
                return true;
            });
            diagnostic.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            diagnostic.setPadding(dp(4),0,0,0);
            actions.addView(diagnostic,new LinearLayout.LayoutParams(0,-2,1));
        }
        scroll.addView(details);
        window.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        params = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
    }

    private void clearConfirmation() {
        confirming = null;
        confirmationDate = null;
        renderedRows = null;
        renderedConfirmation = null;
    }

    private GradientDrawable rowBackground(int color) {
        var shape = new GradientDrawable();
        shape.setCornerRadius(dp(8));
        shape.setColor(color);
        return shape;
    }

    private TextView rowAction(String copy,Runnable action) {
        var view = label(13,RED);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(8),0,dp(8),0);
        view.setMinHeight(dp(48));
        view.setMinWidth(dp(48));
        view.setTypeface(null,android.graphics.Typeface.BOLD);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22C91D2E),rowBackground(0xFFFFF1F2),null));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private int textWidth(TextView view) {
        float longest = 0;
        for (String line : view.getText().toString().split("\n",-1))
            longest = Math.max(longest,view.getPaint().measureText(line));
        return Math.max(view.getMinWidth(),(int)Math.ceil(longest) + view.getPaddingLeft() + view.getPaddingRight() + dp(2));
    }

    private void renderRows(int innerWidth) {
        float font = context.getResources().getConfiguration().fontScale;
        if (renderedRowsWidth == innerWidth && renderedRowsFont == font) {
            if (confirming != null && confirming.equals(renderedConfirmation)) return;
            if (confirming == null && Objects.equals(renderedRows,overview.rows())) return;
        }
        renderedRowsWidth = innerWidth;
        renderedRowsFont = font;
        int previousScroll = rowScroll.getScrollY();
        rows.removeAllViews();
        if (confirming != null) {
            renderedRows = null;
            renderedConfirmation = confirming;
            var prompt = label(14,INK);
            prompt.setPadding(dp(8),dp(8),dp(8),0);
            prompt.setText(confirming.name() + "의 마지막 1건을 실제로 배송했나요? 기사 확인 시각을 기록해요.");
            rows.addView(prompt,new LinearLayout.LayoutParams(-1,-2));
            var actions = new LinearLayout(context);
            var cancel = rowAction("취소",() -> { clearConfirmation(); apply(); });
            cancel.setTextColor(MUTED);
            actions.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));
            actions.addView(rowAction("배송했어요",() -> {
                if (confirming == null) return;
                var key = confirming.key();
                var date = confirmationDate;
                clearConfirmation();
                apply();
                confirmAction.accept(date,key);
            }),new LinearLayout.LayoutParams(0,-2,1));
            rows.addView(actions,new LinearLayout.LayoutParams(-1,-2));
            rowScroll.post(() -> rowScroll.scrollTo(0,0));
            return;
        }
        renderedConfirmation = null;
        renderedRows = overview.rows();
        for (var item : renderedRows) {
            var row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(8),dp(2),dp(8),dp(2));
            boolean completed = item.driverConfirmed();
            if (completed || item.selected()) row.setBackground(rowBackground(completed ? 0xFFF3F4F6 : 0xFFFFF1F2));
            var line = new LinearLayout(context);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(dp(34));
            row.addView(line,new LinearLayout.LayoutParams(-1,-2));
            var name = label(14,completed ? MUTED : item.selected() ? RED : INK);
            name.setText(item.name());
            name.setTypeface(null,android.graphics.Typeface.BOLD);
            if (completed) name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            var quantity = label(13,completed || item.lastKnown() ? MUTED : INK);
            quantity.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            quantity.setText(item.status());
            quantity.setEnabled(!completed);
            TextView action = item.canConfirm() ? rowAction("완료 확인",() -> {
                    confirming = item;
                    confirmationDate = overview.date();
                    apply();
                }) : null;
            int available = Math.max(1,innerWidth-dp(16));
            int gap = dp(6);
            int statusWidth = textWidth(quantity);
            int actionWidth = action == null ? 0 : textWidth(action);
            var layout = DeliveryProgressPlacement.zoneRowLayout(available,textWidth(name),statusWidth,actionWidth,gap);
            if (layout == DeliveryProgressPlacement.ZoneRowLayout.STACKED) {
                line.addView(name,new LinearLayout.LayoutParams(-1,-2));
                row.addView(quantity,new LinearLayout.LayoutParams(-1,-2));
            } else {
                line.addView(name,new LinearLayout.LayoutParams(0,-2,1));
                var status = new LinearLayout.LayoutParams(statusWidth,-2);
                status.setMarginStart(gap);
                line.addView(quantity,status);
            }
            if (action != null) {
                action.setContentDescription(item.name() + " 마지막 1건 완료 확인");
                var button = new LinearLayout.LayoutParams(Math.min(available,actionWidth),-2);
                if (layout == DeliveryProgressPlacement.ZoneRowLayout.INLINE) {
                    button.setMarginStart(gap);
                    line.addView(action,button);
                } else {
                    button.gravity = Gravity.END;
                    button.topMargin = dp(2);
                    row.addView(action,button);
                }
            }
            rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        rowScroll.post(() -> rowScroll.scrollTo(0,previousScroll));
    }

    private void apply() {
        if (window == null || safe == null || data == null) return;
        int headerHeight = Math.max(dp(48), (int) Math.ceil(compact.getPaint().getFontSpacing()) + dp(12));
        expandable = !outside && DeliveryProgressPlacement.canExpand(safe,headerHeight,dp(100));
        boolean showDetails = expandable && expansion.shownExpanded();
        int color = switch (data.state()) {
            case WAITING -> WAITING;
            case PAUSED -> PAUSED;
            case COMPLETE -> COMPLETE;
            case ACTIVE -> INK;
        };
        boolean showGauge = !outside && !showDetails && data.state() == DeliveryProgressText.State.ACTIVE;
        String title = showDetails ? data.expandedTitle() : data.compact();
        boolean showTopAction = data.showTopAction(outside,manualBrowsing);
        String refreshLabel = manualBrowsing ? "끝내기" : "갱신";
        int desiredRefreshWidth = !showTopAction ? 0 : Math.max(dp(52), (int)Math.ceil(refresh.getPaint().measureText(refreshLabel))+dp(12));
        int needed = Math.max(dp(146), (int) Math.ceil(compact.getPaint().measureText(title))
                + dp((showGauge ? 70 : 54) - (expandable ? 0 : 18)) + desiredRefreshWidth);
        int width = Math.min(safe.width(), showDetails ? dp(326) : needed);
        int refreshWidth = showTopAction ? DeliveryProgressPlacement.reserveRefreshWidth(width,desiredRefreshWidth,dp(48),
                dp(22 + (expandable ? 18 : 0) + (showGauge ? 16 : 0) + 20)) : 0;
        header.getLayoutParams().height = Math.min(headerHeight, safe.height());
        background.setColor(showDetails ? 0xFFFFFFFF : 0xF2FFFFFF);
        compact.setText(title);
        compact.setTextColor(color);
        compact.setPadding(showGauge ? dp(8) : 0, 0, dp(6), 0);
        header.setContentDescription(showDetails ? title + " · " + data.compact() + " · 배너 접기"
                : expandable ? data.compact() + " · 배너 펼치기" : data.compact());
        header.setClickable(expandable);
        refresh.setEnabled(!refreshing);
        refresh.setVisibility(showTopAction ? View.VISIBLE : View.GONE);
        refresh.setText(refreshLabel);
        refresh.setContentDescription(manualBrowsing ? "수동 구역 훑기 끝내기" : "배송 현황 갱신");
        refresh.getLayoutParams().width = refreshWidth;
        manual.setVisibility(refreshing ? View.GONE : View.VISIBLE);
        manual.setText(manualBrowsing ? "수동 훑기 끝내기" : "수동으로 구역 훑기");
        arrow.setVisibility(expandable ? View.VISIBLE : View.GONE);
        arrow.setColorFilter(color);
        arrow.setRotation(showDetails ? 180 : 0);
        gauge.value = data.gauge();
        gauge.invalidate();
        gauge.setVisibility(showGauge ? View.VISIBLE : View.GONE);
        scroll.setVisibility(showDetails ? View.VISIBLE : View.GONE);
        boolean showOverview = showDetails && overview != null;
        overviewBody.setVisibility(showOverview ? View.VISIBLE : View.GONE);
        zoneTitle.setText(data.zoneLine());
        zoneTitle.setVisibility(showOverview || data.zoneLine().isEmpty() ? View.GONE : View.VISIBLE);
        schedule.setText("배달예정 " + data.schedule());
        schedule.setVisibility(showOverview || data.schedule().isEmpty() ? View.GONE : View.VISIBLE);
        zoneProgress.update(data.zoneProgress(), data.progressLabel());
        if (showOverview) zoneProgress.setVisibility(View.GONE);
        else zoneProgress.setVisibility(data.zoneProgress() == null ? View.GONE : View.VISIBLE);
        detail.setPadding(0, data.state() == DeliveryProgressText.State.WAITING ? 0 : dp(8), 0, 0);
        String description = String.join("\n", data.expandedDetails());
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)
                && (data.compact().contains("갱신 대기") || data.compact().contains("읽지 못했어요"))) {
            String commit = BuildConfig.SOURCE_COMMIT;
            description += "\n스테이징 " + BuildConfig.VERSION_NAME + " · " + commit.substring(0,Math.min(7,commit.length()));
        }
        detail.setText(description);
        detail.setVisibility(showOverview ? View.GONE : View.VISIBLE);
        bodyOverflow = false;
        if (showOverview) {
            amount.setText(overview.amount());
            coverage.setText(overview.coverage());
            coverage.setVisibility(overview.coverage().isEmpty() ? View.GONE : View.VISIBLE);
            stats.setText(overview.stats());
            eta.setText(overview.eta());
            eta.setVisibility(overview.eta().isEmpty() ? View.GONE : View.VISIBLE);
            renderRows(Math.max(1,width-dp(28)));
            rowScroll.getLayoutParams().height = 0;
            rowScroll.forceLayout();
            overviewBody.forceLayout();
            details.forceLayout();
            details.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            if (!overview.rows().isEmpty()) {
                rows.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,width-dp(28)),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                int available = DeliveryProgressPlacement.listViewport(safe.height()-headerHeight,
                        details.getMeasuredHeight(),0,rows.getMeasuredHeight());
                // On exceptionally short displays the fixed text may use nearly all the height.
                // Fall back to scrolling the body (the title and collapse button stay fixed),
                // rather than leaving the last-row action clipped or impossible to reach.
                bodyOverflow = available < Math.min(dp(48),rows.getMeasuredHeight());
                if (bodyOverflow) available = rows.getMeasuredHeight();
                rowScroll.getLayoutParams().height = available;
                rowScroll.setVisibility(View.VISIBLE);
                rowScroll.forceLayout();
                overviewBody.forceLayout();
                details.forceLayout();
            } else rowScroll.setVisibility(View.GONE);
        }
        details.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = Math.min(headerHeight, safe.height());
        if (showDetails) {
            int visible = Math.min(details.getMeasuredHeight(), safe.height() - height);
            scroll.getLayoutParams().height = visible;
            height += visible;
        }
        var target = DeliveryProgressPlacement.anchored(safe,initial,width,height,x,y);
        if (target == null) { hide("영역 안에 배치할 수 없음 · " + boundsSource()); return; }
        boolean clamped = x != null && x != target.left() || y != null && y != target.top();
        placement("표시 · " + boundsSource() + " · "
                + (showDetails ? "펼침" : expandable ? "접힘 · 펼침 가능" : "접힘 · 펼침 공간 부족")
                + " · x " + target.left() + "–" + target.right() + " / y " + target.top() + "–" + target.bottom()
                + (clamped ? " · 저장 위치 보정" : ""));
        if (target.equals(position) && installed) return;
        position = target;
        params.x = target.left();
        params.y = target.top();
        params.width = target.width();
        params.height = target.height();
        try {
            if (installed) manager.updateViewLayout(window, params);
            else { manager.addView(window, params); installed = true; }
        } catch (RuntimeException failed) { hide("안드로이드 오버레이 배치 실패"); }
    }

    private TextView label(int size, int color) {
        TextView value = new TextView(context);
        value.setTextSize(size);
        value.setTextColor(color);
        return value;
    }

    private int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }

    private final class Gauge extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Double value;
        Gauge() { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            float inset = dp(2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(value == null ? 0xFFDC6B75 : OUTLINE);
            canvas.drawOval(inset, inset, getWidth() - inset, getHeight() - inset, paint);
            if (value == null) return;
            paint.setColor(RED);
            canvas.drawArc(inset, inset, getWidth() - inset, getHeight() - inset, -90,
                    (float)(360 * Math.max(0, Math.min(1, value))), false, paint);
        }
    }

    private final class ProgressBar extends View {
        private final android.text.TextPaint paint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private Double value;
        private String label = "";
        ProgressBar() {
            super(context);
            setVisibility(View.GONE);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            paint.setTextSize(textSize());
            paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        float textSize() {
            return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12,
                    context.getResources().getDisplayMetrics());
        }
        void update(Double progress, String text) {
            if (java.util.Objects.equals(value, progress) && label.equals(text)) return;
            value = progress;
            label = text;
            setContentDescription(text);
            setVisibility(progress == null ? View.GONE : View.VISIBLE);
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            if (value == null) return;
            int width = getWidth(), height = getHeight();
            float corner = dp(6), inset = dp(7);
            var track = new RectF(0, 0, width, height);
            paint.setColor(OUTLINE);
            canvas.drawRoundRect(track, corner, corner, paint);
            float filled = (float)(width * Math.max(0, Math.min(1, value)));
            var visible = android.text.TextUtils.ellipsize(label, paint, Math.max(0, width - 2 * inset),
                    android.text.TextUtils.TruncateAt.END).toString();
            float textY = (height - paint.ascent() - paint.descent()) / 2;
            paint.setColor(INK);
            canvas.drawText(visible, inset, textY, paint);
            canvas.save();
            canvas.clipRect(0, 0, filled, height);
            paint.setColor(RED);
            canvas.drawRoundRect(track, corner, corner, paint);
            paint.setColor(android.graphics.Color.WHITE);
            canvas.drawText(visible, inset, textY, paint);
            canvas.restore();
        }
    }
}
