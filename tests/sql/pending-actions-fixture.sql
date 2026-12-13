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
  advance_calls integer not null default 0
);
create table public.session_players (
  session_id uuid not null,
  user_id uuid not null,
  alive boolean not null,
  primary key(session_id,user_id)
);
create table public.pending_actions (
  id bigint primary key,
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

create or replace function public._die(p_sid uuid,p_round integer,p_uid uuid,p_cause text,p_by uuid default null)
returns boolean language plpgsql security definer set search_path=public
as $$
begin
  update public.session_players set alive=false
  where session_id=p_sid and user_id=p_uid and alive;
  return found;
end
$$;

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
