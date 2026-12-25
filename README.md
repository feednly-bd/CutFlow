# CutFlow

Android video editor with a template feed and optional accounts.

## Build
Open the folder in Android Studio and run, or push to GitHub (`.github/workflows/android-build.yml` builds the APK).
Debug builds are signed with `debug.keystore` in the project root (the workflow creates it if missing).
`AUTH_BASE_URL` is set in `.env` (see `.env.example`).

## Server (`cloudflare-worker/`)
Use a fresh D1 database (or drop the old CutFlow tables first). Set `database_id` in `wrangler.toml`, then:

```
wrangler d1 execute MEDIA_STORAGE --remote --file=./schema.sql
wrangler d1 execute MEDIA_STORAGE --remote --file=./seed_catalog.sql   # optional starter items
wrangler secret put CATALOG_ADMIN_KEY
wrangler deploy
npm test
```
