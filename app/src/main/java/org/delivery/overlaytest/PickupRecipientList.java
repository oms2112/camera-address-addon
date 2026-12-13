package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Conservative recovery for role-free contacts and each recipient's explicitly listed cargo. */
final class PickupRecipientList {
    record Parsed(List<PickupBatchItem> items, boolean needsReview) {}
    private static final Pattern POSTAL = Pattern.compile("[（(]\\h*[0-9０-９]{5}\\h*[）)]");
    private static final Pattern POSTAL_COLUMN = Pattern.compile("(?<=\\t)\\h*([0-9]{5})\\h*(?=\\t)");
    private static final Pattern TABLE_HEADER = Pattern.compile(
            "^(?:(?:수하인명?|수령인명?|수취인명?|받는\\s*사람|이름|성명|우편번호|기본주소|주소|상세주소|전화번호|연락처)\\s*){2,}$");
    private static final Pattern TOKEN = Pattern.compile("(?<![\\p{L}\\p{N}])[가-힣]{2,12}(?=\\s)");
    private static final Pattern NAME_LABEL = Pattern.compile("^(?:이름|성명)\\h*[:：=]\\h*");
    private static final Pattern ADDRESS_LABEL = Pattern.compile("^(?:기본\\h*)?주소\\h*[:：=]\\h*");
    private static final Pattern PHONE_LABEL = Pattern.compile("^(?:전화번호[12]?|연락처[12]?|휴대폰)\\h*[:：=]\\h*");
    private static final Pattern DETAIL_LABEL = Pattern.compile("^(?:상세\\h*주소|나머지\\h*주소)\\h*[:：=]\\h*");
    private static final Pattern BULLET = Pattern.compile("^[■●•*·]\\h*");
    private static final Pattern CARGO_LABEL = Pattern.compile(
            "^(?:(?:상품명|품목|" + PickupText.VALUE_LABEL + "|" + PickupText.FEE_LABEL
                    + "|박스\\h*수량|운임\\h*구분|결제\\h*방식|배송\\h*요청사항)(?=\\h|[:：=])"
                    + "|(?:선불|현불|착불)\\h+(?:[:：=]\\h*)?[0-9일이삼사오육칠팔구십백천])");
    private static final Pattern DETAIL = Pattern.compile(
            "(?i).*(?:[0-9]\\h*[동호층]|지하|아파트|원룸|빌라|오피스텔|상가|빌딩|건물|\\().*");
    private static final Pattern STREET_NUMBER = Pattern.compile("(대로|번길|로|길|읍|면|리|동|가)(?=[0-9]|산[0-9])");

    private record Line(String name, String phone, String base, String detail, String remainder,
                        boolean postal, boolean addressReview, boolean review, boolean gap, String cargo) {
        boolean address() { return !base.isEmpty(); }
        boolean contact() { return !name.isEmpty() || !phone.isEmpty() || address(); }
    }

    private static final class Contact {
        final LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        final java.util.Set<String> uncertain = new java.util.LinkedHashSet<>();
        final List<String> cargo = new ArrayList<>();
        boolean postal;

        boolean has(String key) { return fields.containsKey("r" + key); }
        boolean anchored() { return has("기본주소") || has("전화번호1") || postal; }
        boolean credible() {
            return (has("이름") && anchored()) || (has("기본주소") && has("전화번호1"));
        }
        void add(String key, String value) {
            if (!value.isEmpty()) fields.put("r" + key, value);
        }
        void detail(String value) {
            if (!value.isEmpty()) add("상세주소", (fields.getOrDefault("r상세주소", "") + " " + value).trim());
        }
        void apply(Line line) {
            add("이름", line.name());
            add("전화번호1", line.phone());
            add("기본주소", line.base());
            detail(line.detail());
            postal |= line.postal();
            if (line.addressReview()) uncertain.add("r기본주소");
            if (line.review()) uncertain.add("r상세주소");
        }
    }

    static Parsed parse(String block, PickupRules rules) {
        var lines = new ArrayList<Line>();
        for (String raw : block.split("\\R", -1)) {
            if (raw.length() > 8_000 || lines.size() >= 2_000) return new Parsed(List.of(), true);
            lines.add(read(raw, rules));
        }
        var groups = new ArrayList<Contact>();
        var current = new Contact();
        boolean review = false;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (line.gap()) continue; // Blank lines aid readability, but do not split multi-line contacts.
            if (!line.cargo().isEmpty()) {
                // A cargo label stays with the current recipient; do not assume a shared value.
                if (current.fields.isEmpty()) review = true;
                else current.cargo.add(line.cargo());
                continue;
            }
            if (!line.contact() && !line.postal()) {
                if (!line.detail().isEmpty() && current.has("기본주소")) current.detail(line.detail());
                else if (!line.remainder().isEmpty()) {
                    review = true;
                    if (current.has("기본주소")) {
                        current.detail(line.remainder());
                        current.uncertain.add("r상세주소");
                    }
                }
                continue;
            }
            boolean nextContactField = false;
            for (int j = i + 1; j < lines.size(); j++) {
                Line next = lines.get(j);
                if (next.gap()) continue;
                nextContactField = next.name().isEmpty() && (next.address() || !next.phone().isEmpty() || next.postal());
                break;
            }
            boolean bareName = !line.name().isEmpty() && !line.address() && line.phone().isEmpty() && !line.postal();
            if (bareName && current.has("이름") && current.has("기본주소") && !nextContactField) {
                // A loose word after an address may be a building or business, not another person.
                current.detail(line.name());
                current.uncertain.add("r상세주소");
                review = true;
                continue;
            }
            boolean newContact = (!line.name().isEmpty() && (current.has("이름") || current.anchored()))
                    || (line.address() && current.has("기본주소"))
                    || (!line.phone().isEmpty() && current.has("전화번호1"));
            if (newContact && !current.fields.isEmpty()) {
                groups.add(current);
                current = new Contact();
            }
            current.apply(line);
        }
        if (!current.fields.isEmpty()) groups.add(current);
        if (groups.stream().noneMatch(Contact::credible)) return new Parsed(List.of(), true);
        var items = new ArrayList<PickupBatchItem>();
        for (var group : groups) {
            boolean incomplete = !group.has("이름") || !group.has("전화번호1") || !group.has("기본주소");
            if (!group.anchored() && !group.has("이름")) { review = true; continue; }
            review |= incomplete || !group.uncertain.isEmpty();
            if (!group.cargo.isEmpty()) {
                var recognized = PickupText.parse("화물정보\n" + String.join("\n", group.cargo), rules);
                for (String key : PickupBatch.CARGO) {
                    if (recognized.fields().containsKey(key)) group.fields.put(key, recognized.fields().get(key));
                    if (recognized.uncertain().contains(key)) { group.uncertain.add(key); review = true; }
                }
            }
            items.add(PickupBatchItem.recipient(group.fields, group.uncertain));
        }
        return new Parsed(List.copyOf(items), review);
    }

    private static Line read(String raw, PickupRules rules) {
        String text = POSTAL_COLUMN.matcher(raw).replaceAll("($1)").strip();
        if (text.isEmpty() || isTableHeader(text))
            return new Line("", "", "", "", "", false, false, false, true, "");
        if (DETAIL_LABEL.matcher(text).find())
            return new Line("", "", "", DETAIL_LABEL.matcher(text).replaceFirst(""), "", false, false, false, false, "");
        String cargo = BULLET.matcher(text).replaceFirst("");
        if (CARGO_LABEL.matcher(cargo).find())
            return new Line("", "", "", "", "", false, false, false, false, cargo);
        if (text.matches("^(?:[■●•*]\\h*)?화물\\h*정보\\h*[:：]?$"))
            return new Line("", "", "", "", "", false, false, false, true, "");
        boolean named = NAME_LABEL.matcher(text).find();
        text = NAME_LABEL.matcher(text).replaceFirst("");
        text = ADDRESS_LABEL.matcher(text).replaceFirst("");
        text = PHONE_LABEL.matcher(text).replaceFirst("");
        String phone = "";
        var phones = rules.pattern("PHONE").matcher(text);
        int start = -1, end = -1;
        boolean phoneConflict = false;
        while (phones.find()) {
            String digits = PickupText.normalizedPhone(phones.group().replaceAll("\\h", " "));
            if (digits.isEmpty() || (phones.end() < text.length() && "동층호".indexOf(text.charAt(phones.end())) >= 0)) continue;
            if (start >= 0) { phoneConflict = true; break; }
            phone = digits; start = phones.start(); end = phones.end();
        }
        if (start >= 0) text = (text.substring(0, start) + " " + text.substring(end))
                .replaceAll("[（(]\\h*[）)]", "").trim();
        int addressAt = addressStart(text, rules);
        // A zip after a plausible name identifies the end of the name column, not an address token.
        var postalPrefix = POSTAL.matcher(text);
        if (postalPrefix.find() && (addressAt < 0 || postalPrefix.start() <= addressAt)
                && name(text.substring(0, postalPrefix.start()).strip(), rules, true, named)) {
            int afterPostal = addressStart(text.substring(postalPrefix.end()), rules);
            if (afterPostal >= 0) addressAt = postalPrefix.end() + afterPostal;
        }
        String head = addressAt < 0 ? text : text.substring(0, addressAt);
        var zip = POSTAL.matcher(head);
        boolean postal = zip.find();
        if (postal) head = zip.replaceAll(" ");
        head = head.strip();
        boolean possibleName = name(head, rules, postal, named);
        String name = possibleName && (addressAt < 0 || addressAt > 0) ? head : "";
        String base = "", detail = "";
        boolean addressReview = false;
        if (addressAt >= 0) {
            String rawAddress = PickupAddress.plain(clean(text.substring(addressAt)));
            var matched = rules.pattern("ADDRESS").matcher(rawAddress);
            if (matched.matches()) {
                base = rules.normalizeAddress(STREET_NUMBER.matcher(matched.group(1).trim()).replaceAll("$1 "));
                detail = clean(matched.group(2));
                addressReview = PickupAddress.parse(base) == null;
            } else {
                base = rawAddress;
                addressReview = true;
            }
        } else if (!head.isEmpty() && !possibleName && DETAIL.matcher(head).matches()) detail = head;
        String remainder = name.isEmpty() && detail.isEmpty() ? head : "";
        return new Line(name, phoneConflict ? "" : phone, base, detail, remainder, postal, addressReview,
                phoneConflict || (!head.isEmpty() && addressAt >= 0 && name.isEmpty()) || (named && name.isEmpty()), false, "");
    }

    static boolean isTableHeader(String line) {
        return TABLE_HEADER.matcher(PickupAddress.plain(line)).matches();
    }

    private static int addressStart(String text, PickupRules rules) {
        var token = TOKEN.matcher(text);
        int fallback = -1;
        while (token.find()) {
            if (token.start() > 120) break; // Name, alias and postal code precede the address.
            String candidate = token.group();
            boolean province = !PickupAddress.provinceName(candidate).isEmpty();
            if (!province && !candidate.matches(".*[시군구]")) continue;
            var address = rules.pattern("ADDRESS").matcher(PickupAddress.plain(clean(text.substring(token.start()))));
            if (address.matches() && PickupAddress.parse(address.group(1)) != null) return token.start();
            if (province && fallback < 0) fallback = token.start();
        }
        return fallback;
    }

    private static boolean name(String text, PickupRules rules, boolean postal, boolean labeled) {
        String primary = text.replaceFirst("\\h*\\([^)]*\\)$", "");
        if (!PickupText.nameShape(text) || rules.context.nameExclude().contains(text)
                || (!labeled && (primary.matches(".*(?:아파트|빌라|빌딩|오피스텔|건물)$")
                        || !postal && (primary.matches(".*[가-힣]+(?:동|읍|면|리)\\s*$") && primary.contains(" ")
                        || primary.length() > 3 && DETAIL.matcher(primary).matches()))))
            return false;
        return !text.matches(".*(?:습니다|세요|할게요|부탁|주소|연락처|택배|배송)$");
    }

    private static String clean(String text) { return text.trim().replaceAll("^[,.;:：=\\s]+|[,.;:：=\\s]+$", ""); }
    private PickupRecipientList() {}
}
