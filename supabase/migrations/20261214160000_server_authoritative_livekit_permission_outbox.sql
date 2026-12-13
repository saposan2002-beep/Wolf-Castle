-- Server-authoritative LiveKit permission synchronization.
-- Requires pg_net and pg_cron to be enabled before this migration is applied.
DO $preflight$
BEGIN
  IF to_regprocedure('net.http_post(text,jsonb,jsonb,jsonb,integer)') IS NULL THEN
    RAISE EXCEPTION 'Enable the Supabase pg_net extension before applying this migration';
  END IF;
  IF to_regclass('vault.decrypted_secrets') IS NULL THEN
    RAISE EXCEPTION 'Supabase Vault must be available before applying this migration';
  END IF;
  IF to_regprocedure('cron.schedule(text,text,text)') IS NULL THEN
    RAISE EXCEPTION 'Enable the Supabase pg_cron extension before applying this migration';
  END IF;
END
$preflight$;

CREATE TABLE IF NOT EXISTS public.voice_permission_outbox (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  session_id uuid NOT NULL REFERENCES public.game_sessions(id) ON DELETE CASCADE,
  event_type text NOT NULL CHECK (event_type IN ('phase_changed', 'player_alive_changed')),
  created_at timestamptz NOT NULL DEFAULT now(),
  processed_at timestamptz,
  attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  last_error text
);

CREATE INDEX IF NOT EXISTS voice_permission_outbox_pending_idx
  ON public.voice_permission_outbox (session_id, id)
  WHERE processed_at IS NULL;

ALTER TABLE public.voice_permission_outbox ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.voice_permission_outbox FROM PUBLIC, anon, authenticated;
GRANT SELECT, UPDATE ON TABLE public.voice_permission_outbox TO service_role;

-- The webhook secret is generated once and stored encrypted in Supabase Vault.
DO $secret$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM vault.decrypted_secrets
    WHERE name = 'wolf_castle_voice_sync_secret'
  ) THEN
    PERFORM vault.create_secret(
      gen_random_uuid()::text || gen_random_uuid()::text,
      'wolf_castle_voice_sync_secret',
      'Internal authentication for the Wolf Castle LiveKit permission worker'
    );
  END IF;
END
$secret$;

CREATE OR REPLACE FUNCTION public.voice_permission_sync_secret()
RETURNS text
LANGUAGE sql
SECURITY DEFINER
SET search_path = ''
AS $function$
  SELECT decrypted_secret
  FROM vault.decrypted_secrets
  WHERE name = 'wolf_castle_voice_sync_secret'
  LIMIT 1
$function$;

REVOKE ALL ON FUNCTION public.voice_permission_sync_secret() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.voice_permission_sync_secret() TO service_role;

CREATE OR REPLACE FUNCTION public.enqueue_voice_permission_sync()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
  target_session uuid;
  event_name text;
  event_id bigint;
  webhook_secret text;
BEGIN
  IF TG_TABLE_NAME = 'game_sessions' THEN
    target_session := NEW.id;
    event_name := 'phase_changed';
  ELSE
    target_session := NEW.session_id;
    event_name := 'player_alive_changed';
  END IF;

  INSERT INTO public.voice_permission_outbox(session_id, event_type)
  VALUES (target_session, event_name)
  RETURNING id INTO event_id;

  SELECT decrypted_secret INTO webhook_secret
  FROM vault.decrypted_secrets
  WHERE name = 'wolf_castle_voice_sync_secret'
  LIMIT 1;

  IF webhook_secret IS NULL THEN
    UPDATE public.voice_permission_outbox
    SET attempts = attempts + 1,
        last_error = 'Voice sync secret is missing from Vault'
    WHERE id = event_id;
    RETURN NEW;
  END IF;

  BEGIN
    PERFORM net.http_post(
      url := 'https://tgyhaphgvyugwqaumggm.supabase.co/functions/v1/voice-permission-sync',
      body := jsonb_build_object('session_id', target_session, 'outbox_id', event_id),
      headers := jsonb_build_object(
        'Content-Type', 'application/json',
        'x-voice-sync-secret', webhook_secret
      ),
      timeout_milliseconds := 2000
    );
  EXCEPTION WHEN OTHERS THEN
    -- Never fail a game action because the asynchronous voice webhook could not be queued.
    UPDATE public.voice_permission_outbox
    SET attempts = attempts + 1,
        last_error = left(SQLERRM, 1000)
    WHERE id = event_id;
  END;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.enqueue_voice_permission_sync() FROM PUBLIC, anon, authenticated;


CREATE OR REPLACE FUNCTION public.dispatch_pending_voice_permission_sync()
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
  pending_session record;
  webhook_secret text;
  queued integer := 0;
BEGIN
  SELECT decrypted_secret INTO webhook_secret
  FROM vault.decrypted_secrets
  WHERE name = 'wolf_castle_voice_sync_secret'
  LIMIT 1;

  IF webhook_secret IS NULL THEN
    RETURN 0;
  END IF;

  FOR pending_session IN
    SELECT DISTINCT session_id
    FROM public.voice_permission_outbox
    WHERE processed_at IS NULL
    ORDER BY session_id
  LOOP
    BEGIN
      PERFORM net.http_post(
        url := 'https://tgyhaphgvyugwqaumggm.supabase.co/functions/v1/voice-permission-sync',
        body := jsonb_build_object('session_id', pending_session.session_id),
        headers := jsonb_build_object(
          'Content-Type', 'application/json',
          'x-voice-sync-secret', webhook_secret
        ),
        timeout_milliseconds := 2000
      );
      queued := queued + 1;
    EXCEPTION WHEN OTHERS THEN
      UPDATE public.voice_permission_outbox
      SET attempts = attempts + 1,
          last_error = left(SQLERRM, 1000)
      WHERE session_id = pending_session.session_id
        AND processed_at IS NULL;
    END;
  END LOOP;

  RETURN queued;
END;
$function$;

REVOKE ALL ON FUNCTION public.dispatch_pending_voice_permission_sync() FROM PUBLIC, anon, authenticated;

DO $schedule$
BEGIN
  PERFORM cron.schedule(
    'wolf-castle-voice-permission-retry',
    '* * * * *',
    'select public.dispatch_pending_voice_permission_sync();'
  );
END
$schedule$;

DROP TRIGGER IF EXISTS game_sessions_voice_permission_sync ON public.game_sessions;
CREATE TRIGGER game_sessions_voice_permission_sync
AFTER UPDATE OF phase ON public.game_sessions
FOR EACH ROW
WHEN (OLD.phase IS DISTINCT FROM NEW.phase)
EXECUTE FUNCTION public.enqueue_voice_permission_sync();

DROP TRIGGER IF EXISTS session_players_voice_permission_sync ON public.session_players;
CREATE TRIGGER session_players_voice_permission_sync
AFTER UPDATE OF alive ON public.session_players
FOR EACH ROW
WHEN (OLD.alive IS DISTINCT FROM NEW.alive)
EXECUTE FUNCTION public.enqueue_voice_permission_sync();
