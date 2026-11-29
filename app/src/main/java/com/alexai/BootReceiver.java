package com.alexai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null
                || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        try {
            WakeWordService.resumeAfterBoot(context);
        } catch (RuntimeException exception) {
            Log.e(
                "BootReceiver",
                "Could not restore wake-word listening after reboot.",
                exception
            );
        }
    }
}
