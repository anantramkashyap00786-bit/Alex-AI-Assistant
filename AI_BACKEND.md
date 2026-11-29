# Alex.ai online AI configuration

Alex.ai now uses only the configured HTTPS Worker backend. It does not bundle,
download, import, or load an offline AI model.

## Required Android build property

Set the deployed Worker chat endpoint in the user-level Gradle properties file,
not in source code or an APK:

`alexAiBackendUrl=https://alex-ai-gemini-backend.anantramkashyap00786.workers.dev/v1/chat`

Do not guess a Worker hostname. The endpoint must be the exact HTTPS URL printed
by `wrangler deploy`. Firebase client values must match `app/google-services.json`.

```properties
alexAiBackendUrl=https://alex-ai-gemini-backend.anantramkashyap00786.workers.dev/v1/chat
alexAiFirebaseApiKey=FIREBASE_ANDROID_current_key
alexAiFirebaseAppId=FIREBASE_mobilesdk_app_id
alexAiFirebaseProjectId=FIREBASE_project_id
```

## Worker secrets

The Worker keeps provider credentials in Cloudflare secret storage:

```powershell
npx wrangler@latest secret put FIREBASE_PROJECT_ID --config backend/wrangler.toml
npx wrangler@latest secret put GEMINI_API_KEY --config backend/wrangler.toml
npx wrangler@latest deploy --config backend/wrangler.toml
```

Never add Gemini API keys to source, Gradle properties, logs, chat, or the APK.

## Current checkout status

The deployed HTTPS Worker URL is configured from the verified Cloudflare account
and Worker deployment. Firebase client properties match `app/google-services.json`.
