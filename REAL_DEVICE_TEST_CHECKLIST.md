# Alex.ai Realme 7 voice test checklist

Device: Realme 7 (RMX2151, arm64-v8a)  
Build: this APK targets arm64-v8a; record installed version and APK hash before testing.  
Status key: `NOT TESTED`, `PASS` (only after the listed handset action works),
or `FAIL` (include steps and relevant `AlexVoiceCommands` / `WakeWordService`
Logcat output). Build and intent resolution alone are not a device-test pass.

| # | Function | Test | Status | Notes |
|---|---|---|---|---|
| 1 | Wake word Alex | Enable wake-word service; say “Alex” from a quiet room and confirm one response. | NOT TESTED | |
| 2 | Hello Alex | Say “Hello Alex”; confirm wake and the spoken “Hello Boss, how may I help you?” response. | NOT TESTED | |
| 3 | Open WhatsApp | Say “Open WhatsApp”; verify WhatsApp opens once. | NOT TESTED | |
| 4 | Open Settings | Say “Open Settings”; verify Android Settings opens. | NOT TESTED | |
| 5 | Battery level | Ask “What is my battery level?” and compare percentage and charging status with Android. | NOT TESTED | |
| 6 | Increase volume | Record media volume, say “Increase volume,” and verify one-step increase. | NOT TESTED | |
| 7 | Decrease volume | Say “Decrease volume” and verify one-step decrease. | NOT TESTED | |
| 8 | Set alarm | Say “Set an alarm for 7:30 PM”; verify Clock presents the requested time for review. Do not treat the alarm as saved until the user saves it in Clock. | NOT TESTED | |
| 9 | Open Calendar | Say “Open Calendar”; verify the installed calendar opens. | NOT TESTED | |
| 10 | Open Maps | Say “Open Maps”; verify a Maps-capable app opens. | NOT TESTED | |
| 11 | Navigate Home | Configure a real Home Address in Alex settings, say “Navigate home,” and verify Maps uses that address. Clear the setting and verify Alex asks for an address instead of inventing one. | NOT TESTED | |
| 12 | Open Camera | Say “Open Camera”; verify the camera app opens without taking a photo. | NOT TESTED | |
| 13 | Find Contact | Grant Contacts permission when asked; search for a known contact and verify the displayed match. Revoke permission and verify an actionable error. | NOT TESTED | |
| 14 | Call Confirmation | Say “Call [known contact]”; verify the name/number and explicit confirmation. Cancel and verify no call; separately confirm and verify the expected call flow. | NOT TESTED | |
| 15 | SMS Confirmation | Say “Send SMS to [known contact] saying [test text]”; verify recipient/body review and no send until the user confirms in the messaging app. | NOT TESTED | |
| 16 | Go Back | Say “Go back” while Alex is foreground; verify one Android Back action. Repeat in another app only with the optional Accessibility service enabled. | NOT TESTED | |
| 17 | Go Home | Say “Go home”; verify the launcher appears and Alex does not start another action. | NOT TESTED | |
| 18 | Current Time | Ask “What time is it?” and compare with the device clock. | NOT TESTED | |
| 19 | Stop Listening | Enable wake-word listening, say “Stop listening,” and verify microphone capture stops until the mic is tapped or wake-word listening is explicitly enabled again. | NOT TESTED | |
| 20 | Locked-screen wake word | Lock the phone, test “Alex” and “Hello Alex,” and record behavior across screen-off, lock, and battery-optimization states. Android/Realme restrictions may prevent background recognition. | NOT TESTED | |

Before any call/SMS test, use a consenting test contact and non-sensitive
message text. Accessibility access, microphone, contacts, notifications, and
phone-call permissions must be approved manually when Android prompts. Keep
the phone unlocked for tests that require an activity or confirmation dialog.
