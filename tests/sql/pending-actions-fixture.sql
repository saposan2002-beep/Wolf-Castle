-- Isolated fixture for the pending-action RPC migration.
-- This is deliberately a minimal test schema, not a replacement for production migrations.
do $$ begin
  if not exists (select 1 from pg_roles where rolname='authenticated') then
    create role authenticated nologin;
  end if;
  if not exists (select 1 from pg_roles where rolname='anon') then
    create role anon nologin;
  end if;
end $$;

create schema if not exists auth;
create or replace function auth.uid()
returns uuid
language sql stable
as $$
  select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;
grant usage on schema auth to authenticated, anon;
grant execute on function auth.uid() to authenticated, anon;

create table public.game_sessions (
  id uuid primary key,
  phase text not null,
  round_no integer not null default 1,
  phase_ends_at timestamptz not null default now(),
  advance_calls integer not null default 0
);
create table public.session_players (
  session_id uuid not null,
  user_id uuid not null,
  alive boolean not null,
  primary key(session_id,user_id)
);
create table public.pending_actions (
  id bigserial primary key,
  session_id uuid not null,
  user_id uuid not null,
  kind text not null,
  cause_user uuid,
  candidates uuid[],
  chosen uuid,
  round_no integer not null,
  resolved boolean not null default false,
  created_at timestamptz not null default now()
);
create table public.game_events (
  id bigserial primary key,
  session_id uuid not null,
  round_no integer not null,
  kind text not null,
  message text not null
);
create table public.night_actions (
  session_id uuid not null,
  round_no integer not null,
  target_id uuid,
  actor_id uuid,
  action text not null
);
create table public.private_player_roles (
  session_id uuid not null,
  user_id uuid not null,
  role_key text not null,
  role_payload jsonb not null default '{}'::jsonb,
  primary key(session_id,user_id)
);
create table public.player_marks (
  session_id uuid not null,
  user_id uuid not null,
  kind text not null,
  by_user uuid,
  round_no integer
);
alter table public.pending_actions enable row level security;

create or replace function public.is_session_member(p_sid uuid)
returns boolean language sql stable security definer set search_path=public
as $$
  select exists(select 1 from public.session_players
                where session_id=p_sid and user_id=auth.uid())
$$;

create or replace function public._alive(p_sid uuid,p_uid uuid)
returns boolean language sql stable security definer set search_path=public
as $$
  select exists(select 1 from public.session_players
                where session_id=p_sid and user_id=p_uid and alive)
$$;

create or replace function public._name(p_uid uuid)
returns text language sql stable security definer set search_path=public
as $body$ select p_uid::text $body$;

create or replace function public._rk(p_sid uuid,p_uid uuid)
returns text language sql stable security definer set search_path=public
as $body$ select role_key from public.private_player_roles where session_id=p_sid and user_id=p_uid $body$;

-- Exact production _die body read from Supabase on 2026-12-13.
create or replace function public._die(p_sid uuid,p_round integer,p_uid uuid,p_cause text,p_by uuid default null)
returns boolean language plpgsql security definer set search_path=public
as $function$
declare
  nm text;
  rk text;
  partner uuid;
  ph text;
  msg text;
  guard_id uuid;
begin
  if p_cause='shot' and exists(select 1 from public.game_sessions where id=p_sid and phase='night' and round_no=p_round) then
    if exists(select 1 from public.night_actions where session_id=p_sid and round_no=p_round and target_id=p_uid and action in ('protect','angel_guard')) or exists(select 1 from public.night_actions na join public.session_players bg on bg.session_id=na.session_id and bg.user_id=na.actor_id and bg.alive where na.session_id=p_sid and na.round_no=p_round and na.target_id=p_uid and na.action='guard') then
      insert into public.game_events(session_id,round_no,kind,message) values(p_sid,p_round,'protect','نجا الهدف من الحماية الليلية.');
      return false;
    end if;
    if exists(select 1 from public.night_actions na join public.private_player_roles pr on pr.session_id=na.session_id and pr.user_id=na.actor_id where na.session_id=p_sid and na.round_no=p_round and na.action='bless' and na.target_id=p_uid and not coalesce((pr.role_payload->>'blessing_blocked')::boolean,false)) then
      insert into public.game_events(session_id,round_no,kind,message) values(p_sid,p_round,'protect','أوقفت البركة الطلقة الأخيرة.');
      return false;
    end if;
  end if;
  if p_cause='wolf' then
    select na.actor_id into guard_id
    from public.night_actions na
    join public.session_players bg on bg.session_id=na.session_id and bg.user_id=na.actor_id and bg.alive
    where na.session_id=p_sid and na.round_no=p_round and na.action='guard' and na.target_id=p_uid
    limit 1;
    if guard_id is not null then
      perform public._die(p_sid,p_round,guard_id,'guard',p_uid);
      insert into public.game_events(session_id,round_no,kind,message)
      values(p_sid,p_round,'protect','تلقى الحارس الشخصي الهجوم بدلاً من اللاعب الذي يحميه.');
      return true;
    end if;
  end if;

  update public.session_players set alive=false
  where session_id=p_sid and user_id=p_uid and alive;
  if not found then return false; end if;

  nm := public._name(p_uid);
  select phase into ph from public.game_sessions where id=p_sid;
  msg := case p_cause
    when 'shot' then 'أصابت طلقة أخيرة '||nm||' فخرج من المباراة.'
    when 'revenge' then 'سقط '||nm||' ثأراً.'
    when 'love' then 'خرج '||nm||' من المباراة.'
    when 'guard' then 'ضحّى الحارس الشخصي بنفسه لحماية اللاعب.'
    when 'vote' then null
    else 'قُتل '||nm||' خلال الليل.'
  end;
  if msg is not null then
    insert into public.game_events(session_id,round_no,kind,message)
    values(p_sid,p_round,'death',msg);
  end if;

  delete from public.player_marks where session_id=p_sid and user_id=p_uid and kind='fuel';

  rk := public._rk(p_sid,p_uid);
  if rk='hunter' then
    insert into public.pending_actions(session_id,user_id,kind,round_no)
    values(p_sid,p_uid,'shot',p_round);
  elsif rk='avenger' then
    if p_by is not null and p_by<>p_uid
       and p_cause in ('wolf','sk','ww','poison','fire','shot','revenge')
       and public._alive(p_sid,p_by) then
      perform public._die(p_sid,p_round,p_by,'revenge',p_uid);
    else
      insert into public.pending_actions(session_id,user_id,kind,round_no)
      values(p_sid,p_uid,'revenge',p_round);
    end if;
  end if;

  for partner in
    select by_user from public.player_marks
    where session_id=p_sid and user_id=p_uid and kind='lover'
  loop
    perform public._die(p_sid,p_round,partner,'love',p_uid);
  end loop;

  if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
    update public.game_sessions
    set phase_ends_at=greatest(phase_ends_at,now()+interval '25 seconds')
    where id=p_sid;
  end if;
  return true;
end;
$function$;

create or replace function public._advance(p_sid uuid,p_force boolean)
returns void language plpgsql security definer set search_path=public
as $$
begin
  update public.game_sessions set advance_calls=advance_calls+1 where id=p_sid;
end
$$;

-- Mirrors the production resolver body inspected on 2026-12-13.
create or replace function public.resolve_pending_action(p_sid uuid,p_action_id bigint,p_target uuid)
returns void language plpgsql security definer set search_path=public
as $function$
declare
  pa public.pending_actions%rowtype;
  s public.game_sessions%rowtype;
  cause text;
begin
  if auth.uid() is null or not public.is_session_member(p_sid) then
    raise exception 'غير مسموح';
  end if;

  select * into s from public.game_sessions where id=p_sid for update;
  if not found or s.phase='finished' then
    raise exception 'المباراة غير متاحة';
  end if;

  select * into pa from public.pending_actions
  where id=p_action_id and session_id=p_sid for update;
  if not found or pa.resolved then
    raise exception 'الإجراء غير موجود أو تم حله مسبقاً';
  end if;
  if pa.user_id<>auth.uid() then
    raise exception 'هذا الإجراء ليس خاصاً بك';
  end if;
  if pa.kind not in ('shot','revenge') then
    raise exception 'نوع الإجراء غير مدعوم';
  end if;
  if public._alive(p_sid,auth.uid()) then
    raise exception 'يجب أن يكون صاحب الإجراء قد مات';
  end if;
  if p_target=auth.uid() or not public._alive(p_sid,p_target) then
    raise exception 'الهدف غير صالح';
  end if;
  if pa.candidates is not null and not (p_target=any(pa.candidates)) then
    raise exception 'الهدف ليس ضمن الخيارات المسموحة';
  end if;

  cause := case pa.kind when 'shot' then 'shot' else 'revenge' end;
  update public.pending_actions set chosen=p_target,resolved=true
  where id=p_action_id and not resolved;
  perform public._die(p_sid,pa.round_no,p_target,cause,pa.user_id);

  if not exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
    perform public._advance(p_sid,true);
  end if;

  insert into public.game_events(session_id,round_no,kind,message)
  values(p_sid,pa.round_no,'pending_action',
    case pa.kind when 'shot' then 'نفّذ الصياد طلقته الأخيرة.'
                 else 'نفّذ المنتقم ثأره.' end);
end
$function$;

revoke all on public.pending_actions from public, anon, authenticated;
revoke all on function public.resolve_pending_action(uuid,bigint,uuid) from public, anon;
grant execute on function public.resolve_pending_action(uuid,bigint,uuid) to authenticated;

insert into public.game_sessions(id,phase) values
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','day');
insert into public.session_players(session_id,user_id,alive) values
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111',false), -- hunter
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','22222222-2222-4222-8222-222222222222',false), -- avenger
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','33333333-3333-4333-8333-333333333333',true),  -- other member
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','44444444-4444-4444-8444-444444444444',true),  -- target
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','55555555-5555-4555-8555-555555555555',true); -- outside candidates

insert into public.pending_actions(id,session_id,user_id,kind,candidates,round_no,resolved,created_at) values
(101,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111','shot',
 array['33333333-3333-4333-8333-333333333333'::uuid],4,false,'2026-01-01 00:00:01+00'),
(102,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111','tiebreak',
 null,4,false,'2026-01-01 00:00:02+00'),
(103,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','22222222-2222-4222-8222-222222222222','revenge',
 array['44444444-4444-4444-8444-444444444444'::uuid],4,false,'2026-01-01 00:00:03+00'),
(104,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111','shot',
 null,4,true,'2026-01-01 00:00:04+00'),
(105,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','33333333-3333-4333-8333-333333333333','shot',
 null,4,false,'2026-01-01 00:00:05+00');

-- Separate death-trigger scenarios used to verify the production _die logic.
insert into public.game_sessions(id,phase,round_no) values
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','night',1),
('cccccccc-cccc-4ccc-8ccc-cccccccccccc','night',1);

insert into public.session_players(session_id,user_id,alive) values
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','77777777-7777-4777-8777-777777777777',true),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','88888888-8888-4888-8888-888888888888',true),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','99999999-9999-4999-8999-999999999999',true),
('cccccccc-cccc-4ccc-8ccc-cccccccccccc','aaaaaaaa-1111-4111-8111-111111111111',true),
('cccccccc-cccc-4ccc-8ccc-cccccccccccc','bbbbbbbb-2222-4222-8222-222222222222',true);

insert into public.private_player_roles(session_id,user_id,role_key) values
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','77777777-7777-4777-8777-777777777777','hunter'),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','88888888-8888-4888-8888-888888888888','avenger'),
('cccccccc-cccc-4ccc-8ccc-cccccccccccc','aaaaaaaa-1111-4111-8111-111111111111','avenger'),
('cccccccc-cccc-4ccc-8ccc-cccccccccccc','bbbbbbbb-2222-4222-8222-222222222222','werewolf');

