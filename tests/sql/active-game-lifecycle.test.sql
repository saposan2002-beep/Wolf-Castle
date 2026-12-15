-- Regression tests for online-game departure and autonomous phase advancement.
begin;

do $$
begin
  if has_function_privilege('anon', 'public.leave_game(uuid)', 'EXECUTE') then
    raise exception 'anon must not execute leave_game';
  end if;
  if has_function_privilege('authenticated', 'wolfcastle_private.advance_expired_game_sessions()', 'EXECUTE') then
    raise exception 'authenticated must not execute the private game worker';
  end if;
end $$;

-- A live match continues when one wolf voluntarily leaves.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000001',
        'f1000000-0000-4000-8000-000000000011', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000001',
        'f1000000-0000-4000-8000-000000000001', 'night', 1, now() + interval '5 minutes');

insert into public.profiles(id, display_name) values
('f1000000-0000-4000-8000-000000000011', 'Leaving Wolf'),
('f1000000-0000-4000-8000-000000000012', 'Villager 2'),
('f1000000-0000-4000-8000-000000000013', 'Villager 3'),
('f1000000-0000-4000-8000-000000000014', 'Villager 4'),
('f1000000-0000-4000-8000-000000000015', 'Leaving Wolf 2');

insert into public.room_members(room_id, user_id, seat_no) values
('f1000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000011', 1),
('f1000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000012', 2),
('f1000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000013', 3),
('f1000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000014', 4),
('f1000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000015', 5);

insert into public.session_players(session_id, user_id, seat_no, alive) values
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000011', 1, true),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000012', 2, true),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000013', 3, true),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000014', 4, true),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000015', 5, true);

insert into public.role_catalog(key, faction, name_ar, implemented)
values ('werewolf', 'wolves', 'مستذئب', true),
       ('villager', 'village', 'قروي', true),
       ('hunter', 'village', 'صياد', true)
on conflict (key) do update set faction = excluded.faction;

insert into public.private_player_roles(session_id, user_id, role_key) values
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000011', 'werewolf'),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000012', 'villager'),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000013', 'villager'),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000014', 'villager'),
('f2000000-0000-4000-8000-000000000001', 'f1000000-0000-4000-8000-000000000015', 'werewolf');

select set_config('request.jwt.claim.sub', 'f1000000-0000-4000-8000-000000000011', true);
select public.game_heartbeat('f2000000-0000-4000-8000-000000000001');
do $$
begin
  if (select last_seen_at < now() - interval '1 minute'
      from public.session_players
      where session_id='f2000000-0000-4000-8000-000000000001'
        and user_id='f1000000-0000-4000-8000-000000000011') then
    raise exception 'game heartbeat did not refresh last_seen_at';
  end if;
end $$;
select public.leave_room('f1000000-0000-4000-8000-000000000001');

do $$
begin
  if (select count(*) from public.session_players
      where session_id='f2000000-0000-4000-8000-000000000001' and alive) <> 4 then
    raise exception 'leaving one player should leave the remaining players alive';
  end if;
  if exists(select 1 from public.room_members
            where room_id='f1000000-0000-4000-8000-000000000001'
              and user_id='f1000000-0000-4000-8000-000000000011') then
    raise exception 'departing player remained in room_members';
  end if;
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000001') <> 'night' then
    raise exception 'active match should continue when no win condition is met';
  end if;
  if (select status from public.rooms
      where id='f1000000-0000-4000-8000-000000000001') <> 'playing' then
    raise exception 'room should remain playing while players remain';
  end if;
end $$;

-- The worker advances an expired phase even with no client invoking advance_phase.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000002',
        'f1000000-0000-4000-8000-000000000021', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000002',
        'f1000000-0000-4000-8000-000000000002', 'night', 1, now() - interval '1 minute');

insert into public.profiles(id, display_name) values
('f1000000-0000-4000-8000-000000000021', 'Wolf'),
('f1000000-0000-4000-8000-000000000022', 'Villager A'),
('f1000000-0000-4000-8000-000000000023', 'Villager B');

insert into public.room_members(room_id, user_id, seat_no) values
('f1000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000021', 1),
('f1000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000022', 2),
('f1000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000023', 3);

insert into public.session_players(session_id, user_id, seat_no, alive) values
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000021', 1, true),
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000022', 2, true),
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000023', 3, true);

insert into public.private_player_roles(session_id, user_id, role_key) values
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000021', 'werewolf'),
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000022', 'villager'),
('f2000000-0000-4000-8000-000000000002', 'f1000000-0000-4000-8000-000000000023', 'villager');

select wolfcastle_private.advance_expired_game_sessions();

do $$
begin
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000002') <> 'day' then
    raise exception 'expired night phase was not advanced by worker';
  end if;
end $$;

-- An expired hunter/avenger decision is timed out, then the paused phase resumes.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000004',
        'f1000000-0000-4000-8000-000000000041', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000004',
        'f1000000-0000-4000-8000-000000000004', 'night', 1, now() - interval '1 minute');

insert into public.profiles(id, display_name) values
('f1000000-0000-4000-8000-000000000041', 'Wolf 2'),
('f1000000-0000-4000-8000-000000000042', 'Villager C'),
('f1000000-0000-4000-8000-000000000043', 'Villager D'),
('f1000000-0000-4000-8000-000000000044', 'Hunter');

insert into public.session_players(session_id, user_id, seat_no, alive) values
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000041', 1, true),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000042', 2, true),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000043', 3, true),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000044', 4, false);

insert into public.private_player_roles(session_id, user_id, role_key) values
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000041', 'werewolf'),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000042', 'villager'),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000043', 'villager'),
('f2000000-0000-4000-8000-000000000004', 'f1000000-0000-4000-8000-000000000044', 'hunter');

insert into public.pending_actions(session_id, user_id, kind, round_no, resolved, created_at)
values ('f2000000-0000-4000-8000-000000000004',
        'f1000000-0000-4000-8000-000000000044', 'shot', 1, false, now() - interval '1 minute');

select wolfcastle_private.advance_expired_game_sessions();

do $$
begin
  if not (select resolved from public.pending_actions
          where session_id='f2000000-0000-4000-8000-000000000004'
            and kind='shot') then
    raise exception 'expired hunter action was not timed out';
  end if;
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000004') <> 'day' then
    raise exception 'phase did not resume after hunter timeout';
  end if;
end $$;

-- Players absent for the 3-minute grace period are forfeited and detached.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000005',
        'f1000000-0000-4000-8000-000000000051', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000005',
        'f1000000-0000-4000-8000-000000000005', 'day', 1, now() + interval '10 minutes');

insert into public.profiles(id, display_name) values
('f1000000-0000-4000-8000-000000000051', 'Offline Wolf'),
('f1000000-0000-4000-8000-000000000052', 'Online Villager A'),
('f1000000-0000-4000-8000-000000000053', 'Online Villager B');

insert into public.room_members(room_id, user_id, seat_no) values
('f1000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000051', 1),
('f1000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000052', 2),
('f1000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000053', 3);

insert into public.session_players(session_id, user_id, seat_no, alive, last_seen_at) values
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000051', 1, true, now() - interval '4 minutes'),
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000052', 2, true, now()),
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000053', 3, true, now());

insert into public.private_player_roles(session_id, user_id, role_key) values
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000051', 'werewolf'),
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000052', 'villager'),
('f2000000-0000-4000-8000-000000000005', 'f1000000-0000-4000-8000-000000000053', 'villager');

select wolfcastle_private.advance_expired_game_sessions();

do $$
begin
  if (select alive from public.session_players
      where session_id='f2000000-0000-4000-8000-000000000005'
        and user_id='f1000000-0000-4000-8000-000000000051') then
    raise exception 'stale player was not marked as departed';
  end if;
  if exists(select 1 from public.room_members
            where room_id='f1000000-0000-4000-8000-000000000005'
              and user_id='f1000000-0000-4000-8000-000000000051') then
    raise exception 'stale player membership was not removed';
  end if;
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000005') <> 'finished' then
    raise exception 'match did not finish after the last wolf disconnected';
  end if;
end $$;

-- Leaving the last player ends the match but preserves its history.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000003',
        'f1000000-0000-4000-8000-000000000031', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000003',
        'f1000000-0000-4000-8000-000000000003', 'night', 1, now() + interval '5 minutes');

insert into public.profiles(id, display_name) values
('f1000000-0000-4000-8000-000000000031', 'Last Player');

insert into public.room_members(room_id, user_id, seat_no)
values ('f1000000-0000-4000-8000-000000000003', 'f1000000-0000-4000-8000-000000000031', 1);

insert into public.session_players(session_id, user_id, seat_no, alive)
values ('f2000000-0000-4000-8000-000000000003', 'f1000000-0000-4000-8000-000000000031', 1, true);

insert into public.private_player_roles(session_id, user_id, role_key)
values ('f2000000-0000-4000-8000-000000000003', 'f1000000-0000-4000-8000-000000000031', 'werewolf');

select set_config('request.jwt.claim.sub', 'f1000000-0000-4000-8000-000000000031', true);
select public.leave_game('f2000000-0000-4000-8000-000000000003');

do $$
begin
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000003') <> 'finished' then
    raise exception 'last departure did not finish the match';
  end if;
  if (select status from public.rooms
      where id='f1000000-0000-4000-8000-000000000003') <> 'finished' then
    raise exception 'last departure did not finish the room';
  end if;
  if not exists(select 1 from public.rooms
                where id='f1000000-0000-4000-8000-000000000003') then
    raise exception 'finished room history was deleted';
  end if;
  if not exists(select 1 from public.game_sessions
                where id='f2000000-0000-4000-8000-000000000003') then
    raise exception 'finished game history was deleted';
  end if;
end $$;

-- A stale one-player game is finished during room creation cleanup.
insert into public.rooms(id, host_id, status, discussion_seconds, voting_seconds, night_seconds, tie_rule)
values ('f1000000-0000-4000-8000-000000000006',
        'f1000000-0000-4000-8000-000000000061', 'playing', 120, 30, 60, 'none');

insert into public.game_sessions(id, room_id, phase, round_no, phase_ends_at)
values ('f2000000-0000-4000-8000-000000000006',
        'f1000000-0000-4000-8000-000000000006', 'night', 1, now() - interval '1 minute');

insert into public.profiles(id, display_name)
values ('f1000000-0000-4000-8000-000000000061', 'Legacy Player');

insert into public.room_members(room_id, user_id, seat_no)
values ('f1000000-0000-4000-8000-000000000006',
        'f1000000-0000-4000-8000-000000000061', 1);

insert into public.session_players(session_id, user_id, seat_no, alive)
values ('f2000000-0000-4000-8000-000000000006',
        'f1000000-0000-4000-8000-000000000061', 1, true);

insert into public.private_player_roles(session_id, user_id, role_key)
values ('f2000000-0000-4000-8000-000000000006',
        'f1000000-0000-4000-8000-000000000061', 'werewolf');

select public._leave_idle_rooms('f1000000-0000-4000-8000-000000000061');

do $$
begin
  if (select phase from public.game_sessions
      where id='f2000000-0000-4000-8000-000000000006') <> 'finished' then
    raise exception 'expired legacy one-player match was not finished';
  end if;
  if exists(select 1 from public.room_members
            where room_id='f1000000-0000-4000-8000-000000000006'
              and user_id='f1000000-0000-4000-8000-000000000061') then
    raise exception 'finished match membership was not cleaned before new room';
  end if;
  if not exists(select 1 from public.rooms
                where id='f1000000-0000-4000-8000-000000000006'
                  and status='finished') then
    raise exception 'finished room history was not preserved';
  end if;
end $$;

rollback;
