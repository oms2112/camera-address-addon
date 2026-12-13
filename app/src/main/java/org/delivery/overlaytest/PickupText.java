package org.delivery.overlaytest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

final class PickupText {
    static final String CUSTOMER_FORM = """
            안녕하세요. 롯데택배입니다. 🚚

            택배 접수를 위해 아래 양식에 맞춰 작성 후 회신 부탁드립니다.

            ■ 보내는 사람
            이름 :
            전화번호 :
            기본주소 :
            상세주소 :

            ■ 받는 사람
            이름 :
            전화번호 :
            기본주소 :
            상세주소 :

            ■ 화물정보
            상품명 :
            상품가액 :
            박스 수량 :
            운임구분 : 선불 / 착불
            배송요청사항 :

            ※ 기본주소는 도로명 또는 지번주소로 작성해 주세요.
            ※ 상세주소는 건물명, 아파트명, 동·호수까지 정확하게 작성해 주세요.
            ※ 상품가액은 실제 상품의 가격을 기재해 주세요.
            ※ 정확한 배송을 위해 주소와 연락처를 다시 한번 확인 부탁드립니다.

            감사합니다.
            """.trim();

    private static final Set<String> FORM_INSTRUCTIONS = new HashSet<>();
    static {
        for (String line : CUSTOMER_FORM.split("\\n")) {
            if (line.startsWith("※ ") || line.startsWith("안녕하세요.") || line.startsWith("택배 접수를 위해")
                    || line.equals("감사합니다.") || line.equals("■ 화물정보")) FORM_INSTRUCTIONS.add(line);
        }
    }
    private static final String AMOUNT_NUMBER = "(?:[0-9]{1,3}(?:,[0-9]{3}){1,2}|[0-9]{1,9}(?:\\.[0-9]{1,4})?|[일이삼사오육칠팔구십백천]{1,12})";
    private static final String WON_AMOUNT = "(?<![0-9.,-])(?:" + AMOUNT_NUMBER
            + "\\h*만(?:\\h*" + AMOUNT_NUMBER + "\\h*천)?(?:\\h*원)?|" + AMOUNT_NUMBER
            + "\\h*(?:천\\h*)?원)(?=$|[^\\p{L}\\p{N}]|(?:이요|입니다|이에요|예요)(?![\\p{L}\\p{N}]))";
    static final String FEE_LABEL = "(?:운임(?!\\h*구분)|배송비|택배비)";
    static final String VALUE_LABEL = "(?:화물가액|물품가액|상품가액|상품가격|물품가격|물건값)";
    private static final String BARE_WON = "(?:[0-9]{1,3}(?:,[0-9]{3}){1,2}|[0-9]{1,9})";
    private static final String FEE_MODE = "(?:수취인\\h*부담|발송인\\h*부담|선결제|선불|현불|착불)";
    private static final String MODE_ENDING = "(?:이요|입니다|이에요|예요|으로|로|요)?";
    private static final String FEE_SEPARATOR = "\\h*(?:[,;:/：=·]\\h*)?";
    private static final Pattern FEE_MODE_TOKEN = Pattern.compile(
            "(?<![\\p{L}&&[^원만]])(" + FEE_MODE + ")" + MODE_ENDING + "(?!\\p{L})");
    private static final Pattern WEIGHT = Pattern.compile(
            "(?i)(?<![0-9.,])([0-9]{1,6}(?:\\.[0-9]{1,3})?)\\s*(킬로그램|킬로|키로|kg|그램|g)(?![A-Za-z가-힣])");
    private static final String BOX_NUMBER = "([1-9][0-9]{0,3}|다섯|여섯|일곱|여덟|아홉|한|두|세|네|열)";
    private static final Pattern BOX_COUNT = Pattern.compile(
            "(?i)(?<![0-9])" + BOX_NUMBER + "\\s*(?:박스|상자|box)(?![A-Za-z])"
                    + "|(?:박스(?:\\s*수량)?|수량)\\s*[:：=]?\\s*" + BOX_NUMBER + "(?:\\s*개)?(?![0-9])");
    private static final Pattern PAYMENT_ALIAS = Pattern.compile("수취인\\s*부담|발송인\\s*부담|선결제");
    private static final Pattern LABELED_FREIGHT = Pattern.compile(
            "^(?:운임\\h*구분|결제\\h*방식|" + FEE_LABEL + ")(?=\\h|[:：=]|$)");
    private static final Pattern ADDRESS_FRAGMENT = Pattern.compile(
            "^(?:\\(?\\h*(?:산\\h*)?[0-9]{1,6}\\h*-\\h*[0-9]{1,6}(?=\\h|[),]|$)|[A-Za-z]?[0-9]{1,6}\\h*[동층호](?=\\h|[0-9A-Za-z),]|$))");
    private static final Pattern POSTAL_TOKEN = Pattern.compile("[（(]\\h*[0-9０-９]{5}\\h*[）)]");
    private static final Pattern UNSPECIFIED_PRICE = Pattern.compile("^(?:가격|가액|금액)\\s*[:：=]?\\s*[0-9]");
    private static final Pattern ITEM_COUNT = Pattern.compile("(?<![0-9])[0-9]{1,4}\\s*개(?![가-힣])");
    private static final Pattern CARGO_HEADING = Pattern.compile("^(?:■\\s*)?화물\\s*정보\\s*(?:[:：=]\\s*|$)");
    private static final Pattern PAYMENT_WORD = Pattern.compile(
            "(?:수취인\\s*부담|발송인\\s*부담|선결제|선불|현불|착불)(?:이요|입니다|으로|로|요)?");
    private static final Pattern ITEM_CANDIDATE = Pattern.compile("[가-힣A-Za-z][가-힣A-Za-z0-9 ]{0,19}");
    static final String ORDER_NUMBER = "(?:[0-9]{1,3}|한|두|세|네|다섯|여섯|일곱|여덟|아홉|열(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉)?|스무)";
    static final String COMMON_QUANTIFIER = "(?:모두|전부|전체(?:에)?|공통(?:으로)?|건당|각각|각)";
    private static final String SHARED_PREFIX = COMMON_QUANTIFIER + "(?:\\h+|(?=[,，]))";
    private static final String COUNT_PHRASE = "(?:총\\h*)?" + ORDER_NUMBER + "\\h*건";
    private static final Pattern PRODUCT_PREFIX = Pattern.compile("^(?:[■●•*]\\h*)?(?:(?<count>" + COUNT_PHRASE + ")\\h+)?"
            + "(?:(?<scope>" + SHARED_PREFIX + ")\\h*[,，]?\\h*)?"
            + "(?:(?:상품명|상품|품목|내용물)(?:(?<topic>[은는이가])\\h+|(?<label>\\h*[:：=]\\h*)))?"
            + "(?:(?<innerScope>" + SHARED_PREFIX + ")\\h*)?");
    private static final Pattern NATURAL_END = Pattern.compile("(?:입니다|이에요|예요|이고요)\\h*[.!。!?]*$");
    private static final Pattern CLAUSE_LINK = Pattern.compile(
            "(?:이고요|이고|이며)(?:\\h*[,，.!?。]\\h*|\\h+)(?:그리고\\h+)?");
    private static final Pattern CLAUSE_SCOPE = Pattern.compile("^" + SHARED_PREFIX + "\\h*[,，]?\\h*");
    private static final Pattern COUNT_CLAUSE = Pattern.compile("^" + COUNT_PHRASE
            + "(?=$|\\h*(?:입니다|이에요|예요|이고요|이고|이며|접수(?:합니다|입니다|예요)?|[,.!?。])(?=$|\\h|[,.!?。]))");
    private static final Pattern COUNT_TOKEN = Pattern.compile("^(?:총\\h*)?(" + ORDER_NUMBER + ")\\h*건");
    private static final Pattern CLAUSE_LABEL = Pattern.compile("^(운임\\h*구분|결제\\h*방식|" + FEE_LABEL
            + "|" + VALUE_LABEL + "|배송\\h*요청사항|배송\\h*메모)(?:\\h*[:：=]\\h*|[은는이가]\\h*|\\h+|$)");
    private static final Pattern MODE_CLAUSE = Pattern.compile("^" + FEE_MODE + "(?=\\h|[:：=,.;!?。]|이요|입니다|이에요|예요|$)");
    private static final Pattern PRODUCT_SHAPE = Pattern.compile(
            "[\\p{L}\\p{N}(（\\[［「『“][\\p{L}\\p{N}\\h.·&'’()（）/+_\\[\\]［］「」『』“”#%\\-]{0,119}");

    static final String[] PARTY_FIELDS = {"이름", "전화번호1", "전화번호2", "기본주소", "상세주소"};
    static final String[] CARGO_FIELDS = {"상품명", "화물가액", "박스 수량", "운임구분", "배송요청사항"};
    private final PickupRules rules;
    private final Pattern sections;
    private final Pattern fields, weightPattern, pricePattern, freightPattern, postfixFreight;
    private final java.util.List<SourceSpan> spans = new java.util.ArrayList<>();
    private final java.util.List<String> diagnostics = new java.util.ArrayList<>();

    record SourceSpan(int start, int end, String field) {}
    private record Piece(String text, int offset, int sourceLength, boolean roleHeader) {
        SourceSpan span(String field) { return new SourceSpan(offset, offset + sourceLength, field); }
        SourceSpan span(String field, String value) {
            int at = text.indexOf(value);
            return at < 0 || text.length() != sourceLength ? span(field)
                    : new SourceSpan(offset + at, offset + at + value.length(), field);
        }
    }
    private static final class ContactBlock {
        final StringBuilder text = new StringBuilder();
        final java.util.List<Piece> pieces = new java.util.ArrayList<>();
        void append(String value, int start, int length, boolean header) {
            text.append(value).append('\n');
            pieces.add(new Piece(value, start, length, header));
        }
    }

    PickupText(PickupRules rules) {
        this.rules = rules;
        String units = literalOptions(rules.context.moneyUnits());
        String amount = WON_AMOUNT.replace("원", units);
        pricePattern = Pattern.compile(amount);
        postfixFreight = Pattern.compile("(" + amount + ")\\h+(" + FEE_MODE + MODE_ENDING + ")[.!?。]*$");
        freightPattern = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + FEE_LABEL
                + "\\h*(?:는|은|:|：|=)?\\h*(?<labeled>(?:" + FEE_MODE + MODE_ENDING + FEE_SEPARATOR + ")?"
                + "(?:" + amount + "|" + BARE_WON + "(?![\\p{L}\\p{N}.,-]))"
                + "(?:" + FEE_SEPARATOR + FEE_MODE + MODE_ENDING + "(?!\\p{L}))?)"
                + "|(?<mode>선불|현불|착불)\\h+(?:[:：=]\\h*)?(?<fee>" + amount + "))");
        // Aliases are local, so a signed older rule bundle keeps working without a schema change.
        fields = Pattern.compile("(?:" + rules.pattern("FIELD").pattern() + "|(?<![가-힣])(?:"
                + VALUE_LABEL + "|" + FEE_LABEL + "|신선\\h*식품|배송\\h*유형|특화\\h*배송)(?=\\s|[:：=]|$)[ \\t:：=]*)");
        var weights = new java.util.ArrayList<>(rules.context.kilos());
        weights.addAll(rules.context.grams());
        weightPattern = Pattern.compile(WEIGHT.pattern().replace("킬로그램|킬로|키로|kg|그램|g",
                literalOptions(weights)));
        sections = Pattern.compile("(?<![가-힣A-Za-z])(?:("
                + rules.roleAlternatives(true) + ")|(" + rules.roleAlternatives(false) + "))"
                + "([은는](?=[ \\t:：=,]|$))?[ \\t:：=,]*");
    }

    private static String literalOptions(java.util.List<String> values) {
        return values.stream().sorted(java.util.Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote).collect(java.util.stream.Collectors.joining("|", "(?:", ")"));
    }

    static Result parse(String source, PickupRules rules) {
        return new PickupText(rules).parse(source.substring(0, Math.min(source.length(), 8000)));
    }

    record Change(String before, String after) {}
    record Result(Map<String, String> fields, Set<String> uncertain, Map<String, Change> changes,
                  boolean inferredRecipient, boolean ambiguousParties, java.util.List<SourceSpan> spans,
                  java.util.List<String> diagnostics) {}

    record NaturalProduct(Map<String, String> fields, Set<String> uncertain, int start, int end,
                          int contactStart, boolean shared, java.util.List<String> orderCounts) {}

    private record Clause(int from, int after, String type, int valueAt) {}

    /** Recognize only a declared product sentence; don't guess from an ordinary contact line. */
    NaturalProduct naturalProduct(String line) {
        var prefix = PRODUCT_PREFIX.matcher(line);
        if (!prefix.find() || prefix.end() == 0) return null;
        boolean scope = prefix.group("scope") != null || prefix.group("innerScope") != null;
        boolean labeled = prefix.group("topic") != null || prefix.group("label") != null;
        if (!scope && !labeled) return null;
        int start = prefix.end();
        if (start >= line.length() || !labeled && clauseAt(line, start) != null) return null;
        Clause link = nextClause(line, start);
        if (!scope && prefix.group("topic") == null && link == null && !NATURAL_END.matcher(line).find()) return null;
        int end = link == null ? line.length() : link.from();
        String name = line.substring(start, end).strip();
        if (link == null) name = narrativeValue(name);
        if (!PRODUCT_SHAPE.matcher(name).matches()
                || !name.matches(".*\\p{L}.*")
                || !labeled && (addressText(name) || rules.pattern("PHONE").matcher(name).find()
                || BOX_COUNT.matcher(name).matches() || weightPattern.matcher(name).matches()
                || pricePattern.matcher(name).matches() || name.matches("신선식품|특화\\h*배송|일반\\h*배송")
                || link == null && (BOX_COUNT.matcher(name).find() || weightPattern.matcher(name).find()
                                    || pricePattern.matcher(name).find())
                || name.matches(".*(?:동일|같은|보냅니다|주세요|바랍니다|부탁드립니다|있습니다)$"))) return null;
        var values = new LinkedHashMap<String, String>();
        var review = new HashSet<String>();
        values.put("상품명", name);
        var counts = new java.util.ArrayList<String>();
        if (prefix.group("count") != null) addOrderCount(prefix.group("count"), counts);
        while (link != null) {
            if (link.type().equals("연락처"))
                return new NaturalProduct(values, review, start, start + name.length(), link.after(),
                        scope || !counts.isEmpty(), counts);
            Clause next = nextClause(line, link.valueAt());
            String raw = line.substring(link.valueAt(), next == null ? line.length() : next.from()).strip();
            if (link.type().equals("건수")) addOrderCount(raw, counts);
            else if (link.type().equals("운임표현")) {
                String value = narrativeValue(raw);
                String payment = paymentOf(value);
                if (payment != null) add(values, review, "운임구분", payment);
                readCargo(value, values, review);
            } else readCargoValue(link.type(), link.type().matches("배송요청사항|배송메모") ? raw : narrativeValue(raw), values, review);
            link = next;
        }
        return new NaturalProduct(values, review, start, start + name.length(), line.length(),
                scope || !counts.isEmpty(), counts);
    }

    private static void addOrderCount(String value, java.util.List<String> counts) {
        var count = COUNT_TOKEN.matcher(value);
        if (count.lookingAt()) counts.add(count.group(1));
    }

    private static String narrativeValue(String value) {
        return NATURAL_END.matcher(value).replaceFirst("").strip();
    }

    private Clause nextClause(String line, int start) {
        var links = CLAUSE_LINK.matcher(line);
        int scan = start, depth = 0;
        links.region(start, line.length());
        while (links.find()) {
            while (scan < links.start()) {
                int ch = line.charAt(scan++);
                if ("([（［「『“".indexOf(ch) >= 0) depth++;
                else if (")］）]」』”".indexOf(ch) >= 0 && depth > 0) depth--;
            }
            if (depth != 0) continue;
            Clause candidate = clauseAt(line, links.end());
            if (candidate != null)
                return new Clause(links.start(), candidate.after(), candidate.type(), candidate.valueAt());
        }
        return null;
    }

    private Clause clauseAt(String line, int start) {
        var scope = CLAUSE_SCOPE.matcher(line).region(start, line.length());
        int at = scope.lookingAt() ? scope.end() : start;
        if (COUNT_CLAUSE.matcher(line).region(at, line.length()).lookingAt())
            return new Clause(at, at, "건수", at);
        if (sections.matcher(line).region(at, line.length()).lookingAt())
            return new Clause(at, at, "연락처", at);
        var label = CLAUSE_LABEL.matcher(line).region(at, line.length());
        if (label.lookingAt())
            return new Clause(at, at, label.group(1).replaceAll("\\h+", ""), label.end());
        if (MODE_CLAUSE.matcher(line).region(at, line.length()).lookingAt())
            return new Clause(at, at, "운임표현", at);
        return null;
    }

    static String resolve(Result result, String key, String current, boolean manuallyEdited, String fallback) {
        if (manuallyEdited) return current;
        if (result.uncertain().contains(key)) return result.fields().getOrDefault(key, "");
        return result.fields().getOrDefault(key, fallback);
    }

    private Result parse(String source) {
        var natural = new java.util.ArrayList<NaturalProduct>();
        var productSpans = new java.util.ArrayList<SourceSpan>();
        char[] remaining = null;
        var breaks = LINE_BREAK.matcher(source);
        int offset = 0;
        while (offset < source.length()) {
            boolean more = breaks.find();
            int end = more ? breaks.start() : source.length();
            String raw = source.substring(offset, end), line = raw.strip();
            if (line.length() <= 700) {
                NaturalProduct product = naturalProduct(line);
                if (product != null) {
                    if (remaining == null) remaining = source.toCharArray();
                    int base = offset + raw.indexOf(line);
                    java.util.Arrays.fill(remaining, base, base + product.contactStart(), ' ');
                    productSpans.add(new SourceSpan(base + product.start(), base + product.end(), "상품명"));
                    natural.add(product);
                }
            }
            offset = more ? breaks.end() : source.length();
        }
        var result = parseFields(remaining == null ? source : new String(remaining));
        if (natural.isEmpty()) return result;
        var values = new LinkedHashMap<>(result.fields());
        var review = new HashSet<>(result.uncertain());
        for (NaturalProduct product : natural) {
            product.uncertain().forEach(key -> mark(key, values, review));
            product.fields().forEach((key, value) -> {
                if (!result.changes().containsKey(key)) add(values, review, key, value);
            });
        }
        productSpans.addAll(result.spans());
        return new Result(values, review, result.changes(), result.inferredRecipient(), result.ambiguousParties(),
                java.util.List.copyOf(productSpans), result.diagnostics());
    }

    private Result parseFields(String source) {
        Map<String, String> values = new LinkedHashMap<>();
        Set<String> uncertain = new HashSet<>();
        var changes = new LinkedHashMap<String, Change>();
        var blocks = new LinkedHashMap<String, ContactBlock>();
        blocks.put("", new ContactBlock());
        blocks.put("s", new ContactBlock());
        blocks.put("r", new ContactBlock());
        var edits = new java.util.ArrayList<String>();
        var cargo = new java.util.ArrayList<Piece>();
        String role = "";
        String normalized = source;
        var boundaries = LINE_BREAK.matcher(normalized);
        int offset = 0;
        while (offset < normalized.length()) {
            boolean more = boundaries.find();
            String raw = normalized.substring(offset, more ? boundaries.start() : normalized.length());
            String line = raw.trim();
            int lineOffset = offset + raw.indexOf(line);
            offset = more ? boundaries.end() : normalized.length();
            if (rules.ignored(line) || FORM_INSTRUCTIONS.contains(line) || isTableHeader(line)) continue;
            var heading = CARGO_HEADING.matcher(line);
            if (heading.find()) {
                lineOffset += heading.end();
                line = line.substring(heading.end());
            }
            if (line.isEmpty()) continue;
            var header = sections.matcher(line);
            if (correctionLine(line)) {
                edits.add(line);
                continue;
            }
            if (LABELED_FREIGHT.matcher(line).find()) {
                appendContactOrCargo(line, lineOffset, line.length(), false, blocks.get(role), cargo);
                continue;
            }
            if (isPaymentSentence(line) && !addressText(line)) {
                cargo.add(new Piece(line, lineOffset, line.length(), false));
                continue;
            }
            int start = 0;
            boolean introduction = false;
            boolean roleHeader = false;
            while (header.find()) {
                appendContactOrCargo(roleBody(line.substring(start, header.start()), introduction), lineOffset + start,
                        header.start() - start, roleHeader, blocks.get(role), cargo);
                role = header.group(1) != null ? "s" : "r";
                spans.add(new SourceSpan(lineOffset + header.start(), lineOffset + header.end(), role + "영역"));
                start = header.end();
                introduction = header.group(3) != null;
                roleHeader = true;
            }
            appendContactOrCargo(roleBody(line.substring(start), introduction), lineOffset + start,
                    line.length() - start, roleHeader, blocks.get(role), cargo);
        }
        boolean explicit = !role.isEmpty();
        if (!explicit && edits.isEmpty()) {
            Result recipient = unlabeledRecipient(source);
            if (recipient != null) return recipient;
        }
        var loose = explicit ? null : readContact(blocks.get(""), "r", false);
        var leftovers = new java.util.ArrayList<Piece>();
        if (explicit) {
            for (String side : new String[]{"s", "r"}) {
                var contact = readContact(blocks.get(side), side, true);
                values.putAll(contact.fields());
                uncertain.addAll(contact.uncertain());
                leftovers.addAll(contact.leftovers());
            }
            leftovers.addAll(blocks.get("").pieces);
        } else if (!loose.ambiguous()) {
            values.putAll(loose.fields());
            uncertain.addAll(loose.uncertain());
        }
        for (var block : blocks.values()) readCargoLabels(block, values, uncertain);
        var inferred = new LinkedHashMap<String, String>();
        var inferredUncertain = new HashSet<String>();
        for (Piece piece : cargo) {
            String line = availableCargo(piece, source);
            if (!line.isBlank()) readCargo(line, inferred, inferredUncertain);
        }
        mergeCargo(values, uncertain, inferred, inferredUncertain);
        for (String line : edits) applyChange(line, values, uncertain, changes);
        if (explicit && !values.containsKey("상품명") && !uncertain.contains("상품명"))
            resolveProduct(leftovers, values, uncertain);
        return new Result(values, uncertain, changes,
                loose != null && !loose.ambiguous() && !loose.fields().isEmpty(),
                loose != null && loose.ambiguous(), java.util.List.copyOf(spans), java.util.List.copyOf(diagnostics));
    }

    private void mergeCargo(Map<String, String> values, Set<String> uncertain, Map<String, String> inferred,
                            Set<String> inferredUncertain) {
        for (String key : inferredUncertain) {
            if (!values.containsKey(key) || rules.inferredFirst()) mark(key, values, uncertain);
        }
        for (var entry : inferred.entrySet()) {
            if (rules.inferredFirst()) {
                values.put(entry.getKey(), entry.getValue());
                uncertain.remove(entry.getKey());
            } else if (!values.containsKey(entry.getKey()) && !uncertain.contains(entry.getKey())) {
                values.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private String roleBody(String text, boolean introduction) {
        if (!introduction) return text;
        // A polite introduction can end at the name before the phone or address.
        var suffix = Pattern.compile("^(.*?)\\s*(?:입니다|이에요|예요)(?=[\\s.,;]|$)[.,;]*").matcher(text);
        if (suffix.find() && contactName(suffix.group(1).trim())) {
            return suffix.group(1).trim() + text.substring(suffix.end());
        }
        return text;
    }


    private boolean correctionLine(String line) {
        return rules.pattern("CHANGE").matcher(line).find()
                && (paymentOf(line) != null || rules.pattern("PAY_CHANGE").matcher(line).find()
                || rules.pattern("COUNT").matcher(line).find() || rules.pattern("PHONE").matcher(line).find()
                || rules.pattern("ROOM").matcher(line).find() || pricePattern.matcher(line).find());
    }

    private boolean isPaymentSentence(String line) {
        return rules.paymentPhrase(line) != null || rules.pattern("PAYER_RECEIVER").matcher(line).matches()
                || rules.pattern("PAYER_SENDER").matcher(line).matches()
                || PAYMENT_ALIAS.matcher(line).find() && !REGION_SEARCH.matcher(line).find()
                && !rules.pattern("PHONE").matcher(line).find()
                && !fields.matcher(line).lookingAt();
    }

    private boolean addressText(String text) {
        String value = text.strip();
        return REGION_SEARCH.matcher(value).find() || ADDRESS_FRAGMENT.matcher(value).find()
                || rules.pattern("ADDRESS").matcher(value).matches()
                || value.matches("^(?:기본\\h*주소|상세\\h*주소|주소)(?=\\h|[:：=]|$).*");
    }

    private String availableCargo(Piece piece, String source) {
        String text = piece.text();
        var contact = new java.util.BitSet();
        for (SourceSpan span : spans) {
            if (!span.field().matches("[sr](?:이름|전화번호[12]?|기본주소|상세주소|영역)")) continue;
            int start = Math.max(piece.offset(), span.start());
            int end = Math.min(piece.offset() + piece.sourceLength(), span.end());
            if (start >= end) continue;
            if (piece.sourceLength() != text.length()) return "";
            contact.set(start - piece.offset(), end - piece.offset());
        }
        if (contact.isEmpty() && piece.sourceLength() == text.length()
                && source.regionMatches(piece.offset(), text, 0, text.length())
                && addressText(text)) return "";
        var phone = rules.pattern("PHONE").matcher(text);
        while (phone.find()) if (!normalizedPhone(phone.group()).isEmpty()) contact.set(phone.start(), phone.end());
        var zip = POSTAL_TOKEN.matcher(text);
        while (zip.find()) contact.set(zip.start(), zip.end());
        char[] mask = text.toCharArray();
        for (int pos = contact.nextSetBit(0); pos >= 0; pos = contact.nextSetBit(pos + 1)) mask[pos] = ' ';
        return new String(mask).trim();
    }

    private void appendContactOrCargo(String line, int offset, int length, boolean roleHeader,
                                      ContactBlock block, java.util.List<Piece> cargo) {
        int cargoStart = addressCargoStart(line);
        if (cargoStart >= 0) {
            Piece original = new Piece(line, offset, length, roleHeader);
            Piece contactOnly = slice(original, 0, cargoStart);
            block.append(contactOnly.text(), contactOnly.offset(), contactOnly.sourceLength(), roleHeader);
            cargo.add(slice(original, cargoStart, line.length()));
            return;
        }
        String text = line.trim();
        var labeled = fields.matcher(text);
        boolean hasLabel = labeled.lookingAt();
        boolean cargoLabel = hasLabel && isCargoLabel(labeled.group());
        boolean contact = addressText(text) || rules.pattern("PHONE").matcher(text).find() || hasLabel && !cargoLabel;
        if (!text.isEmpty() && !contact && (cargoLabel || cargoEvidence(text))) {
            int trimStart = line.indexOf(text);
            boolean aligned = line.length() == length;
            cargo.add(new Piece(text, offset + (aligned ? trimStart : 0), aligned ? text.length() : length, roleHeader));
            if (cargoLabel) block.append(line, offset, length, roleHeader);
            else spans.add(new SourceSpan(offset, offset + length, "화물정보"));
        } else if (!text.isEmpty()) block.append(line, offset, length, roleHeader);
    }

    private static boolean isCargoLabel(String label) {
        return label.replaceAll("[\\s:：=]", "")
                .matches("상품명|품목|" + VALUE_LABEL + "|" + FEE_LABEL + "|박스수량|수량|운임구분|결제방식|박스규격|규격|배송요청사항|배송메모|신선식품|배송유형|특화배송");
    }

    private static final Pattern REGION = Pattern.compile(
            "^(?:서울(?:특별시|시)?|부산(?:광역시|시)?|대구(?:광역시|시)?|인천(?:광역시|시)?|광주(?:광역시|시)?|대전(?:광역시|시)?|울산(?:광역시|시)?|세종(?:특별자치시|시)?|경기(?:도)?|강원(?:특별자치도|도)?|충[북남]|충청[북남]도|전[북남]|전라[북남]도|전북특별자치도|경[북남]|경상[북남]도|제주(?:특별자치도|도)?)\\s+");
    private static final Pattern MASKED_ADDRESS = Pattern.compile(
            "^([가-힣0-9○●·. -]{1,80}?(?:대로|번길|로|길|읍|면|리|동|가)\\s*(?:산\\s*)?[0-9]{1,5}(?:\\s*-\\s*[0-9]{1,5})?)(?=$|[\\s,;(])(.*)$");
    private static final Pattern ADDRESS_NUMBER_EDGE = Pattern.compile(
            "(대로|번길|로|길|읍|면|리|동|가)(?=(?:산\\s*)?[0-9]{1,5}(?:\\s*-\\s*[0-9]{1,5})?$)");
    private static final Pattern REGION_SEARCH = Pattern.compile("(?:^|(?<=\\s))" + REGION.pattern().substring(1));
    private static final Pattern JOINED_UNITS = Pattern.compile("([0-9A-Za-z][동층호])(?=[A-Za-z]?[0-9])");
    private static final Pattern DETAIL_HINT = Pattern.compile(
            "(?:[A-Za-z]동|[0-9]\\s*[동층호]|지하|아파트|빌라|원룸|오피스텔|빌딩|주택|타워|맨션|하우스)");
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final Pattern EMBEDDED_NAME = Pattern.compile("^(.*?)\\s+([가-힣]{2,5})$");
    private static final Pattern LINE_PADDING = Pattern.compile("^[,;/\\s]+|[,;/\\s]+$");
    private static final Pattern POSTAL_AFTER_NAME = Pattern.compile("^(.*?)\\h*[（(]\\h*[0-9０-９]{5}\\h*[）)]\\h*");
    private static final Pattern NAME_SHAPE = Pattern.compile(
            "(?=.{1,160}$)(?=.*\\p{L})[\\p{L}\\p{M}\\p{N}\\h.·&’'()（）\\-]+");
    private static final Pattern HONORIFIC_NAME = Pattern.compile(".*\\h+(?:고객님|님|귀하|씨)$");

    static boolean nameShape(String value) {
        return NAME_SHAPE.matcher(value).matches();
    }

    static boolean structuredName(String text) {
        return nameShape(text) && (HONORIFIC_NAME.matcher(text).matches()
                || text.matches(".*[（(][\\p{L}\\p{M}\\h.·’'\\-]+[）)](?:\\h+(?:고객님|님|귀하|씨))?$"));
    }

    private static String nameBoundary(String text) {
        return text.strip().replaceFirst("^[:,;/]+\\h*|\\h*[:,;/]+$", "").strip();
    }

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
    private static final Pattern DETAIL = Pattern.compile(
            "(?i).*(?:[0-9]\\h*[동호층]|지하|아파트|원룸|빌라|오피스텔|상가|빌딩|건물|\\().*");

    record RecipientLine(String name, String phone, String base, String detail, String remainder,
                        boolean postal, boolean addressReview, boolean review, boolean gap, String cargo, boolean named) {
        boolean address() { return !base.isEmpty(); }
        boolean contact() { return !name.isEmpty() || !phone.isEmpty() || address(); }
        boolean hardAnchor() { return address() || !phone.isEmpty(); }
        boolean bareName() { return !name.isEmpty() && !hardAnchor(); }
    }

    boolean trailingProductCandidate(RecipientLine line, boolean nextCargo, boolean strongName) {
        if (!line.bareName() || line.named() || structuredName(line.name())) return false;
        int confidence = productScore(line.name());
        return nextCargo && confidence >= 2
                || (nextCargo || strongName) && confidence >= 1 && line.name().matches("[가-힣]{2}");
    }

    RecipientLine recipientLine(String raw) {
        String text = POSTAL_COLUMN.matcher(raw).replaceAll("($1)").strip();
        if (text.isEmpty() || isTableHeader(text))
            return new RecipientLine("", "", "", "", "", false, false, false, true, "", false);
        String cargo = BULLET.matcher(text).replaceFirst("");
        var narrative = cargo.length() <= 700 ? naturalProduct(cargo) : null;
        if (narrative != null && narrative.contactStart() == cargo.length())
            return new RecipientLine("", "", "", "", "", false, false, false, false, cargo, false);
        var label = fields.matcher(cargo);
        if (label.lookingAt() && isCargoLabel(label.group()))
            return new RecipientLine("", "", "", "", "", false, false, false, false, cargo, false);
        if (text.matches("^(?:[■●•*]\\h*)?화물\\h*정보\\h*[:：]?$"))
            return new RecipientLine("", "", "", "", "", false, false, false, true, "", false);
        boolean named = NAME_LABEL.matcher(text).find();
        boolean detailLabel = DETAIL_LABEL.matcher(text).find();
        text = DETAIL_LABEL.matcher(text).replaceFirst("");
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
        int split = addressCargoStart(text);
        String tail = split >= 0 ? text.substring(split).strip() : "";
        if (split >= 0) text = text.substring(0, split).stripTrailing();
        int addressAt = detailLabel ? -1 : addressStart(text, rules);
        if (addressAt < 0 && phone.isEmpty() && !named && !detailLabel && !addressText(text)
                && !DETAIL.matcher(text).matches() && (cargoEvidence(text) || productScore(text) >= 2))
            return new RecipientLine("", "", "", "", "", false, false, false, false, cargo, false);
        // A zip after a plausible name identifies the end of the name column, not an address token.
        var postalPrefix = POSTAL.matcher(text);
        if (postalPrefix.find() && (addressAt < 0 || postalPrefix.start() <= addressAt)
                && recipientName(text.substring(0, postalPrefix.start()).strip(), true, named)) {
            int afterPostal = addressStart(text.substring(postalPrefix.end()), rules);
            if (afterPostal >= 0) addressAt = postalPrefix.end() + afterPostal;
        }
        String head = addressAt < 0 ? text : text.substring(0, addressAt);
        var zip = POSTAL.matcher(head);
        boolean postal = zip.find();
        if (postal) head = zip.replaceAll(" ");
        head = head.strip();
        boolean possibleName = !detailLabel && recipientName(head, postal, named);
        String name = possibleName && (addressAt < 0 || addressAt > 0) ? head : "";
        String base = "", detail = "";
        boolean addressReview = false;
        if (addressAt >= 0) {
            String rawAddress = PickupAddress.plain(clean(text.substring(addressAt)));
            var matched = addressMatch(rawAddress);
            if (matched != null) {
                base = normalizedAddressBase(matched.group(1));
                detail = clean(matched.group(2));
                addressReview = PickupAddress.parse(base) == null;
            } else {
                base = rawAddress;
                addressReview = true;
            }
        } else if (!head.isEmpty() && !possibleName && (detailLabel || DETAIL.matcher(head).matches())) detail = head;
        String remainder = name.isEmpty() && detail.isEmpty() ? head : "";
        return new RecipientLine(name, phoneConflict ? "" : phone, base, detail, remainder, postal, addressReview,
                phoneConflict || (!head.isEmpty() && addressAt >= 0 && name.isEmpty()) || (named && name.isEmpty()), false, tail, named);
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

    private boolean recipientName(String text, boolean postal, boolean labeled) {
        String primary = text.replaceFirst("\\h*\\([^)]*\\)$", "");
        if (!PickupText.nameShape(text) || rules.context.nameExclude().contains(text)
                || (!labeled && (primary.matches(".*(?:아파트|빌라|빌딩|오피스텔|건물)$")
                        || !postal && (primary.matches(".*[가-힣]+(?:동|읍|면|리)\\s*$") && primary.contains(" ")
                        || ADDRESS_FRAGMENT.matcher(primary).find()
                        || primary.length() > 3 && DETAIL.matcher(primary).matches()))))
            return false;
        return !text.matches(".*(?:습니다|세요|할게요|부탁|주소|연락처|택배|배송)$");
    }

    private static String clean(String text) { return text.trim().replaceAll("^[,.;:：=\\s]+|[,.;:：=\\s]+$", ""); }
    private record RecipientPiece(String raw, int offset, RecipientLine line) {
        Piece piece(String text) {
            int start = raw.lastIndexOf(text);
            return start >= 0 ? new Piece(text, offset + start, text.length(), false)
                    : new Piece(text, offset, raw.length(), false);
        }
    }

    /** Resolve one role-free recipient equally for direct analysis and segmented lists. */
    private Result unlabeledRecipient(String source) {
        var entries = new java.util.ArrayList<RecipientPiece>();
        var split = LINE_BREAK.matcher(source);
        int start = 0;
        while (start < source.length()) {
            boolean more = split.find();
            String raw = source.substring(start, more ? split.start() : source.length());
            if (raw.length() > 800) return null;
            if (!rules.ignored(raw.strip()) && !FORM_INSTRUCTIONS.contains(raw.strip())) {
                RecipientLine line = recipientLine(raw);
                if (!line.gap()) entries.add(new RecipientPiece(raw, start, line));
            }
            start = more ? split.end() : source.length();
        }
        var values = new LinkedHashMap<String, String>();
        var uncertain = new HashSet<String>();
        var contactSpans = new java.util.ArrayList<SourceSpan>();
        var details = new java.util.LinkedHashSet<String>();
        int lastAnchor = -1, firstName = -1;
        for (int i = 0; i < entries.size(); i++) {
            RecipientLine line = entries.get(i).line();
            if (line.hardAnchor()) lastAnchor = i;
            if (firstName < 0 && !line.name().isEmpty()) firstName = i;
        }
        int nameAt = -1, best = 0;
        String name = "";
        boolean nameConflict = false;
        var cargo = new java.util.ArrayList<Piece>();
        for (int i = 0; i < entries.size(); i++) {
            RecipientPiece entry = entries.get(i);
            RecipientLine line = entry.line();
            if (line.address()) {
                // The address reader can join a province/city fragment with a separate road line.
                if (line.addressReview() && !line.base().matches(".*[0-9].*")) return null;
                if (values.containsKey("r기본주소") && !values.get("r기본주소").equals(line.base())) return null;
                values.put("r기본주소", line.base());
                int end = line.cargo().isEmpty() ? entry.raw().length() : entry.raw().lastIndexOf(line.cargo());
                if (end >= 0) contactSpans.add(new SourceSpan(entry.offset(), entry.offset() + end, "r기본주소"));
                if (line.addressReview()) uncertain.add("r기본주소");
            }
            if (!line.phone().isEmpty()) {
                if (values.containsKey("r전화번호1") && !values.get("r전화번호1").equals(line.phone())) return null;
                values.put("r전화번호1", line.phone());
                var numbers = rules.pattern("PHONE").matcher(entry.raw());
                while (numbers.find()) if (line.phone().equals(normalizedPhone(numbers.group().replaceAll("\\h", " ")))) {
                    contactSpans.add(new SourceSpan(entry.offset() + numbers.start(), entry.offset() + numbers.end(), "r전화번호1"));
                    break;
                }
            }
            if (!line.detail().isEmpty())
                details.add(line.address() ? line.detail() : JOINED_UNITS.matcher(line.detail()).replaceAll("$1 "));
            if (line.review()) uncertain.add("r상세주소");
            if (!line.cargo().isEmpty()) cargo.add(entry.piece(line.cargo()));
            if (line.name().isEmpty()) continue;
            int rank = line.named() ? 6 : line.hardAnchor() ? 5 : structuredName(line.name()) ? 4
                    : i > lastAnchor && firstName != i ? 1 : 2;
            if (rank > best) {
                best = rank;
                name = line.name();
                nameAt = i;
                nameConflict = false;
            } else if (rank == best && !name.equals(line.name())) nameConflict = true;
        }
        boolean address = values.containsKey("r기본주소"), phone = values.containsKey("r전화번호1");
        if (!address || (!phone && name.isEmpty()) || nameConflict) return null;
        if (!name.isEmpty()) {
            values.put("r이름", name);
            contactSpans.add(entries.get(nameAt).piece(name).span("r이름"));
        }
        spans.addAll(contactSpans);

        var labels = new ContactBlock();
        var inferred = new LinkedHashMap<String, String>();
        var inferredUncertain = new HashSet<String>();
        for (Piece piece : cargo) {
            if (fields.matcher(piece.text()).lookingAt())
                labels.append(piece.text(), piece.offset(), piece.sourceLength(), false);
            if (productScore(piece.text()) >= 2) add(inferred, inferredUncertain, "상품명", piece.text());
            else readCargo(piece.text(), inferred, inferredUncertain);
        }
        readCargoLabels(labels, values, uncertain);
        mergeCargo(values, uncertain, inferred, inferredUncertain);

        String trailingProduct = null;
        for (int i = 0; i < entries.size(); i++) {
            RecipientLine line = entries.get(i).line();
            if (i != nameAt && nameAt >= 0 && phone && i > lastAnchor && line.bareName()
                    && !line.named() && productScore(line.name()) >= 1) {
                // A trailing noun followed by a cargo line is evidence of a product, not a
                // separate recipient: the contact already supplied name, address and phone.
                boolean trailer = i + 1 < entries.size() && !entries.get(i + 1).line().cargo().isEmpty()
                        || i > 0 && !entries.get(i - 1).line().cargo().isEmpty();
                // A short unadorned noun at the end can also be the entire cargo description
                // when the already-chosen contact name is strongly supported.
                trailer |= best >= 4 && i == entries.size() - 1 && line.name().matches("[가-힣]{2}");
                if (trailer && (trailingProduct == null || trailingProduct.equals(line.name()))) trailingProduct = line.name();
                else uncertain.add("r상세주소");
            } else if (!line.remainder().isEmpty() && line.cargo().isEmpty() && !line.postal()
                    && !line.review() && !line.remainder().matches("[\\p{Punct}\\s]+")) {
                // The unknown text remains in the input; it is not safe to promote it to address detail.
                uncertain.add("r상세주소");
            }
        }
        if (trailingProduct != null && !values.containsKey("상품명") && !uncertain.contains("상품명"))
            values.put("상품명", trailingProduct);
        if (!details.isEmpty()) values.put("r상세주소", String.join(" ", details));
        return new Result(values, uncertain, Map.of(), true, false, java.util.List.copyOf(spans), java.util.List.copyOf(diagnostics));
    }

    private record NameCandidate(String value, String type, Piece piece) {}
    private record LooseParty(Map<String, String> fields, Set<String> uncertain, boolean ambiguous,
                              java.util.List<Piece> leftovers) {}

    private LooseParty readContact(ContactBlock block, String role, boolean explicit) {
        String base = block.text.toString();
        var party = new LinkedHashMap<String, String>();
        var warnings = new HashSet<String>();
        var candidates = new java.util.ArrayList<NameCandidate>();
        var leftovers = new java.util.ArrayList<Piece>();
        var primary = new java.util.LinkedHashSet<String>();
        var inlineSecondary = new java.util.LinkedHashSet<String>();
        var addresses = new java.util.LinkedHashSet<String>();
        var details = new java.util.ArrayList<String>();
        boolean contactContext = hasLooseContactContext(base);
        String pendingAddress = "";
        var segments = contactSegments(block);
        for (int index = 0; index < segments.size(); index++) {
            Piece piece = segments.get(index);
            String line = trimPart(piece.text());
            if (line.isEmpty() || line.length() > 240) continue;
            var label = fields.matcher(line);
            String key = "";
            if (label.lookingAt()) {
                key = label.group().replaceAll("[\\s:：=]", "");
                line = trimPart(line.substring(label.end()));
                if (rules.companyLabel(key)) key = "이름";
                if (key.matches("성명|이름") && !rules.pattern("PHONE").matcher(line).find()
                        && !POSTAL_AFTER_NAME.matcher(line).find()) {
                    if (!line.isEmpty()) candidates.add(new NameCandidate(line, "label", piece));
                    continue;
                }
                if (key.equals("상세주소")) {
                    if (!line.isEmpty()) {
                        details.add(line);
                        spans.add(piece.span(role + "상세주소"));
                    }
                    continue;
                }
                if (!key.matches("성명|이름|기본주소|주소|전화번호[12]?|연락처[12]?|휴대폰")) continue;
            }
            boolean addressLabel = key.matches("기본주소|주소");
            boolean phoneLabel = key.matches("전화번호[12]?|연락처[12]?|휴대폰");
            var phones = rules.pattern("PHONE").matcher(line);
            var rest = new StringBuffer();
            var numbers = new java.util.LinkedHashSet<String>();
            boolean phoneBeforeName = false;
            while (phones.find()) {
                String digits = normalizedPhone(phones.group());
                if (!digits.isEmpty()) {
                    if (numbers.isEmpty()) phoneBeforeName = line.substring(0, phones.start()).matches("[\\h(（,.:;]*");
                    numbers.add(digits);
                    phones.appendReplacement(rest, " ");
                }
            }
            phones.appendTail(rest);
            String originalContact = numbers.isEmpty() ? line : nameBoundary(rest.toString().replaceAll("[（(]\\h*[）)]", ""));
            String remaining = numbers.isEmpty() ? line : trimContactPart(rest.toString().replaceAll(" {2,}", " "));
            boolean labeledName = key.matches("성명|이름");
            String nameType = labeledName ? "label" : piece.roleHeader() ? "role" : "phoneLine";
            boolean trustedName = labeledName || piece.roleHeader();
            boolean postalName = false;
            var postal = POSTAL_AFTER_NAME.matcher(originalContact);
            if (!addressLabel && !phoneLabel && postal.find() && nameShape(postal.group(1).strip())
                    && !REGION.matcher(originalContact).find()
                    && (postal.end() == originalContact.length()
                    || REGION.matcher(originalContact.substring(postal.end())).find())) {
                candidates.add(new NameCandidate(postal.group(1).strip(), nameType, piece));
                remaining = originalContact.substring(postal.end());
                postalName = true;
            }
            if (!postalName && !addressLabel && !phoneLabel && !REGION_SEARCH.matcher(remaining).find()
                    && (structuredName(originalContact)
                    || trustedName && (!phoneBeforeName || !originalContact.endsWith("."))
                            && nameShape(originalContact) && !cargoEvidence(originalContact)
                            && !originalContact.matches(".*(?:입니다|습니다|세요|주소|연락처)$")
                            && (!DETAIL_HINT.matcher(originalContact).find() || originalContact.matches(".*(?:상사|물류|회사|유통|주식회사|센터|상회|상점|부동산|마트|상가)$")))
                    && (trustedName || !numbers.isEmpty() || contactContext)) {
                candidates.add(new NameCandidate(originalContact, nameType, piece));
                remaining = "";
            }
            var area = REGION_SEARCH.matcher(remaining);
            if (area.find() && area.start() > 0) {
                var rawArea = REGION_SEARCH.matcher(originalContact);
                String candidate = nameBoundary(rawArea.find() && rawArea.start() > 0
                        ? originalContact.substring(0, rawArea.start()) : remaining.substring(0, area.start()));
                if (contactName(candidate) || structuredName(candidate)
                        || trustedName && nameShape(candidate) && !cargoEvidence(candidate)) {
                    candidates.add(new NameCandidate(candidate, nameType, piece));
                    remaining = remaining.substring(area.start());
                }
            }
            boolean addressLine = addressLabel || REGION.matcher(remaining).find()
                    || explicit && !DETAIL_HINT.matcher(remaining).find()
                    && rules.pattern("ADDRESS").matcher(remaining).matches();
            String[] aroundPhone = remaining.split("\\s+");
            boolean twoNames = aroundPhone.length == 2 && looseName(aroundPhone[0]) && looseName(aroundPhone[1]);
            if (!numbers.isEmpty() && (phoneLabel || labeledName || addressLine || remaining.isEmpty() || looseName(remaining)
                    || contactName(remaining)
                    || twoNames || DETAIL_HINT.matcher(remaining).find())) {
                spans.add(piece.span(role + "전화번호"));
                if (key.endsWith("2") && numbers.size() == 1) {
                    add(party, warnings, role + "전화번호2", numbers.iterator().next());
                } else if (explicit && numbers.size() == 2 && !twoNames) {
                    var pair = numbers.iterator();
                    primary.add(pair.next());
                    inlineSecondary.add(pair.next());
                } else primary.addAll(numbers);
                if (twoNames && !explicit) {
                    candidates.add(new NameCandidate(aroundPhone[0], nameType, piece));
                    candidates.add(new NameCandidate(aroundPhone[1], nameType, piece));
                } else if (addressLine || DETAIL_HINT.matcher(remaining).find()) {
                    var trailingNames = new HashSet<String>();
                    remaining = splitTrailingName(remaining, trailingNames);
                    for (String name : trailingNames) candidates.add(new NameCandidate(name, nameType, piece));
                } else if (contactName(remaining)) {
                    candidates.add(new NameCandidate(remaining, nameType, piece));
                }
            } else if (phoneLabel) {
                warnings.add(role + (key.endsWith("2") ? "전화번호2" : "전화번호1"));
                continue;
            } else if (numbers.isEmpty() && !remaining.isEmpty() && (looseName(remaining) || explicit && contactName(remaining)) && !addressLine) {
                // An unlabeled, isolated Korean word can be a product or greeting.
                // Use it only when the message also provides a phone or address.
                if (contactContext || explicit) {
                    boolean adjacent = phoneOnly(segments, index - 1) || phoneOnly(segments, index + 1);
                    String type = piece.roleHeader() ? "role" : adjacent ? "adjacentPhone" : "standalone";
                    if (!explicit || !type.equals("standalone") || productScore(remaining) < 2)
                        candidates.add(new NameCandidate(remaining, type, piece));
                }
            }
            if (addressLine && !remaining.isEmpty()) {
                spans.add(piece.span(role + "기본주소"));
                if (!pendingAddress.isEmpty()) {
                    addresses.add(pendingAddress);
                    pendingAddress = "";
                }
                if (!addLooseAddress(remaining, addresses, details)) pendingAddress = remaining;
            } else if (!pendingAddress.isEmpty() && !remaining.isEmpty() && !DETAIL_HINT.matcher(remaining).find()
                    && addLooseAddress(pendingAddress + " " + remaining, addresses, details)) {
                spans.add(piece.span(role + "기본주소"));
                pendingAddress = "";
            } else if (!remaining.isEmpty() && DETAIL_HINT.matcher(remaining).find() && !addresses.isEmpty()
                    && !looseName(remaining)) {
                if (details.size() < 8) details.add(remaining);
                spans.add(piece.span(role + "상세주소"));
            } else if (!remaining.isEmpty() && DETAIL_HINT.matcher(remaining).find() && !pendingAddress.isEmpty()) {
                if (details.size() < 8) details.add(remaining);
                spans.add(piece.span(role + "상세주소"));
            } else if (key.isEmpty() && numbers.isEmpty() && !addressLine && !piece.roleHeader()) {
                leftovers.add(piece);
            }
        }
        var names = chooseNames(candidates, role, explicit);
        var namePieces = new HashSet<Piece>();
        for (NameCandidate candidate : candidates) {
            if (!candidate.type().equals("standalone") || names.contains(candidate.value())) namePieces.add(candidate.piece());
        }
        leftovers.removeIf(namePieces::contains);
        boolean ambiguous = primary.size() > 1 || names.size() > 1
                || addresses.size() + (pendingAddress.isEmpty() ? 0 : 1) > 1;
        if (!explicit && ambiguous)
            return new LooseParty(java.util.Collections.emptyMap(), java.util.Collections.emptySet(), true, java.util.List.of());
        if (names.size() == 1) add(party, warnings, role + "이름", names.iterator().next());
        else if (names.size() > 1) warnings.add(role + "이름");
        if (primary.size() == 1) {
            warnings.remove(role + "전화번호1");
            add(party, warnings, role + "전화번호1", primary.iterator().next());
        } else if (primary.size() > 1) warnings.add(role + "전화번호1");
        for (String phone : inlineSecondary) add(party, warnings, role + "전화번호2", phone);
        String addressField = role + "기본주소";
        if (addresses.size() == 1 && pendingAddress.isEmpty()) add(party, warnings, addressField, addresses.iterator().next());
        else if (!addresses.isEmpty() || !pendingAddress.isEmpty()) {
            if (addresses.isEmpty()) party.put(addressField, pendingAddress);
            warnings.add(addressField);
        }
        if (!details.isEmpty() && (party.containsKey(addressField)
                || fields.matcher(base).find())) {
            String detail = String.join(" ", new java.util.LinkedHashSet<>(details));
            party.put(role + "상세주소", JOINED_UNITS.matcher(detail).replaceAll("$1 "));
        }
        if (primary.isEmpty() || addresses.isEmpty() || names.size() != 1)
            leftovers.removeIf(piece -> productScore(piece.text().trim()) < 2);
        return new LooseParty(party, warnings, ambiguous, leftovers);
    }

    private java.util.Set<String> chooseNames(java.util.List<NameCandidate> candidates, String role, boolean explicit) {
        var names = new java.util.LinkedHashSet<String>();
        var order = new java.util.ArrayList<String>(rules.context.nameOrder());
        order.remove("role");
        order.add(Math.min(Math.max(0, order.indexOf("label") + 1), order.size()), "role");
        int best = order.size();
        for (NameCandidate candidate : candidates) {
            if (rules.context.nameExclude().contains(candidate.value())) continue;
            int rank = explicit ? order.indexOf(candidate.type()) : 0;
            best = Math.min(best, rank);
        }
        for (NameCandidate candidate : candidates) {
            boolean excluded = rules.context.nameExclude().contains(candidate.value());
            int rank = explicit ? order.indexOf(candidate.type()) : 0;
            boolean leading = !excluded && rank == best;
            if (diagnostics.size() < 96) diagnostics.add(role + " 이름 후보 · " + candidate.type()
                    + " · 우선순위 " + (rank + 1) + (excluded ? " · 제외 규칙" : leading ? " · 최상위" : " · 낮은 우선순위"));
            if (leading) {
                names.add(candidate.value());
                spans.add(candidate.piece().span(role + "이름", candidate.value()));
            }
        }
        if (names.size() > 1) diagnostics.add(role + " 이름 확인 필요 · 같은 우선순위 후보 충돌");
        return names;
    }

    private boolean phoneOnly(java.util.List<Piece> pieces, int index) {
        if (index < 0 || index >= pieces.size()) return false;
        String line = pieces.get(index).text().trim().replaceFirst("^(?:전화번호[12]?|연락처[12]?|휴대폰)\\s*[:：=]?\\s*", "");
        return rules.pattern("PHONE").matcher(line).replaceFirst("").matches("[\\s().,]*")
                && rules.pattern("PHONE").matcher(line).find();
    }

    private java.util.List<Piece> contactSegments(ContactBlock block) {
        var lines = new java.util.ArrayList<Piece>();
        for (Piece piece : block.pieces) {
            String line = piece.text();
            if (!piece.roleHeader() && productScore(trimContactPart(line)) >= 2) {
                lines.add(piece);
                continue;
            }
            var labels = fields.matcher(line);
            int start = 0;
            while (labels.find()) {
                if (labels.start() > start) lines.add(slice(piece, start, labels.start()));
                start = labels.start();
            }
            lines.add(slice(piece, start, line.length()));
        }
        return lines;
    }

    private static Piece slice(Piece piece, int start, int end) {
        if (piece.text().length() != piece.sourceLength())
            return new Piece(piece.text().substring(start, end), piece.offset(), piece.sourceLength(), start == 0 && piece.roleHeader());
        return new Piece(piece.text().substring(start, end), piece.offset() + start, end - start, start == 0 && piece.roleHeader());
    }

    private static String trimContactPart(String text) {
        return text.trim().replaceAll("^[.,;:/()\\[\\]\\s]+|[.,;:/()\\[\\]\\s]+$", "");
    }

    private boolean contactName(String text) {
        if (rules.context.nameExclude().contains(text)) return false;
        if (rules.context.nameInclude().contains(text)) return true;
        if (looseName(text)) return true;
        return text.length() <= 64 && !DETAIL_HINT.matcher(text).find() && !REGION.matcher(text).find()
                && !text.matches(".*(?:요|니다|세요|번호)$|(?i:order|invoice|tracking|reference|ref|phone|call|tel|hello|hi)")
                && text.matches("[\\p{L}][\\p{L} '\\-]{1,63}")
                && (text.matches(".*[A-Za-z].*") || text.matches("[가-힣]{6,12}") || text.matches(".*(?:상사|물류|회사|유통|주식회사|센터|상회|상점)$"));
    }

    private boolean hasLooseContactContext(String base) {
        for (String line : LINE_BREAK.split(base)) {
            if (REGION.matcher(line.trim()).find() || rules.pattern("PHONE").matcher(line).find()) return true;
        }
        return false;
    }

    private boolean looseName(String value) {
        return value.length() >= 2 && value.length() <= 5
                && rules.pattern("PERSON_NAME").matcher(value).matches()
                && !DETAIL_HINT.matcher(value).find()
                && !value.matches(".*(?:요|니다|세요|번호)$|선불|착불|현불|택배|배송|기사님|감사|안녕|주소|연락처|수량|상자|보내는분|받는분");
    }

    private String splitTrailingName(String text, Set<String> names) {
        var suffix = EMBEDDED_NAME.matcher(text);
        if (suffix.matches() && looseName(suffix.group(2))) {
            String address = suffix.group(1);
            if (DETAIL_HINT.matcher(address).find() || address.matches(".*[0-9]$")) {
                names.add(suffix.group(2));
                return address;
            }
        }
        return text;
    }

    private java.util.regex.Matcher addressMatch(String raw) {
        var address = rules.pattern("ADDRESS").matcher(raw);
        if (address.matches()) return address;
        address = MASKED_ADDRESS.matcher(raw);
        return address.matches() ? address : null;
    }

    private String normalizedAddressBase(String value) {
        return rules.normalizeAddress(ADDRESS_NUMBER_EDGE.matcher(value.trim()).replaceAll("$1 "));
    }

    private boolean addLooseAddress(String raw, Set<String> addresses, java.util.List<String> details) {
        var address = addressMatch(raw);
        if (address == null) return false;
        addresses.add(normalizedAddressBase(address.group(1)));
        String detail = trimPart(address.group(2));
        if (!detail.isEmpty()) details.add(detail);
        return true;
    }

    private static String trimPart(String text) {
        return LINE_PADDING.matcher(text.trim()).replaceAll("");
    }

    private String paymentOf(String line) {
        String phrase = rules.paymentPhrase(line);
        if (phrase != null) return phrase;
        if (rules.pattern("PAYER_RECEIVER").matcher(line).matches()) return "착불";
        if (rules.pattern("PAYER_SENDER").matcher(line).matches()) return "선불";
        var aliases = PAYMENT_ALIAS.matcher(line);
        String alias = null;
        while (aliases.find()) {
            String value = aliases.group().startsWith("수취인") ? "착불" : "선불";
            if (alias != null && !alias.equals(value)) return null;
            alias = value;
        }
        var found = rules.pattern("PAYMENT_SUFFIX").matcher(line);
        if (!found.find()) return alias;
        String first = found.group(1).replace("현불", "선불");
        if (alias != null && !alias.equals(first)) return null;
        while (found.find()) if (!first.equals(found.group(1).replace("현불", "선불"))) return null;
        return first;
    }

    private boolean cargoEvidence(String text) {
        return weightPattern.matcher(text).find() || pricePattern.matcher(text).find() || BOX_COUNT.matcher(text).find()
                || freightPattern.matcher(text).find() || paymentOf(text) != null
                || rules.pattern("COUNT").matcher(text).matches() || UNSPECIFIED_PRICE.matcher(text).find();
    }

    /**
     * A confirmed address owns its base and detail. A trailing, independently valid cargo phrase
     * owns only its original suffix. Prefer the rule dictionary or an explicit textual boundary
     * over guessing where a building/business name ends.
     */
    int addressCargoStart(String line) {
        if (line.length() > 400 || !cargoEvidence(line)) return -1;
        var region = REGION_SEARCH.matcher(line);
        int minimum;
        if (region.find()) {
            var address = addressMatch(line.substring(region.start()));
            if (address == null) return -1;
            minimum = region.start() + address.end(1);
        } else {
            var detail = ADDRESS_FRAGMENT.matcher(line.stripLeading());
            if (!detail.find() || !DETAIL_HINT.matcher(detail.group()).find()) return -1;
            minimum = line.length() - line.stripLeading().length() + detail.end();
        }
        int best = -1, bestScore = 0;
        for (int i = minimum; i < line.length() - 1; i++) {
            char boundary = line.charAt(i);
            if (!Character.isWhitespace(boundary) && boundary != ';' && boundary != '|') continue;
            int start = i + 1;
            if (Character.isWhitespace(line.charAt(start))) continue;
            String suffix = line.substring(start).stripTrailing();
            if (rules.pattern("PHONE").matcher(suffix).find() || fields.matcher(suffix).lookingAt()) continue;
            var result = new LinkedHashMap<String, String>();
            var uncertain = new HashSet<String>();
            readCargo(suffix, result, uncertain);
            String product = result.getOrDefault("상품명", "");
            int score = productScore(product);
            boolean startsWithProduct = !product.isEmpty() && suffix.startsWith(product);
            if (startsWithProduct && (result.containsKey("화물가액") || result.containsKey("운임")
                    || result.containsKey("화물중량") || result.containsKey("박스 수량"))) {
                if (score < 2 && boundary != '\t' && boundary != ';' && boundary != '|') continue;
                score += 2;
            } else if (product.isEmpty() && result.containsKey("운임")
                    && (freightPattern.matcher(suffix).matches() || postfixFreight.matcher(suffix).matches())) {
                score = 1;
            } else continue;
            if (score > bestScore || score == bestScore && score >= 4) {
                bestScore = score;
                best = start;
            }
        }
        return best;
    }

    private int productScore(String text) {
        if (!ITEM_CANDIDATE.matcher(text).matches() || rules.context.productExclude().contains(text)
                || fields.matcher(text).lookingAt() || REGION_SEARCH.matcher(text).find()
                || DETAIL_HINT.matcher(text).find() || sections.matcher(text).find()
                || rules.context.addressTerms().stream().anyMatch(text::contains)
                || rules.context.conversationSuffixes().stream().anyMatch(text::endsWith)
                || text.matches(".*(?:요|니다|세요|주소|번호)$")) return 0;
        if (rules.context.products().contains(text)) return 3;
        if (rules.context.productSuffixes().stream().anyMatch(suffix -> text.length() > suffix.length()
                && text.endsWith(suffix))) return 2;
        return 1;
    }

    private void resolveProduct(java.util.List<Piece> leftovers, Map<String, String> values, Set<String> uncertain) {
        if (values.keySet().stream().noneMatch(key -> key.endsWith("전화번호1") || key.endsWith("기본주소"))) return;
        var choices = new LinkedHashMap<String, Piece>();
        var occupied = new java.util.BitSet();
        for (SourceSpan span : spans) occupied.set(span.start(), span.end());
        int best = 0;
        for (Piece piece : leftovers) {
            String text = trimContactPart(piece.text());
            if (text.isEmpty()) continue;
            int firstOccupied = occupied.nextSetBit(piece.offset());
            if (firstOccupied >= 0 && firstOccupied < piece.offset() + piece.sourceLength()) continue;
            int score = productScore(text);
            if (diagnostics.size() < 96) diagnostics.add(score == 0
                    ? "잔여 문자열 · 상품 후보 제외 (형식·대화·주소·금지어)"
                    : "잔여 문자열 · 상품 후보 신뢰도 " + score);
            if (score == 0 || score < best) continue;
            if (score > best) choices.clear();
            best = score;
            choices.putIfAbsent(text, piece);
        }
        if (choices.isEmpty()) return;
        if (choices.size() > 1 || best < rules.context.minProductScore()) {
            uncertain.add("상품명");
            diagnostics.add(choices.size() > 1 ? "상품명 확인 필요 · 같은 신뢰도 후보 충돌" : "상품명 확인 필요 · 신뢰도 미달");
            return;
        }
        var chosen = choices.entrySet().iterator().next();
        values.put("상품명", chosen.getKey());
        spans.add(chosen.getValue().span("상품명", chosen.getKey()));
    }

    private void readCargo(String line, Map<String, String> values, Set<String> uncertain) {
        var label = fields.matcher(line);
        String explicit = "";
        if (label.lookingAt()) {
            explicit = label.group().replaceAll("[\\s:：=]", "");
            if (explicit.matches("배송요청사항|배송메모|박스규격|규격|" + VALUE_LABEL + "|" + FEE_LABEL)) return;
            line = line.substring(label.end()).trim();
        }
        if (line.matches("선불\\s*/\\s*착불")) return;
        var fee = freightPattern.matcher(line);
        var remainder = new StringBuffer();
        boolean recognizedFee = false;
        while (fee.find()) {
            recognizedFee = true;
            if (fee.group("labeled") != null) {
                readLabeledFare(fee.group("labeled"), values, uncertain);
                fee.appendReplacement(remainder, " ");
            } else {
                add(values, uncertain, "운임", amountOf(fee.group("fee")));
                fee.appendReplacement(remainder, " " + fee.group("mode") + " ");
            }
        }
        fee.appendTail(remainder);
        String text = remainder.toString();
        String payment = paymentOf(text);
        if (payment != null && !explicit.matches("운임구분|결제방식")) add(values, uncertain, "운임구분", payment);
        if (!recognizedFee && explicit.isEmpty()) {
            var postfix = postfixFreight.matcher(text);
            if (postfix.find()) {
                String amount = PickupFare.digits(amountOf(postfix.group(1)));
                // Below the permitted declared-value minimum, an amount paired with a payment
                // mode is freight, not a shipment valuation. Do not guess for larger unlabeled amounts.
                if (!amount.isEmpty() && amount.length() < 5) {
                    add(values, uncertain, "운임", amount);
                    text = text.substring(0, postfix.start()) + " " + postfix.group(2);
                }
            }
        }

        var weight = weightPattern.matcher(text);
        while (weight.find()) {
            var kg = new java.math.BigDecimal(weight.group(1));
            if (rules.context.grams().stream().anyMatch(unit -> unit.equalsIgnoreCase(weight.group(2)))) kg = kg.movePointLeft(3);
            add(values, uncertain, "화물중량", kg.signum() > 0 ? kg.stripTrailingZeros().toPlainString() : "");
        }
        text = weight.replaceAll(" ");
        var prices = pricePattern.matcher(text);
        if (explicit.isEmpty() && (UNSPECIFIED_PRICE.matcher(text).find()
                || pricePattern.matcher(trimPart(PAYMENT_WORD.matcher(text).replaceAll(" "))).matches())) {
            mark("화물가액", values, uncertain);
        } else if (!explicit.matches("화물가액|물품가액")) {
            while (prices.find()) add(values, uncertain, "화물가액", amountOf(prices.group()));
        }
        text = prices.replaceAll(" ");
        var boxes = BOX_COUNT.matcher(text);
        if (!explicit.matches("박스수량|수량")) {
            boolean found = false;
            while (boxes.find()) {
                add(values, uncertain, "박스 수량", quantityOf(boxes.group(1) != null ? boxes.group(1) : boxes.group(2)));
                found = true;
            }
            if (!found) {
                var legacy = rules.pattern("COUNT").matcher(text.trim());
                if (legacy.matches()) add(values, uncertain, "박스 수량", quantityOf(legacy.group(1)));
            }
        }
        text = boxes.replaceAll(" ");
        String name = trimPart(ITEM_COUNT.matcher(PAYMENT_WORD.matcher(text).replaceAll(" "))
                .replaceAll(" ").replaceAll("\\s{2,}", " "));
        boolean itemSignal = weightPattern.matcher(line).find() || pricePattern.matcher(line).find()
                || BOX_COUNT.matcher(line).find() || rules.pattern("COUNT").matcher(line).find();
        if (itemSignal && explicit.isEmpty() && ITEM_CANDIDATE.matcher(name).matches()
                && !name.matches(".*(?:금액|가격|비용|택배비|배송비|운임|정정|변경|재요청)$")) {
            add(values, uncertain, "상품명", name);
        }
    }

    private String quantityOf(String text) {
        String raw = rules.quantityUnit().matcher(text.replaceAll("\\s", "")).replaceFirst("");
        int index = rules.quantityIndex(raw);
        if (index >= 0) return Integer.toString(index + 1);
        return raw.matches("[1-9][0-9]{0,3}") ? raw : "";
    }

    private String amountOf(String input) {
        String compact = input.replaceAll("[,\\s]", "");
        String moneyUnit = rules.context.moneyUnits().stream()
                .filter(compact::endsWith).max(java.util.Comparator.comparingInt(String::length)).orElse("");
        if (!moneyUnit.isEmpty() && !moneyUnit.equals("원")) {
            input = compact.substring(0, compact.length() - moneyUnit.length()) + "원";
        }
        String text = input.replaceAll("[,\\s]", "");
        if (text.matches("[0-9]{1,6}천원")) {
            long won = Long.parseLong(text.substring(0, text.length() - 2)) * 1000;
            return won <= 999999999 ? Long.toString(won) : "";
        }
        int man = text.indexOf('만');
        if (man > 0 && text.substring(0, man).matches("[0-9]{1,9}(?:\\.[0-9]{1,4})?")) {
            String tail = text.substring(man + 1).replaceFirst("원$", "");
            java.math.BigDecimal cents = java.math.BigDecimal.ZERO;
            if (tail.matches("[0-9]{1,3}천")) cents = new java.math.BigDecimal(tail.substring(0, tail.length() - 1)).movePointRight(3);
            else if (!tail.isEmpty()) {
                String parsedTail = amountOf(tail + "원");
                if (parsedTail.isEmpty()) return "";
                cents = new java.math.BigDecimal(parsedTail);
            }
            String amount = new java.math.BigDecimal(text.substring(0, man)).movePointRight(4).add(cents)
                    .stripTrailingZeros().toPlainString();
            return amount.matches("[0-9]{1,9}") ? amount : "";
        }
        if (text.matches("[0-9]{1,9}원?")) return text.replace("원", "");
        var match = rules.pattern("MONEY").matcher(input.trim());
        if (!match.matches()) return "";
        String value = match.group(1).replace(",", "");
        long amount;
        if (value.matches("[0-9]{1,9}")) {
            amount = Long.parseLong(value);
        } else if (value.matches("[일이삼사오육칠팔구십백천]+")) {
            int pending = 0;
            amount = 0;
            for (char c : value.toCharArray()) {
                int digit = "일이삼사오육칠팔구".indexOf(c) + 1;
                if (digit != 0) pending = digit;
                else {
                    int unit = c == '십' ? 10 : c == '백' ? 100 : 1000;
                    amount += (pending == 0 ? 1 : pending) * unit;
                    pending = 0;
                }
            }
            amount += pending;
        } else return "";
        if (match.group(2) != null) amount *= 10000;
        return amount <= 999999999 ? Long.toString(amount) : "";
    }

    private void applyChange(String line, Map<String, String> values, Set<String> uncertain,
                                    Map<String, Change> changes) {
        var pay = rules.pattern("PAY_CHANGE").matcher(line);
        var count = rules.pattern("COUNT_CHANGE").matcher(line);
        if (pay.find()) corrected("운임구분", pay.group(1).replace("현불", "선불"), pay.group(2).replace("현불", "선불"), values, uncertain, changes);
        else if (paymentOf(line) != null) corrected("운임구분", "", paymentOf(line), values, uncertain, changes);
        if (count.find()) corrected("박스 수량", quantityOf(count.group(1)), quantityOf(count.group(2)), values, uncertain, changes);
        else if (rules.pattern("COUNT").matcher(line).find()) {
            var quantity = rules.pattern("COUNT").matcher(line);
            if (quantity.find()) {
                String next = quantityOf(quantity.group(1));
                if (!quantity.find()) corrected("박스 수량", "", next, values, uncertain, changes);
                else mark("박스 수량", values, uncertain);
            }
        }
        if (line.matches(".*" + VALUE_LABEL + ".*") && !addressText(line)) {
            var money = pricePattern.matcher(line);
            if (money.find()) {
                String old = amountOf(money.group());
                if (!money.find()) corrected("화물가액", "", old, values, uncertain, changes);
                else corrected("화물가액", old, amountOf(money.group()), values, uncertain, changes);
            }
        }
        applyPartyChange(line, rules.pattern("PHONE"), true, values, uncertain, changes);
        applyPartyChange(line, rules.pattern("ROOM"), false, values, uncertain, changes);
    }

    private void applyPartyChange(String line, Pattern pattern, boolean phone, Map<String, String> values,
                                         Set<String> uncertain, Map<String, Change> changes) {
        var terms = pattern.matcher(line);
        if (!terms.find()) return;
        String first = phone ? normalizedPhone(terms.group()) : terms.group().replaceAll("\\s+", "");
        int firstEnd = terms.end();
        String before = "";
        String after = first;
        if (terms.find()) {
            if (!rules.pattern("CHANGE").matcher(line.substring(firstEnd, terms.start())).find() || terms.group().isEmpty()) return;
            before = first;
            after = phone ? normalizedPhone(terms.group()) : terms.group().replaceAll("\\s+", "");
        }
        if (after.isEmpty() || terms.find()) return;
        var roleMatch = sections.matcher(line);
        String role = roleMatch.find() ? roleMatch.group(1) != null ? "s" : "r" : "";
        if (roleMatch.find()) role = "";
        String suffix = phone ? line.matches(".*(?:전화번호|연락처)\\s*2.*") ? "전화번호2" : "전화번호1" : "상세주소";
        if (role.isEmpty() && !before.isEmpty()) {
            var matches = new java.util.ArrayList<String>();
            for (String candidate : new String[]{"s", "r"}) {
                for (String field : phone ? new String[]{"전화번호1", "전화번호2"} : new String[]{"상세주소"}) {
                    String existing = values.getOrDefault(candidate + field, "");
                    if (phone ? existing.equals(before) : unitPattern(before).matcher(existing).find()) matches.add(candidate + field);
                }
            }
            if (matches.size() == 1) {
                role = matches.get(0).substring(0, 1);
                suffix = matches.get(0).substring(1);
            }
        }
        if (role.isEmpty()) {
            uncertain.add("s" + suffix);
            uncertain.add("r" + suffix);
            return;
        }
        String key = role + suffix;
        if (phone) corrected(key, before, after, values, uncertain, changes);
        else {
            String current = values.getOrDefault(key, "");
            Pattern unit = before.isEmpty() ? Pattern.compile("(?<!\\d)\\d{1,5}\\s*" + after.substring(after.length() - 1))
                    : unitPattern(before);
            var existing = unit.matcher(current);
            if (existing.find()) corrected(key, current, existing.replaceFirst(after), values, uncertain, changes);
            else if (current.isEmpty()) corrected(key, before, after, values, uncertain, changes);
            else uncertain.add(key);
        }
    }

    private static Pattern unitPattern(String value) {
        return Pattern.compile("(?<!\\d)" + value.substring(0, value.length() - 1) + "\\s*" + value.substring(value.length() - 1));
    }

    private static void corrected(String key, String before, String after, Map<String, String> values,
                                  Set<String> uncertain, Map<String, Change> changes) {
        if (after.isEmpty()) {
            mark(key, values, uncertain);
            return;
        }
        String old = values.getOrDefault(key, before);
        values.put(key, after);
        uncertain.remove(key);
        changes.put(key, new Change(old, after));
    }

    private static void mark(String key, Map<String, String> values, Set<String> uncertain) {
        values.remove(key);
        uncertain.add(key);
    }

    private void readCargoLabels(ContactBlock contact, Map<String, String> values, Set<String> uncertain) {
        String block = contact.text.toString();
        var matches = fields.matcher(block);
        int previous = 0;
        String key = "";
        while (matches.find()) {
            String label = matches.group().replaceAll("[\\s:：=]", "");
            if (label.matches(VALUE_LABEL + "|" + FEE_LABEL) && consumedLabel(contact, matches.start(), matches.end()))
                continue;
            readCargoValue(key, block.substring(previous, matches.start()), values, uncertain);
            key = label;
            previous = matches.end();
        }
        readCargoValue(key, block.substring(previous), values, uncertain);
    }

    /** Map a label from the rebuilt role block back to its original source offsets. */
    private boolean consumedLabel(ContactBlock block, int start, int end) {
        int at = 0;
        for (Piece piece : block.pieces) {
            int next = at + piece.text().length() + 1;
            if (start >= at && start < next) {
                boolean exact = piece.text().length() == piece.sourceLength();
                int from = piece.offset() + (exact ? start - at : 0);
                int to = exact ? piece.offset() + Math.min(piece.sourceLength(), end - at)
                        : piece.offset() + piece.sourceLength();
                for (SourceSpan span : spans)
                    if (span.field().matches("[sr](?:이름|전화번호[12]?|기본주소|상세주소|영역)")
                            && from < span.end() && span.start() < to) return true;
                return false;
            }
            at = next;
        }
        return true;
    }

    private void readCargoValue(String key, String raw, Map<String, String> values, Set<String> uncertain) {
        if (key.matches(FEE_LABEL)) {
            readLabeledFare(firstLine(raw.strip()), values, uncertain);
            return;
        }
        String line = raw.trim().replaceFirst("^[,;/\\s]+", "").replaceFirst("[,;/\\s]+$", "");
        if (!key.matches("결제방식|운임구분|배송요청사항|배송메모")) {
            var payment = Pattern.compile("(?:^|[,;\\r\\n]+)\\s*(선불|현불|착불)$").matcher(line);
            if (payment.find()) {
                add(values, uncertain, "운임구분", payment.group(1).replace("현불", "선불"));
                line = line.substring(0, payment.start()).trim();
            }
        }
        if (rules.companyLabel(key)) key = "이름";
        if (key.matches(VALUE_LABEL)) {
            String token = firstLine(line);
            String amount = token.matches(BARE_WON) || pricePattern.matcher(token).matches()
                    ? amountOf(token) : "";
            add(values, uncertain, "화물가액", amount);
            return;
        }
        switch (key) {
            case "상품명", "품목": add(values, uncertain, "상품명", firstLine(line)); return;
            case "박스수량", "수량":
                String quantity = quantityOf(firstLine(line));
                add(values, uncertain, "박스 수량", quantity.matches("[1-9][0-9]{0,3}") ? quantity : ""); return;
            case "결제방식", "운임구분":
                if (firstLine(line).matches("선불\\s*/\\s*착불")) return;
                add(values, uncertain, "운임구분", java.util.Objects.toString(paymentOf(firstLine(line)), "")); return;
            case "박스규격", "규격": add(values, uncertain, "박스 규격", firstLine(line)); return;
            case "신선식품":
                add(values, uncertain, "신선식품", switch (firstLine(line).replaceAll("\\h+", "")) {
                    case "예", "있음", "신선", "신선식품", "사용" -> "예";
                    case "아니오", "아니요", "없음", "비신선", "미사용" -> "아니오";
                    default -> "";
                }); return;
            case "배송유형", "특화배송":
                add(values, uncertain, "배송 유형", switch (firstLine(line).replaceAll("\\h+", "")) {
                    case "일반", "일반배송", "아니오", "아니요", "미사용" -> "일반";
                    case "특화", "특화배송", "예", "사용" -> "특화";
                    default -> "";
                }); return;
            case "배송요청사항", "배송메모":
                add(values, uncertain, "배송요청사항", raw.split("(?m)^\\s*※", 2)[0].trim()); return;
            default: break;
        }
        // Role blocks are processed independently. Only the unlabeled payment hint remains here.
        if (key.isEmpty()) {
            var pay = rules.pattern("PAYMENT").matcher(line);
            while (pay.find()) add(values, uncertain, "운임구분", pay.group().replace("현불", "선불"));
        }
    }

    private void readLabeledFare(String raw, Map<String, String> values, Set<String> uncertain) {
        // Only read a whole amount after removing payment tokens from this explicitly labeled field.
        // Do not use a first-number scan, which can accept fragments of addresses, phones or malformed prices.
        var modes = FEE_MODE_TOKEN.matcher(raw);
        boolean startsWithMode = false, endsWithMode = false;
        while (modes.find()) {
            String mode = modes.group(1);
            add(values, uncertain, "운임구분", mode.equals("착불") || mode.startsWith("수취인") ? "착불" : "선불");
            startsWithMode |= modes.start() == 0;
            endsWithMode |= modes.end() == raw.length();
        }
        String token = modes.replaceAll(" ").strip();
        // A delimiter adjoining a payment word is not a separator inside the amount itself.
        if (startsWithMode) token = token.replaceFirst("^[,;/:：=·]\\h*", "");
        if (endsWithMode) token = token.replaceFirst("\\h*[,;/:：=·]$", "");
        if (token.isBlank()) return;
        String amount = token.matches(BARE_WON) || pricePattern.matcher(token).matches() ? amountOf(token) : "";
        add(values, uncertain, "운임", amount);
    }

    private static String firstLine(String value) {
        return value.split("\\R", 2)[0].trim();
    }

    static String normalizedPhone(String raw) {
        String text = raw.trim().replaceAll("[ .-]", "");
        return text.matches("(?:02[0-9]{7,8}|0[3-6][1-5][0-9]{7,8}|010[0-9]{8}|01[16789][0-9]{7,8}|0(?:50[2-8]|70)[0-9]{7,8})")
                ? text : "";
    }

    private static void add(Map<String, String> values, Set<String> uncertain, String key, String value) {
        if (value.isEmpty() || uncertain.contains(key) || (values.containsKey(key) && !value.equals(values.get(key)))) {
            values.remove(key);
            uncertain.add(key);
        } else {
            values.put(key, value);
        }
    }

}
