package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Scope and provenance of a batch import. PickupText still interprets every field value. */
final class PickupBatchCommon {
    private static final Pattern BREAKS = Pattern.compile("\\R");
    private static final String QUANTIFIER = PickupText.COMMON_QUANTIFIER;
    private static final Pattern SCOPE = Pattern.compile("(?<![\\p{L}\\p{N}])" + QUANTIFIER + "(?!\\p{L})");
    private static final String COUNTER = PickupText.ORDER_NUMBER;
    private static final Pattern TOTAL = Pattern.compile("(?:^|(?<=\\h))(?<total>총\\h*)?(" + COUNTER
            + ")\\h*건(?=$|\\h|[은는이가,.;:：]|입니다|이에요|예요)");
    private static final Pattern ORDER_TOTAL_CONTEXT = Pattern.compile("^(?:이상|총)\\h*|^(?:(?:오늘|내일|이번)\\h*)?택배\\h+|(?:^|[~!.,\\h])(?:오늘|내일|이번)\\h*(?=[0-9])");
    private static final Pattern ORDER_TOTAL_NOTE = Pattern.compile("^(?:(?:오늘|내일|이번)\\h*)?택배\\h+"
            + COUNTER + "\\h*건\\h*(?:부탁드립니다|접수\\h*부탁드립니다|입니다|이에요|예요)[.!。]*$");
    private static final Pattern HEADER = Pattern.compile("^(?:[■●•*]\\h*)?공통\\h*(?:정보|화물\\h*정보|송하인\\h*정보)\\h*[:：]?$");
    private static final Pattern SAME_ADDRESS = Pattern.compile("(?:같은\\h*주소|주소(?:는|가)?\\h*(?:같|동일))");
    private static final Pattern LOCATED_ADDRESS = Pattern.compile(
            "(?:위|아래|상단|하단)(?:에)?\\h*(?:적힌|기재된|쓴|있는)?\\h*주소");
    private static final Pattern SENDER_POINTER = Pattern.compile(
            "^(?:(?:송하인|발송인|보내는\\h*(?:사람|분))\\h*)?정보[은는이가]?\\h*"
                    + "(?:맨\\h*)?(?:위|아래|상단|하단|중간)(?:에)?\\h*(?:있(?:습니다|어요)|적혀\\h*있(?:습니다|어요)|기재되어\\h*있습니다)[.!。]?$");
    private static final Pattern REFERENCE = Pattern.compile("^(?:(?:아래|위|다음)(?:의)?\\h*)?(?:정보(?:로)?\\h*)?"
            + "(?:동일(?:합니다|해요|입니다)?|같습니다|같아요|같은\\h*사람(?:입니다)?)$");
    private static final Pattern POLITE = Pattern.compile("(?:입니다|이에요|예요|이고|이며)(?:[.!。])?$");
    private static final Pattern PAYMENT_REQUEST = Pattern.compile(
            "^(?<payment>.*(?:선불|착불|택배비|배송비|운임).+?)\\h*(?:으로|로)?\\h*(?:해\\h*주세요|부탁드립니다)[.!。]?$");
    private static final Pattern CARGO_LABEL = Pattern.compile("^(상품명|상품|품목명|물품명|품목|내용물|"
            + PickupText.VALUE_LABEL + "|박스\\h*규격|규격|박스\\h*수량|수량|박스|운임\\h*구분|결제\\h*방식|"
            + PickupText.FEE_LABEL + "|신선\\h*식품|배송\\h*유형|특화\\h*배송|배송\\h*요청사항|배송\\h*메모)"
            + "(?:\\h*[:：=]\\h*|[은는이가]\\h*|\\h+|$)");
    private static final Pattern EXPLICIT_COMMON = Pattern.compile("^공통\\h+(?=" + CARGO_LABEL.pattern().substring(1) + ")");
    private static final Pattern NEXT_COMMON = Pattern.compile("\\h+(?=공통\\h+" + CARGO_LABEL.pattern().substring(1) + ")");
    private static final Pattern SPLIT_CLAUSES = Pattern.compile("(?:이고|이며)\\h+(?=" + QUANTIFIER + "(?!\\p{L}))");
    private static final Pattern NOUN = Pattern.compile("[\\p{L}][\\p{L}\\p{N} .·&'’()\\-]{0,19}");
    private static final Pattern UNRESOLVED_NOUN = Pattern.compile(".*(?:동일|같은|보냅|보내|주소|정보|없음|합니다|했습니다|주세요).*");
    private static final Map<String, Integer> SPOKEN_COUNTS = Map.ofEntries(
            Map.entry("한", 1), Map.entry("두", 2), Map.entry("세", 3), Map.entry("네", 4), Map.entry("다섯", 5),
            Map.entry("여섯", 6), Map.entry("일곱", 7), Map.entry("여덟", 8), Map.entry("아홉", 9),
            Map.entry("열", 10), Map.entry("스무", 20));

    record Result(String recipients, Map<String, String> values, Set<String> uncertain, List<String> warnings,
                  int expected, boolean scoped) {}
    private record Line(int from, int to, String raw) {}

    private final PickupRules rules;
    private final PickupText engine;
    private final Pattern sender, receiver, partyStart, separator;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Set<String> uncertain = new LinkedHashSet<>();
    private final Set<String> warnings = new LinkedHashSet<>();
    private final Set<Integer> counts = new LinkedHashSet<>();
    private boolean scoped, senderReference, addressReference;

    PickupBatchCommon(PickupRules rules, Pattern separator) {
        this.rules = rules;
        this.engine = new PickupText(rules);
        this.separator = separator;
        sender = Pattern.compile("(?<!\\p{L})(?:" + rules.roleAlternatives(true)
                + ")(?=$|\\h|[:：=은는이가])");
        receiver = Pattern.compile("^(?:[■●•*]\\h*)?(?:" + rules.roleAlternatives(false)
                + ")(?=$|\\h|[:：=은는이가])");
        partyStart = Pattern.compile("^(?:[■●•*]\\h*)?(?:" + rules.roleAlternatives(true) + "|"
                + rules.roleAlternatives(false) + ")(?=$|\\h|[:：=은는이가])");
    }

    Result split(String source) {
        var lines = new ArrayList<Line>();
        var breaks = BREAKS.matcher(source);
        int start = 0;
        while (start < source.length()) {
            boolean more = breaks.find();
            int end = more ? breaks.start() : source.length();
            lines.add(new Line(start, end, source.substring(start, end)));
            start = more ? breaks.end() : source.length();
        }
        char[] recipientText = source.toCharArray();
        int plainSender = unpairedSender(lines);
        boolean header = false;
        boolean contactInSection = false;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            String text = line.raw().strip();
            if (separator.matcher(text).matches()) {
                header = false;
                contactInSection = false;
                continue;
            }
            if (text.isEmpty() || text.length() > 700) continue;
            if (HEADER.matcher(text).matches()) {
                header = scoped = true;
                mask(line, recipientText);
                continue;
            }
            if (EXPLICIT_COMMON.matcher(text).find()) {
                scoped = true;
                for (String field : NEXT_COMMON.split(text)) readCargo(field);
                mask(line, recipientText);
                continue;
            }
            var narrative = engine.naturalProduct(text);
            boolean quantifier = narrative == null ? SCOPE.matcher(text).find() : narrative.shared();
            if (narrative != null)
                narrative.orderCounts().forEach(token -> counts.add(count(token)));
            var count = TOTAL.matcher(text);
            boolean hasCount = narrative == null && count.find() && (count.group("total") != null || quantifier
                    || ORDER_TOTAL_CONTEXT.matcher(text).find()
                    || count.start() == 0 && text.substring(count.end()).strip()
                            .matches("(?:[은이는]?\\h*(?:접수|보냅|보내겠|입니다|예요).*)?|[.!。]+"));
            if (hasCount) counts.add(count(count.group(2)));
            if (PickupText.metadataLine(text) || hasCount && ORDER_TOTAL_NOTE.matcher(text).matches()) {
                mask(line, recipientText);
                continue;
            }
            if (hasCount && count.start() == 0 && text.substring(count.end()).strip().matches("[.!。]*")) {
                mask(line, recipientText);
                continue;
            }

            var role = sender.matcher(text);
            if (narrative != null) role.region(narrative.contactStart(), text.length());
            boolean senderFound = role.find();
            if (senderFound && SENDER_POINTER.matcher(text.substring(role.end()).strip()).matches()) {
                scoped = senderReference = true;
                mask(line, recipientText);
                continue;
            }
            if (senderFound && (header || quantifier || i == plainSender || narrative != null && narrative.shared()
                    || REFERENCE.matcher(stripSender(text.substring(role.end()))).matches())) {
                scoped = true;
                String before = text.substring(0, role.start()).strip();
                if (narrative != null) mergeCargo(narrative.fields(), narrative.uncertain());
                else if (!before.isEmpty() && !readCargo(before))
                    warnings.add("보내는 사람 앞의 공통 화물 정보를 확인하세요.");
                String payload = stripSender(text.substring(role.end()));
                boolean reference = payload.isEmpty() || REFERENCE.matcher(payload).matches();
                senderReference |= reference;
                mask(line, recipientText);
                // A generic "the senders are the same" statement does not make the next
                // unlabeled recipient a sender. A direction such as "아래 정보" does.
                if (!reference || header || payload.startsWith("아래") || payload.startsWith("다음")) {
                    i = readSender(lines, i, recipientText, reference ? "" : payload, false);
                    header = true;
                }
                continue;
            }
            if (quantifier && (SAME_ADDRESS.matcher(text).find() || LOCATED_ADDRESS.matcher(text).find())
                    && !partyStart.matcher(text).find()) {
                scoped = addressReference = true;
                mask(line, recipientText);
                var direction = LOCATED_ADDRESS.matcher(text);
                if (direction.find() && direction.group().matches("^(?:위|상단).*")) readPreviousAddress(lines, i, recipientText);
                else i = readSender(lines, i, recipientText, "", true);
                continue;
            }
            if (narrative != null && (narrative.shared() || header || !contactInSection)) {
                scoped = true;
                mergeCargo(narrative.fields(), narrative.uncertain());
                int first = line.from() + line.raw().indexOf(text);
                Arrays.fill(recipientText, first, first + narrative.contactStart(), ' ');
                contactInSection |= narrative.contactStart() < text.length();
                continue;
            }
            var directive = narrative == null && (header || !contactInSection || quantifier)
                    ? engine.cargoDirective(text) : null;
            if (directive != null && (header || quantifier || introOnly(lines, i, recipientText))) {
                scoped = true;
                mergeCargo(directive.fields(), directive.uncertain());
                mask(line, recipientText);
                continue;
            }
            if (quantifier || header) {
                // Contact rows remain original. Never consume a recipient to obtain a default.
                var evidence = engine.recipientLine(text);
                if (partyStart.matcher(text).find() || evidence.hardAnchor()
                        || !quantifier && evidence.bareName() && nextContactAfter(lines, i)) {
                    header = false;
                    contactInSection = true;
                    continue;
                }
                boolean recognized = false;
                for (String clause : SPLIT_CLAUSES.split(text)) recognized |= readCargo(clause);
                if (recognized) {
                    scoped = true;
                    mask(line, recipientText);
                } else {
                    if (quantifier) warnings.add("공통 정보로 쓰인 문장이 명확하지 않습니다. 원문과 적용값을 확인하세요.");
                    header = false;
                }
            } else if (!contactInSection) {
                contactInSection = partyStart.matcher(text).find() || engine.recipientLine(text).hardAnchor();
            }
        }
        if (senderReference && values.keySet().stream().noneMatch(key -> key.startsWith("s")))
            warnings.add("공통 송하인이 동일하다는 설명은 있지만, 적용할 송하인 정보를 찾지 못했습니다.");
        if (addressReference && !values.containsKey("s기본주소"))
            warnings.add("공통 주소라는 설명은 있지만, 적용할 송하인 주소를 찾지 못했습니다.");
        if (!uncertain.isEmpty())
            warnings.add("서로 다르거나 명확하지 않은 공통 항목은 적용하지 않았습니다. " + labels(uncertain));
        counts.remove(0);
        if (counts.size() > 1) warnings.add("원문에 서로 다른 전체 접수 건수가 있습니다. 실제 건수를 확인하세요.");
        int expected = counts.size() == 1 ? counts.iterator().next() : 0;
        return new Result(new String(recipientText), Map.copyOf(values), Set.copyOf(uncertain),
                List.copyOf(warnings), expected, scoped);
    }

    private boolean introOnly(List<Line> lines, int index, char[] buffer) {
        // An unqualified product label immediately following one contact is local.
        // A label separated from all contact data on both sides can be common.
        for (int i = index - 1; i >= 0 && i >= index - 96; i--) {
            var line = lines.get(i);
            String previous = new String(buffer, line.from(), line.to() - line.from()).strip();
            if (separator.matcher(previous).matches()) {
                for (int j = index + 1; j < lines.size() && j <= index + 96; j++) {
                    String following = lines.get(j).raw().strip();
                    if (separator.matcher(following).matches()) return true;
                    if (partyStart.matcher(following).find() || engine.recipientLine(following).hardAnchor()) return false;
                }
                return index + 96 >= lines.size() - 1;
            }
            if (!previous.isEmpty() && (partyStart.matcher(previous).find() || engine.recipientLine(previous).hardAnchor()))
                return false;
        }
        return index <= 96;
    }

    private boolean nextContactAfter(List<Line> lines, int index) {
        for (int i = index + 1; i < lines.size() && i < index + 5; i++) {
            String following = lines.get(i).raw().strip();
            if (!following.isBlank() && !PickupText.metadataLine(following))
                return engine.recipientLine(following).hardAnchor();
        }
        return false;
    }

    private int unpairedSender(List<Line> lines) {
        int candidate = -1;
        boolean commonHint = false, receiverInSenderBlock = false, receiverInBlock = false;
        int addresses = 0, phones = 0, block = 0, senderBlock = -1;
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).raw().strip();
            if (text.isEmpty() || text.length() > 700) continue;
            if (separator.matcher(text).matches()) {
                receiverInBlock = false;
                block++;
                continue;
            }
            boolean isReceiver = receiver.matcher(text).find() && !PickupText.isTableHeader(text);
            if (isReceiver) receiverInBlock = true;
            // A receiver in the same block may be the sender's own explicit order.
            if (isReceiver && senderBlock == block) receiverInSenderBlock = true;
            var role = sender.matcher(text);
            if (role.find() && role.start() == 0) {
                String payload = text.substring(role.end()).strip();
                if (SENDER_POINTER.matcher(payload).matches() || REFERENCE.matcher(stripSender(payload)).matches())
                    commonHint = true;
                else {
                    if (candidate >= 0) return -1;
                    candidate = i;
                    senderBlock = block;
                    receiverInSenderBlock |= receiverInBlock;
                }
                continue;
            }
            commonHint |= SCOPE.matcher(text).find() || HEADER.matcher(text).matches();
            var part = engine.recipientLine(text);
            if (part.address()) addresses++;
            if (!part.phone().isEmpty()) phones++;
        }
        return candidate >= 0 && !receiverInSenderBlock && addresses >= 2 && phones >= 2
                && (commonHint || addresses >= 3 && phones >= 3) ? candidate : -1;
    }

    private void readPreviousAddress(List<Line> lines, int directive, char[] remaining) {
        int prev = directive - 1;
        while (prev >= 0 && lines.get(prev).raw().isBlank()) prev--;
        if (prev < 0) return;
        String text = lines.get(prev).raw().strip();
        var part = engine.recipientLine(text);
        if (!part.address() || !part.phone().isEmpty() || !part.name().isEmpty() || !part.cargo().isEmpty()) return;
        // A recipient's own address directly above the instruction is not proof that it
        // is a shared sender address. Only borrow a separately marked address paragraph.
        int before = prev - 1;
        if (before >= 0 && !separator.matcher(lines.get(before).raw().strip()).matches()
                && !HEADER.matcher(lines.get(before).raw().strip()).matches()) return;
        var parsed = PickupText.parse("보내는 사람:\n" + text, rules);
        if (parsed.uncertain().contains("s기본주소")) return;
        if (parsed.fields().containsKey("s기본주소")) {
            mask(lines.get(prev), remaining);
            for (String field : List.of("s기본주소", "s상세주소"))
                if (parsed.fields().containsKey(field)) add(field, parsed.fields().get(field));
        }
    }

    private int readSender(List<Line> lines, int last, char[] remaining, String payload, boolean onlyAddress) {
        StringBuilder fragment = new StringBuilder("보내는 사람은 ").append(payload).append('\n');
        var initial = engine.recipientLine(payload);
        boolean hasName = !payload.isBlank(), hasPhone = !initial.phone().isEmpty(), hasAddress = initial.address();
        boolean hasSecondary = !initial.phone2().isEmpty();
        int lastPhoneLine = hasPhone ? last : -2;
        int consumed = last;
        for (int next = last + 1; next < lines.size() && next <= last + 8; next++) {
            var line = lines.get(next);
            String raw = line.raw().strip();
            if (raw.isBlank()) continue;
            if (raw.length() > 300 || separator.matcher(raw).matches() || HEADER.matcher(raw).matches()
                    || partyStart.matcher(raw).find() || SCOPE.matcher(raw).find()) break;
            var part = engine.recipientLine(raw);
            if (!part.cargo().isEmpty()) break;
            if (onlyAddress && (!part.phone().isEmpty() || !part.name().isEmpty()
                    || !part.address() && (!hasAddress || part.detail().isEmpty()))) break;
            if (onlyAddress && part.address() && !isolatedAddress(lines, next)) break;
            boolean secondary = hasPhone && !hasSecondary && !part.phone().isEmpty() && part.phone2().isEmpty()
                    && (part.secondary() || !hasAddress && next == lastPhoneLine + 1 && !part.address() && part.name().isEmpty());
            if (part.address() && hasAddress || !part.phone().isEmpty() && hasPhone && !secondary
                    || !part.name().isEmpty() && hasName)
                break;
            if (!part.hardAnchor() && !part.named() && (part.name().isEmpty() || hasName)
                    && (!hasAddress || part.detail().isEmpty())) break;
            if (!part.hardAnchor() && !part.named() && !part.name().isEmpty() && payload.isBlank()
                    && next + 1 < lines.size() && !engine.recipientLine(lines.get(next + 1).raw()).hardAnchor()) break;
            fragment.append(raw).append('\n');
            mask(line, remaining);
            consumed = next;
            hasName |= !part.name().isEmpty();
            if (!part.phone().isEmpty()) lastPhoneLine = next;
            hasPhone |= !part.phone().isEmpty();
            hasSecondary |= secondary || part.secondary() || !part.phone2().isEmpty();
            hasAddress |= part.address();
        }
        var parsed = PickupText.parse(fragment.toString(), rules);
        for (String field : PickupText.PARTY_FIELDS) {
            if (onlyAddress && !field.endsWith("주소")) continue;
            String key = "s" + field;
            if (parsed.uncertain().contains(key)) conflict(key);
            else if (parsed.fields().containsKey(key)) add(key, parsed.fields().get(key));
        }
        return consumed;
    }

    private boolean isolatedAddress(List<Line> lines, int address) {
        // A reference with no address of its own must not borrow the first address from a
        // role-free recipient who happens to write their address before their name.
        for (int i = address + 1; i < lines.size(); i++) {
            String next = lines.get(i).raw().strip();
            if (next.isBlank()) continue;
            if (separator.matcher(next).matches() || HEADER.matcher(next).matches()
                    || partyStart.matcher(next).find() || SCOPE.matcher(next).find()) return true;
            var evidence = engine.recipientLine(next);
            if (evidence.detail().isEmpty() || evidence.hardAnchor() || !evidence.name().isEmpty()) return false;
        }
        return true;
    }

    private boolean readCargo(String raw) {
        var count = TOTAL.matcher(raw);
        if (count.find() && count.start() == 0 && (count.group("total") != null || SCOPE.matcher(raw).find()))
            raw = raw.substring(count.end());
        String normalized = SCOPE.matcher(raw).replaceAll(" ").strip().replaceFirst("^[,;:.·]+\\h*", "");
        var label = CARGO_LABEL.matcher(normalized);
        String input, key = "";
        if (label.find()) {
            key = label.group(1).replaceAll("\\h", "");
            key = switch (key) {
                case "상품", "내용물", "품목명", "물품명" -> "상품명";
                case "박스" -> "수량";
                default -> key;
            };
            String payload = normalized.substring(label.end()).strip();
            if (!key.matches("배송요청사항|배송메모")) payload = valuePhrase(payload);
            if (payload.isBlank() && !key.equals("특화배송")) {
                String field = switch(key) {
                    case "박스규격", "규격" -> "박스 규격";
                    case "박스수량", "수량" -> "박스 수량";
                    case "운임구분", "결제방식" -> "운임구분";
                    default -> key.matches(PickupText.FEE_LABEL) ? PickupFare.FIELD
                            : key.matches(PickupText.VALUE_LABEL) ? "화물가액" : key;
                };
                conflict(field);
                return true;
            }
            if (payload.isBlank()) payload = "예";
            input = key + ": " + payload;
        } else {
            normalized = valuePhrase(normalized);
            if (normalized.isEmpty()) return false;
            var direct = PickupText.parse(normalized, rules);
            if (containsCargo(direct)) return mergeCargo(direct);
            if (normalized.matches("신선식품|특화배송|일반배송")) {
                input = normalized.equals("신선식품") ? "신선식품: 예" : "배송 유형: " + normalized;
            } else {
                if (!NOUN.matcher(normalized).matches() || UNRESOLVED_NOUN.matcher(normalized).matches()
                        || sender.matcher(normalized).find()) return false;
                input = "상품명: " + normalized;
            }
        }
        return mergeCargo(PickupText.parse(input, rules));
    }

    private static String valuePhrase(String text) {
        var request = PAYMENT_REQUEST.matcher(text);
        if (request.matches()) text = request.group("payment");
        return POLITE.matcher(text).replaceFirst("").strip().replaceFirst("[.!。]$", "").strip();
    }

    private static boolean containsCargo(PickupText.Result result) {
        return Arrays.stream(PickupBatch.CARGO)
                .anyMatch(key -> result.fields().containsKey(key) || result.uncertain().contains(key));
    }

    private boolean mergeCargo(PickupText.Result parsed) {
        return mergeCargo(parsed.fields(), parsed.uncertain());
    }

    private boolean mergeCargo(Map<String, String> fields, Set<String> review) {
        boolean found = false;
        for (String key : PickupBatch.CARGO) {
            String value = fields.get(key);
            if (review.contains(key)) {
                conflict(key);
                found = true;
            }
            else if (value != null && !value.isBlank()) {
                found = true;
                if (key.equals("화물가액") && !PickupFare.validDeclaredValue(value)
                        || key.equals("박스 규격") && !value.matches("(?:5kg 110cm|15kg 130cm|25kg 160cm) 이하"))
                    conflict(key);
                else add(key, value);
            }
        }
        return found;
    }

    private static String stripSender(String payload) {
        String text = payload.strip().replaceFirst("^[은는이가](?=\\h|$)", "").replaceFirst("^[:：=]\\h*", "");
        text = SCOPE.matcher(text).replaceAll(" ").strip();
        if (!REFERENCE.matcher(text.replaceFirst("[.!。]$", "")).matches())
            text = POLITE.matcher(text).replaceFirst("");
        return text.strip().replaceFirst("[.!。]$", "");
    }

    private static int count(String word) {
        if (word.matches("[0-9]+")) return Integer.parseInt(word);
        if (word.startsWith("열") && word.length() > 1) return 10 + SPOKEN_COUNTS.getOrDefault(word.substring(1), 0);
        return SPOKEN_COUNTS.getOrDefault(word, 0);
    }

    private static String labels(Set<String> keys) {
        return String.join(" · ", keys.stream().map(key -> key.startsWith("s") ? "송하인 " + key.substring(1) : key).toList());
    }

    private void add(String key, String value) {
        if (uncertain.contains(key)) return;
        String previous = values.putIfAbsent(key, value);
        if (previous != null && !previous.equals(value)) conflict(key);
    }

    private void conflict(String key) { values.remove(key); uncertain.add(key); }

    private static void mask(Line line, char[] buffer) { Arrays.fill(buffer, line.from(), line.to(), ' '); }
}
