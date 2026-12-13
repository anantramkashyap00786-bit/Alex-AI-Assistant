# Alex.ai online Gemini configuration

Alex.ai chat uses the HTTPS Cloudflare Worker and Gemini only. Chat requires
validated internet access; there is no offline-AI fallback. Firebase anonymous
authentication provides the bearer token used by the Worker. Firebase client
configuration is read from `app/google-services.json` through the Google
Services Gradle plugin.

The configured backend endpoint defaults to:

`https://alex-ai-gemini-backend.anantramkashyap00786.workers.dev/v1/chat`

To override it for another deployment, set `alexAiBackendUrl` in your
user-level Gradle properties file. Do not put Gemini provider credentials in
the app, Gradle properties, logs, or APK.

The Worker keeps provider credentials in Cloudflare secret storage:

```powershell
npx wrangler@latest secret put FIREBASE_PROJECT_ID --config backend/wrangler.toml
npx wrangler@latest secret put GEMINI_API_KEY --config backend/wrangler.toml
npx wrangler@latest deploy --config backend/wrangler.toml
```

Enable anonymous sign-in in Firebase Authentication for project `alexai-c5789`.
The Worker validates Firebase ID tokens and requires the Firebase project ID
and Gemini API key to be configured as Worker secrets.
