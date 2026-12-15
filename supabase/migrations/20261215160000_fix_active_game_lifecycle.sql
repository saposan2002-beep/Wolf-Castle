-- Repair stuck online-game membership and advance expired phases without connected clients.
-- This migration belongs to the development branch until explicitly approved for Production.

create schema if not exists wolfcastle_private;
revoke all on schema wolfcastle_private from public, anon, authenticated;

-- Nullable by design: clients older than the heartbeat-capable APK remain compatible
-- and are not auto-forfeited until they have sent at least one heartbeat.
alter table public.session_players
  add column if not exists last_seen_at timestamptz;

create index if not exists session_players_heartbeat_idx
  on public.session_players(session_id, last_seen_at)
  where last_seen_at is not null;

create or replace function public.game_heartbeat(p_sid uuid)
returns void
language plpgsql
security definer
set search_path = public
as $function$
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;

  update public.session_players sp
  set last_seen_at = clock_timestamp()
  from public.game_sessions gs
  where sp.session_id = p_sid
    and sp.user_id = auth.uid()
    and gs.id = sp.session_id
    and gs.phase <> 'finished'
    and exists (
      select 1 from public.room_members rm
      where rm.room_id = gs.room_id and rm.user_id = auth.uid()
    );

  if not found then
    raise exception 'المباراة غير متاحة أو لم تعد عضواً فيها';
  end if;
end;
$function$;

revoke all on function public.game_heartbeat(uuid) from public, anon;
grant execute on function public.game_heartbeat(uuid) to authenticated;

create or replace function wolfcastle_private.advance_expired_game_sessions()
returns integer
language plpgsql
security definer
set search_path = pg_catalog, public, wolfcastle_private
as $function$
declare
  r record;
  room_row public.rooms%rowtype;
  win text;
  expired_count integer;
  cancelled_count integer;
  alive_count integer;
  stale_ids uuid[];
  next_host uuid;
  processed integer := 0;
begin
  -- Run for expired phases OR players whose heartbeat has been absent for 3 minutes.
  -- The session row lock and SKIP LOCKED make overlapping worker/client calls safe.
  for r in
    select gs.id, gs.room_id, gs.phase, gs.round_no, gs.next_phase, gs.phase_ends_at
    from public.game_sessions gs
    where gs.phase <> 'finished'
      and (
        gs.phase_ends_at <= clock_timestamp()
        or exists (
          select 1
          from public.session_players sp
          join public.room_members rm
            on rm.room_id = gs.room_id and rm.user_id = sp.user_id
          where sp.session_id = gs.id
            and sp.last_seen_at < clock_timestamp() - interval '3 minutes'
        )
      )
    order by gs.phase_ends_at, gs.id
    limit 100
    for update skip locked
  loop
    begin
      -- Recheck the stale timestamp while updating, so a concurrent heartbeat wins.
      with stale as materialized (
        select sp.user_id
        from public.session_players sp
        join public.room_members rm
          on rm.room_id = r.room_id and rm.user_id = sp.user_id
        where sp.session_id = r.id
          and sp.last_seen_at < clock_timestamp() - interval '3 minutes'
        for update of sp
      )
      select coalesce(array_agg(user_id), '{}'::uuid[])
      into stale_ids
      from stale;

      if cardinality(stale_ids) > 0 then
        update public.session_players
        set alive = false
        where session_id = r.id and user_id = any(stale_ids) and alive;
      end if;

      cancelled_count := 0;
      if cardinality(stale_ids) > 0 then
        insert into public.game_events(session_id, round_no, kind, message)
        select r.id, r.round_no, 'departure',
               coalesce(public._name(stale_user.user_id), 'لاعب') || ' غادر بسبب انقطاع الاتصال.'
        from unnest(stale_ids) as stale_user(user_id);

        update public.pending_actions
        set resolved = true
        where session_id = r.id
          and user_id = any(stale_ids)
          and not resolved;
        get diagnostics cancelled_count = row_count;

        delete from public.room_members
        where room_id = r.room_id and user_id = any(stale_ids);

        select user_id into next_host
        from public.room_members
        where room_id = r.room_id
        order by seat_no nulls last, user_id
        limit 1;

        if next_host is not null then
          update public.rooms
          set host_id = next_host
          where id = r.room_id and host_id = any(stale_ids);
        end if;

        select count(*) into alive_count
        from public.session_players
        where session_id = r.id and alive;

        if alive_count = 0 then
          update public.pending_actions
          set resolved = true
          where session_id = r.id and not resolved;
          perform public._finish(r.id, 'none');
          processed := processed + 1;
          continue;
        end if;

        if not exists (
          select 1 from public.pending_actions
          where session_id = r.id and not resolved
        ) then
          win := public._check_win(r.id);
          if win is not null then
            perform public._finish(r.id, win);
            processed := processed + 1;
            continue;
          end if;
        end if;

        if cancelled_count > 0 and not exists (
          select 1 from public.pending_actions
          where session_id = r.id and not resolved
        ) then
          -- A disconnected hunter/avenger forfeits the pending action; resume now.
          perform public._advance(r.id, true);
          processed := processed + 1;
          continue;
        end if;
      end if;

      -- Do not leave orphaned or malformed sessions permanently active.
      select * into room_row from public.rooms where id = r.room_id;
      if not found
         or room_row.discussion_seconds is null
         or room_row.voting_seconds is null
         or room_row.night_seconds is null then
        update public.pending_actions
        set resolved = true
        where session_id = r.id and not resolved;
        update public.game_sessions
        set phase = 'finished',
            winner = 'none',
            winner_users = '{}'::uuid[],
            phase_ends_at = clock_timestamp(),
            next_phase = null
        where id = r.id and phase <> 'finished';
        update public.rooms set status = 'finished' where id = r.room_id;
        insert into public.game_events(session_id, round_no, kind, message)
        values (r.id, r.round_no, 'system_end',
                'تم إنهاء المباراة تلقائياً بسبب غياب إعدادات الغرفة.');
        processed := processed + 1;
        continue;
      end if;

      -- A stale player may be removed before the current phase deadline.
      if r.phase_ends_at > clock_timestamp() then
        processed := processed + 1;
        continue;
      end if;

      -- Time out hunter/avenger actions after the existing 25-second grace window.
      update public.pending_actions
      set resolved = true
      where session_id = r.id
        and not resolved
        and kind in ('shot', 'revenge');
      get diagnostics expired_count = row_count;

      if expired_count > 0 then
        insert into public.game_events(session_id, round_no, kind, message)
        values (r.id, r.round_no, 'pending_action_timeout',
                'انتهت مهلة الإجراء الخاص ولم يُنفذ.');
      end if;

      -- Unknown pending-action kinds are intentionally not discarded.
      if exists (
        select 1 from public.pending_actions
        where session_id = r.id and not resolved
          and kind <> 'tiebreak'
      ) then
        processed := processed + 1;
        continue;
      end if;

      -- The leader's tiebreak timeout is handled inside _advance.
      if exists (
        select 1 from public.pending_actions
        where session_id = r.id and not resolved and kind = 'tiebreak'
      ) then
        perform public._advance(r.id, false);
      elsif expired_count > 0 or r.next_phase is not null then
        win := public._check_win(r.id);
        if win is not null then
          perform public._finish(r.id, win);
        else
          select * into room_row from public.rooms where id = r.room_id;
          if coalesce(r.next_phase, case when r.phase = 'night' then 'day' when r.phase = 'vote' then 'night' else null end) = 'day' then
            update public.game_sessions
            set phase = 'day',
                phase_ends_at = clock_timestamp() + make_interval(secs => room_row.discussion_seconds),
                next_phase = null
            where id = r.id and phase <> 'finished';
          elsif coalesce(r.next_phase, case when r.phase = 'vote' then 'night' else null end) = 'night' then
            update public.game_sessions
            set round_no = round_no + 1,
                phase = 'night',
                revoted = false,
                phase_ends_at = clock_timestamp() + make_interval(secs => room_row.night_seconds),
                next_phase = null
            where id = r.id and phase <> 'finished';
            insert into public.game_events(session_id, round_no, kind, message)
            select r.id, gs.round_no, 'night', 'حلّ الليل.'
            from public.game_sessions gs where gs.id = r.id and gs.phase = 'night';
          else
            perform public._advance(r.id, false);
          end if;
        end if;
      else
        perform public._advance(r.id, false);
      end if;

      processed := processed + 1;
    exception when others then
      -- One malformed session must not stop the remaining batch.
      raise warning 'Wolf Castle game worker skipped session %: %', r.id, sqlerrm;
    end;
  end loop;

  return processed;
end;
$function$;

revoke all on function wolfcastle_private.advance_expired_game_sessions() from public, anon, authenticated;

create or replace function public.leave_game(p_sid uuid)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare
  v_room_id uuid;
  session_row public.game_sessions%rowtype;
  alive_count integer;
  win text;
  changed_count integer;
  cancelled_count integer;
  next_host uuid;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;

  select gs.room_id into v_room_id
  from public.game_sessions gs
  where gs.id = p_sid;

  if v_room_id is null then
    raise exception 'المباراة غير متاحة';
  end if;

  -- Lock session before room, matching _advance/_finish and avoiding lock inversion.
  select * into session_row
  from public.game_sessions
  where id = p_sid
  for update;

  if not found then
    raise exception 'المباراة غير متاحة';
  end if;

  perform 1 from public.rooms where id = v_room_id for update;
  if not found then
    raise exception 'غرفة المباراة غير متاحة';
  end if;

  if not exists (
    select 1 from public.session_players
    where session_id = p_sid and user_id = auth.uid()
  ) then
    raise exception 'أنت لست عضواً في هذه المباراة';
  end if;

  if session_row.phase = 'finished' then
    update public.rooms set status = 'finished' where id = v_room_id;
  else
    update public.session_players
    set alive = false
    where session_id = p_sid and user_id = auth.uid() and alive;
    get diagnostics changed_count = row_count;

    -- A voluntary departure does not trigger hunter/avenger abilities.
    update public.pending_actions
    set resolved = true
    where session_id = p_sid and user_id = auth.uid() and not resolved;
    get diagnostics cancelled_count = row_count;

    if changed_count > 0 then
      insert into public.game_events(session_id, round_no, kind, message)
      values (
        p_sid,
        session_row.round_no,
        'departure',
        coalesce(public._name(auth.uid()), 'لاعب') || ' غادر المباراة.'
      );
    end if;

    select count(*) into alive_count
    from public.session_players
    where session_id = p_sid and alive;

    if alive_count = 0 then
      update public.pending_actions
      set resolved = true
      where session_id = p_sid and not resolved;
      perform public._finish(p_sid, 'none');
    elsif not exists (
      select 1 from public.pending_actions
      where session_id = p_sid and not resolved
    ) then
      win := public._check_win(p_sid);
      if win is not null then
        perform public._finish(p_sid, win);
      elsif cancelled_count > 0 then
        -- If the departing player owned the paused hunter/avenger action,
        -- resume immediately once no other special action is waiting.
        perform public._advance(p_sid, true);
      elsif session_row.phase_ends_at <= clock_timestamp() then
        perform public._advance(p_sid, false);
      end if;
    end if;
  end if;

  -- Keep the match/session history. Only detach this user from the room.
  delete from public.room_members
  where room_members.room_id = v_room_id
    and room_members.user_id = auth.uid();

  select user_id into next_host
  from public.room_members
  where room_members.room_id = v_room_id
  order by seat_no nulls last, user_id
  limit 1;

  if next_host is not null then
    update public.rooms
    set host_id = next_host
    where id = v_room_id and host_id = auth.uid();
  end if;
end;
$function$;

revoke all on function public.leave_game(uuid) from public, anon;
grant execute on function public.leave_game(uuid) to authenticated;

create or replace function public.leave_room(p_room_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare
  room_status text;
  sid uuid;
  next_host uuid;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;

  -- Do not lock the room before leave_game: game advancement locks session then room.
  select status into room_status
  from public.rooms
  where id = p_room_id;

  if not found then
    raise exception 'الغرفة غير متاحة';
  end if;

  if room_status = 'playing' then
    select id into sid
    from public.game_sessions
    where room_id = p_room_id and phase <> 'finished'
    order by created_at desc
    limit 1;

    if sid is null then
      select id into sid
      from public.game_sessions
      where room_id = p_room_id
      order by created_at desc
      limit 1;
    end if;

    if sid is null then
      raise exception 'تعذر العثور على مباراة هذه الغرفة';
    end if;

    perform public.leave_game(sid);
    return;
  end if;

  perform 1 from public.rooms where id = p_room_id for update;
  select status into room_status from public.rooms where id = p_room_id;
  if room_status = 'playing' then
    raise exception 'بدأت المباراة الآن؛ أعد المحاولة للمغادرة';
  end if;

  if not exists (
    select 1 from public.room_members
    where room_id = p_room_id and user_id = auth.uid()
  ) then
    raise exception 'أنت لست عضواً في هذه الغرفة';
  end if;

  delete from public.room_members
  where room_id = p_room_id and user_id = auth.uid();

  select user_id into next_host
  from public.room_members
  where room_id = p_room_id
  order by seat_no nulls last, user_id
  limit 1;

  if next_host is null then
    delete from public.rooms where id = p_room_id;
  else
    update public.rooms
    set host_id = next_host
    where id = p_room_id and host_id = auth.uid();
  end if;
end;
$function$;

revoke all on function public.leave_room(uuid) from public, anon;
grant execute on function public.leave_room(uuid) to authenticated;

create or replace function public._leave_idle_rooms(p_uid uuid)
returns void
language plpgsql
security definer
set search_path = public, wolfcastle_private
as $function$
declare
  r record;
  room_status text;
  session_phase text;
  next_host uuid;
begin
  -- Catch up expired games before deciding whether a membership is stale.
  perform wolfcastle_private.advance_expired_game_sessions();

  for r in
    select m.room_id, ro.status,
           gs.id as session_id, gs.phase as session_phase
    from public.room_members m
    join public.rooms ro on ro.id = m.room_id
    left join lateral (
      select id, phase
      from public.game_sessions
      where room_id = ro.id
      order by created_at desc
      limit 1
    ) gs on true
    where m.user_id = p_uid
  loop
    perform 1 from public.rooms where id = r.room_id for update;
    if not found then
      continue;
    end if;

    select ro.status, gs.phase
    into room_status, session_phase
    from public.rooms ro
    left join lateral (
      select phase
      from public.game_sessions
      where room_id = ro.id
      order by created_at desc
      limit 1
    ) gs on true
    where ro.id = r.room_id;

    if room_status = 'waiting' then
      delete from public.room_members
      where room_id = r.room_id and user_id = p_uid;

      select user_id into next_host
      from public.room_members
      where room_id = r.room_id
      order by seat_no nulls last, user_id
      limit 1;

      if next_host is null then
        delete from public.rooms where id = r.room_id;
      else
        update public.rooms set host_id = next_host
        where id = r.room_id and host_id = p_uid;
      end if;
    elsif room_status = 'finished' or session_phase = 'finished' then
      update public.rooms set status = 'finished' where id = r.room_id;
      delete from public.room_members
      where room_id = r.room_id and user_id = p_uid;
      select user_id into next_host
      from public.room_members
      where room_id = r.room_id
      order by seat_no nulls last, user_id
      limit 1;
      if next_host is not null then
        update public.rooms set host_id = next_host
        where id = r.room_id and host_id = p_uid;
      end if;
    elsif room_status = 'playing' then
      raise exception 'أنت داخل لعبة جارية';
    end if;
  end loop;
end;
$function$;

revoke all on function public._leave_idle_rooms(uuid) from public, anon, authenticated;
