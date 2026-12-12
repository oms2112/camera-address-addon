package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BannerAddresses {
    private static final Pattern DONG = Pattern.compile("^([0-9]{1,8})동(?:\\s|$)");
    private record Key(String building, String unit, String business) {}

    private static Key key(Address address) {
        String business = address.businessName().replaceAll("\\s+", "");
        if (!address.displayAddress().isEmpty()) return new Key("", address.displayAddress().replaceAll("\\s+", ""), business);
        return new Key(address.building().replaceAll("\\s+", ""), address.unit().replaceAll("\\s+", ""), business);
    }

    static boolean hasMixedDongs(List<Address> addresses) {
        int firstDong = -1;
        for (Address address : addresses) {
            if (address.source() != Address.Source.ADDRESS) continue;
            Matcher match = DONG.matcher(address.unit());
            if (!match.find()) continue;
            int dong = Integer.parseInt(match.group(1));
            if (firstDong >= 0 && firstDong != dong) return true;
            firstDong = dong;
        }
        return false;
    }

    static int singleKnownDong(List<Address> addresses) {
        int dong = -1;
        for (Address address : addresses) {
            if (!address.registered()) return -1;
            Matcher match = DONG.matcher(address.unit());
            if (!match.find()) return -1;
            int next = Integer.parseInt(match.group(1));
            if (dong >= 0 && dong != next) return -1;
            dong = next;
        }
        return dong;
    }

    static int count(List<Address> addresses, Address target) {
        Key targetKey = key(target);
        return (int) addresses.stream().filter(address -> key(address).equals(targetKey)).count();
    }

    static List<Address> unique(List<Address> addresses) {
        Map<Key, Address> distinct = new LinkedHashMap<>();
        for (Address address : addresses) {
            distinct.merge(key(address), address, (first, next) ->
                    first.source() == Address.Source.RECIPIENT && next.source() == Address.Source.ADDRESS ? next : first);
        }
        return new ArrayList<>(distinct.values());
    }

    private BannerAddresses() {}
}
