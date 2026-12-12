package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import org.delivery.overlaytest.PickupInputTest.Node;
import static android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.*;

final class PickupBatchForm {
    record Snapshot(String[] sender, String[] recipient, Node senderSave, Node recipientSave,
                    Node sameParty, Node consent, boolean cargoReset) {
        boolean controlsReady() {
            return !recipientSave.info.isChecked() && !sameParty.info.isChecked();
        }

        boolean clean(String[] retained) {
            return (retained == null ? blank(sender) : Arrays.equals(sender, retained))
                    && blank(recipient) && cargoReset && controlsReady() && !consent.info.isChecked();
        }

        boolean emptyPartiesAndCargo(String[] retained) {
            return (retained == null ? blank(sender) : Arrays.equals(sender, retained))
                    && blank(recipient) && cargoReset && !consent.info.isChecked();
        }

        int ensureSenderSave(boolean expected, Node form) {
            Node checkbox = sameParty.info.isChecked() ? sameParty : recipientSave.info.isChecked() ? recipientSave : senderSave;
            boolean target = checkbox == senderSave && expected;
            if (checkbox.info.isChecked() == target) return 1;
            if (!checkbox.info.isVisibleToUser()) {
                if (checkbox.info.performAction(ACTION_SHOW_ON_SCREEN.getId())
                        || form.info.performAction(ACTION_SCROLL_BACKWARD.getId())) return 0;
                return -1;
            }
            return checkbox.info.getActionList().contains(ACTION_CLICK)
                    && checkbox.info.performAction(ACTION_CLICK.getId()) ? 0 : -1;
        }
    }

    static Snapshot read(Node form) {
        if (form == null) return null;
        Node[] fields = new Node[6];
        if (!PickupInputTest.party(form, "보내는 사람", "받는 사람", fields, 0)
                || !PickupInputTest.party(form, "받는 사람", "보내는 사람", fields, 3)) return null;
        String[] senderAddress = PickupAddressTest.readPartyFields(form, false);
        String[] receiverAddress = PickupAddressTest.readPartyFields(form, true);
        Node sender = checkbox(form, "보내는 사람 정보 저장");
        Node receiver = checkbox(form, "받는 사람 정보 저장");
        Node same = checkbox(form, "보내는 사람 정보와 동일");
        Node consent = checkbox(form, "동의");
        if (senderAddress == null || receiverAddress == null || sender == null || receiver == null
                || same == null || consent == null || sender == receiver || sender == same || sender == consent
                || receiver == same || receiver == consent || same == consent) return null;
        return new Snapshot(party(fields, 0, senderAddress), party(fields, 3, receiverAddress),
                sender, receiver, same, consent, cargoReset(form));
    }

    private static boolean cargoReset(Node form) {
        Node amount = editor(PickupCargoTest.row(form, "화물가액"));
        Node fare = editor(PickupCargoTest.row(form, "운임"));
        Node quantity = editor(PickupCargoTest.row(form, "박스및규격"));
        Node item = PickupCargoTest.row(form, "상품명");
        Node request = PickupCargoTest.row(form, "배송요청사항");
        return amount != null && empty(amount, "원단위로입력해주세요.")
                && fare != null && empty(fare, "")
                && quantity != null && quantity.value().equals("1")
                && unique(item, node -> exact(node, "상품 분류를 선택해주세요.")) != null
                && unique(request, node -> exact(node, "요청사항을 선택해주세요.")) != null;
    }

    private static boolean empty(Node node, String placeholder) {
        String text = PickupAddress.compact(node.value());
        return node.info.isShowingHintText() || text.isEmpty() || text.equals(placeholder);
    }

    private static Node editor(Node row) {
        return unique(row, n -> "android.widget.EditText".contentEquals(String.valueOf(n.info.getClassName())));
    }

    private static String[] party(Node[] fields, int offset, String[] address) {
        return new String[]{PickupFlow.contact(fields[offset], offset), PickupFlow.contact(fields[offset+1], offset+1),
                PickupFlow.contact(fields[offset+2], offset+2), address[0], address[1]};
    }

    private static boolean blank(String[] values) {
        return Arrays.stream(values).allMatch(String::isEmpty);
    }

    private static Node checkbox(Node form, String text) {
        Node label = unique(form, node -> exact(node, text));
        if (label == null) return null;
        for (Node scope = label; scope != null && scope != form; scope = scope.parent) {
            if (isCheckbox(scope)) return scope;
            if (scope.parent == null || scope.parent == form) break;
            var siblings = scope.parent.children;
            int index = siblings.indexOf(scope);
            // The vendor exposes each checkbox immediately before its caption, including rows
            // with two independent caption/checkbox pairs.
            if (index > 0 && isCheckbox(siblings.get(index - 1))) return siblings.get(index - 1);
            var checkboxes = new ArrayList<Node>();
            collect(scope, PickupBatchForm::isCheckbox, checkboxes);
            if (checkboxes.size() > 1) return null;
            if (checkboxes.size() == 1) return checkboxes.get(0);
        }
        return null;
    }

    private static boolean isCheckbox(Node node) {
        return node.info.isCheckable()
                && "android.widget.CheckBox".equals(String.valueOf(node.info.getClassName()));
    }

    static Node successButton(Node tree) {
        Node success = unique(tree, node -> node.info.isVisibleToUser() && exact(node, "접수되었습니다."));
        if (success == null) return null;
        for (Node scope = success.parent; scope != null; scope = scope.parent) {
            Node title = unique(scope, node -> node.info.isVisibleToUser() && exact(node, "개인 택배 접수"));
            Node button = unique(scope, node -> node.info.isVisibleToUser() && node.info.isEnabled()
                    && "android.widget.Button".contentEquals(String.valueOf(node.info.getClassName()))
                    && exact(node, "확인") && node.info.getActionList().contains(ACTION_CLICK));
            Node submit = unique(scope, node -> exact(node, "접수") && node.info.isClickable());
            if (submit != null) return null;
            if (title != null && button != null && button.info.getWindowId() == success.info.getWindowId()) return button;
        }
        return null;
    }

    static Node finalSubmit(Node form) {
        Node candidate = unique(form, node ->
                "android.widget.Button".equals(String.valueOf(node.info.getClassName()))
                && PickupScroll.onScreen(node, form)
                && !node.info.isEditable() && "접수".equals(node.value().trim()));
        return candidate != null && candidate.info.isEnabled()
                && candidate.info.getActionList().contains(ACTION_CLICK) ? candidate : null;
    }

    static Node submitViewport(Node form) {
        // personalForm() already scopes this WebView to the unique personal-pickup tab and both parties.
        return form.info.isVisibleToUser() && "android.webkit.WebView".contentEquals(String.valueOf(form.info.getClassName()))
                ? form : null;
    }

    static String submitViewportSignature(Node form) {
        var visible = new ArrayList<Node>();
        collect(form, node -> PickupScroll.onScreen(node, form) && (node.info.isCheckable()
                || node.info.isEditable() || exact(node, "운임계산") || exact(node, "배송요청사항")
                || exact(node, "접수")), visible);
        StringBuilder result = new StringBuilder();
        for (Node node : visible) result.append(node.info.getClassName()).append('@')
                .append(PickupScroll.bounds(node)).append('|');
        return result.toString();
    }

    static String displayedFare(Node form) {
        Node fare = editor(PickupCargoTest.row(form, "운임"));
        return fare == null || fare.info.isShowingHintText() ? "" : PickupFare.displayedDigits(fare.value());
    }

    private static boolean exact(Node node, String label) {
        return !node.info.isEditable() && PickupAddress.compact(node.value()).equals(PickupAddress.compact(label));
    }

    private static Node unique(Node root, Predicate<Node> predicate) {
        var found = new ArrayList<Node>();
        collect(root, predicate, found);
        return found.size() == 1 ? found.get(0) : null;
    }

    private static void collect(Node root, Predicate<Node> predicate, List<Node> found) {
        if (root == null) return;
        if (predicate.test(root)) found.add(root);
        for (Node child : root.children) collect(child, predicate, found);
    }

    private PickupBatchForm() {}
}
