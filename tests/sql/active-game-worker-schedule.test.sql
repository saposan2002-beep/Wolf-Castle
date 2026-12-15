-- Verify the migration registers exactly one recurring game worker job.
-- The CI fixture emulates the pg_cron catalog/API; Supabase provides real pg_cron.
DO $$
DECLARE
  matching_jobs integer;
  actual_schedule text;
  actual_command text;
BEGIN
  SELECT count(*)
  INTO matching_jobs
  FROM cron.job
  WHERE jobname = 'wolf-castle-expired-game-worker';

  IF matching_jobs <> 1 THEN
    RAISE EXCEPTION 'expected exactly one active game worker cron job, found %', matching_jobs;
  END IF;

  SELECT schedule, btrim(command)
  INTO actual_schedule, actual_command
  FROM cron.job
  WHERE jobname = 'wolf-castle-expired-game-worker';

  IF actual_schedule <> '15 seconds' THEN
    RAISE EXCEPTION 'active game worker schedule must be 15 seconds, found %', actual_schedule;
  END IF;

  IF actual_command <> 'select wolfcastle_private.advance_expired_game_sessions();' THEN
    RAISE EXCEPTION 'unexpected active game worker command: %', actual_command;
  END IF;
END
$$;
