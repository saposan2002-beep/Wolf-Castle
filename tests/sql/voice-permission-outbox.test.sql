-- Server-side voice permission outbox assertions.
INSERT INTO public.game_sessions(id,room_id,phase,round_no)
VALUES(
  'a1000000-0000-4000-8000-000000000001',
  'a2000000-0000-4000-8000-000000000002',
  'night',
  1
);

INSERT INTO public.session_players(session_id,user_id,seat_no,alive)
VALUES
  ('a1000000-0000-4000-8000-000000000001','a3000000-0000-4000-8000-000000000003',1,true),
  ('a1000000-0000-4000-8000-000000000001','a4000000-0000-4000-8000-000000000004',2,true);

-- A phase transition must create a durable outbox event and enqueue the server webhook.
UPDATE public.game_sessions
SET phase='day'
WHERE id='a1000000-0000-4000-8000-000000000001';

DO $phase_event$
DECLARE event_count integer; request_count integer; sent_secret text; expected_secret text;
BEGIN
  SELECT count(*) INTO event_count
  FROM public.voice_permission_outbox
  WHERE session_id='a1000000-0000-4000-8000-000000000001'
    AND event_type='phase_changed' AND processed_at IS NULL;

  SELECT count(*) INTO request_count
  FROM net.http_requests
  WHERE body->>'session_id'='a1000000-0000-4000-8000-000000000001';

  SELECT headers->>'x-voice-sync-secret' INTO sent_secret
  FROM net.http_requests
  WHERE body->>'session_id'='a1000000-0000-4000-8000-000000000001'
  ORDER BY id DESC LIMIT 1;

  SELECT decrypted_secret INTO expected_secret
  FROM vault.decrypted_secrets
  WHERE name='wolf_castle_voice_sync_secret';

  IF event_count<>1 OR request_count<>1 THEN
    RAISE EXCEPTION 'phase change should enqueue exactly one durable event and webhook; got %, %',event_count,request_count;
  END IF;
  IF sent_secret IS NULL OR sent_secret<>expected_secret THEN
    RAISE EXCEPTION 'webhook must carry the Vault-managed internal secret';
  END IF;
END
$phase_event$;

-- A death during the day must also enqueue a permission update.
UPDATE public.session_players
SET alive=false
WHERE session_id='a1000000-0000-4000-8000-000000000001'
  AND user_id='a3000000-0000-4000-8000-000000000003';

DO $alive_event$
DECLARE event_count integer; request_count integer;
BEGIN
  SELECT count(*) INTO event_count
  FROM public.voice_permission_outbox
  WHERE session_id='a1000000-0000-4000-8000-000000000001'
    AND event_type='player_alive_changed' AND processed_at IS NULL;

  SELECT count(*) INTO request_count
  FROM net.http_requests
  WHERE body->>'session_id'='a1000000-0000-4000-8000-000000000001';

  IF event_count<>1 OR request_count<>2 THEN
    RAISE EXCEPTION 'alive change should enqueue one additional event/webhook; got %, %',event_count,request_count;
  END IF;
END
$alive_event$;

-- Unrelated session metadata must not generate unnecessary voice syncs.
UPDATE public.game_sessions
SET round_no=round_no+1
WHERE id='a1000000-0000-4000-8000-000000000001';

DO $noise_assert$
BEGIN
  IF (SELECT count(*) FROM public.voice_permission_outbox
      WHERE session_id='a1000000-0000-4000-8000-000000000001')<>2
     OR (SELECT count(*) FROM net.http_requests
         WHERE body->>'session_id'='a1000000-0000-4000-8000-000000000001')<>2 THEN
    RAISE EXCEPTION 'unrelated session updates must not enqueue voice permission sync';
  END IF;

  IF has_table_privilege('anon','public.voice_permission_outbox','SELECT') THEN
    RAISE EXCEPTION 'anon must not read the internal voice outbox';
  END IF;
  IF has_function_privilege('anon','public.voice_permission_sync_secret()','EXECUTE') THEN
    RAISE EXCEPTION 'anon must not read the internal voice sync secret';
  END IF;
  IF NOT has_function_privilege('service_role','public.voice_permission_sync_secret()','EXECUTE') THEN
    RAISE EXCEPTION 'service_role must be able to authenticate the internal worker';
  END IF;
END
$noise_assert$;

SELECT 'voice permission outbox tests passed' AS result;

DO $retry_schedule_assert$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM cron.jobs
    WHERE jobname='wolf-castle-voice-permission-retry'
      AND schedule='* * * * *'
      AND command='select public.dispatch_pending_voice_permission_sync();'
  ) THEN
    RAISE EXCEPTION 'pending voice permission events must have a scheduled retry worker';
  END IF;

  IF has_function_privilege('anon','public.dispatch_pending_voice_permission_sync()','EXECUTE') THEN
    RAISE EXCEPTION 'anon must not invoke the internal voice outbox dispatcher';
  END IF;
END
$retry_schedule_assert$;

DO $dispatcher_assert$
DECLARE queued_count integer; request_count integer;
BEGIN
  queued_count:=public.dispatch_pending_voice_permission_sync();
  SELECT count(*) INTO request_count
  FROM net.http_requests
  WHERE body->>'session_id'='a1000000-0000-4000-8000-000000000001';

  IF queued_count<>1 OR request_count<>3 THEN
    RAISE EXCEPTION 'retry dispatcher should enqueue one request for the pending session; got %, %',queued_count,request_count;
  END IF;
END
$dispatcher_assert$;

-- A second worker cannot claim the same session while the first is active.
DO $worker_lock_assert$
DECLARE first_token uuid := gen_random_uuid(); second_token uuid := gen_random_uuid();
BEGIN
  IF NOT public.claim_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', first_token
  ) THEN
    RAISE EXCEPTION 'first worker should acquire the session lock';
  END IF;

  IF public.claim_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', second_token
  ) THEN
    RAISE EXCEPTION 'overlapping worker must not acquire an active session lock';
  END IF;

  IF NOT public.renew_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', first_token
  ) THEN
    RAISE EXCEPTION 'active lock owner should be able to renew its lease';
  END IF;

  IF public.renew_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', second_token
  ) THEN
    RAISE EXCEPTION 'a different worker must not renew this lock';
  END IF;

  IF NOT public.release_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', first_token
  ) THEN
    RAISE EXCEPTION 'lock owner should be able to release its lock';
  END IF;

  IF NOT public.claim_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', second_token
  ) THEN
    RAISE EXCEPTION 'next worker should acquire the lock after release';
  END IF;

  IF public.release_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', first_token
  ) THEN
    RAISE EXCEPTION 'an old lock token must not release a newer worker lock';
  END IF;

  PERFORM public.release_voice_permission_sync(
    'a1000000-0000-4000-8000-000000000001', second_token
  );

  IF has_function_privilege('anon','public.claim_voice_permission_sync(uuid,uuid)','EXECUTE')
     OR has_function_privilege('anon','public.release_voice_permission_sync(uuid,uuid)','EXECUTE')
     OR has_function_privilege('anon','public.renew_voice_permission_sync(uuid,uuid)','EXECUTE') THEN
    RAISE EXCEPTION 'anon must not claim, renew, or release internal worker locks';
  END IF;
END
$worker_lock_assert$;
