-- Serialize LiveKit permission workers per game session.
-- A five-minute lease prevents overlapping webhook and cron invocations from
-- applying snapshots out of order; abandoned leases expire automatically.
CREATE TABLE IF NOT EXISTS public.voice_permission_sync_locks (
  session_id uuid PRIMARY KEY REFERENCES public.game_sessions(id) ON DELETE CASCADE,
  lock_token uuid NOT NULL,
  locked_until timestamptz NOT NULL
);

ALTER TABLE public.voice_permission_sync_locks ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.voice_permission_sync_locks FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.voice_permission_sync_locks TO service_role;

CREATE OR REPLACE FUNCTION public.claim_voice_permission_sync(
  p_session_id uuid,
  p_lock_token uuid
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
  claimed boolean;
BEGIN
  INSERT INTO public.voice_permission_sync_locks(session_id, lock_token, locked_until)
  VALUES (p_session_id, p_lock_token, clock_timestamp() + interval '5 minutes')
  ON CONFLICT (session_id) DO UPDATE
    SET lock_token = EXCLUDED.lock_token,
        locked_until = EXCLUDED.locked_until
    WHERE public.voice_permission_sync_locks.locked_until < clock_timestamp()
  RETURNING true INTO claimed;

  IF NOT FOUND THEN
    RETURN false;
  END IF;
  RETURN claimed;
END;
$function$;

CREATE OR REPLACE FUNCTION public.release_voice_permission_sync(
  p_session_id uuid,
  p_lock_token uuid
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
  released boolean;
BEGIN
  DELETE FROM public.voice_permission_sync_locks
  WHERE session_id = p_session_id
    AND lock_token = p_lock_token
  RETURNING true INTO released;

  RETURN COALESCE(released, false);
END;
$function$;

REVOKE ALL ON FUNCTION public.claim_voice_permission_sync(uuid, uuid) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.release_voice_permission_sync(uuid, uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.claim_voice_permission_sync(uuid, uuid) TO service_role;
GRANT EXECUTE ON FUNCTION public.release_voice_permission_sync(uuid, uuid) TO service_role;
