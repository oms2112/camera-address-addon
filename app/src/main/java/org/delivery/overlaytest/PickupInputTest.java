package org.delivery.overlaytest;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;

final class PickupInputTest {
    private static final String[] LABELS = {"이름", "전화번호1", "전화번호2"};

    static Node enclosingWebView(Node node) {
        for (Node parent = node.parent; parent != null; parent = parent.parent) {
            if ("android.webkit.WebView".contentEquals(text(parent.info.getClassName()))) return parent;
        }
        return null;
    }

    static boolean party(Node root, String title, String opposite, Node[] result, int offset) {
        var headers = new ArrayList<Node>();
        collect(root, title, headers);
        if (headers.size() != 1) return false;
        for (Node scope = headers.get(0).parent; scope != null; scope = scope.parent) {
            var other = new ArrayList<Node>();
            collect(scope, opposite, other);
            if (!other.isEmpty()) return false;

            boolean all = true;
            for (int i = 0; i < LABELS.length; i++) {
                var labels = new ArrayList<Node>();
                collect(scope, LABELS[i], labels);
                Node field = labels.size() == 1 ? adjacentEditor(labels.get(0)) : null;
                result[offset + i] = field;
                all &= field != null;
            }
            if (all) return true;
        }
        return false;
    }

    private static Node adjacentEditor(Node label) {
        if (label.parent == null) return null;
        List<Node> siblings = label.parent.children;
        int next = siblings.indexOf(label) + 1;
        if (next >= siblings.size()) return null;
        var fields = new ArrayList<Node>();
        collectEditors(siblings.get(next), fields);
        return fields.size() == 1 ? fields.get(0) : null;
    }

    private static void collectEditors(Node node, List<Node> found) {
        if (node.info.isEnabled() && node.info.isEditable()
                && node.info.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) {
            found.add(node);
        }
        for (Node child : node.children) collectEditors(child, found);
    }

    static void collect(Node node, String label, List<Node> found) {
        if (!node.info.isEditable()
                && (label.equals(node.value().replaceFirst("[*★]$", "").trim())
                    || label.equals(text(node.info.getContentDescription())))) found.add(node);
        for (Node child : node.children) collect(child, label, found);
    }

    static Node read(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> acquired, int depth) {
        Node result = new Node(root);
        if (depth > 28 || acquired.size() > 350) throw new IllegalStateException();
        for (int i = 0; i < root.getChildCount(); i++) {
            var child = root.getChild(i);
            if (child == null) continue;
            acquired.add(child);
            String owner = text(child.getPackageName());
            if (!owner.isEmpty() && !DeliveryService.MALPS.equals(owner)) continue;
            Node next = read(child, acquired, depth + 1);
            next.parent = result;
            result.children.add(next);
        }
        return result;
    }

    private static String text(CharSequence text) { return text == null ? "" : text.toString().trim(); }

    static final class Node {
        final AccessibilityNodeInfo info;
        final List<Node> children = new ArrayList<>();
        Node parent;
        Node(AccessibilityNodeInfo info) { this.info = info; }
        String value() { return text(info.getText()); }
    }

    private PickupInputTest() {}
}
