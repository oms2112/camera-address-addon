package org.delivery.overlaytest;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

final class OfflineAddressDb {
    static final String REGION = "offlineScanAddressRegion";
    static final String[] NAMES = {"서울", "경기", "인천", "강원", "충북", "충남", "대전", "세종",
            "전북", "전남·광주", "경북", "경남", "대구", "부산", "울산", "제주"};
    private static final String[] IDS = {"seoul", "gyunggi", "incheon", "gangwon", "chungbuk",
            "chungnam", "daejeon", "sejong", "jeonbuk", "jeonnamgwangju", "gyeongbuk",
            "gyeongnam", "daegu", "busan", "ulsan", "jeju"};
    private static final String VERSION = "202611";
    private static final long MAX_DB_BYTES = 400_000_000;
    private static final Pattern AREA = Pattern.compile("(?:[가-힣]+[시도군구읍면]\\s+)+$");

    record AddressPair(String road, String parcel) {}

    static boolean ready(Context context, int region) {
        return region >= 0 && region < IDS.length && file(context, region).isFile();
    }

    private static File file(Context context, int region) {
        return new File(context.getNoBackupFilesDir(), "address-" + VERSION + "-" + IDS[region] + ".sqlite");
    }

    static void download(Context context, int region) throws IOException {
        if (ready(context, region)) return;
        File target = file(context, region);
        File staging = File.createTempFile("address-", ".tmp", target.getParentFile());
        HttpURLConnection connection = null;
        try {
            String base = "https://github.com/oms2112/camera-address-addon/releases/download/address-db-"
                    + VERSION + "/";
            connection = (HttpURLConnection) new URL(base + IDS[region] + ".sqlite.gz").openConnection();
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(20_000);
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            try (var input = new GZIPInputStream(connection.getInputStream());
                 var output = new FileOutputStream(staging)) {
                byte[] buffer = new byte[65536];
                long total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_DB_BYTES) throw new IOException("Database exceeds size limit");
                    output.write(buffer, 0, count);
                }
            }
            try (var database = SQLiteDatabase.openDatabase(staging.toString(), null, SQLiteDatabase.OPEN_READONLY);
                 var check = database.rawQuery("SELECT road, parcel FROM address LIMIT 1", null)) {
                if (database.getVersion() != 1 || !check.moveToFirst()) throw new IOException("Invalid address database");
            }
            if (!staging.renameTo(target)) throw new IOException("Could not save address database");
        } finally {
            if (connection != null) connection.disconnect();
            staging.delete();
        }
    }

    static AddressPair lookup(Context context, int region, String raw) {
        if (!ready(context, region)) return null;
        try (var db = SQLiteDatabase.openDatabase(file(context, region).toString(), null,
                SQLiteDatabase.OPEN_READONLY)) {
            var token = PostalAddressDisplay.BUILDING.matcher(raw);
            AddressPair resolved = null;
            while (token.find()) {
                String key = compact(token.group());
                var area = AREA.matcher(raw.substring(0, token.start()));
                String qualifier = area.find() ? compact(area.group()) : "";
                boolean road = switch (token.group(2)) {
                    case "대로", "번길", "로", "길" -> true;
                    default -> false;
                };
                String query = road
                        ? "SELECT DISTINCT road, parcel FROM address WHERE road_key=? AND primary_parcel=1 LIMIT 201"
                        : "SELECT DISTINCT road, parcel FROM address WHERE parcel_key=? LIMIT 201";
                try (var rows = db.rawQuery(query, new String[]{key})) {
                    if (rows.getCount() > 200) continue;
                    AddressPair match = null;
                    while (rows.moveToNext()) {
                        String roadAddress = rows.getString(0);
                        String parcelAddress = rows.getString(1);
                        if (!qualifier.isEmpty() && !compact(road ? roadAddress : parcelAddress).contains(qualifier)) continue;
                        AddressPair next = new AddressPair(roadAddress, parcelAddress);
                        if (match != null && !match.equals(next)) {
                            match = null;
                            break;
                        }
                        match = next;
                    }
                    if (match == null) continue;
                    if (resolved != null && !resolved.equals(match)) return null;
                    resolved = match;
                }
            }
            return resolved;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * Picks the one reading of a lot or building number glued to the 동 number whose address exists in
     * the address DB, or null when none does or the choice stays open.
     */
    static PostalAddressDisplay.JoinedAddress joinedAddress(Context context, int region, String raw) {
        var candidates = PostalAddressDisplay.joinedAddresses(raw);
        if (candidates.isEmpty() || !ready(context, region)) return null;
        try (var db = SQLiteDatabase.openDatabase(file(context, region).toString(), null,
                SQLiteDatabase.OPEN_READONLY)) {
            List<PostalAddressDisplay.JoinedAddress> found = new ArrayList<>();
            for (var candidate : candidates) {
                String query = candidate.road() ? "SELECT 1 FROM address WHERE road_key=? LIMIT 1"
                        : "SELECT 1 FROM address WHERE parcel_key=? LIMIT 1";
                try (var rows = db.rawQuery(query, new String[]{candidate.key()})) {
                    if (rows.moveToFirst()) found.add(candidate);
                }
            }
            return PostalAddressDisplay.chooseJoined(found);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "");
    }

    private OfflineAddressDb() {}
}
