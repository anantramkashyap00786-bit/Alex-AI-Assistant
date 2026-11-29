package com.alexai;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class AppAccessPolicy {

    enum Decision {
        ALLOWED,
        PAYMENT_APP,
        UNCERTAIN,
        UNAVAILABLE
    }

    static final String PAYMENT_BLOCK_MESSAGE =
        "Alex.ai UPI aur payment apps ko control nahi karta. "
            + "Is app ko aap manually open karein.";

    private static final Set<String> PAYMENT_PACKAGES =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.google.android.apps.nbu.paisa.user",
            "com.google.android.apps.walletnfcrel",
            "com.google.android.apps.nbu.paisa.merchant",
            "com.phonepe.app",
            "com.phonepe.app.business",
            "net.one97.paytm",
            "com.paytm.business",
            "com.paytm.agent.connect",
            "com.paytmmoney",
            "in.org.npci.upiapp",
            "com.euronet.iobupi",
            "com.sbi.upi",
            "com.mobikwik_new",
            "com.mobikwik.business",
            "com.dreamplug.androidapp",
            "com.naviapp",
            "com.postpe.app",
            "money.super.payments",
            "com.fampay.in",
            "com.hdfcbank.payzapp",
            "com.freecharge.android",
            "com.sbi.lotusintouch",
            "com.bankofbaroda.upi",
            "org.altruist.bajajexperia",
            "com.tatadigital.tcp",
            "com.popclub.android",
            "com.paypal.android.p2pmobile"
        )));

    private static final Set<String> SAFE_PACKAGES =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.whatsapp",
            "com.google.android.youtube",
            "com.android.chrome",
            "com.google.android.googlequicksearchbox",
            "com.android.vending",
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.google.android.apps.maps",
            "com.android.settings",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.contacts",
            "com.google.android.contacts",
            "com.android.calendar",
            "com.google.android.calendar",
            "com.android.camera2",
            "com.google.android.googlecamera",
            "com.google.android.apps.photos",
            "com.android.documentsui",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.android.deskclock",
            "com.google.android.deskclock"
        )));

    private static final Set<String> PAYMENT_TERMS =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "upi",
            "pay",
            "payment",
            "payments",
            "wallet",
            "bank",
            "banking",
            "bhim",
            "phonepe",
            "gpay",
            "paytm",
            "paisa",
            "paypal",
            "mobikwik",
            "freecharge",
            "cred",
            "navi",
            "money",
            "finance",
            "भुगतान",
            "यूपीआई",
            "बैंक",
            "वॉलेट"
        )));

    private static final Set<String> SENSITIVE_ACTION_TERMS =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "send",
            "pay",
            "payment",
            "upi",
            "bank",
            "wallet",
            "transfer",
            "beneficiary",
            "buy",
            "purchase",
            "order",
            "delete",
            "remove",
            "post",
            "publish",
            "call",
            "dial",
            "confirm",
            "भुगतान",
            "बैंक",
            "भेजें",
            "हटाएं"
        )));
    private static final Pattern APP_LAUNCH_COMMAND =
        Pattern.compile("\\b(?:open|launch)\\b");
    private static final Pattern START_APP_COMMAND =
        Pattern.compile("\\bstart\\s+(?!listening\\b|conversation\\b)\\S+");

    private AppAccessPolicy() {}

    static Decision classify(String packageName, String appLabel) {
        String normalizedPackage = normalizePackage(packageName);
        String normalizedLabel = normalize(appLabel);
        if (normalizedPackage.isEmpty()) {
            return Decision.UNCERTAIN;
        }
        if (PAYMENT_PACKAGES.contains(normalizedPackage)
                || containsPaymentTerm(normalize(normalizedPackage))
                || containsPaymentTerm(normalizedLabel)) {
            return Decision.PAYMENT_APP;
        }
        return SAFE_PACKAGES.contains(normalizedPackage)
            ? Decision.ALLOWED
            : Decision.UNCERTAIN;
    }

    static Decision classifyPackage(Context context, String packageName) {
        if (context == null || packageName == null || packageName.trim().isEmpty()) {
            return Decision.UNCERTAIN;
        }
        PackageManager packageManager = context.getPackageManager();
        try {
            CharSequence label = packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(packageName, 0)
            );
            return classify(packageName, label == null ? "" : label.toString());
        } catch (PackageManager.NameNotFoundException exception) {
            return PAYMENT_PACKAGES.contains(normalizePackage(packageName))
                ? Decision.PAYMENT_APP
                : Decision.UNCERTAIN;
        }
    }

    static Decision classifyIntent(Context context, Intent intent) {
        if (context == null || intent == null) {
            return Decision.UNCERTAIN;
        }
        Decision uriDecision = classifyUri(intent.getData());
        if (uriDecision != Decision.ALLOWED) {
            return uriDecision;
        }
        if (intent.getComponent() != null) {
            return classifyPackage(
                context,
                intent.getComponent().getPackageName()
            );
        }
        if (intent.getPackage() != null) {
            return classifyPackage(context, intent.getPackage());
        }
        ResolveInfo resolved = context.getPackageManager().resolveActivity(
            intent,
            PackageManager.MATCH_DEFAULT_ONLY
        );
        if (resolved == null || resolved.activityInfo == null) {
            return Decision.UNAVAILABLE;
        }
        if (isResolverActivity(resolved.activityInfo.name)) {
            return Decision.UNCERTAIN;
        }
        return classifyPackage(
            context,
            resolved.activityInfo.packageName
        );
    }

    static boolean isPaymentTarget(String value) {
        return containsPaymentTerm(normalize(value));
    }

    static boolean requiresVoiceForExternalAction(String value) {
        String normalized = normalize(value);
        if (APP_LAUNCH_COMMAND.matcher(normalized).find()
                || START_APP_COMMAND.matcher(normalized).find()) {
            return true;
        }
        return containsAny(normalized,
            "kholo", "khol do", "chalao", "chala do",
            "wifi settings", "wi-fi settings", "bluetooth settings",
            "location settings", "sound settings",
            "calendar event", "create event", "add event",
            "navigate to", "directions to", "search web", "google search",
            "search for", "play music", "music chalao", "set alarm",
            "alarm laga", "open phone", "open dialer", "open contacts",
            "open messages", "open gallery", "open camera",
            "call ", "dial ", "send message", "send it", "send that",
            "send this", "text ", "sms ", "read the screen",
            "read screen", "what is on screen", "scroll down", "scroll up",
            "go back", " type "
        );
    }

    static boolean isSensitiveActionLabel(String value) {
        String[] words = normalize(value).split("\\s+");
        for (String word : words) {
            if (SENSITIVE_ACTION_TERMS.contains(word)
                    || word.contains("pay")) {
                return true;
            }
        }
        return false;
    }

    static boolean isBrowserPackage(String packageName) {
        return "com.android.chrome".equals(normalizePackage(packageName));
    }

    static String denialMessage(Decision decision) {
        if (decision == Decision.PAYMENT_APP) {
            return PAYMENT_BLOCK_MESSAGE;
        }
        if (decision == Decision.UNAVAILABLE) {
            return "That app isn't installed or isn't available to open.";
        }
        return "I couldn't safely verify that app is not a payment app. "
            + "Please open it manually.";
    }

    private static Decision classifyUri(Uri uri) {
        if (uri == null) {
            return Decision.ALLOWED;
        }
        Decision schemeDecision = classifyScheme(uri.getScheme());
        if (schemeDecision != Decision.ALLOWED) {
            return schemeDecision;
        }
        String scheme = normalize(uri.getScheme());
        if ("intent".equals(scheme)) {
            return Decision.UNCERTAIN;
        }
        String host = uri.getHost();
        return containsPaymentTerm(normalize(host))
            ? Decision.PAYMENT_APP
            : Decision.ALLOWED;
    }

    static Decision classifyScheme(String value) {
        String scheme = normalize(value);
        if ("intent".equals(scheme)) {
            return Decision.UNCERTAIN;
        }
        return "upi".equals(scheme)
                || "paytm".equals(scheme)
                || "phonepe".equals(scheme)
                || "gpay".equals(scheme)
                || "bhim".equals(scheme)
                || "tez".equals(scheme)
                || "amazonpay".equals(scheme)
            ? Decision.PAYMENT_APP
            : Decision.ALLOWED;
    }

    private static boolean isResolverActivity(String activityName) {
        String normalized = normalize(activityName);
        return normalized.contains("resolver")
            || normalized.contains("chooser");
    }

    private static boolean containsPaymentTerm(String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (String word : value.split("\\s+")) {
            if (PAYMENT_TERMS.contains(word) || word.contains("pay")) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAny(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null
            ? ""
            : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }

    private static String normalizePackage(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
