package com.alexai;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.os.Build;

public final class SendConfirmationReceiver extends BroadcastReceiver {

    private static final String RESULT_CHANNEL_ID = "alex_app_control_result";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        NotificationManager manager = context.getSystemService(
            NotificationManager.class
        );
        if (manager == null) {
            return;
        }
        manager.cancel(AppControlAccessibilityService.SEND_NOTIFICATION_ID);
        if (AppControlAccessibilityService.ACTION_CANCEL_SEND.equals(
                intent.getAction())) {
            return;
        }
        if (!AppControlAccessibilityService.ACTION_CONFIRM_SEND.equals(
                intent.getAction())) {
            return;
        }

        KeyguardManager keyguard = context.getSystemService(
            KeyguardManager.class
        );
        if (keyguard == null || keyguard.isKeyguardLocked()) {
            postResult(
                context,
                "Unlock your phone and confirm again. Nothing was sent."
            );
            return;
        }
        String targetPackage = intent.getStringExtra(
            AppControlAccessibilityService.EXTRA_TARGET_PACKAGE
        );
        if (targetPackage == null || targetPackage.trim().isEmpty()) {
            postResult(context, "The target app could not be verified. Nothing was sent.");
            return;
        }
        AppControlAccessibilityService.Result result =
            AppControlAccessibilityService.confirmSendInPackage(
                "send",
                targetPackage
            );
        postResult(context, result.success
            ? "Send was tapped. Delivery has not been verified."
            : result.message
        );
    }

    private void postResult(Context context, String message) {
        NotificationManager manager = context.getSystemService(
            NotificationManager.class
        );
        if (manager == null || !manager.areNotificationsEnabled()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(new NotificationChannel(
                RESULT_CHANNEL_ID,
                "Alex app-control results",
                NotificationManager.IMPORTANCE_DEFAULT
            ));
        }
        Notification.Builder builder = Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.O
            ? new Notification.Builder(context, RESULT_CHANNEL_ID)
            : new Notification.Builder(context);
        manager.notify(61, builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Alex app control")
            .setContentText(message)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build());
    }
}
