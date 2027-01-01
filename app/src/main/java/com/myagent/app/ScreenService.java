package com.myagent.app;

import android.accessibilityservice.AccessibilityService;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reads the screen and taps/types on it. Only acts when the agent asks. */
public class ScreenService extends AccessibilityService {
    static volatile ScreenService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Button stopButton;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() { instance = null; super.onDestroy(); }

    /** Payment and banking apps are never read or touched. */
    boolean onBlockedApp() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return false;
        String p = root.getPackageName().toString().toLowerCase(Locale.ROOT);
        for (String s : new String[]{"bank", "paytm", "phonepe", "paisa", "upi", "wallet", "paypal",
                "bhim", "sbi", "hdfc", "icici", "axis", "kotak", "mobikwik", "cred"}) {
            if (p.contains(s)) return true;
        }
        return false;
    }

    String readScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "(screen not readable)";
        if (onBlockedApp()) return "(payment/banking app: not read)";
        StringBuilder out = new StringBuilder("app: " + root.getPackageName() + "\n");
        collect(root, out);
        return out.toString();
    }

    private void collect(AccessibilityNodeInfo n, StringBuilder out) {
        if (n == null || out.length() > 3000) return;
        if (n.isVisibleToUser() && !n.isPassword()) {
            String label = label(n);
            if (!label.isEmpty()) {
                out.append(n.isEditable() ? "[input] " : n.isClickable() ? "[button] " : "")
                   .append(label).append('\n');
            } else if (n.isEditable()) {
                out.append("[input]\n");
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out);
    }

    static String label(AccessibilityNodeInfo n) {
        CharSequence c = n.getText() != null ? n.getText() : n.getContentDescription();
        return c == null ? "" : c.toString().trim();
    }

    /** Finds a visible element by label; an exact match wins over a partial one. */
    AccessibilityNodeInfo find(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || text.trim().isEmpty()) return null;
        String want = text.trim().toLowerCase(Locale.ROOT);
        AccessibilityNodeInfo exact = search(root, want, true);
        return exact != null ? exact : search(root, want, false);
    }

    private AccessibilityNodeInfo search(AccessibilityNodeInfo n, String want, boolean exact) {
        if (n == null) return null;
        String l = label(n).toLowerCase(Locale.ROOT);
        if (n.isVisibleToUser() && !l.isEmpty() && (exact ? l.equals(want) : l.contains(want))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = search(n.getChild(i), want, exact);
            if (found != null) return found;
        }
        return null;
    }

    boolean tap(AccessibilityNodeInfo n) {
        while (n != null && !n.isClickable()) n = n.getParent();
        return n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    boolean type(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (input == null || !input.isEditable()) input = firstInput(root);
        if (input == null || input.isPassword()) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private AccessibilityNodeInfo firstInput(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isVisibleToUser() && n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = firstInput(n.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    boolean scroll(boolean down) {
        AccessibilityNodeInfo n = scrollable(getRootInActiveWindow());
        return n != null && n.performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isVisibleToUser() && n.isScrollable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = scrollable(n.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    /** Asks the user on top of whatever app is open. Call from a background thread. */
    boolean confirm(String question) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean yes = new AtomicBoolean(false);
        AlertDialog[] shown = new AlertDialog[1];
        main.post(() -> {
            AlertDialog d = new AlertDialog.Builder(
                    new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_Dialog))
                    .setMessage(question)
                    .setPositiveButton("Haan", (x, w) -> yes.set(true))
                    .setNegativeButton("Nahi", null)
                    .setOnDismissListener(x -> latch.countDown())
                    .create();
            d.getWindow().setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
            d.show();
            shown[0] = d;
        });
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                main.post(() -> { if (shown[0] != null) shown[0].dismiss(); });
                return false;
            }
        } catch (InterruptedException e) {
            return false;
        }
        return yes.get();
    }

    void showStop(Runnable onStop) {
        main.post(() -> {
            if (stopButton != null) return;
            stopButton = new Button(this);
            stopButton.setText("\u25A0 STOP");
            stopButton.setContentDescription("Stop automation");
            stopButton.setOnClickListener(v -> onStop.run());
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            getSystemService(WindowManager.class).addView(stopButton, lp);
        });
    }

    void hideStop() {
        main.post(() -> {
            if (stopButton == null) return;
            getSystemService(WindowManager.class).removeView(stopButton);
            stopButton = null;
        });
    }
}
