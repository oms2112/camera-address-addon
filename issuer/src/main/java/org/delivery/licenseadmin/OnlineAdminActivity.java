package org.delivery.licenseadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Separate administrator APK. Authentication and refreshes share one worker across screen recreation. */
public final class OnlineAdminActivity extends Activity {
    private static final int BACKGROUND = 0xfff7f8fa, BORDER = 0xffe5e7eb, INK = 0xff152634;
    private static final int MUTED = 0xff5d6877, RED = 0xffc8202c, GREEN = 0xff15803d, WHITE = Color.WHITE;
    private static final long DAY = 86_400_000L;
    private static final int PAGE = 30;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy. M. d. HH:mm",Locale.KOREAN)
            .withZone(ZoneId.of("Asia/Seoul"));
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final Map<Change,String> pending = new HashMap<>();
    private record Change(long id,String operation,String value) {}
    private LinearLayout layout, overview;
    private TextView status;
    private EditText query;
    private Button previous, next;
    private AdminClient client;
    private AdminSessionStore sessions;
    private String origin, searchQuery = "";
    private int offset;
    private boolean busy;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        origin = getPreferences(MODE_PRIVATE).getString("projectOrigin",BuildConfig.ADMIN_ORIGIN);
        sessions = new AdminSessionStore(this);
        if (sessions.hasSession() && BuildConfig.ADMIN_ORIGIN.equals(origin)
                && !BuildConfig.ADMIN_PUBLISHABLE_KEY.isEmpty()) {
            restoreScreen();
        } else {
            loginScreen("");
        }
    }

    private void page() {
        var scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        layout = column();
        layout.setPadding(dp(16),dp(20),dp(16),dp(20));
        scroll.addView(layout);
        setContentView(scroll);
        heading(layout,"롯데택배 플러스 관리자",24);
        status = text(layout,"",14,MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message("");
    }

    private void loginScreen(String info) {
        client = null;
        pending.clear();
        page();
        var card = card(layout);
        heading(card,"온라인 관리자 로그인",18);
        EditText project = field(card,"Supabase 프로젝트 주소",InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        project.setText(origin);
        EditText email = field(card,"관리자 이메일",InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText password = field(card,"비밀번호",InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSaveEnabled(false);
        button(card,"로그인",true,view -> {
            String target = AdminClient.normalizeOrigin(project.getText().toString());
            String account = email.getText().toString().strip();
            String secret = password.getText().toString();
            if (target == null) { project.setError("https://프로젝트.supabase.co 형태로 입력해 주세요."); return; }
            if (account.isEmpty() || secret.isEmpty()) { message("관리자 이메일과 비밀번호를 입력해 주세요."); return; }
            var session = new AdminClient(target,sessions);
            run(view,"로그인 중",() -> session.login(account,secret),data -> {
                password.setText("");
                origin = target;
                getPreferences(MODE_PRIVATE).edit().putString("projectOrigin",target).apply();
                client = session;
                dashboard(data);
            });
        });
        button(layout,"오프라인 코드 발급",false,view -> startActivity(new Intent(this,IssuerActivity.class)));
        message(info);
    }

    private void restoreScreen() {
        page();
        var card = card(layout);
        heading(card,"관리자 로그인 확인",18);
        Button retry = button(card,"다시 연결",true,this::restore);
        button(card,"로그아웃",false,view -> logout(view,new AdminClient(origin,sessions)));
        button(layout,"오프라인 코드 발급",false,view -> startActivity(new Intent(this,IssuerActivity.class)));
        restore(retry);
    }

    private void restore(View control) {
        var session = new AdminClient(origin,sessions);
        run(control,"로그인 상태 확인 중",session::restore,data -> {
            if (data == null) loginScreen("저장된 로그인 정보를 확인할 수 없어요. 다시 로그인해 주세요.");
            else {
                client = session;
                dashboard(data);
            }
        });
    }

    private void logout(View control,AdminClient session) {
        run(control,"로그아웃 중",() -> {
            session.logout();
            return null;
        },ignored -> loginScreen(""));
    }

    private void dashboard(JSONObject initial) {
        offset = 0;
        searchQuery = "";
        page();
        button(layout,"로그아웃",false,view -> logout(view,client));
        var search = card(layout);
        query = field(search,"이름 또는 사용자 번호",InputType.TYPE_CLASS_TEXT);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        button(search,"검색",false,view -> {
            if (busy) return;
            searchQuery = query.getText().toString().strip();
            load(view,0,"");
        });
        overview = column();
        add(layout,overview,0);
        var navigation = row();
        add(layout,navigation,10);
        previous = button(null,"이전",false,view -> load(view,Math.max(0,offset-PAGE),""));
        next = button(null,"다음",false,view -> load(view,offset+PAGE,""));
        navigation.addView(previous,new LinearLayout.LayoutParams(0,-2,1));
        navigation.addView(next,new LinearLayout.LayoutParams(0,-2,1));
        previous.setVisibility(View.GONE);
        next.setVisibility(View.GONE);
        renderOverview(initial,0,"");
    }

    private void load(View control,int requestedOffset,String after) {
        if (client == null) return;
        var session = client;
        String filter = searchQuery;
        run(control,"사용자 목록 확인 중",() -> (JSONObject)session.send("overview",
                new JSONObject().put("query",filter).put("offset",requestedOffset)),
                data -> renderOverview(data,requestedOffset,after));
    }

    private void renderOverview(JSONObject data,int requestedOffset,String after) {
        offset = requestedOffset;
        overview.removeAllViews();
        var totals = card(overview);
        statPair(totals,"전체 사용자",data.optLong("total"),"이용 중",data.optLong("active"));
        statPair(totals,"만료",data.optLong("expired"),"정지",data.optLong("paused"));
        var rows = data.optJSONArray("rows");
        int count = rows == null ? 0 : rows.length();
        for (int i=0;i<count;i++) {
            JSONObject member = rows.optJSONObject(i);
            if (member != null) member(member);
        }
        if (count == 0) text(overview,"검색 결과가 없어요.",15,MUTED);
        previous.setVisibility(offset > 0 ? View.VISIBLE : View.GONE);
        next.setVisibility(count == PAGE ? View.VISIBLE : View.GONE);
        message(after);
    }

    private void member(JSONObject member) {
        var card = card(overview);
        heading(card,member.optString("alias"),18);
        text(card,member.optString("label_id") + " · " + state(member.optString("state")),14,
                member.optString("state").equals("active") ? GREEN : MUTED);
        long expiry = expiry(member.optString("expires_at"));
        text(card,"남은 기간 " + daysLeft(expiry) + "일 · 만료 " + date(expiry),14,INK);
        button(card,"이용 관리",false,view -> { if (!busy) manage(member,expiry); });
    }

    private void manage(JSONObject member,long expiry) {
        long id = member.optLong("id");
        if (id <= 0) return;
        var content = column();
        content.setPadding(dp(20),dp(8),dp(20),dp(12));
        text(content,"남은 기간 " + daysLeft(expiry) + "일 · 만료 " + date(expiry),14,INK);
        heading(content,"사용 기간 연장",17);
        var choices = new RadioGroup(this);
        var configuration = getResources().getConfiguration();
        boolean horizontal = configuration.screenWidthDp >= 460 && configuration.fontScale <= 1.3;
        choices.setOrientation(horizontal ? RadioGroup.HORIZONTAL : RadioGroup.VERTICAL);
        add(content,choices,4);
        int[] durations = {5,30,90,365};
        for (int days : durations) {
            var option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setTag(days);
            option.setText("+"+days+"일");
            option.setMinHeight(dp(48));
            option.setPadding(0,0,dp(4),0);
            choices.addView(option,horizontal ? new RadioGroup.LayoutParams(0,-2,1) : new RadioGroup.LayoutParams(-1,-2));
            if (days == 30) choices.check(option.getId());
        }
        var estimate = text(content,"",15,GREEN);
        var scroll = new ScrollView(this);
        scroll.addView(content);
        var popup = new AlertDialog.Builder(this).setTitle(member.optString("alias")).setView(scroll)
                .setNegativeButton("닫기",null).show();
        var extend = button(content,"",true,view -> {
            int days = chosenDays(choices);
            popup.dismiss();
            change(new Change(id,"extend",String.valueOf(days)));
        });
        Runnable update = () -> {
            int days = chosenDays(choices);
            estimate.setText("연장 후 남은 기간 " + (daysLeft(expiry)+days) + "일");
            extend.setText(days+"일 연장하기");
        };
        choices.setOnCheckedChangeListener((group,checked) -> update.run());
        update.run();
        boolean paused = member.optBoolean("paused");
        button(content,paused ? "이용 재개" : "이용 정지",false,view -> {
            popup.dismiss();
            if (paused) change(new Change(id,"resume",""));
            else new AlertDialog.Builder(this).setTitle("이용을 정지할까요?")
                    .setMessage("기기가 다음에 인증할 때 정지 상태가 적용됩니다.")
                    .setNegativeButton("취소",null)
                    .setPositiveButton("정지",(d,which) -> change(new Change(id,"pause",""))).show();
        });
        button(content,"별명 변경",false,view -> { popup.dismiss(); edit(member,"alias"); });
        button(content,"기기 변경",false,view -> { popup.dismiss(); edit(member,"transfer"); });
        button(content,"변경 이력",false,view -> { popup.dismiss(); history(id); });
    }

    private static int chosenDays(RadioGroup group) {
        View checked = group.findViewById(group.getCheckedRadioButtonId());
        return checked == null ? 30 : (Integer)checked.getTag();
    }

    private void edit(JSONObject member,String operation) {
        boolean transfer = operation.equals("transfer");
        var layout = column();
        layout.setPadding(dp(20),dp(8),dp(20),0);
        if (transfer) text(layout,"새 기기로 이용권을 옮기면 기존 기기는 다음 인증 때 중지됩니다.",14,MUTED);
        var input = field(layout,transfer ? "새 기기의 16자리 등록번호" : "새 별명",InputType.TYPE_CLASS_TEXT);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(transfer ? 16 : 60)});
        if (!transfer) input.setText(member.optString("alias"));
        var dialog = new AlertDialog.Builder(this).setTitle(transfer ? "기기 변경" : "별명 변경")
                .setView(layout).setNegativeButton("취소",null).setPositiveButton("저장",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = input.getText().toString().strip();
            if (transfer ? !value.matches("[A-Za-z0-9_-]{16}") : value.isEmpty()) {
                input.setError(transfer ? "기기 등록번호를 확인해 주세요." : "별명을 입력해 주세요.");
                return;
            }
            dialog.dismiss();
            change(new Change(member.optLong("id"),operation,value));
        });
    }

    private void change(Change change) {
        if (client == null || busy) return;
        var session = client;
        String request = pending.computeIfAbsent(change,ignored -> UUID.randomUUID().toString());
        run(null,"이용 상태 저장 중",() -> session.send("change",new JSONObject().put("id",change.id())
                .put("action",change.operation()).put("value",change.value()).put("request",request)),ignored -> {
            pending.remove(change);
            load(null,offset,action(change.operation())+"을 저장했어요.");
        });
    }

    private void history(long id) {
        if (client == null) return;
        var session = client;
        run(null,"변경 이력 확인 중",() -> (JSONArray)session.send("history",new JSONObject().put("id",id)),rows -> {
            var content = column();
            content.setPadding(dp(20),dp(8),dp(20),dp(15));
            if (rows.length() == 0) text(content,"변경 이력이 없어요.",14,MUTED);
            for (int i=0;i<rows.length();i++) {
                JSONObject entry = rows.optJSONObject(i);
                if (entry == null) continue;
                int days = entry.optInt("days");
                text(content,action(entry.optString("action"))+(days>0 ? " +"+days+"일" : "")+" · "
                        +date(expiry(entry.optString("recorded_at"))),14,INK);
            }
            var scroll = new ScrollView(this);
            scroll.addView(content);
            new AlertDialog.Builder(this).setTitle("변경 이력").setView(scroll).setPositiveButton("닫기",null).show();
        });
    }

    private <T> void run(View control,String waiting,Callable<T> task,Consumer<T> success) {
        if (busy) return;
        busy = true;
        if (control != null) control.setEnabled(false);
        message(waiting);
        WORKER.execute(() -> {
            try {
                T result = task.call();
                runOnUiThread(() -> {
                    if (!done(control)) return;
                    message("");
                    success.accept(result);
                });
            } catch (AdminClient.LoginRequired failure) {
                runOnUiThread(() -> {
                    if (done(control)) loginScreen(failure.getMessage());
                });
            } catch (AdminClient.Failure | AdminClient.StorageFailure failure) {
                runOnUiThread(() -> { if (done(control)) message(failure.getMessage()); });
            } catch (IOException | JSONException failure) {
                runOnUiThread(() -> { if (done(control)) message("서버에 연결하지 못했어요. 다시 시도해 주세요."); });
            } catch (Exception failure) {
                runOnUiThread(() -> { if (done(control)) message("서버 데이터를 읽지 못했어요."); });
            }
        });
    }

    private boolean done(View control) {
        if (isFinishing() || isDestroyed()) return false;
        busy = false;
        if (control != null) control.setEnabled(true);
        return true;
    }

    private void message(String value) {
        status.setText(value);
        status.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void statPair(LinearLayout parent,String a,long left,String b,long right) {
        var line = row();
        add(parent,line,8);
        for (String value : new String[]{a+"\n"+left+"명",b+"\n"+right+"명"}) {
            TextView item = new TextView(this);
            item.setText(value);
            item.setTextSize(16);
            item.setTextColor(INK);
            item.setTypeface(null,Typeface.BOLD);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(8),dp(10),dp(8),dp(10));
            item.setBackground(shape(BACKGROUND,false));
            var params = new LinearLayout.LayoutParams(0,-2,1);
            params.setMargins(dp(3),0,dp(3),0);
            line.addView(item,params);
        }
    }

    private LinearLayout card(LinearLayout parent) {
        var card = column();
        card.setPadding(dp(16),dp(14),dp(16),dp(14));
        card.setBackground(shape(WHITE,true));
        add(parent,card,12);
        return card;
    }

    private EditText field(LinearLayout parent,String name,int inputType) {
        var view = new EditText(this);
        view.setId(View.generateViewId());
        TextView label = text(parent,name,14,INK);
        label.setLabelFor(view.getId());
        view.setSingleLine(true);
        view.setInputType(inputType);
        view.setMinHeight(dp(48));
        view.setPadding(dp(12),dp(6),dp(12),dp(6));
        view.setBackground(shape(BACKGROUND,true));
        add(parent,view,4);
        return view;
    }

    private Button button(LinearLayout parent,String label,boolean primary,View.OnClickListener click) {
        var button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        button.setTextColor(primary ? WHITE : INK);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33253043),
                shape(primary ? RED : WHITE,!primary),null));
        button.setOnClickListener(click);
        if (parent != null) add(parent,button,8);
        return button;
    }

    private TextView heading(LinearLayout parent,String value,int size) {
        var heading = text(parent,value,size,INK);
        heading.setTypeface(null,Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return heading;
    }

    private TextView text(LinearLayout parent,String value,int size,int color) {
        var label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        add(parent,label,5);
        return label;
    }

    private void add(LinearLayout parent,View child,int margin) {
        var params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = dp(margin);
        parent.addView(child,params);
    }

    private LinearLayout column() {
        var column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout row() {
        var row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private GradientDrawable shape(int color,boolean border) {
        var shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        if (border) shape.setStroke(dp(1),BORDER);
        return shape;
    }

    private static long expiry(String iso) {
        try { return OffsetDateTime.parse(iso).toInstant().toEpochMilli(); }
        catch (java.time.format.DateTimeParseException invalid) { return 0; }
    }
    private static String date(long value) { return value > 0 ? DATE.format(Instant.ofEpochMilli(value)) : "확인 필요"; }
    private static long daysLeft(long value) { return Math.max(0,(value-System.currentTimeMillis()+DAY-1)/DAY); }
    private static String state(String state) {
        return switch (state) { case "active" -> "이용 중"; case "expired" -> "만료"; case "paused" -> "정지"; default -> "확인 필요"; };
    }
    private static String action(String action) {
        return switch (action) {
            case "extend" -> "기간 연장";
            case "pause" -> "이용 정지";
            case "resume" -> "이용 재개";
            case "alias" -> "별명 변경";
            case "transfer" -> "기기 변경";
            default -> "이용 상태 변경";
        };
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

}
