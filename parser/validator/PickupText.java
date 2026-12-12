package org.delivery.overlaytest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

final class PickupText {
    static final String[] PARTY_FIELDS = {"이름", "전화번호1", "전화번호2", "기본주소", "상세주소"};
    static final String[] CARGO_FIELDS = {"상품명", "화물가액", "박스 수량", "운임구분", "배송요청사항"};
    private final PickupRules rules;

    private PickupText(PickupRules rules) {
        this.rules = rules;
    }

    static Result parse(String source, PickupRules rules) {
        return new PickupText(rules).parse(source.substring(0, Math.min(source.length(), 8000)));
    }

    record Change(String before, String after) {}
    record Result(Map<String, String> fields, Set<String> uncertain, Map<String, Change> changes) {}

    static String resolve(Result result, String key, String current, boolean manuallyEdited, String fallback) {
        if (manuallyEdited) return current;
        if (result.uncertain().contains(key)) return result.fields().getOrDefault(key, "");
        return result.fields().getOrDefault(key, fallback);
    }

    private Result parse(String source) {
        Map<String, String> values = new LinkedHashMap<>();
        Set<String> uncertain = new HashSet<>();
        var changes = new LinkedHashMap<String, Change>();
        var base = new StringBuilder();
        var edits = new java.util.ArrayList<String>();
        var cargo = new java.util.ArrayList<String>();
        for (String raw : source.split("\\R")) {
            String line = raw.trim();
            if (rules.ignored(line)) continue;
            if (rules.pattern("CHANGE").matcher(line).find() && (paymentOf(line) != null || rules.pattern("PAY_CHANGE").matcher(line).find()
                    || rules.pattern("COUNT").matcher(line).find() || rules.pattern("PHONE").matcher(line).find() || rules.pattern("ROOM").matcher(line).find()
                    || rules.pattern("MONEY").matcher(line).find())) {
                edits.add(line);
            } else if (!rules.pattern("SECTION").matcher(line).find() && !rules.pattern("FIELD").matcher(line).find() && !rules.pattern("PHONE").matcher(line).find()
                    && (paymentOf(line) != null || rules.pattern("COUNT").matcher(line).find()
                    || (rules.pattern("MONEY").matcher(line).find() && !rules.pattern("ADDRESS").matcher(line).matches()))) {
                cargo.add(line);
            } else base.append(raw).append('\n');
        }
        var sections = rules.pattern("SECTION").matcher(base);
        String role = "";
        int previous = 0;
        while (sections.find()) {
            parseBlock(base.substring(previous, sections.start()), role, values, uncertain);
            role = sections.group(1) != null ? "s" : "r";
            previous = sections.end();
        }
        parseBlock(base.substring(previous), role, values, uncertain);
        var inferred = new LinkedHashMap<String, String>();
        var inferredUncertain = new HashSet<String>();
        for (String line : cargo) readCargo(line, inferred, inferredUncertain);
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
        for (String line : edits) applyChange(line, values, uncertain, changes);
        return new Result(values, uncertain, changes);
    }

    private String paymentOf(String line) {
        String phrase = rules.paymentPhrase(line);
        if (phrase != null) return phrase;
        if (rules.pattern("PAYER_RECEIVER").matcher(line).matches()) return "착불";
        if (rules.pattern("PAYER_SENDER").matcher(line).matches()) return "선불";
        var found = rules.pattern("PAYMENT_SUFFIX").matcher(line);
        if (!found.find()) return null;
        String first = found.group(1).replace("현불", "선불");
        while (found.find()) if (!first.equals(found.group(1).replace("현불", "선불"))) return null;
        return first;
    }

    private void readCargo(String line, Map<String, String> values, Set<String> uncertain) {
        String payment = paymentOf(line);
        if (payment != null) add(values, uncertain, "운임구분", payment);
        var count = rules.pattern("COUNT").matcher(line);
        while (count.find()) add(values, uncertain, "박스 수량", quantityOf(count.group(1)));
        var money = rules.pattern("MONEY").matcher(line);
        if (!line.contains("택배비") && money.find()) {
            add(values, uncertain, "화물가액", amountOf(money.group()));
            String name = line.substring(0, money.start()).trim();
            if (rules.pattern("ITEM_NAME").matcher(name).matches() && !name.matches(".*(?:금액|가격|비용)$")) {
                add(values, uncertain, "상품명", name);
            }
            while (money.find()) add(values, uncertain, "화물가액", amountOf(money.group()));
        }
    }

    private String quantityOf(String text) {
        String raw = rules.quantityUnit().matcher(text.replaceAll("\\s", "")).replaceFirst("");
        int index = rules.quantityIndex(raw);
        if (index >= 0) return Integer.toString(index + 1);
        return raw.matches("[1-9][0-9]{0,3}") ? raw : "";
    }

    private String amountOf(String input) {
        String text = input.replaceAll("[,\\s]", "");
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
        if (line.matches(".*(?:화물가액|물품가액|상품가액).*")) {
            var money = rules.pattern("MONEY").matcher(line);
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
        var roleMatch = rules.pattern("SECTION").matcher(line);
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

    private void parseBlock(String block, String role, Map<String, String> values, Set<String> uncertain) {
        var fields = rules.pattern("FIELD").matcher(block);
        int previous = 0;
        String key = "";
        while (fields.find()) {
            readValue(key, block.substring(previous, fields.start()), role, values, uncertain);
            key = fields.group().replaceAll("[\\s:：=]", "");
            previous = fields.end();
        }
        readValue(key, block.substring(previous), role, values, uncertain);
    }

    private void readValue(String key, String raw, String role, Map<String, String> values, Set<String> uncertain) {
        String line = raw.trim().replaceFirst("^[,;/\\s]+", "").replaceFirst("[,;/\\s]+$", "");
        if (!key.matches("결제방식|운임구분|배송요청사항|배송메모")) {
            var payment = Pattern.compile("(?:^|[,;\\r\\n]+)\\s*(선불|현불|착불)$").matcher(line);
            if (payment.find()) {
                add(values, uncertain, "운임구분", payment.group(1).replace("현불", "선불"));
                line = line.substring(0, payment.start()).trim();
            }
        }
        if (rules.companyLabel(key)) key = "이름";
        switch (key) {
            case "상품명", "품목": add(values, uncertain, "상품명", firstLine(line)); return;
            case "화물가액", "물품가액":
                String amount = amountOf(firstLine(line));
                add(values, uncertain, "화물가액", amount.matches("[0-9]{1,9}") ? amount : ""); return;
            case "박스수량", "수량":
                String quantity = quantityOf(firstLine(line));
                add(values, uncertain, "박스 수량", quantity.matches("[1-9][0-9]{0,3}") ? quantity : ""); return;
            case "결제방식", "운임구분":
                add(values, uncertain, "운임구분", firstLine(line).replace("현불", "선불")
                        .matches("선불|착불") ? firstLine(line).replace("현불", "선불") : ""); return;
            case "박스규격", "규격": add(values, uncertain, "박스 규격", firstLine(line)); return;
            case "배송요청사항", "배송메모": add(values, uncertain, "배송요청사항", firstLine(line)); return;
            default: break;
        }
        if (role.isEmpty()) {
            if (key.isEmpty()) {
                var pay = rules.pattern("PAYMENT").matcher(line);
                while (pay.find()) add(values, uncertain, "운임구분", pay.group().replace("현불", "선불"));
            }
            return;
        }
        if (key.isEmpty()) {
            var phones = rules.pattern("PHONE").matcher(line);
            int end = -1;
            if (phones.find()) {
                String possibleName = line.substring(0, phones.start()).trim().replaceFirst("[,\\s]+$", "");
                if (rules.pattern("PERSON_NAME").matcher(possibleName).matches()) add(values, uncertain, role + "이름", possibleName);
                add(values, uncertain, role + "전화번호1", normalizedPhone(phones.group()));
                end = phones.end();
                if (phones.find() && line.substring(end, phones.start()).matches("[\\s,;/]*")) {
                    add(values, uncertain, role + "전화번호2", normalizedPhone(phones.group()));
                    end = phones.end();
                }
                readAddress(line.substring(end).replaceFirst("^[,;/\\s]+", ""), role, values, uncertain);
            } else if (rules.pattern("PERSON_NAME").matcher(line).matches()) add(values, uncertain, role + "이름", line);
            return;
        }
        switch (key) {
            case "성명", "이름": add(values, uncertain, role + "이름", firstLine(line).split("[,;/]", 2)[0].trim()); break;
            case "전화번호", "전화번호1", "전화번호2", "연락처", "연락처1", "연락처2", "휴대폰":
                var number = rules.pattern("PHONE").matcher(firstLine(line));
                boolean second = key.endsWith("2");
                add(values, uncertain, role + (second ? "전화번호2" : "전화번호1"),
                        number.find() ? normalizedPhone(number.group()) : "");
                if (!second && number.find()) add(values, uncertain, role + "전화번호2", normalizedPhone(number.group()));
                break;
            case "기본주소", "주소": readAddress(line, role, values, uncertain); break;
            case "상세주소": add(values, uncertain, role + "상세주소", firstLine(line)); break;
            default: break;
        }
    }

    private static String firstLine(String value) {
        return value.split("\\R", 2)[0].trim();
    }

    private void readAddress(String line, String role, Map<String, String> values, Set<String> uncertain) {
        if (line.isEmpty()) return;
        var match = rules.pattern("ADDRESS").matcher(firstLine(line));
        if (!match.matches()) {
            uncertain.add(role + "기본주소");
            return;
        }
        add(values, uncertain, role + "기본주소", rules.normalizeAddress(match.group(1).trim()));
        String suffix = match.group(2).replaceFirst("^[,\\s]+", "").trim();
        if (suffix.isEmpty()) {
            String[] continued = line.split("\\R", 3);
            if (continued.length > 1 && rules.pattern("DETAIL_LINE").matcher(continued[1].trim()).matches()) suffix = continued[1].trim();
        }
        if (rules.pattern("DETAIL").matcher(suffix).matches()) {
            add(values, uncertain, role + "상세주소", suffix);
        } else if (!suffix.isEmpty() || line.contains("\n")) {
            uncertain.add(role + "상세주소");
        }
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
