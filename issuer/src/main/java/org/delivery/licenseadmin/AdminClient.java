package org.delivery.licenseadmin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Accepts a Supabase project origin and sends the operator token only to that origin. */
final class AdminClient {
    private static final String FUNCTION = "/functions/v1/delivery-license/";
    static final class Failure extends IOException {
        final int status;
        Failure(int status,String message) { super(message); this.status = status; }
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
    private final String token;

    AdminClient(String origin,String token) {
        this.origin = normalizeOrigin(origin);
        if (this.origin == null) throw new IllegalArgumentException("Supabase 프로젝트 HTTPS 주소를 확인해 주세요.");
        this.token = token;
    }

    String login(String email,String password) throws IOException,JSONException {
        var result = (JSONObject)send("login",new JSONObject().put("email",email).put("password",password));
        String accessToken = result.optString("token");
        if (accessToken.isEmpty()) throw new Failure(403,"관리자 로그인에 실패했습니다.");
        return accessToken;
    }

    Object send(String path,JSONObject input) throws IOException,JSONException {
        if (!java.util.Set.of("login","overview","history","change").contains(path))
            throw new IllegalArgumentException("Unknown license action");
        var connection = (HttpURLConnection) new URL(origin+FUNCTION+path).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(8_000);
            connection.setRequestProperty("Content-Type","application/json");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization","Bearer "+token);
            byte[] data = input.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(data.length);
            try (var out = connection.getOutputStream()) { out.write(data); }
            int status = connection.getResponseCode();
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
                if (status == 401 || status == 403) throw new Failure(status,"관리자 계정과 이용 권한을 확인해 주세요.");
                if (status == 409) throw new Failure(status,"저장하지 못했습니다. 등록된 기기와 현재 이용 상태를 확인해 주세요.");
                throw new Failure(status,"Supabase 주소와 발급 서버 상태를 확인해 주세요.");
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
