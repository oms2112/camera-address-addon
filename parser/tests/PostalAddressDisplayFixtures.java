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
                new JoinedAddress(false, "가온동1010-1", "가온동 1010-1", "가온동 1010-1 203동", "203동"),
                new JoinedAddress(false, "가온동1010-120", "가온동 1010-120", "가온동 1010-120 3동", "3동")),
                joinedAddresses(joined.lookupAddress()));
        var splitLot = new Address("", joinedAddresses(joined.lookupAddress()).get(0).text(), Address.Source.FULL_ADDRESS);
        equal(new CameraLine("203동", "(가온동 1010-1번지)"), PARCEL.cameraLine(splitLot, road, parcel));
        equal(List.of("경기도 시흥시 가온동 1010-1 203동 1104호", "경기도 시흥시 가온동 1010-120 3동 1104호"),
                joinedAddresses("경기도 시흥시 가온동1010-1203동1104호").stream().map(JoinedAddress::text).toList());
        equal(List.of(), joinedAddresses("가온동 1010-1 203동"));
        equal(List.of(), joinedAddresses("가온동1010 203동"));
        equal(List.of(), joinedAddresses("가온동1010-1203"));

        String gluedRoad = "가온중앙로14번길87209동1502 호";
        var roadAddress = SelectedAddresses.read(List.of("주소 " + gluedRoad)).get(0);
        equal("209동 1502호", roadAddress.unit());
        equal(gluedRoad, roadAddress.lookupAddress());
        equal(List.of(
                new JoinedAddress(true, "가온중앙로14번길8", "가온중앙로14번길 8", "가온중앙로14번길 8 7209동 1502호", "7209동 1502호"),
                new JoinedAddress(true, "가온중앙로14번길87", "가온중앙로14번길 87", "가온중앙로14번길 87 209동 1502호", "209동 1502호"),
                new JoinedAddress(true, "가온중앙로14번길8720", "가온중앙로14번길 8720", "가온중앙로14번길 8720 9동 1502호", "9동 1502호")),
                joinedAddresses(gluedRoad));
        var splitRoad = new Address("", joinedAddresses(gluedRoad).get(1).text(), Address.Source.FULL_ADDRESS);
        equal(new CameraLine("209동 1502호", "(가온중앙로14번길 87)"), ROAD.cameraLine(splitRoad, road, parcel));
        equal(new CameraLine("209동 1502호", "(가온동 1010-1번지)"), PARCEL.cameraLine(splitRoad, road, parcel));
        equal(List.of("가온중앙로14번길 87 1203동", "가온중앙로14번길 871 203동", "가온중앙로14번길 87120 3동"),
                joinedAddresses("가온중앙로14번길871203동").stream().map(JoinedAddress::text).toList());
        var roadCandidates = joinedAddresses(gluedRoad);
        equal(roadCandidates.get(1), chooseJoined(List.of(roadCandidates.get(0), roadCandidates.get(1))));
        equal(roadCandidates.get(0), chooseJoined(List.of(roadCandidates.get(0))));
        equal(null, chooseJoined(List.of(roadCandidates.get(1), roadCandidates.get(2))));
        equal(null, chooseJoined(List.of()));
        equal(List.of(), joinedAddresses("가온중앙로14번길 87 209동 1502호"));
        equal(List.of(), joinedAddresses("가온중앙로14번길87"));
        equal("가온중앙로14번길87209동1502 호", readable(gluedRoad));
        equal("203동 1104호", readable("203동 1104호"));
        System.out.println("Postal address camera/scan modes, aliases, details and fallback passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
