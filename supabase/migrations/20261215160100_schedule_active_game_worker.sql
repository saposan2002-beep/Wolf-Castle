-- Enable the database scheduler and run the game phase worker every 15 seconds.
-- Uses cron.schedule/unschedule APIs; never writes directly to cron.job.

create extension if not exists pg_cron with schema pg_catalog;

grant usage on schema cron to postgres;
grant all privileges on all tables in schema cron to postgres;

select cron.unschedule(jobid)
from cron.job
where jobname = 'wolf-castle-expired-game-worker';

select cron.schedule(
  'wolf-castle-expired-game-worker',
  '15 seconds',
  $$ select wolfcastle_private.advance_expired_game_sessions(); $$
);
