-- Extend an active voice permission worker lease without allowing stale owners to renew it.
CREATE OR REPLACE FUNCTION public.renew_voice_permission_sync(
  p_session_id uuid,
  p_lock_token uuid
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
  renewed boolean;
BEGIN
  UPDATE public.voice_permission_sync_locks
  SET locked_until = clock_timestamp() + interval '5 minutes'
  WHERE session_id = p_session_id
    AND lock_token = p_lock_token
    AND locked_until >= clock_timestamp()
  RETURNING true INTO renewed;

  RETURN COALESCE(renewed, false);
END;
$function$;

REVOKE ALL ON FUNCTION public.renew_voice_permission_sync(uuid, uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.renew_voice_permission_sync(uuid, uuid) TO service_role;
