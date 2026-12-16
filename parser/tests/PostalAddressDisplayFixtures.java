package org.delivery.overlaytest;

import java.util.List;
import java.util.Objects;

import static org.delivery.overlaytest.PostalAddressDisplay.*;

public final class PostalAddressDisplayFixtures {
    public static void main(String[] args) {
        String road = "경기도 시흥시 가온중앙로14번길 87";
        String parcel = "경기도 시흥시 가온동 1010-1";
        equal("도로명  가온중앙로14번길 87\n지번  가온동 1010-1", BOTH.scanText(road, parcel));
        equal("지번  가온동 1010-1", PARCEL.scanText(road, parcel));
        equal("도로명  가온중앙로14번길 87", ROAD.scanText(road, parcel));
        equal(ORIGINAL, read("", ORIGINAL));
        equal(BOTH, read("", BOTH));

        String raw = road + " 204동 501호 (가온아파트)(가온중앙로14번길 87)";
        var aliases = new AddressAliases(List.of(new AddressAliases.Entry("가온아파트", parcel, road)));
        var registered = SelectedAddresses.read(List.of("주소 " + raw), aliases).get(0);
        equal("가온아파트", registered.building());
        equal(raw, registered.lookupAddress());
        equal(new CameraLine(registered.bannerUnit(), "(가온동 1010-1번지)"), PARCEL.cameraLine(registered, road, parcel));
        equal(null, ORIGINAL.cameraLine(registered, road, parcel));

        var unregistered = SelectedAddresses.read(List.of("주소 " + raw)).get(0);
        equal(new CameraLine("204동 501호 (가온아파트)", "(가온동 1010-1번지)"), PARCEL.cameraLine(unregistered, road, parcel));
        equal(new CameraLine("204동 501호 (가온아파트)", "(가온중앙로14번길 87)"), ROAD.cameraLine(unregistered, road, parcel));
        var unknown = SelectedAddresses.read(List.of("주소 경기도 시흥시 새봄로 999 501호")).get(0);
        equal(null, PARCEL.cameraLine(unknown, road, parcel));
        equal("경기도 시흥시 새봄로 999 501호", unknown.bannerUnit());
        var lot = SelectedAddresses.read(List.of("주소 " + parcel + "번지 별관 2층")).get(0);
        equal(new CameraLine("별관 2층", "(가온중앙로14번길 87)"), ROAD.cameraLine(lot, road, parcel));
        System.out.println("Postal address camera/scan modes, aliases, details and fallback passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
