# Online voice permission synchronization

## Purpose

The Android client must not be the authority that revokes LiveKit publishing rights. A modified or disconnected client can skip its own permission-sync request. The database therefore emits a server-side event whenever a match phase changes or a player's `alive` state changes.

## Components

1. `game_sessions.phase` and `session_players.alive` triggers write durable rows to `public.voice_permission_outbox`.
2. The trigger uses `pg_net` to invoke `voice-permission-sync` after the database transaction commits. Queueing an HTTP request is isolated from the game action; a webhook enqueue failure does not roll back a phase change or death.
3. The internal Edge Function validates `x-voice-sync-secret` against the secret exposed by the service-role-only `voice_permission_sync_secret()` RPC. The secret is generated once and stored encrypted in Supabase Vault.
4. In-game join tokens are listener-only and expire after one minute. Immediately after connecting, the Android client calls the authenticated `sync` action; the server derives the current permission from Postgres and grants it only after the participant exists. The worker also reads the current phase and alive-player set, updates every connected LiveKit participant, and removes identities that are no longer members of the session.
5. The worker re-reads the game state after applying permissions. If it changed during the LiveKit calls, it repeats against the newest state before acknowledging the outbox rows.
6. A `pg_cron` job retries sessions that still have unprocessed outbox rows every minute. This is a recovery path; the trigger's direct `pg_net` request is the fast path.

## Deployment prerequisites

The target Supabase project must have these extensions enabled:

- `pg_net`
- `pg_cron`

Supabase Vault (`supabase_vault`) must be available. It was present in the current project when inspected.

The Edge Function must be deployed from `supabase/functions/voice-permission-sync/index.ts` with JWT verification disabled for this function only. Its own constant-time header comparison and service-role-only secret RPC provide the authentication boundary. It uses the existing function environment variables:

- `SUPABASE_URL`
- `SUPABASE_SERVICE_ROLE_KEY`
- `LIVEKIT_URL`
- `LIVEKIT_API_KEY`
- `LIVEKIT_API_SECRET`

Do not expose the service-role key or the Vault secret to Android clients.

## Safe rollout order

1. Schedule rollout when no live matches are active. Existing version-6 in-game tokens may still carry a publish grant for up to one hour, so either wait for those tokens to expire or rotate the LiveKit API key before reopening rooms.
2. Enable `pg_net` and `pg_cron` in the existing Supabase project.
3. Deploy the updated `livekit-token` function (in-game tokens become listener-only, with a one-minute TTL) and `voice-permission-sync` with `verify_jwt = false`.
4. Deploy the Android build that performs the authenticated `sync` call immediately after joining the LiveKit room.
5. Apply `20261214160000_server_authoritative_livekit_permission_outbox.sql`. It creates the Vault secret, outbox table, restricted RPC, database triggers, and one-minute retry schedule.
6. Verify the cron job exists, then run a controlled test match and inspect `voice_permission_outbox` and `net._http_response`.
7. Test a phase transition and a player death while two phones are connected. Confirm a player who becomes unable to speak loses LiveKit publishing permission without depending on that player's client.

## Operational notes

- The SQL regression fixture mocks Vault, pg_net, and pg_cron. It validates trigger creation, outbox writes, webhook payload construction, access restrictions, and retry scheduling; it does not emulate a real LiveKit server or the Supabase extension workers.
- The outbox is intentionally not readable or writable by `anon` or `authenticated`.
- The cron retry interval is one minute. Normal permission changes use the asynchronous trigger request, not the cron interval.
- No Supabase migration or Edge Function change from this design has been applied to Production. Production rollout requires separate explicit approval.
