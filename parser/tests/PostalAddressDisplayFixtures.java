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
        var joined = SelectedAddresses.read(List.of("주소 가온동1010-1203동")).get(0);
        equal(Address.Source.FULL_ADDRESS, joined.source());
        equal("가온동 1010-1203동", readable(joined.bannerUnit()));
        equal(List.of(
                new JoinedParcel("가온동1010-1", "가온동 1010-1", "가온동 1010-1 203동", "203동"),
                new JoinedParcel("가온동1010-120", "가온동 1010-120", "가온동 1010-120 3동", "3동")),
                joinedParcels(joined.lookupAddress()));
        var splitLot = new Address("", joinedParcels(joined.lookupAddress()).get(0).text(), Address.Source.FULL_ADDRESS);
        equal(new CameraLine("203동", "(가온동 1010-1번지)"), PARCEL.cameraLine(splitLot, road, parcel));
        equal(List.of("경기도 시흥시 가온동 1010-1 203동 1104호", "경기도 시흥시 가온동 1010-120 3동 1104호"),
                joinedParcels("경기도 시흥시 가온동1010-1203동1104호").stream().map(JoinedParcel::text).toList());
        equal(List.of(), joinedParcels("가온동 1010-1 203동"));
        equal(List.of(), joinedParcels("가온동1010 203동"));
        equal(List.of(), joinedParcels("가온동1010-1203"));
        equal("203동 1104호", readable("203동 1104호"));
        System.out.println("Postal address camera/scan modes, aliases, details and fallback passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
