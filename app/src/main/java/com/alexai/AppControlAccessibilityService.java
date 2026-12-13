package com.alexai;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AppControlAccessibilityService extends AccessibilityService {

    private static final int MAX_NODES = 400;
    static final String ACTION_CONFIRM_SEND =
        "com.alexai.action.CONFIRM_ACCESSIBILITY_SEND";
    static final String ACTION_CANCEL_SEND =
        "com.alexai.action.CANCEL_ACCESSIBILITY_SEND";
    static final String EXTRA_TARGET_PACKAGE = "target_package";
    static final int SEND_NOTIFICATION_ID = 60;
    private static final String SEND_CHANNEL_ID = "alex_app_control_confirmation";
    private static volatile WeakReference<AppControlAccessibilityService>
        activeService = new WeakReference<>(null);

    public static final class Result {
        public final boolean success;
        public final String message;

        private Result(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    public static boolean isConnected() {
        return activeService.get() != null;
    }

    public static Result clickUniqueText(String label) {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.clickText(label, null, false);
    }

    public static Result confirmSendInPackage(
            String label, String expectedPackage) {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.clickText(label, expectedPackage, true);
    }

    public static String activePackageName() {
        AppControlAccessibilityService service = activeService.get();
        return service == null ? null : service.getActivePackageName();
    }

    public static Result requestSendConfirmation(Context context) {
        AppControlAccessibilityService service = activeService.get();
        if (service == null) {
            return failure("Enable Alex app control in Accessibility settings first.");
        }
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        Result access = service.restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String targetPackage = root.getPackageName().toString();
        if (AppAccessPolicy.isBrowserPackage(targetPackage)) {
            return failure(
                "Alex app control does not send from browser pages. "
                    + "Please complete that action yourself."
            );
        }
        NotificationManager manager = context.getSystemService(
            NotificationManager.class
        );
        if (manager == null || !manager.areNotificationsEnabled()) {
            return failure("Notifications must be enabled to confirm sending safely.");
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return failure("Notification permission is required for send confirmation.");
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(new NotificationChannel(
                SEND_CHANNEL_ID,
                "Alex send confirmations",
                NotificationManager.IMPORTANCE_HIGH
            ));
        }

        Intent confirmIntent = new Intent(context, SendConfirmationReceiver.class)
            .setAction(ACTION_CONFIRM_SEND)
            .putExtra(EXTRA_TARGET_PACKAGE, targetPackage);
        PendingIntent confirmPendingIntent = PendingIntent.getBroadcast(
            context,
            SEND_NOTIFICATION_ID,
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Intent cancelIntent = new Intent(context, SendConfirmationReceiver.class)
            .setAction(ACTION_CANCEL_SEND);
        PendingIntent cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            SEND_NOTIFICATION_ID + 1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification.Builder builder = Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.O
            ? new Notification.Builder(context, SEND_CHANNEL_ID)
            : new Notification.Builder(context);
        Notification notification = builder
            .setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle("Confirm sending in the open app")
            .setContentText(
                "Check the recipient and message before confirming."
            )
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_send,
                "Confirm send",
                confirmPendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelPendingIntent
            )
            .build();
        manager.notify(SEND_NOTIFICATION_ID, notification);
        return success(
            "Check the notification and the open app, then tap Confirm send."
        );
    }

    public static Result setSearchQuery(String query) {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.updateSearchField(query);
    }

    public static Result typeInFocusedField(String text) {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.updateFocusedField(text);
    }

    public static Result readVisibleText() {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.readScreen();
    }

    public static Result scroll(boolean forward) {
        AppControlAccessibilityService service = activeService.get();
        return service == null
            ? failure("App control is not connected.")
            : service.scrollScreen(forward);
    }

    public static Result goBack() {
        return performGlobalNavigation(GLOBAL_ACTION_BACK, "Back");
    }

    public static Result goHome() {
        return performGlobalNavigation(GLOBAL_ACTION_HOME, "Home");
    }

    private static Result performGlobalNavigation(int action, String label) {
        AppControlAccessibilityService service = activeService.get();
        if (service == null) {
            return failure("App control is not connected.");
        }
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        Result access = service.restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String activePackage = root.getPackageName().toString();
        if (!activePackage.equals(service.getActivePackageName())) {
            return failure("The foreground app changed. Nothing was changed.");
        }
        return service.performGlobalAction(action)
            ? success("Went to the " + label + " screen.")
            : failure("Android did not accept the " + label + " action.");
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeService = new WeakReference<>(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (activeService.get() == this) {
            activeService = new WeakReference<>(null);
        }
        super.onDestroy();
    }

    private Result clickText(
            String label, String expectedPackage, boolean confirmedSend) {
        String target = normalize(label);
        if (AppAccessPolicy.isPaymentTarget(target)) {
            return failure(AppAccessPolicy.PAYMENT_BLOCK_MESSAGE);
        }
        if (AppAccessPolicy.isSensitiveActionLabel(target)
                && !(confirmedSend && "send".equals(target))) {
            return failure(
                "That control may perform a sensitive or irreversible action. "
                    + "Confirm it yourself in the open app."
            );
        }
        if (confirmedSend && !"send".equals(target)) {
            return failure("The send confirmation did not match the requested action.");
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Result access = restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String activePackage = root.getPackageName().toString();
        if (expectedPackage != null
                && !expectedPackage.equals(activePackage)) {
            return failure(
                "The foreground app changed. Nothing was sent."
            );
        }
        if (AppAccessPolicy.isBrowserPackage(activePackage)) {
            return failure(
                "Browser links and buttons are not activated by app control. "
                    + "This prevents indirect payment-app launches."
            );
        }
        List<AccessibilityNodeInfo> exact = new ArrayList<>();
        List<AccessibilityNodeInfo> partial = new ArrayList<>();
        collectTextMatches(root, target, exact, partial, new int[]{0});
        List<AccessibilityNodeInfo> matches = exact.isEmpty() ? partial : exact;
        if (matches.size() != 1) {
            return failure(matches.isEmpty()
                ? "I could not find that visible control."
                : "More than one visible control matched. Be more specific."
            );
        }
        AccessibilityNodeInfo clickable = findClickableAncestor(matches.get(0));
        Result foregroundAccess = restrictionForForegroundPackage(activePackage);
        if (foregroundAccess != null) {
            return foregroundAccess;
        }
        if (clickable == null
                || !clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return failure("The visible control could not be activated.");
        }
        return success(confirmedSend
            ? "Send was tapped. Delivery has not been verified."
            : "Opened the requested visible section.");
    }

    private String getActivePackageName() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) {
            return null;
        }
        String packageName = root.getPackageName().toString();
        return AppAccessPolicy.classifyPackage(this, packageName)
                == AppAccessPolicy.Decision.ALLOWED
            ? packageName
            : null;
    }

    private Result updateSearchField(String query) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Result access = restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String packageName = root.getPackageName().toString();
        List<AccessibilityNodeInfo> searchFields = new ArrayList<>();
        collectSearchFields(root, searchFields, new int[]{0});
        if (searchFields.size() != 1) {
            return failure(searchFields.isEmpty()
                ? "I could not find a clearly labeled search field."
                : "More than one search field is visible. Open one search field first."
            );
        }
        return setText(searchFields.get(0), query, packageName);
    }

    private Result updateFocusedField(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Result access = restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String packageName = root.getPackageName().toString();
        if (AppAccessPolicy.isBrowserPackage(packageName)) {
            return failure(
                "Typing into browser address or form fields is not automated. "
                    + "Use a clearly labeled search field instead."
            );
        }
        AccessibilityNodeInfo focused = root.findFocus(
            AccessibilityNodeInfo.FOCUS_INPUT
        );
        if (focused == null || !focused.isEditable() || focused.isPassword()) {
            return failure("There is no focused, non-password text field.");
        }
        return setText(focused, text, packageName);
    }

    private Result setText(
            AccessibilityNodeInfo field, String text, String expectedPackage) {
        if (field == null || !field.isEditable() || field.isPassword()) {
            return failure("The selected field cannot safely accept text.");
        }
        Result access = restrictionForForegroundPackage(expectedPackage);
        if (access != null) {
            return access;
        }
        if (!field.isFocused()) {
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        }
        Result foregroundAccess = restrictionForForegroundPackage(expectedPackage);
        if (foregroundAccess != null) {
            return foregroundAccess;
        }
        Bundle arguments = new Bundle();
        arguments.putCharSequence(
            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
            text
        );
        return field.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            arguments
        )
            ? success("Entered text in the selected field. It was not sent.")
            : failure("The selected field did not accept the text.");
    }

    private Result readScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Result access = restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        if (AppAccessPolicy.isBrowserPackage(
                root.getPackageName().toString())) {
            return failure(
                "Browser pages aren't read by app control because they may "
                    + "contain private or payment information."
            );
        }
        Set<String> labels = new LinkedHashSet<>();
        collectVisibleLabels(root, labels, new int[]{0});
        Result foregroundAccess = restrictionForForegroundPackage(
            root.getPackageName().toString()
        );
        if (foregroundAccess != null) {
            return foregroundAccess;
        }
        if (labels.isEmpty()) {
            return failure("No readable labels are visible on this screen.");
        }
        StringBuilder summary = new StringBuilder();
        int count = 0;
        for (String label : labels) {
            if (count++ == 8) {
                break;
            }
            if (summary.length() > 0) {
                summary.append(". ");
            }
            summary.append(label);
        }
        return success(summary.toString());
    }

    private Result scrollScreen(boolean forward) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Result access = restrictionForRoot(root);
        if (access != null) {
            return access;
        }
        String packageName = root.getPackageName().toString();
        List<AccessibilityNodeInfo> scrollable = new ArrayList<>();
        collectScrollable(root, scrollable, new int[]{0});
        if (scrollable.size() != 1) {
            return failure(scrollable.isEmpty()
                ? "There is no scrollable area on this screen."
                : "There are multiple scrollable areas. Focus the one to scroll."
            );
        }
        int action = forward
            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        Result foregroundAccess = restrictionForForegroundPackage(packageName);
        if (foregroundAccess != null) {
            return foregroundAccess;
        }
        return scrollable.get(0).performAction(action)
            ? success(forward ? "Scrolled down." : "Scrolled up.")
            : failure("The current area could not be scrolled.");
    }

    private Result restrictionForRoot(AccessibilityNodeInfo root) {
        if (root == null) {
            return failure("There is no accessible app screen.");
        }
        if (root.getPackageName() == null) {
            return failure("The open app cannot be safely identified.");
        }
        return restrictionForPackage(root.getPackageName().toString());
    }

    private Result restrictionForPackage(String packageName) {
        AppAccessPolicy.Decision decision =
            AppAccessPolicy.classifyPackage(this, packageName);
        return decision == AppAccessPolicy.Decision.ALLOWED
            ? null
            : failure(AppAccessPolicy.denialMessage(decision));
    }

    private Result restrictionForForegroundPackage(String expectedPackage) {
        AccessibilityNodeInfo currentRoot = getRootInActiveWindow();
        Result access = restrictionForRoot(currentRoot);
        if (access != null) {
            return access;
        }
        if (!expectedPackage.equals(currentRoot.getPackageName().toString())) {
            return failure("The foreground app changed. Nothing was done.");
        }
        return null;
    }

    private void collectTextMatches(
            AccessibilityNodeInfo node,
            String target,
            List<AccessibilityNodeInfo> exact,
            List<AccessibilityNodeInfo> partial,
            int[] visited) {
        if (node == null || visited[0]++ >= MAX_NODES) {
            return;
        }
        if (node.isVisibleToUser() && !node.isEditable() && !node.isPassword()) {
            String text = node.getText() == null
                ? ""
                : normalize(node.getText().toString());
            String description = node.getContentDescription() == null
                ? ""
                : normalize(node.getContentDescription().toString());
            if (!text.isEmpty()) {
                addMatch(node, text, target, exact, partial);
            }
            if (!description.isEmpty() && !description.equals(text)) {
                addMatch(node, description, target, exact, partial);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectTextMatches(
                node.getChild(i),
                target,
                exact,
                partial,
                visited
            );
        }
    }

    private void addMatch(
            AccessibilityNodeInfo node,
            String value,
            String target,
            List<AccessibilityNodeInfo> exact,
            List<AccessibilityNodeInfo> partial) {
        if (value.equals(target)) {
            exact.add(node);
        } else if (value.contains(target)) {
            partial.add(node);
        }
    }

    private AccessibilityNodeInfo findClickableAncestor(
            AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        for (int depth = 0; current != null && depth < 6; depth++) {
            if (current.isClickable()) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private void collectSearchFields(
            AccessibilityNodeInfo node,
            List<AccessibilityNodeInfo> results,
            int[] visited) {
        if (node == null || visited[0]++ >= MAX_NODES) {
            return;
        }
        if (node.isVisibleToUser() && node.isEditable()
                && !node.isPassword() && isClearlySearchField(node)) {
            results.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectSearchFields(node.getChild(i), results, visited);
        }
    }

    private boolean isClearlySearchField(AccessibilityNodeInfo node) {
        String metadata = String.valueOf(node.getContentDescription());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            metadata += " " + String.valueOf(node.getHintText());
        }
        metadata += " " + String.valueOf(node.getViewIdResourceName());
        return normalize(metadata).contains("search")
            || normalize(metadata).contains("find");
    }

    private void collectVisibleLabels(
            AccessibilityNodeInfo node, Set<String> labels, int[] visited) {
        if (node == null || visited[0]++ >= MAX_NODES || labels.size() >= 12) {
            return;
        }
        if (node.isVisibleToUser() && !node.isEditable() && !node.isPassword()) {
            addLabel(labels, node.getText());
            addLabel(labels, node.getContentDescription());
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectVisibleLabels(node.getChild(i), labels, visited);
        }
    }

    private void collectScrollable(
            AccessibilityNodeInfo node,
            List<AccessibilityNodeInfo> scrollable,
            int[] visited) {
        if (node == null || visited[0]++ >= MAX_NODES) {
            return;
        }
        if (node.isVisibleToUser() && node.isScrollable()) {
            scrollable.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectScrollable(node.getChild(i), scrollable, visited);
        }
    }

    private void addLabel(Set<String> labels, CharSequence text) {
        if (text == null) {
            return;
        }
        String label = text.toString().trim();
        if (!label.isEmpty()) {
            labels.add(label);
        }
    }

    private static String normalize(String value) {
        return value == null
            ? ""
            : value.trim().toLowerCase(Locale.ROOT);
    }

    private static Result success(String message) {
        return new Result(true, message);
    }

    private static Result failure(String message) {
        return new Result(false, message);
    }
}
