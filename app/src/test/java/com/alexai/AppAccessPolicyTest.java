package com.alexai;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AppAccessPolicyTest {

    @Test
    public void blocksVerifiedPaymentPackagesEvenWithNeutralLabel() {
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classify("com.phonepe.app", "App")
        );
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classify(
                "com.google.android.apps.nbu.paisa.user",
                "Google"
            )
        );
    }

    @Test
    public void blocksPaymentTermsInUnknownAppMetadata() {
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classify("com.example.neutral", "Example UPI Bank")
        );
    }

    @Test
    public void onlyExplicitlySupportedAppsAreAllowed() {
        assertEquals(
            AppAccessPolicy.Decision.ALLOWED,
            AppAccessPolicy.classify("com.android.chrome", "Chrome")
        );
        assertEquals(
            AppAccessPolicy.Decision.UNCERTAIN,
            AppAccessPolicy.classify("com.example.unknown", "Example")
        );
    }

    @Test
    public void voiceLaunchRequiresAVerifiedNonFinancialApp() {
        assertEquals(
            AppAccessPolicy.Decision.ALLOWED,
            AppAccessPolicy.classifyVoiceLaunchTarget(
                "com.instagram.android",
                "Instagram"
            )
        );
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classifyVoiceLaunchTarget(
                "com.example.wallet",
                "Notes"
            )
        );
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classifyVoiceLaunchTarget(
                "com.example.app",
                "Finance"
            )
        );
        assertEquals(
            AppAccessPolicy.Decision.ALLOWED,
            AppAccessPolicy.classifyVoiceLaunchTarget(
                "com.example.unknown",
                "Example"
            )
        );
    }

    @Test
    public void recognizesSensitiveVisibleActions() {
        assertTrue(AppAccessPolicy.isSensitiveActionLabel("Send"));
        assertTrue(AppAccessPolicy.isSensitiveActionLabel("Pay now"));
        assertFalse(AppAccessPolicy.isSensitiveActionLabel("Chats"));
    }

    @Test
    public void blocksPaymentSchemesAndUnknownIntentLinks() {
        assertEquals(
            AppAccessPolicy.Decision.PAYMENT_APP,
            AppAccessPolicy.classifyScheme("upi")
        );
        assertEquals(
            AppAccessPolicy.Decision.UNCERTAIN,
            AppAccessPolicy.classifyScheme("intent")
        );
        assertEquals(
            AppAccessPolicy.Decision.ALLOWED,
            AppAccessPolicy.classifyScheme("https")
        );
    }

    @Test
    public void typedAppActionsRequireVoiceInsteadOfLaunching() {
        assertTrue(AppAccessPolicy.requiresVoiceForExternalAction(
            "chrome open karo"
        ));
        assertTrue(AppAccessPolicy.requiresVoiceForExternalAction(
            "open youtube"
        ));
        assertFalse(AppAccessPolicy.requiresVoiceForExternalAction(
            "what time is it"
        ));
        assertFalse(AppAccessPolicy.requiresVoiceForExternalAction(
            "start listening"
        ));
    }
}
