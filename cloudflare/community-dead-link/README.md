# Community dead-link Worker

The Worker accepts only a forum thread ID, a SHA-256 hash of the 123 share key, a coarse error category, and the app version. It never accepts or stores the share URL, share password, forum cookies/tokens, or user profile data. `CF-Connecting-IP` is salted and SHA-256 hashed before storage; status/report counts use the last 30 days, alive confirmations expire after one hour, old rows are pruned on incoming requests, and each IP can report a thread/link once per UTC day.

## API

- `POST /v1/status` — body `{"tids":["123"]}` (up to 50 IDs); returns only the first 16 hex chars (`linkHashPrefix`, never the full hash) for links with at least two distinct IP reports in the last 30 days.
- `POST /v1/report` — body `{"tid":"123","linkHash":"<64 lowercase hex>","errorType":"expired|deleted|not_found","appVersion":"1.1.33"}`.
- `POST /v1/alive` — body `{"tid":"123","linkHashPrefix":"<16 lowercase hex>"}`; records a salted IP-hash confirmation. At least two distinct IPs must confirm the exact thread and link hash prefix within one hour before its reports are cleared.

The API is native-app only and emits no CORS headers. The Android client displays a warning only when a reported `linkHashPrefix` matches the current share key hash prefix (`shouldClearDeadLink`); before a hidden link is revealed, it can show a thread-level warning because its hash is not yet available. A different link hash does not mark the new link dead. Users can turn anonymous status sharing off in Community Search settings, which prevents status lookups and report/alive requests.

Status bodies are limited to 16 KiB; report/alive bodies are limited to 4 KiB. The Worker does not emit browser CORS headers because the Android client calls it directly over OkHttp. Each Cloudflare client IP is limited to 120 status requests per minute and 30 combined report/alive requests per minute; these counters use separate `status` and `mutation` scopes. Invalid inputs are rejected before reaching D1. The Worker uses only the `CF-Connecting-IP` header and refuses requests where it is unavailable.

## Local tests

Use Node.js 24:

```sh
node --test test/*.test.js
```

The tests use a small in-memory D1 fake and do not require Java, Gradle, Cloudflare credentials, or network access.

## Cloudflare setup

1. Create a D1 database named `community-dead-link`, then replace `database_id` in `wrangler.toml` with its ID.
2. Apply `schema.sql` with `npx wrangler d1 execute community-dead-link --remote --file=schema.sql`.
3. Configure a random secret of at least 32 characters with `npx wrangler secret put IP_HASH_SALT`.
4. Deploy with `npx wrangler deploy` and note the resulting `https://community-dead-link.<account-subdomain>.workers.dev` URL.
5. Before shipping the Android app, configure the Worker URL in `CommunityDeadLink.kt`. It is intentionally empty until a deployment URL is available; with an empty URL, API calls return an empty/no-result response without network access.

Do not put `IP_HASH_SALT` in `wrangler.toml`, source control, or Android code. Worker API calls from the app contain no cookies or credentials.
