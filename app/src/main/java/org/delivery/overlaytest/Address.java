package org.delivery.overlaytest;

record Address(String building, String unit, Source source, String displayAddress, boolean registered,
               String businessName, String lookupAddress) {
    enum Source { ADDRESS, FULL_ADDRESS, RECIPIENT, CHECK }
    Address(String building, String unit, Source source, String displayAddress, boolean registered,
            String businessName) {
        this(building, unit, source, displayAddress, registered, businessName,
                source == Source.FULL_ADDRESS && displayAddress.isEmpty() ? unit : displayAddress);
    }

    Address(String building, String unit, Source source, String displayAddress) {
        this(building, unit, source, displayAddress, false, "");
    }

    static Address registered(String building, String unit) {
        return new Address(building, unit, Source.ADDRESS, "", true, "");
    }

    Address withBusiness(String name) {
        return name == null ? this : new Address(building, unit, source, displayAddress, registered, name, lookupAddress);
    }

    Address withLookupAddress(String raw) {
        return raw == null ? this : new Address(building, unit, source, displayAddress, registered, businessName, raw);
    }

    Address withDetail(String detail) {
        return new Address(building, detail, source, detail, registered, businessName, lookupAddress);
    }

    String bannerUnit() {
        if (businessName.isEmpty()) return displayAddress.isEmpty() ? unit : displayAddress;
        String businessLabel = "(" + businessName + ")";
        if (displayAddress.isEmpty()) return unit + businessLabel;
        if (displayAddress.contains(businessLabel) || displayAddress.contains("[" + businessName + "]")) {
            return displayAddress.replace("[" + businessName + "]", businessLabel);
        }
        String address = BusinessName.stripTrailingName(displayAddress, businessName);
        if (address.equals(displayAddress) && address.contains(businessName)) return address;
        return address.isEmpty() ? businessLabel : address + " " + businessLabel;
    }

    Address(String building, String unit, Source source) {
        this(building, unit, source, "");
    }

    Address(String building, String unit) {
        this(building, unit, Source.ADDRESS);
    }

    boolean needsCheck() {
        return source == Source.CHECK;
    }
}
