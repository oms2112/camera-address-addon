package org.delivery.licenseadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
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
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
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
    private static final int BLUE = 0xff2563eb, ORANGE = 0xffad500b;
    private static final long DAY = 86_400_000L;
    private static final int PAGE = 30;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy. M. d. HH:mm",Locale.KOREAN).withZone(SEOUL);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm",Locale.KOREAN).withZone(SEOUL);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final Map<Change,String> pending = new HashMap<>();
    private record Change(long id,String operation,String value,long expectedExpiry) {
        Change(long id,String operation,String value) { this(id,operation,value,0); }
    }
    private LinearLayout layout, overview;
    private TextView status;
    private EditText query;
    private Button previous, next;
    private AdminClient client;
    private AdminSessionStore sessions;
    private String origin, searchQuery = "", filter = "all";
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
        if (client == null) {
            heading(layout,"롯데택배 플러스 관리자",22);
        } else {
            var header = row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            add(layout,header,0);
            var title = new TextView(this);
            title.setText("롯데택배 플러스 관리자");
            title.setTextSize(20);
            title.setTextColor(INK);
            title.setTypeface(null,Typeface.BOLD);
            header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            header.addView(button(null,"로그아웃",false,view -> logout(view,client)));
        }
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
        filter = "all";
        page();
        actionRow(layout,"온라인 이용권 관리",true,view -> load(view,0,""),
                "오프라인 코드 관리",false,view -> startActivity(new Intent(this,IssuerActivity.class)));
        var search = card(layout);
        query = new EditText(this);
        query.setHint("이름 또는 사용자 번호");
        query.setSingleLine();
        query.setTextSize(14);
        query.setMinHeight(dp(48));
        query.setInputType(InputType.TYPE_CLASS_TEXT);
        query.setPadding(dp(10),0,dp(6),0);
        query.setBackground(shape(BACKGROUND,true));
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        var searchBar = row();
        add(search,searchBar,0);
        searchBar.addView(query,new LinearLayout.LayoutParams(0,-2,1));
        searchBar.addView(button(null,"검색",false,view -> {
            if (busy) return;
            searchQuery = query.getText().toString().strip();
            load(view,0,"");
        }));
        searchBar.addView(button(null,"새로고침",false,view -> load(view,offset,"")));
        button(search,"전환용 온라인 이용권 등록",false,view -> { if (!busy) provision(); });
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
        String searchText = searchQuery;
        String statusFilter = filter;
        run(control,"사용자 목록 확인 중",() -> (JSONObject)session.send("overview",
                new JSONObject().put("query",searchText).put("offset",requestedOffset).put("filter",statusFilter)),
                data -> renderOverview(data,requestedOffset,after));
    }

    private void renderOverview(JSONObject data,int requestedOffset,String after) {
        offset = requestedOffset;
        overview.removeAllViews();
        var totals = card(overview);
        stats(totals,data,new String[]{"all","active","trial"},new String[]{"전체 사용자","이용 중","무료 체험"},
                new int[]{INK,GREEN,BLUE});
        stats(totals,data,new String[]{"expiring","expired","paused"},new String[]{"만료 임박","만료","정지"},
                new int[]{ORANGE,MUTED,RED});
        if (data.optLong("deleted")>0) button(totals,filter.equals("deleted") ? "삭제 기록 · 선택됨" : "삭제 기록",false,
                view -> selectFilter(view,"deleted"));
        var rows = data.optJSONArray("rows");
        int count = rows == null ? 0 : rows.length();
        for (int i=0;i<count;i++) {
            JSONObject member = rows.optJSONObject(i);
            if (member != null) member(member);
        }
        if (count == 0) text(overview,"검색 결과가 없어요.",15,MUTED);
        previous.setVisibility(offset > 0 ? View.VISIBLE : View.GONE);
        next.setVisibility(data.optBoolean("has_more",count == PAGE) ? View.VISIBLE : View.GONE);
        message(after);
    }

    private void member(JSONObject member) {
        var card = card(overview);
        heading(card,member.optString("alias"),17);
        String current = member.optString("state");
        boolean trial = member.optString("plan").equals("trial");
        int color = current.equals("paused") ? RED : !current.equals("active") ? MUTED
                : member.optBoolean("expiring") ? ORANGE : trial ? BLUE : GREEN;
        text(card,member.optString("label_id")+" · "+state(current)+" · "+(trial ? "무료 체험" : "일반 이용자")
                +(member.optBoolean("expiring") ? " · 7일 이내 만료" : ""),13,color);
        long expiry = expiry(member.optString("expires_at"));
        text(card,"남은 "+daysLeft(expiry)+"일 · "+date(expiry)+" 만료",13,INK);
        text(card,"최근 인증 "+recent(expiry(member.optString("last_auth_at"))),13,MUTED);
        card.setContentDescription(member.optString("alias")+" 이용 관리");
        card.setFocusable(true);
        card.setOnClickListener(view -> { if (!busy) manage(member,expiry); });
    }

    private void manage(JSONObject member,long currentExpiry) {
        long id = member.optLong("id");
        if (id <= 0) return;
        var content = column();
        content.setPadding(dp(18),dp(6),dp(18),dp(8));
        text(content,"등록 "+date(expiry(member.optString("registered_at")))
                +" · 최초 체험 "+dateOrNone(expiry(member.optString("first_trial_at"))),13,MUTED);
        text(content,"최근 인증 "+recent(expiry(member.optString("last_auth_at")))
                +"\n서버가 보낸 만료일 "+dateOrNone(expiry(member.optString("last_auth_expiry")))
                +"\n기기에서 저장한 만료일 "+dateOrNone(expiry(member.optString("last_ack_expiry")))
                +" · "+recent(expiry(member.optString("last_ack_at"))),13,MUTED);
        text(content,"현재 남은 "+daysLeft(currentExpiry)+"일 · 만료 "+date(currentExpiry),14,INK);
        var scroll = new ScrollView(this);
        scroll.addView(content);
        var popup = new AlertDialog.Builder(this).setTitle(member.optString("alias")).setView(scroll)
                .setNegativeButton("닫기",null).create();
        Runnable history = () -> { popup.dismiss(); history(id); };
        Runnable reissue = () -> { popup.dismiss(); confirmChange(member,"reissue","",System.currentTimeMillis()+5*DAY); };
        if (member.optString("state").equals("deleted")) {
            actionRow(content,"5일 체험 재발급",true,view -> reissue.run(),"변경 이력",false,view -> history.run());
            popup.show();
            return;
        }

        var days = field(content,"연장·차감 일수",InputType.TYPE_CLASS_NUMBER);
        days.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        days.setText("30");
        days.setSelectAllOnFocus(true);
        actionRow(content,"+5일",false,view -> days.setText("5"),"+30일",false,view -> days.setText("30"));
        actionRow(content,"+90일",false,view -> days.setText("90"),"+365일",false,view -> days.setText("365"));
        actionRow(content,"기간 연장",true,view -> periodDays(popup,member,days,true),
                "기간 차감",false,view -> periodDays(popup,member,days,false));
        boolean paused = member.optBoolean("paused");
        actionRow(content,"만료일 수정",false,view -> chooseExpiry(currentExpiry,value -> {
            popup.dismiss();
            confirmChange(member,"expiry",String.valueOf(value),value);
        }),paused ? "정지 해제" : "이용 정지",false,view -> {
            popup.dismiss();
            confirmChange(member,paused ? "resume" : "pause","",currentExpiry);
        });
        actionRow(content,"별명 변경",false,view -> { popup.dismiss(); edit(member,"alias"); },
                "기기 변경",false,view -> { popup.dismiss(); edit(member,"transfer"); });
        actionRow(content,"5일 체험 재발급",false,view -> reissue.run(),
                "사용자 삭제",false,view -> { popup.dismiss(); confirmChange(member,"delete","",currentExpiry); });
        button(content,"변경 이력",false,view -> history.run());

        // AlertDialog checks for text editors when it first installs the custom view.
        scroll.setFocusableInTouchMode(true);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        popup.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        popup.show();
    }

    private void periodDays(AlertDialog popup,JSONObject member,EditText field,boolean extend) {
        String value = field.getText().toString().strip();
        if (!value.matches("[1-9][0-9]{0,3}") || Integer.parseInt(value)>3650) {
            field.setError("1~3650일을 입력해 주세요.");
            return;
        }
        long expiry = expiry(member.optString("expires_at"));
        long delta = Integer.parseInt(value)*DAY;
        long after = extend ? Math.max(System.currentTimeMillis(),expiry)+delta : expiry-delta;
        popup.dismiss();
        confirmChange(member,extend ? "extend" : "deduct",value,after);
    }

    private void confirmChange(JSONObject member,String operation,String value,long after) {
        long before = expiry(member.optString("expires_at"));
        String details = "현재 남은 기간 "+daysLeft(before)+"일\n현재 만료일 "+date(before)
                +"\n변경 후 남은 기간 "+daysLeft(after)+"일\n변경 후 만료일 "+date(after);
        if (operation.equals("delete")) details = "일반 목록에서 숨기고 온라인 이용을 중지합니다. 삭제 기록에서 변경 이력을 확인할 수 있어요.";
        else if (operation.equals("reissue")) details += "\n기존 이용 기간을 새 5일 체험 기간으로 바꿉니다.";
        else if (operation.equals("pause")) details += "\n다음 서버 인증부터 이용이 정지됩니다.";
        new AlertDialog.Builder(this).setTitle(member.optString("alias")+" · "+action(operation))
                .setMessage(details).setNegativeButton("취소",null).setPositiveButton("확인",
                        (dialog,which) -> change(new Change(member.optLong("id"),operation,value,before))).show();
    }

    private void chooseExpiry(long initial,Consumer<Long> selection) {
        LocalDate today = LocalDate.now(SEOUL);
        LocalDate initialDay = initial > 0 ? Instant.ofEpochMilli(initial).atZone(SEOUL).toLocalDate() : today;
        new DatePickerDialog(this,(picker,year,month,day) ->
                selection.accept(LocalDate.of(year,month+1,day).plusDays(1).atStartOfDay(SEOUL).toInstant().toEpochMilli()-1),
                initialDay.getYear(),initialDay.getMonthValue()-1,initialDay.getDayOfMonth()).show();
    }

    private void provision() {
        var content = column();
        content.setPadding(dp(18),dp(6),dp(18),dp(8));
        var device = field(content,"기사 앱의 기기 등록번호",InputType.TYPE_CLASS_TEXT);
        device.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        var alias = field(content,"이름 또는 별명",InputType.TYPE_CLASS_TEXT);
        alias.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        long[] selected = {0};
        var dateButton = button(content,"만료일 선택",false,view -> chooseExpiry(selected[0],value -> {
            selected[0] = value;
            ((Button)view).setText("만료 "+date(value));
        }));
        var dialog = new AlertDialog.Builder(this).setTitle("전환용 온라인 이용권 등록")
                .setMessage("온라인 이용 기간을 지정하면 해당 기기에서 전환할 때 적용됩니다.")
                .setView(content).setNegativeButton("취소",null).setPositiveButton("계속",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String number = device.getText().toString().strip();
            String name = alias.getText().toString().strip();
            long expiry = selected[0];
            if (!number.matches("[A-Za-z0-9_-]{16}")) { device.setError("16자리 기기 등록번호를 확인해 주세요."); return; }
            if (name.isEmpty()) { alias.setError("이름 또는 별명을 입력해 주세요."); return; }
            if (expiry<=System.currentTimeMillis()) { dateButton.setError("오늘 이후의 만료 시각을 지정해 주세요."); return; }
            dialog.dismiss();
            new AlertDialog.Builder(this).setTitle(name+" · 온라인 이용권 등록")
                    .setMessage("기기 "+number+"\n만료 "+date(expiry)+"\n남은 "+daysLeft(expiry)+"일")
                    .setNegativeButton("취소",null).setPositiveButton("등록",(again,which) -> {
                        var session = client;
                        var key = new Change(0,"provision",number+"\\n"+name+"\\n"+expiry);
                        String request = pending.computeIfAbsent(key,ignored -> UUID.randomUUID().toString());
                        run(null,"온라인 이용권 등록 중",() -> session.send("provision",new JSONObject()
                                .put("device",number).put("alias",name).put("expires",expiry).put("request",request)),ignored -> {
                            pending.remove(key);
                            filter = "all";
                            searchQuery = "";
                            query.setText("");
                            load(null,0,"온라인 이용권을 등록했어요.");
                        });
                    }).show();
        });
    }

    private void selectFilter(View control,String nextFilter) {
        if (busy) return;
        filter = nextFilter;
        load(control,0,"");
    }

    private void stats(LinearLayout parent,JSONObject data,String[] keys,String[] labels,int[] colors) {
        var line = row();
        add(parent,line,4);
        for (int i=0;i<keys.length;i++) {
            String key = keys[i];
            boolean active = filter.equals(key);
            long count = data.optLong(key.equals("all") ? "total" : key);
            var item = button(null,labels[i]+"\n"+count+"명",false,view -> selectFilter(view,key));
            item.setTextColor(colors[i]);
            item.setTextSize(14);
            item.setTypeface(null,Typeface.BOLD);
            item.setContentDescription(labels[i]+" "+count+"명"+(active ? " · 선택됨" : ""));
            item.setSelected(active);
            item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22253043),shape(active ? 0xfffff1f2 : BACKGROUND,active),null));
            var params = new LinearLayout.LayoutParams(0,-2,1);
            params.setMargins(dp(2),0,dp(2),0);
            line.addView(item,params);
        }
    }

    private void actionRow(LinearLayout parent,String left,boolean leftPrimary,View.OnClickListener leftClick,
                           String right,boolean rightPrimary,View.OnClickListener rightClick) {
        var line = row();
        add(parent,line,4);
        var first = new LinearLayout.LayoutParams(0,-2,1);
        first.rightMargin = dp(4);
        line.addView(button(null,left,leftPrimary,leftClick),first);
        line.addView(button(null,right,rightPrimary,rightClick),new LinearLayout.LayoutParams(0,-2,1));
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
                .put("action",change.operation()).put("value",change.value()).put("request",request)
                .put("expected",change.expectedExpiry()>0 ? change.expectedExpiry() : JSONObject.NULL)),ignored -> {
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
                String operation = entry.optString("action");
                String delta = days>0 && (operation.equals("extend") || operation.equals("deduct"))
                        ? (operation.equals("deduct") ? " −" : " +")+days+"일" : "";
                text(content,action(operation)+delta+" · "
                        +date(expiry(entry.optString("recorded_at"))),14,INK);
                text(content,"만료일 "+date(expiry(entry.optString("expiry_before")))+" → "
                        +date(expiry(entry.optString("expiry_after"))),13,MUTED);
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
    private static String dateOrNone(long value) { return value > 0 ? date(value) : "기록 없음"; }
    private static long daysLeft(long value) { return Math.max(0,(value-System.currentTimeMillis()+DAY-1)/DAY); }
    private static String recent(long value) {
        if (value <= 0) return "기록 없음";
        var when = Instant.ofEpochMilli(value);
        long minutes = Math.max(0,(System.currentTimeMillis()-value)/60_000);
        String since = minutes == 0 ? "방금"
                : minutes<60 ? minutes+"분 전" : minutes<1440 ? minutes/60+"시간 전" : minutes/1440+"일 전";
        String stamp = when.atZone(SEOUL).toLocalDate().equals(LocalDate.now(SEOUL))
                ? "오늘 "+CLOCK.format(when) : date(value);
        return stamp+" ("+since+")";
    }
    private static String state(String state) {
        return switch (state) { case "active" -> "이용 중"; case "expired" -> "만료"; case "paused" -> "정지";
            case "deleted" -> "삭제됨"; default -> "확인 필요"; };
    }
    private static String action(String action) {
        return switch (action) {
            case "extend" -> "기간 연장";
            case "deduct" -> "기간 차감";
            case "expiry" -> "만료일 수정";
            case "delete" -> "사용자 삭제";
            case "reissue" -> "5일 체험 재발급";
            case "migrate" -> "오프라인 기간 승계";
            case "provision" -> "온라인 이용권 등록";
            case "pause" -> "이용 정지";
            case "resume" -> "이용 재개";
            case "alias" -> "별명 변경";
            case "transfer" -> "기기 변경";
            default -> "이용 상태 변경";
        };
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

}
