package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SelectedAddresses {
    private static final Pattern WAYBILL = Pattern.compile("(?:운\\s*)?송\\s*장\\s*번\\s*호");
    private static final Pattern WAYBILL_NUMBER = Pattern.compile(
            "^\\s*[1-9]\\d{3}\\s*[-–]\\s*\\d{4}\\s*[-–]\\s*\\d{4}(?:\\s|$)");
    private static final Pattern ADDRESS = Pattern.compile(
            "(?:^|[\\s:：])주\\s*소\\s*[:：]?\\s*(?=[가-힣A-Za-z0-9]|$)");

    private static final Pattern RECIPIENT = Pattern.compile(
            "(?:^|\\s)(?:수\\s*하\\s*인|수\\s*취\\s*인|받는\\s*분)\\s*(?:명|이름)?\\s*[:：]?\\s*");
    private static final Pattern FIELD_END = Pattern.compile(
            "\\s+(?:전\\s*화(?:\\s*번\\s*호)?|연락처|주\\s*소|배송\\s*메모)\\s*[:：]?|\\s+0\\d{1,3}[- ]?\\d{3,4}[- ]?\\d{4}");

    private static final Pattern PERSON_OR_MEMO = Pattern.compile(
            "(?:수\\s*하\\s*인|수\\s*취\\s*인|받는\\s*분|전\\s*화(?:\\s*번\\s*호)?|연락처|(?:운송장|송장)\\s*번호|배송\\s*메모)\\s*[:：]?"
                    + "|(?<![0-9])0[0-9]{1,3}[ -]?[0-9]{3,4}[ -]?[0-9]{4}(?![0-9])");
    private static final Pattern POSTAL_NUMBER = Pattern.compile(
            "(?:^|\\s)[가-힣][가-힣A-Za-z0-9]{0,49}(?:대로|번길|로|길|동|리|가)\\s*[0-9]{1,6}(?:\\s*[-–]\\s*[0-9]{1,6})?(?![0-9])");

    private static final Pattern FLOOR_FRAGMENT = Pattern.compile(
            "^" + OcrAddress.FLOOR + "(?:\\s*[0-9]{1,6}(?:\\s*호.*)?)?$");
    private static final Pattern WAITING_FOR_ROOM = Pattern.compile(
            ".*\\d{1,12}\\s*동\\s*(?:" + OcrAddress.FLOOR + "\\s*)?$");
    private static final Pattern WAITING_FOR_ROOM_SUFFIX = Pattern.compile(
            ".*\\d{1,12}\\s*동\\s*[,/·-]?\\s*(?:" + OcrAddress.FLOOR + "\\s*)?\\d{1,6}\\s*$");
    private static final Pattern ROOM_NUMBER = Pattern.compile("^\\d{1,6}$");
    private static final Pattern ADDRESS_AND_ROOM_NUMBER = Pattern.compile("(.+?)[ \t]+[0-9]{1,6}$");
    private static final Pattern ROOM_SUFFIX = Pattern.compile("^호(?:\\s|[（(]|$).*");

    static List<Address> read(List<String> fields) {
        return read(fields, AddressAliases.EMPTY);
    }

    static List<Address> read(List<String> fields, AddressAliases aliases) {
        List<String> lines = new ArrayList<>();
        boolean hasWaybill = false;
        for (String field : fields) {
            for (String line : field.split("\\R")) {
                lines.add(line);
                hasWaybill |= WAYBILL.matcher(line).find() || WAYBILL_NUMBER.matcher(line).find();
            }
        }
        return hasWaybill ? readCards(lines, aliases) : readExplicitAddresses(lines, aliases);
    }

    private static List<Address> readExplicitAddresses(List<String> lines, AddressAliases aliases) {
        List<String> cards = new ArrayList<>();
        for (String line : lines) {
            Matcher label = ADDRESS.matcher(line);
            if (label.find()) {
                cards.add("송장번호");
                cards.add(line.substring(label.start()).trim());
            } else if (!cards.isEmpty() && !RECIPIENT.matcher(line).find()) {
                cards.add(line);
            }
        }
        List<Address> addresses = readCards(cards, aliases);
        for (Address address : addresses) {
            if (address.source() != Address.Source.ADDRESS && address.source() != Address.Source.FULL_ADDRESS) {
                return Collections.emptyList();
            }
        }
        return addresses;
    }

    private static List<Address> readCards(List<String> lines, AddressAliases aliases) {
        boolean shipment = false;
        StringBuilder addressField = null;
        boolean awaitingNumber = false;
        boolean explicitAddress = false;
        String recipientBusiness = null;
        boolean recipientSeen = false;
        boolean awaitingRecipient = false;
        List<Address> addresses = new ArrayList<>();
        for (String line : lines) {
            Matcher waybill = WAYBILL.matcher(line);
            boolean labelledWaybill = waybill.find();
            boolean numberOnly = WAYBILL_NUMBER.matcher(line).find();
            if (numberOnly && awaitingNumber) {
                awaitingNumber = false;
                continue;
            }
            if (labelledWaybill || numberOnly) {
                if (labelledWaybill && waybill.find() || (shipment && !appendAddress(addresses, addressField, explicitAddress, recipientBusiness, recipientSeen, aliases))) {
                    return Collections.emptyList();
                }
                shipment = true;
                addressField = null;
                explicitAddress = false;
                recipientBusiness = null;
                recipientSeen = false;
                awaitingRecipient = false;
                awaitingNumber = labelledWaybill && !line.matches(".*\\d.*");
            }
            if (!shipment) continue;
            Matcher recipient = RECIPIENT.matcher(line);
            Matcher address = ADDRESS.matcher(line);
            if (recipient.find()) {
                String value = line.substring(recipient.end()).trim();
                recipientBusiness = BusinessName.fromRecipient(fieldValue(value));
                recipientSeen = true;
                awaitingRecipient = value.isEmpty();
            } else if (awaitingRecipient) {
                if (!address.find() && !OcrAddress.startsAddress(line)) {
                    recipientBusiness = BusinessName.fromRecipient(fieldValue(line));
                }
                address.reset();
                awaitingRecipient = false;
            }
            if (address.find()) {
                int start = address.end();
                if ((addressField != null && addressField.length() != 0) || address.find()) {
                    return Collections.emptyList();
                }
                addressField = new StringBuilder(fieldValue(line.substring(start)));
                explicitAddress = true;
                awaitingNumber = false;
            } else if ((addressField == null || addressField.length() == 0) && (OcrAddress.startsAddress(line) || isNamedUnit(line) || (addressField != null && (OcrAddress.hasBuildingName(line) || BusinessName.fromAddress(line) != null)))) {
                addressField = new StringBuilder(line.trim());
                awaitingNumber = false;
            } else if (addressField != null) {
                String fragment = line.trim();
                if (OcrAddress.startsUnit(fragment)
                        || (FLOOR_FRAGMENT.matcher(fragment).matches() && WAITING_FOR_ROOM.matcher(addressField).matches())
                        || (ROOM_NUMBER.matcher(fragment).matches() && (WAITING_FOR_ROOM.matcher(addressField).matches()
                                || (OcrAddress.startsAddress(addressField.toString()) && OcrAddress.parse(addressField.toString()) == null)))
                        || (ROOM_SUFFIX.matcher(fragment).matches() && canCompleteRoom(addressField))
                        || ((isNamedUnit(fragment) || OcrAddress.hasBuildingName(fragment))
                                && OcrAddress.startsAddress(addressField.toString())
                                && OcrAddress.parse(addressField.toString()) == null)) {
                    addressField.append(' ').append(fragment);
                } else if (OcrAddress.hasOpenParenthesis(addressField) && isParentheticalContinuation(fragment)) {
                    addressField.append(fragment);
                } else if ((fragment.startsWith("(") || fragment.startsWith("（")) && OcrAddress.parse(addressField.toString()) != null) {
                    addressField.append(' ').append(fragment);
                }
            }
        }
        return shipment && appendAddress(addresses, addressField, explicitAddress, recipientBusiness, recipientSeen, aliases) ? addresses : Collections.emptyList();
    }

    private static boolean isNamedUnit(String fragment) {
        Address address = OcrAddress.parse(fragment);
        return address != null && !address.building().isEmpty();
    }

    private static boolean canCompleteRoom(StringBuilder field) {
        if (WAITING_FOR_ROOM_SUFFIX.matcher(field).matches()) return true;
        Matcher parts = ADDRESS_AND_ROOM_NUMBER.matcher(field);
        return parts.matches() && OcrAddress.startsAddress(parts.group(1));
    }

    private static boolean isParentheticalContinuation(String text) {
        return !text.isEmpty() && text.length() <= 100
                && (text.indexOf(')') >= 0 || text.indexOf('）') >= 0)
                && !text.matches(".*(?:전화\\s*번호|연락처).*");
    }

    private static String fieldValue(String value) {
        Matcher end = FIELD_END.matcher(value);
        return (end.find() ? value.substring(0, end.start()) : value).trim();
    }

    private static String fullAddress(String raw, boolean explicit) {
        String value = raw.replace('\u00a0', ' ').replace('\u200b', ' ').replaceAll("\\s+", " ").trim();
        Matcher privatePart = PERSON_OR_MEMO.matcher(value);
        if (privatePart.find()) value = value.substring(0, privatePart.start()).trim();
        if (value.isEmpty()) return null;
        if (explicit) return value;
        Matcher postal = POSTAL_NUMBER.matcher(value);
        if (!postal.find()) return null;
        String prefix = value.substring(0, postal.start()).trim();
        if (!prefix.isEmpty() && !prefix.matches("(?:[가-힣]+[시도구군읍면동리]\\s*)+")) {
            return value.substring(postal.start()).trim();
        }
        return value;
    }

    private static boolean appendAddress(List<Address> output, StringBuilder field, boolean explicit,
                                         String recipientBusiness, boolean recipientSeen, AddressAliases aliases) {
        String raw = field == null ? "" : field.toString();
        String business = BusinessName.fromAddress(raw);
        String full = fullAddress(raw, explicit);
        Address registered = aliases.parseRegistered(full == null ? raw : full);
        if (registered != null) {
            output.add(registered.withBusiness(business).withLookupAddress(full));
            return true;
        }
        Address address = OcrAddress.parse(raw);
        if (business != null && address == null) address = OcrAddress.parse(BusinessName.stripTrailingName(raw, business));
        if (address == null) {
            Address joined = aliases.parseJoinedUnit(full == null ? raw : full);
            if (joined != null) {
                output.add(joined.withBusiness(business).withLookupAddress(full));
                return true;
            }
        }
        if (address != null) {
            String alias = aliases.nameFor(full == null ? raw : full);
            if (alias != null) {
                output.add(Address.registered(alias, address.unit()).withBusiness(business).withLookupAddress(full));
            } else {
                output.add(new Address(address.building(), address.unit(), Address.Source.ADDRESS,
                        full == null ? "" : full).withBusiness(business));
            }
        } else if (business != null) {
            output.add(new Address("", "", Address.Source.ADDRESS, full == null ? "" : full).withBusiness(business));
        } else if (full != null) {
            output.add(new Address("", full, Address.Source.FULL_ADDRESS));
        } else if (recipientBusiness != null) {
            output.add(new Address("", "", Address.Source.RECIPIENT).withBusiness(recipientBusiness));
        } else if (recipientSeen || OcrAddress.startsAddress(raw)) {
            output.add(new Address("", "배송지 확인 필요", Address.Source.CHECK));
        } else {
            return false;
        }
        return true;
    }
}
