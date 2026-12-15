package org.delivery.licenseadmin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Handles one administrator session on the administrator app's serial worker. */
final class AdminClient {
    private static final String FUNCTION = "/functions/v1/delivery-license/";
    private static final String AUTH = "/auth/v1/";
    private static final Set<String> ADMIN_ACTIONS = Set.of("overview","history","change","provision");
    private static final Set<String> INACTIVE_SESSIONS = Set.of(
            "refresh_token_not_found","refresh_token_already_used","session_not_found",
            "session_expired","user_banned","user_not_found","bad_jwt","validation_failed");

    interface Sessions {
        String load(String origin) throws IOException;
        void save(String origin,String refreshToken) throws IOException;
        void clear() throws IOException;
    }

    static final class LoginRequired extends IOException {
        LoginRequired() { super("관리자 세션이 만료됐거나 권한이 변경됐어요. 다시 로그인해 주세요."); }
    }

    static final class StorageFailure extends IOException {
        StorageFailure(String message,Throwable cause) { super(message,cause); }
    }

    static final class Failure extends IOException {
        private final int status;
        private final String code;
        Failure(int status,String code,String message) { super(message); this.status = status; this.code = code; }
        boolean authorizationDenied() { return status == 401 || status == 403; }
    }

    static String normalizeOrigin(String text) {
        try {
            URI uri = URI.create(text.strip());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || !host.toLowerCase(Locale.ROOT).matches("[a-z0-9-]+\\.supabase\\.co")
                    || uri.getPort() != -1 || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getRawUserInfo() != null || !uri.getRawPath().matches("/?")) return null;
            return "https://" + host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private final String origin;
    private final String publishableKey;
    private final Sessions sessions;
    private String access = "";
    private String refresh = "";

    AdminClient(String origin,Sessions sessions) {
        this.origin = normalizeOrigin(origin);
        if (this.origin == null) throw new IllegalArgumentException("Supabase 프로젝트 HTTPS 주소를 확인해 주세요.");
        publishableKey = this.origin.equals(BuildConfig.ADMIN_ORIGIN) ? BuildConfig.ADMIN_PUBLISHABLE_KEY : "";
        this.sessions = sessions;
    }

    boolean supportsSessionRestore() { return !publishableKey.isEmpty(); }

    JSONObject login(String email,String password) throws IOException,JSONException {
        var credentials = new JSONObject().put("email",email).put("password",password);
        if (!supportsSessionRestore()) {
            var response = (JSONObject)request(FUNCTION+"login",credentials,"","");
            access = response.optString("token");
            if (access.isEmpty()) throw new LoginRequired();
            return firstOverview();
        }

        try {
            authenticate("password",credentials);
        } catch (Failure failure) {
            if (failure.authorizationDenied() || Set.of("invalid_credentials","email_not_confirmed","user_banned").contains(failure.code)) {
                throw new Failure(failure.status,failure.code,"관리자 이메일과 비밀번호를 확인해 주세요.");
            }
            throw failure;
        }
        // Auth accounts alone do not confer administrator rights.
        JSONObject overview = firstOverview();
        sessions.save(origin,refresh);
        return overview;
    }

    JSONObject restore() throws IOException,JSONException {
        if (!supportsSessionRestore()) return null;
        refresh = sessions.load(origin);
        if (refresh.isEmpty()) return null;
        renew();
        return firstOverview();
    }

    Object send(String path,JSONObject input) throws IOException,JSONException {
        if (!ADMIN_ACTIONS.contains(path)) throw new IllegalArgumentException("Unknown license action");
        try {
            return request(FUNCTION+path,input,"",access);
        } catch (Failure failure) {
            if (!failure.authorizationDenied()) throw failure;
            if (refresh.isEmpty()) throw new LoginRequired();
        }
        renew();
        try {
            // Use the original body, including the idempotency key for account changes.
            return request(FUNCTION+path,input,"",access);
        } catch (Failure failure) {
            if (failure.authorizationDenied()) rejectSession();
            throw failure;
        }
    }

    void logout() throws IOException {
        if (supportsSessionRestore()) {
            sessions.clear();
            if (!access.isEmpty()) {
                try {
                    request(AUTH+"logout?scope=local",new JSONObject(),publishableKey,access);
                } catch (IOException | JSONException unavailable) {
                    // Local logout remains effective even if the device is offline.
                }
            }
        }
        access = "";
        refresh = "";
    }

    private JSONObject firstOverview() throws IOException,JSONException {
        try {
            return (JSONObject)request(FUNCTION+"overview",new JSONObject(),"",access);
        } catch (Failure failure) {
            if (failure.authorizationDenied()) rejectSession();
            throw failure;
        }
    }

    private void rejectSession() throws IOException {
        if (supportsSessionRestore()) sessions.clear();
        access = "";
        refresh = "";
        throw new LoginRequired();
    }

    private void renew() throws IOException,JSONException {
        try {
            authenticate("refresh_token",new JSONObject().put("refresh_token",refresh));
        } catch (Failure failure) {
            if (failure.authorizationDenied() || INACTIVE_SESSIONS.contains(failure.code)) rejectSession();
            throw failure;
        }
        sessions.save(origin,refresh);
    }

    private void authenticate(String grant,JSONObject payload) throws IOException,JSONException {
        var response = (JSONObject)request(AUTH+"token?grant_type="+grant,payload,publishableKey,"");
        String nextAccess = response.optString("access_token");
        String nextRefresh = response.optString("refresh_token");
        if (nextAccess.isEmpty() || nextRefresh.isEmpty()) throw new IOException("Incomplete authorization response");
        access = nextAccess;
        refresh = nextRefresh;
    }

    private Object request(String path,JSONObject input,String apiKey,String bearer) throws IOException,JSONException {
        var connection = (HttpURLConnection) new URL(origin+path).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(8_000);
            connection.setRequestProperty("Content-Type","application/json");
            if (!apiKey.isEmpty()) connection.setRequestProperty("apikey",apiKey);
            if (!bearer.isEmpty()) connection.setRequestProperty("Authorization","Bearer "+bearer);
            byte[] data = input.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(data.length);
            try (var out = connection.getOutputStream()) { out.write(data); }
            int status = connection.getResponseCode();
            if (status == 204) return new JSONObject();
            var stream = status == 200 ? connection.getInputStream() : connection.getErrorStream();
            var bytes = new ByteArrayOutputStream();
            if (stream != null) try (stream) {
                byte[] buffer = new byte[1024];
                for (int length; (length = stream.read(buffer)) >= 0;) {
                    if (bytes.size()+length > 96_000) throw new IOException("License response too long");
                    bytes.write(buffer,0,length);
                }
            }
            String text = new String(bytes.toByteArray(),StandardCharsets.UTF_8);
            if (status != 200) {
                String code = "";
                try { code = new JSONObject(text).optString("error_code"); } catch (JSONException ignored) {}
                if (status == 401 || status == 403) throw new Failure(status,code,"관리자 계정과 이용 권한을 확인해 주세요.");
                if (status == 409) throw new Failure(status,code,"저장하지 못했습니다. 등록된 기기와 현재 이용 상태를 확인해 주세요.");
                throw new Failure(status,code,"서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
            }
            Object result = new JSONTokener(text).nextValue();
            if (!(result instanceof JSONObject) && !(result instanceof org.json.JSONArray))
                throw new IOException("Unexpected license response");
            return result;
        } finally {
            connection.disconnect();
        }
    }
}
