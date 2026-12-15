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
create schema if not exists extensions;
create extension if not exists pgcrypto with schema extensions;
create or replace function auth.uid()
returns uuid
language sql stable
as $$
  select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;
grant usage on schema auth to authenticated, anon;
grant execute on function auth.uid() to authenticated, anon;

create table public.rooms (
 id uuid primary key, host_id uuid, status text not null default 'playing',
 discussion_seconds integer not null default 120,
 voting_seconds integer not null default 30,
 night_seconds integer not null default 60,
 tie_rule text not null default 'none'
);
create table public.game_sessions (
 id uuid primary key default gen_random_uuid(), room_id uuid, phase text not null,
 round_no integer not null default 1, phase_ends_at timestamptz not null default now(),
 phase_started_at timestamptz not null default now(), revoted boolean not null default false,
 winner text, winner_users uuid[] not null default '{}', next_phase text, prot uuid[] not null default '{}',
 advance_calls integer not null default 0,
 created_at timestamptz not null default now()
);
create table public.profiles (id uuid primary key, display_name text not null);
create table public.role_catalog (key text primary key, faction text, name_ar text, max_count integer not null default 1, auto_fill boolean not null default false, implemented boolean not null default false, sort integer not null default 100, min_count integer not null default 0);

create table public.room_members(room_id uuid not null,user_id uuid not null,seat_no integer, is_ready boolean not null default false,primary key(room_id,user_id));
create table public.room_setup(
 room_id uuid primary key, random_mode boolean not null default false,
 counts jsonb not null default '{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb,
 updated_at timestamptz not null default now(), enabled text[] not null default '{}'
);

create table public.game_votes (
 session_id uuid not null, round_no integer not null, voter_id uuid not null,
 target_id uuid not null, created_at timestamptz not null default now(),
 primary key(session_id,round_no,voter_id)
);

create table public.session_players (
  session_id uuid not null,
  user_id uuid not null,
  seat_no integer,
  alive boolean not null default true,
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
  round_no integer,
  unique(session_id,user_id,kind,by_user)
);
alter table public.pending_actions enable row level security;

create or replace function public.is_session_member(p_sid uuid)
returns boolean language sql stable security definer set search_path=public
as $$
  select exists(select 1 from public.session_players
                where session_id=p_sid and user_id=auth.uid())
$$;

CREATE OR REPLACE FUNCTION public._alive(p_sid uuid, p_uid uuid)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
  select exists(select 1 from public.session_players where session_id=p_sid and user_id=p_uid and alive) $function$;


CREATE OR REPLACE FUNCTION public._name(p_uid uuid)
 RETURNS text
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
  select display_name from public.profiles where id=p_uid $function$;


CREATE OR REPLACE FUNCTION public._rk(p_sid uuid, p_uid uuid)
 RETURNS text
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
  select role_key from public.private_player_roles where session_id=p_sid and user_id=p_uid $function$;

CREATE OR REPLACE FUNCTION public.my_role(p_sid uuid)
 RETURNS jsonb
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare r text; mates jsonb := '[]'::jsonb;
begin
  select role_key into r from public.private_player_roles
  where session_id=p_sid and user_id=auth.uid();
  if r is null then return null; end if;
  if r='werewolf' then
    select coalesce(jsonb_agg(user_id),'[]'::jsonb) into mates
    from public.private_player_roles
    where session_id=p_sid and role_key='werewolf' and user_id<>auth.uid();
  end if;
  return jsonb_build_object('role',r,'mates',mates);
end;
$function$;


CREATE OR REPLACE FUNCTION public._die(p_sid uuid, p_round integer, p_uid uuid, p_cause text, p_by uuid DEFAULT NULL::uuid)
 RETURNS boolean
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  nm text;
  rk text;
  partner uuid;
  ph text;
  msg text;
  guard_id uuid;
begin
  -- A hunter shot during the same night is stopped by active protection.
  if p_cause='shot' and exists(select 1 from public.game_sessions where id=p_sid and phase='night' and round_no=p_round) then
    if exists(select 1 from public.night_actions where session_id=p_sid and round_no=p_round and target_id=p_uid and action in ('protect','angel_guard')) or exists(select 1 from public.night_actions na join public.session_players bg on bg.session_id=na.session_id and bg.user_id=na.actor_id and bg.alive where na.session_id=p_sid and na.round_no=p_round and na.target_id=p_uid and na.action='guard') then
      insert into public.game_events(session_id,round_no,kind,message) values(p_sid,p_round,'protect','نجا الهدف من الطلقة الأخيرة بفضل الحماية الليلية.');
      return false;
    end if;
    if exists(select 1 from public.night_actions na join public.private_player_roles pr on pr.session_id=na.session_id and pr.user_id=na.actor_id where na.session_id=p_sid and na.round_no=p_round and na.action='bless' and na.target_id=p_uid and not coalesce((pr.role_payload->>'blessing_blocked')::boolean,false)) then
      insert into public.game_events(session_id,round_no,kind,message) values(p_sid,p_round,'protect','أوقفت البركة المقدسة الطلقة الأخيرة.');
      return false;
    end if;
  end if;
  -- Bodyguard takes a wolf attack aimed at the protected player.
  if p_cause='wolf' then
    select na.actor_id into guard_id
    from public.night_actions na
    join public.session_players bg
      on bg.session_id=na.session_id and bg.user_id=na.actor_id and bg.alive
    where na.session_id=p_sid
      and na.round_no=p_round
      and na.action='guard'
      and na.target_id=p_uid
    limit 1;

    if guard_id is not null then
      perform public._die(p_sid,p_round,guard_id,'guard',p_uid);
      insert into public.game_events(session_id,round_no,kind,message)
      values(p_sid,p_round,'protect','تلقى الحارس الشخصي الهجوم بدلاً من اللاعب الذي يحميه.');
      return true;
    end if;
  end if;

  update public.session_players
  set alive=false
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

  delete from public.player_marks
  where session_id=p_sid and user_id=p_uid and kind='fuel';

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

  if exists(
    select 1 from public.pending_actions
    where session_id=p_sid and not resolved
  ) then
    update public.game_sessions
    set phase_ends_at=greatest(phase_ends_at,now()+interval '25 seconds')
    where id=p_sid;
  end if;
  return true;
end;
$function$;


CREATE OR REPLACE FUNCTION public._team_of(p_key text)
 RETURNS text
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
  select case when p_key='werewolf' then 'wolves' when (select faction from public.role_catalog where key=p_key)='village' then 'village' else p_key end $function$;


CREATE OR REPLACE FUNCTION public._check_win(p_sid uuid)
 RETURNS text
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  a integer;
  w integer;
  ww integer;
  sk integer;
  ar integer;
  p1 uuid;
  p2 uuid;
  r1 text;
  r2 text;
  last_rk text;
  last_faction text;
begin
  select count(sp.user_id),
         count(*) filter (where r.role_key='werewolf'),
         count(*) filter (where r.role_key='white_wolf'),
         count(*) filter (where r.role_key='serial_killer'),
         count(*) filter (where r.role_key='arsonist')
    into a,w,ww,sk,ar
  from public.session_players sp
  left join public.private_player_roles r
    on r.session_id=sp.session_id and r.user_id=sp.user_id
  where sp.session_id=p_sid and sp.alive;

  if a=0 then return 'none'; end if;

  -- لا نحسم المباراة إذا كانت بيانات دور لاعب حي ناقصة.
  if exists (
    select 1 from public.session_players sp
    left join public.private_player_roles r
      on r.session_id=sp.session_id and r.user_id=sp.user_id
    where sp.session_id=p_sid and sp.alive and r.user_id is null
  ) then
    return null;
  end if;

  -- فوز العاشقين إذا كانا آخر لاعبين ومن فريقين مختلفين.
  if a=2 then
    select m.user_id,m.by_user into p1,p2
    from public.player_marks m
    join public.session_players s1
      on s1.session_id=m.session_id and s1.user_id=m.user_id and s1.alive
    join public.session_players s2
      on s2.session_id=m.session_id and s2.user_id=m.by_user and s2.alive
    where m.session_id=p_sid and m.kind='lover'
    limit 1;

    if p1 is not null then
      r1 := public._rk(p_sid,p1);
      r2 := public._rk(p_sid,p2);
      if public._team_of(r1) is distinct from public._team_of(r2) then
        return 'lovers';
      end if;
    end if;
  end if;

  -- حالة اللاعب الأخير: لا نفترض أن أي دور مستقل هو الحارق.
  if a=1 then
    select r.role_key,c.faction into last_rk,last_faction
    from public.session_players sp
    join public.private_player_roles r
      on r.session_id=sp.session_id and r.user_id=sp.user_id
    left join public.role_catalog c on c.key=r.role_key
    where sp.session_id=p_sid and sp.alive
    limit 1;

    case last_rk
      when 'werewolf' then return 'wolves';
      when 'white_wolf' then return 'white_wolf';
      when 'serial_killer' then return 'serial_killer';
      when 'arsonist' then return 'arsonist';
      else
        if last_faction='village' then return 'villagers'; end if;
        return 'none';
    end case;
  end if;

  -- انتصار القرية عند اختفاء كل الأدوار القاتلة.
  if w+ww+sk+ar=0 then return 'villagers'; end if;

  -- لا ينتصر المستذئبون بالتعادل العددي ما دام قاتل مستقل آخر حياً.
  if ww+sk+ar=0 and w >= a-w then return 'wolves'; end if;

  return null;
end;
$function$;


CREATE OR REPLACE FUNCTION public._finish(p_sid uuid, p_win text, p_only uuid[] DEFAULT NULL::uuid[])
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare ids uuid[] := '{}'; ang uuid[]; rid uuid; rnd int; msg text;
begin
  if p_win='wolves' then
    select coalesce(array_agg(user_id),'{}') into ids from public.private_player_roles where session_id=p_sid and role_key='werewolf';
  elsif p_win='villagers' then
    select coalesce(array_agg(r.user_id),'{}') into ids from public.private_player_roles r join public.role_catalog c on c.key=r.role_key where r.session_id=p_sid and c.faction='village';
  elsif p_win='lovers' then
    select coalesce(array_agg(sp.user_id),'{}') into ids from public.session_players sp where sp.session_id=p_sid and sp.alive and exists(select 1 from public.player_marks m where m.session_id=p_sid and m.user_id=sp.user_id and m.kind='lover');
  elsif p_win in ('white_wolf','serial_killer','arsonist') then
    select coalesce(array_agg(r.user_id),'{}') into ids from public.private_player_roles r join public.session_players sp on sp.session_id=r.session_id and sp.user_id=r.user_id where r.session_id=p_sid and r.role_key=p_win and sp.alive;
  elsif p_only is not null then ids := p_only;
  end if;
  select coalesce(array_agg(r.user_id),'{}') into ang from public.private_player_roles r
    where r.session_id=p_sid and r.role_key='guardian_angel'
      and exists(select 1 from public.session_players sp where sp.session_id=p_sid and sp.user_id=(r.role_payload->>'target')::uuid and sp.alive);
  select room_id, round_no into rid, rnd from public.game_sessions where id=p_sid;
  update public.game_sessions set phase='finished', winner=p_win, winner_users=(select coalesce(array_agg(distinct x),'{}') from unnest(ids||ang) x), phase_ends_at=now(), next_phase=null where id=p_sid;
  update public.rooms set status='finished' where id=rid;
  msg := case p_win when 'wolves' then 'فاز المستذئبون!' when 'villagers' then 'فاز القرويون!' when 'lovers' then 'فاز العاشقان معاً!'
    when 'jester' then 'فاز المهرج بإقصائه بالتصويت!' when 'tanner' then 'فاز الدباغ بإقصائه بالتصويت!' when 'white_wolf' then 'فاز المستذئب الأبيض!'
    when 'serial_killer' then 'فاز القاتل المتسلسل!' when 'arsonist' then 'فاز الحارق!' else 'انتهت المباراة بلا فائز.' end;
  insert into public.game_events(session_id,round_no,kind,message) values(p_sid,rnd,'win',msg);
  if cardinality(ang)>0 then insert into public.game_events(session_id,round_no,kind,message) values(p_sid,rnd,'win','نجح الملاك الحارس في مهمته وفاز أيضاً.'); end if;
end $function$;


CREATE OR REPLACE FUNCTION public._advance(p_sid uuid, p_force boolean)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  s public.game_sessions%rowtype;
  rm public.rooms%rowtype;
  tgt uuid;
  prot uuid;
  psn uuid;
  psn_by uuid;
  angel_tgt uuid;
  arsonist_id uuid;
  fuel_tgt uuid;
  fire_v uuid;
  sk_tgt uuid;
  sk_by uuid;
  ww_tgt uuid;
  ww_by uuid;
  bless_tgt uuid;
  bless_by uuid;
  bless_blocked boolean := false;
  slept boolean;
  victims uuid[];
  v uuid;
  died boolean;
  any_dead boolean := false;
  top integer;
  cnt integer;
  nm text;
  win text;
  eliminated_role text;
  tied_ids uuid[];
  leader_id uuid;
  leader_attempted boolean;
  prior_tiebreak uuid;
begin
  select * into s from public.game_sessions where id=p_sid for update;
  if not found or s.phase='finished' then return; end if;
  if not p_force and now() < s.phase_ends_at then return; end if;
  select * into rm from public.rooms where id=s.room_id;

  if s.phase='night' then
    slept := exists(
      select 1 from public.night_actions
      where session_id=p_sid and round_no=s.round_no and action='sleep'
    );
    tgt := null;
    if not slept then
      select target_id into tgt
      from (
        select target_id,count(*) c
        from public.night_actions
        where session_id=p_sid and round_no=s.round_no and action='kill'
        group by target_id
        order by c desc,random()
        limit 1
      ) t;
    end if;

    select target_id into prot
    from public.night_actions
    where session_id=p_sid and round_no=s.round_no and action='protect'
    limit 1;
    if tgt is not null and tgt is not distinct from prot then tgt := null; end if;
    select target_id into angel_tgt from public.night_actions where session_id=p_sid and round_no=s.round_no and action='angel_guard' limit 1;
    if tgt is not null and tgt is not distinct from angel_tgt then tgt := null; end if;

    select target_id,actor_id into psn,psn_by
    from public.night_actions
    where session_id=p_sid and round_no=s.round_no and action='poison'
    limit 1;

    select target_id,actor_id into sk_tgt,sk_by
    from public.night_actions
    where session_id=p_sid and round_no=s.round_no and action='serial_kill'
    limit 1;

    select target_id,actor_id into ww_tgt,ww_by from public.night_actions where session_id=p_sid and round_no=s.round_no and action='ww_kill' limit 1;

    select target_id,actor_id into bless_tgt,bless_by
    from public.night_actions
    where session_id=p_sid and round_no=s.round_no and action='bless'
    limit 1;

    -- The priest's blessing blocks exactly one lethal attack: wolf first,
    -- otherwise the serial killer. It does not block poison.
    if bless_tgt is not null then
      if bless_tgt is not distinct from tgt then
        bless_blocked := true;
        tgt := null;
      elsif bless_tgt is not distinct from sk_tgt then
        bless_blocked := true;
        sk_tgt := null;
      elsif bless_tgt is not distinct from ww_tgt then
        bless_blocked := true;
        ww_tgt := null;
      end if;
      if bless_by is not null and bless_blocked then
        update public.private_player_roles set role_payload=jsonb_set(coalesce(role_payload,'{}'::jsonb),'{blessing_blocked}','true'::jsonb,true) where session_id=p_sid and user_id=bless_by;
      end if;
    end if;

    victims := array_remove(array[tgt,sk_tgt,ww_tgt,psn],null);
    for v in select distinct u from unnest(victims) u loop
      if v=psn then
        died := public._die(p_sid,s.round_no,v,'poison',psn_by);
      elsif v=sk_tgt then
        died := public._die(p_sid,s.round_no,v,'sk',sk_by);
      elsif v=ww_tgt then
        died := public._die(p_sid,s.round_no,v,'ww',ww_by);
      else
        died := public._die(p_sid,s.round_no,v,'wolf',null);
      end if;
      any_dead := any_dead or died;
    end loop;

    -- Resolve each arsonist independently: one fuel target or ignite all their marked targets.
    for arsonist_id in select actor_id from public.night_actions where session_id=p_sid and round_no=s.round_no and action in ('fuel','ignite') loop
      if exists(select 1 from public.night_actions where session_id=p_sid and round_no=s.round_no and actor_id=arsonist_id and action='fuel') then
        select target_id into fuel_tgt from public.night_actions where session_id=p_sid and round_no=s.round_no and actor_id=arsonist_id and action='fuel';
        if exists(select 1 from public.session_players where session_id=p_sid and user_id=fuel_tgt and alive) then
          insert into public.player_marks(session_id,user_id,kind,by_user,round_no) values(p_sid,fuel_tgt,'fuel',arsonist_id,s.round_no) on conflict(session_id,user_id,kind,by_user) do update set round_no=excluded.round_no;
        end if;
      elsif exists(select 1 from public.night_actions where session_id=p_sid and round_no=s.round_no and actor_id=arsonist_id and action='ignite') then
        for fire_v in select user_id from public.player_marks where session_id=p_sid and kind='fuel' and by_user=arsonist_id loop
          died:=public._die(p_sid,s.round_no,fire_v,'fire',arsonist_id);
          any_dead:=any_dead or died;
        end loop;
        delete from public.player_marks where session_id=p_sid and kind='fuel' and by_user=arsonist_id;
      end if;
    end loop;
    if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then return; end if;
    if not any_dead and not exists(select 1 from public.game_events where session_id=p_sid and round_no=s.round_no and kind='death') then
      insert into public.game_events(session_id,round_no,kind,message)
      values(p_sid,s.round_no,'safe','مرّت الليلة بسلام ولم يُقتل أحد.');
    end if;

    win := public._check_win(p_sid);
    if win is not null then
      perform public._finish(p_sid,win);
      return;
    end if;

    update public.game_sessions
    set phase='day',phase_ends_at=now()+make_interval(secs=>rm.discussion_seconds)
    where id=p_sid;
    return;

  elsif s.phase='day' then
    update public.game_sessions
    set phase='vote',revoted=false,phase_ends_at=now()+make_interval(secs=>rm.voting_seconds)
    where id=p_sid;
    return;

  elsif s.phase='vote' then
    if exists(select 1 from public.pending_actions where session_id=p_sid and round_no=s.round_no and kind='tiebreak' and not resolved) then
      if now()<s.phase_ends_at then return; end if;
      update public.pending_actions set resolved=true where session_id=p_sid and round_no=s.round_no and kind='tiebreak' and not resolved;
    end if;
    select chosen into prior_tiebreak from public.pending_actions where session_id=p_sid and round_no=s.round_no and kind='tiebreak' and resolved and chosen is not null order by created_at desc limit 1;
    select exists(select 1 from public.pending_actions where session_id=p_sid and round_no=s.round_no and kind='tiebreak') into leader_attempted;
    select target_id,c into tgt,top
    from (
      select gv.target_id,
             sum(case when r.role_key='mayor' then 2 else 1 end)::integer c
      from public.game_votes gv
      left join public.private_player_roles r
        on r.session_id=gv.session_id and r.user_id=gv.voter_id
      where gv.session_id=p_sid and gv.round_no=s.round_no
      group by gv.target_id
      order by c desc,gv.target_id
      limit 1
    ) t;

    if tgt is null then
      insert into public.game_events(session_id,round_no,kind,message)
      values(p_sid,s.round_no,'vote','لم يصوّت أحد، ولم يخرج أحد.');
    else
      select count(*) into cnt
      from (
        select 1
        from public.game_votes gv
        left join public.private_player_roles r
          on r.session_id=gv.session_id and r.user_id=gv.voter_id
        where gv.session_id=p_sid and gv.round_no=s.round_no
        group by gv.target_id
        having sum(case when r.role_key='mayor' then 2 else 1 end)=top
      ) x;

      if prior_tiebreak is not null then tgt:=prior_tiebreak; cnt:=1; end if;
    if cnt>1 then
      if not leader_attempted then
        select array_agg(q.target_id order by q.target_id) into tied_ids from (          select gv.target_id from public.game_votes gv left join public.private_player_roles r on r.session_id=gv.session_id and r.user_id=gv.voter_id          where gv.session_id=p_sid and gv.round_no=s.round_no group by gv.target_id          having sum(case when r.role_key='mayor' then 2 else 1 end)=top        ) q;
        select pr.user_id into leader_id from public.private_player_roles pr join public.session_players sp on sp.session_id=pr.session_id and sp.user_id=pr.user_id and sp.alive        where pr.session_id=p_sid and pr.role_key='leader' and not coalesce((pr.role_payload->>'leader_used')::boolean,false)        order by random() limit 1;
        if leader_id is not null and coalesce(array_length(tied_ids,1),0)>1 then
          insert into public.pending_actions(session_id,user_id,kind,candidates,round_no)          values(p_sid,leader_id,'tiebreak',tied_ids,s.round_no);
          update public.game_sessions set phase_ends_at=now()+interval '25 seconds' where id=p_sid;
          insert into public.game_events(session_id,round_no,kind,message) values(p_sid,s.round_no,'leader_tiebreak','تعادل في التصويت: ينتظر اختيار القائد.');
          return;
        end if;
      end if;
        if rm.tie_rule='revote' and not s.revoted then
          delete from public.game_votes
          where session_id=p_sid and round_no=s.round_no;
          insert into public.game_events(session_id,round_no,kind,message)
          values(p_sid,s.round_no,'vote','تعادل في الأصوات: إعادة التصويت.');
          update public.game_sessions
          set revoted=true,phase_ends_at=now()+make_interval(secs=>rm.voting_seconds)
          where id=p_sid;
          return;
        end if;
        insert into public.game_events(session_id,round_no,kind,message)
        values(p_sid,s.round_no,'vote','تعادل في الأصوات: لم يخرج أحد.');
      else
        select role_key into eliminated_role
        from public.private_player_roles
        where session_id=p_sid and user_id=tgt;

        died := public._die(p_sid,s.round_no,tgt,'vote',null);

        select display_name into nm from public.profiles where id=tgt;
        insert into public.game_events(session_id,round_no,kind,message)
        values(p_sid,s.round_no,'vote','صوّت اللاعبون لإخراج '||coalesce(nm,'لاعب')||' ('||top||' أصوات).');

        if (died or not exists(select 1 from public.session_players where session_id=p_sid and user_id=tgt and alive)) and eliminated_role in ('jester','tanner') then
          perform public._finish(p_sid,eliminated_role,array[tgt]);
          return;
        end if;
      end if;
    end if;

    if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then return; end if;
    win := public._check_win(p_sid);
    if win is not null then
      perform public._finish(p_sid,win);
      return;
    end if;

    update public.game_sessions
    set round_no=s.round_no+1,phase='night',revoted=false,
        phase_ends_at=now()+make_interval(secs=>rm.night_seconds)
    where id=p_sid;
    insert into public.game_events(session_id,round_no,kind,message)
    values(p_sid,s.round_no+1,'night','حلّ الليل.');
    return;
  else
    return;
  end if;
end;
$function$;


CREATE OR REPLACE FUNCTION public._secure_int(p_max integer)
 RETURNS integer
 LANGUAGE sql
 SET search_path TO 'public', 'extensions'
AS $function$
  select case when p_max<=0 then 0 else (abs(('x'||encode(gen_random_bytes(4),'hex'))::bit(32)::bigint) % (p_max+1))::int end $function$
;

CREATE OR REPLACE FUNCTION public.check_room_setup(p_room uuid, p_for_start boolean DEFAULT false)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare rm public.rooms%rowtype; st public.room_setup%rowtype; n int; counts jsonb; rnd boolean; errs text[] := '{}'::text[]; warns text[] := '{}'::text[];
        w int; effw int; s int := 0; c int; cat record; vill int; pend text;
begin
  select * into rm from public.rooms where id=p_room;
  if not found or rm.host_id<>auth.uid() then raise exception 'هذه الصفحة لسيد الغرفة فقط'; end if;
  select count(*) into n from public.room_members where room_id=p_room;
  select * into st from public.room_setup where room_id=p_room;
  counts := coalesce(st.counts,'{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb); rnd := coalesce(st.random_mode,false);
  if n < 4 then errs := array_append(errs,'يلزم 4 لاعبين على الأقل لبدء المباراة'); end if;
  w := coalesce((counts->>'werewolf')::int,0);
  if w < 1 then errs := array_append(errs,'يجب اختيار مستذئب واحد على الأقل'); end if;
  if w > 2 then errs := array_append(errs,'لا يمكن أن يزيد عدد المستذئبين عن اثنين'); end if;
  effw := case when n>=6 then least(greatest(w,1),2) else 1 end;
  if w = 2 and n < 6 then warns := array_append(warns,'عدد اللاعبين أقل من 6، لذلك سيكون هناك مستذئب واحد فقط'); end if;
  for cat in select * from public.role_catalog where key not in ('werewolf','villager') order by sort loop
    c := coalesce((counts->>cat.key)::int,0);
    if c > 0 and not cat.implemented then errs := array_append(errs,'الدور «'||cat.name_ar||'» غير مفعّل بعد'); end if;
    if c > cat.max_count then errs := array_append(errs,'عدد غير مسموح للدور «'||cat.name_ar||'»'); end if;
    s := s + c;
  end loop;
  vill := n - effw - s;
  if not rnd and vill < 0 then errs := array_append(errs,'مجموع الأدوار ('||(effw+s)||') أكبر من عدد اللاعبين ('||n||')'); end if;
  if rnd and effw + s > n then warns := array_append(warns,'سيختار الخادم عشوائياً الأدوار التي تناسب عدد اللاعبين'); end if;
  select string_agg(p.display_name,'، ') into pend from public.room_members m join public.profiles p on p.id=m.user_id where m.room_id=p_room and m.user_id<>rm.host_id and not m.is_ready;
  if pend is not null then
    if p_for_start then errs := array_append(errs,'بانتظار جاهزية: '||pend); else warns := array_append(warns,'لم يضغط الجاهزية بعد: '||pend); end if;
  end if;
  return jsonb_build_object('ok',cardinality(errs)=0,'errors',to_jsonb(errs),'warnings',to_jsonb(warns),
    'summary',jsonb_build_object('players',n,'wolves',effw,'specials',s,'villagers',greatest(vill,0),'random',rnd));
end; $function$
;

CREATE OR REPLACE FUNCTION public.save_room_setup(p_room uuid, p_random boolean, p_counts jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare k text; v jsonb; cat public.role_catalog%rowtype; clean jsonb := '{}'::jsonb;
begin
  if not exists(select 1 from public.rooms where id=p_room and host_id=auth.uid() and status='waiting') then raise exception 'هذه الصفحة لسيد الغرفة فقط، قبل بدء المباراة'; end if;
  if p_counts is null or jsonb_typeof(p_counts)<>'object' then raise exception 'إعدادات الأدوار غير صالحة'; end if;
  for k, v in select * from jsonb_each(p_counts) loop
    select * into cat from public.role_catalog where key=k;
    if not found then raise exception 'دور غير معروف'; end if;
    if cat.auto_fill then continue; end if;
    if jsonb_typeof(v)<>'number' or (v#>>'{}')::numeric<>trunc((v#>>'{}')::numeric) then raise exception 'عدد غير صالح للدور «%»', cat.name_ar; end if;
    if (v#>>'{}')::int < 0 or (v#>>'{}')::int > cat.max_count then raise exception 'عدد غير مسموح للدور «%» (الحد الأقصى %)', cat.name_ar, cat.max_count; end if;
    clean := clean || jsonb_build_object(k, (v#>>'{}')::int);
  end loop;
  insert into public.room_setup(room_id,random_mode,counts,updated_at) values(p_room, coalesce(p_random,false), clean, now())
  on conflict (room_id) do update set random_mode=excluded.random_mode, counts=excluded.counts, updated_at=now();
  return jsonb_build_object('random_mode',coalesce(p_random,false),'counts',clean);
end; $function$
;

CREATE OR REPLACE FUNCTION public.start_game(p_room_id uuid)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare rm public.rooms%rowtype; st public.room_setup%rowtype; chk jsonb; counts jsonb; rnd boolean; ids uuid[]; n int; w int; wolves int;
        sid uuid; i int; j int; c int; idx int; cat record; pool text[] := '{}'::text[]; allroles text[];
begin
  select * into rm from public.rooms where id=p_room_id for update;
  if not found or rm.host_id<>auth.uid() or rm.status<>'waiting' then raise exception 'غير مسموح بالبدء'; end if;
  chk := public.check_room_setup(p_room_id, true);
  if not (chk->>'ok')::boolean then raise exception '%', chk->'errors'->>0; end if;
  select * into st from public.room_setup where room_id=p_room_id;
  counts := coalesce(st.counts,'{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb); rnd := coalesce(st.random_mode,false);
  select array_agg(user_id order by gen_random_uuid()) into ids from public.room_members where room_id=p_room_id;
  n := cardinality(ids);
  w := least(coalesce((counts->>'werewolf')::int,1),2);
  if rnd then
    wolves := case when n>=6 then 1 + public._secure_int(w-1) else 1 end;
    for cat in select key from public.role_catalog where implemented and not auto_fill and key<>'werewolf' and coalesce((counts->>key)::int,0)>0 order by sort loop
      c := public._secure_int((counts->>cat.key)::int);
      for j in 1..c loop pool := array_append(pool, cat.key); end loop;
    end loop;
    while wolves + cardinality(pool) > n loop
      idx := 1 + public._secure_int(cardinality(pool)-1);
      pool := pool[1:idx-1] || pool[idx+1:cardinality(pool)];
    end loop;
  else
    wolves := (chk->'summary'->>'wolves')::int;
    for cat in select key from public.role_catalog where implemented and not auto_fill and key<>'werewolf' and coalesce((counts->>key)::int,0)>0 order by sort loop
      for j in 1..(counts->>cat.key)::int loop pool := array_append(pool, cat.key); end loop;
    end loop;
  end if;
  allroles := array_fill('werewolf'::text, array[wolves]) || pool;
  while cardinality(allroles) < n loop allroles := array_append(allroles,'villager'); end loop;
  insert into public.game_sessions(room_id,phase,phase_ends_at) values(p_room_id,'night',now()+make_interval(secs=>rm.night_seconds)) returning id into sid;
  for i in 1..n loop
    insert into public.private_player_roles(session_id,user_id,role_key,role_payload)
    values(sid,ids[i],allroles[i], case when allroles[i]='witch' then '{"sleep_used":false,"poison_used":false}'::jsonb else '{}'::jsonb end);
  end loop;
  update public.private_player_roles r
  set role_payload=jsonb_build_object('target',(select x from unnest(ids) x where x<>r.user_id order by gen_random_uuid() limit 1))
  where r.session_id=sid and r.role_key='guardian_angel';
  insert into public.session_players(session_id,user_id,seat_no)
  select sid, user_id, row_number() over(order by seat_no) from public.room_members where room_id=p_room_id;
  insert into public.game_events(session_id,round_no,kind,message) values(sid,1,'start','بدأت اللعبة. حلّ الليل الأول.');
  update public.rooms set status='playing' where id=p_room_id;
  return sid;
end; $function$
;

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

insert into public.rooms(id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','playing',120,30,60,'none');
insert into public.game_sessions(id,room_id,phase,phase_ends_at) values
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','day',now()+interval '1 hour');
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

-- Full phase-resume scenario using the production _advance/_check_win/_finish functions.
insert into public.rooms(id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('ffffffff-ffff-4fff-8fff-ffffffffffff','playing',90,25,45,'none');
insert into public.game_sessions(id,room_id,phase,round_no,phase_ends_at)
values('dddddddd-dddd-4ddd-8ddd-dddddddddddd',
       'ffffffff-ffff-4fff-8fff-ffffffffffff','night',1,now()+interval '1 hour');

insert into public.session_players(session_id,user_id,alive) values
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','77777777-7777-4777-8777-777777777777',false),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','88888888-8888-4888-8888-888888888888',false),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','99999999-9999-4999-8999-999999999999',true),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-1111-4111-8111-111111111111',true),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-2222-4222-8222-222222222222',true),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','cccccccc-3333-4333-8333-333333333333',true),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','dddddddd-4444-4444-8444-444444444444',true),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','eeeeeeee-5555-4555-8555-555555555555',true);

insert into public.private_player_roles(session_id,user_id,role_key) values
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','77777777-7777-4777-8777-777777777777','hunter'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','88888888-8888-4888-8888-888888888888','avenger'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','99999999-9999-4999-8999-999999999999','werewolf'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-1111-4111-8111-111111111111','villager'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-2222-4222-8222-222222222222','villager'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','cccccccc-3333-4333-8333-333333333333','villager'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','dddddddd-4444-4444-8444-444444444444','villager'),
('dddddddd-dddd-4ddd-8ddd-dddddddddddd','eeeeeeee-5555-4555-8555-555555555555','villager');

insert into public.role_catalog(key,faction) values
('werewolf','wolves'),('villager','village'),('hunter','village'),('avenger','village')
on conflict(key) do update set faction=excluded.faction;

insert into public.pending_actions(id,session_id,user_id,kind,candidates,round_no,resolved) values
(201,'dddddddd-dddd-4ddd-8ddd-dddddddddddd','77777777-7777-4777-8777-777777777777','shot',
 null,1,false),
(202,'dddddddd-dddd-4ddd-8ddd-dddddddddddd','88888888-8888-4888-8888-888888888888','revenge',
 null,1,false);
select setval(pg_get_serial_sequence('public.pending_actions','id'),
              greatest((select max(id) from public.pending_actions),1),true);

-- Natural production death chain: wolves kill a hunter who is linked to an avenger.
insert into public.rooms(id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('abababab-abab-4aba-8aba-abababababab','playing',90,25,45,'none');
insert into public.game_sessions(id,room_id,phase,round_no,phase_ends_at)
values('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',
       'abababab-abab-4aba-8aba-abababababab','night',1,now()+interval '1 hour');

insert into public.session_players(session_id,user_id,alive) values
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','12121212-1212-4121-8121-121212121212',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','23232323-2323-4232-8232-232323232323',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','34343434-3434-4343-8343-343434343434',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','45454545-4545-4454-8454-454545454545',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','56565656-5656-4565-8565-565656565656',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','67676767-6767-4676-8676-676767676767',true),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','78787878-7878-4787-8787-787878787878',true);

insert into public.private_player_roles(session_id,user_id,role_key) values
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','12121212-1212-4121-8121-121212121212','hunter'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','23232323-2323-4232-8232-232323232323','avenger'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','34343434-3434-4343-8343-343434343434','werewolf'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','45454545-4545-4454-8454-454545454545','villager'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','56565656-5656-4565-8565-565656565656','villager'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','67676767-6767-4676-8676-676767676767','villager'),
('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd','78787878-7878-4787-8787-787878787878','villager');

insert into public.player_marks(session_id,user_id,kind,by_user,round_no)
values('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',
       '12121212-1212-4121-8121-121212121212','lover',
       '23232323-2323-4232-8232-232323232323',1);

insert into public.night_actions(session_id,round_no,target_id,actor_id,action)
values('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',1,
       '12121212-1212-4121-8121-121212121212',
       '34343434-3434-4343-8343-343434343434','kill');

-- Host-only room configuration and game-start authorization fixtures.
insert into public.rooms(id,host_id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('90909090-9090-4909-8909-909090909090',
       '10101010-1010-4101-8101-101010101010','waiting',90,25,45,'none');
insert into public.room_members(room_id,user_id) values
('90909090-9090-4909-8909-909090909090','10101010-1010-4101-8101-101010101010'),
('90909090-9090-4909-8909-909090909090','20202020-2020-4202-8202-202020202020');

-- Ready four-player room for the real owner-start success path.
insert into public.rooms(id,host_id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('80808080-8080-4808-8808-808080808080',
       '30303030-3030-4303-8303-303030303030','waiting',90,25,45,'none');
insert into public.profiles(id,display_name) values
('30303030-3030-4303-8303-303030303030','Host'),
('40404040-4040-4404-8404-404040404040','Player 2'),
('50505050-5050-4505-8505-505050505050','Player 3'),
('60606060-6060-4606-8606-606060606060','Player 4');
insert into public.room_members(room_id,user_id,seat_no,is_ready) values
('80808080-8080-4808-8808-808080808080','30303030-3030-4303-8303-303030303030',1,true),
('80808080-8080-4808-8808-808080808080','40404040-4040-4404-8404-404040404040',2,true),
('80808080-8080-4808-8808-808080808080','50505050-5050-4505-8505-505050505050',3,true),
('80808080-8080-4808-8808-808080808080','60606060-6060-4606-8606-606060606060',4,true);
insert into public.room_setup(room_id,random_mode,counts)
values('80808080-8080-4808-8808-808080808080',false,'{"werewolf":1}'::jsonb);

-- Random-mode room with one implemented optional role.
insert into public.role_catalog(key,faction,name_ar,max_count,auto_fill,implemented,sort)
values('seer','village','العراف',1,false,true,10)
on conflict(key) do update set faction=excluded.faction,name_ar=excluded.name_ar,
 max_count=excluded.max_count,auto_fill=excluded.auto_fill,implemented=excluded.implemented,sort=excluded.sort;
insert into public.rooms(id,host_id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values('70707070-7070-4707-8707-707070707070',
       '71717171-7171-4717-8717-717171717171','waiting',90,25,45,'none');
insert into public.profiles(id,display_name) values
('71717171-7171-4717-8717-717171717171','Random Host'),
('72727272-7272-4727-8727-727272727272','Random 2'),
('73737373-7373-4737-8737-737373737373','Random 3'),
('74747474-7474-4747-8747-747474747474','Random 4'),
('75757575-7575-4757-8757-757575757575','Random 5'),
('76767676-7676-4767-8767-767676767676','Random 6');
insert into public.room_members(room_id,user_id,seat_no,is_ready) values
('70707070-7070-4707-8707-707070707070','71717171-7171-4717-8717-717171717171',1,true),
('70707070-7070-4707-8707-707070707070','72727272-7272-4727-8727-727272727272',2,true),
('70707070-7070-4707-8707-707070707070','73737373-7373-4737-8737-737373737373',3,true),
('70707070-7070-4707-8707-707070707070','74747474-7474-4747-8747-747474747474',4,true),
('70707070-7070-4707-8707-707070707070','75757575-7575-4757-8757-757575757575',5,true),
('70707070-7070-4707-8707-707070707070','76767676-7676-4767-8767-767676767676',6,true);
insert into public.room_setup(room_id,random_mode,counts)
values('70707070-7070-4707-8707-707070707070',true,'{"werewolf":2,"seer":1}'::jsonb);



-- Minimal signatures so the isolated CI schema can apply the production action-lock migration.
-- The migration replaces these stubs with the real RPC implementations.
create or replace function public.cast_vote(p_sid uuid, p_target uuid)
returns void language plpgsql security definer set search_path=public
as $$ begin return; end $$;

create or replace function public.submit_night_action(p_sid uuid, p_target uuid)
returns jsonb language plpgsql security definer set search_path=public
as $$ begin return '{}'::jsonb; end $$;

create or replace function public.witch_action(p_sid uuid, p_potion text, p_target uuid default null)
returns jsonb language plpgsql security definer set search_path=public
as $$ begin return '{}'::jsonb; end $$;


-- Mock Supabase Vault and pg_net for isolated SQL regression tests.
-- Production uses the real Supabase-managed extensions.
DO $roles$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='service_role') THEN
    CREATE ROLE service_role NOLOGIN BYPASSRLS;
  END IF;
END
$roles$;

CREATE SCHEMA IF NOT EXISTS vault;
CREATE TABLE IF NOT EXISTS vault.decrypted_secrets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name text UNIQUE,
  decrypted_secret text NOT NULL
);
CREATE OR REPLACE FUNCTION vault.create_secret(p_secret text, p_name text DEFAULT NULL, p_description text DEFAULT NULL)
RETURNS uuid
LANGUAGE plpgsql
AS $$
DECLARE created_id uuid;
BEGIN
  INSERT INTO vault.decrypted_secrets(name,decrypted_secret)
  VALUES(p_name,p_secret)
  ON CONFLICT(name) DO UPDATE SET decrypted_secret=excluded.decrypted_secret
  RETURNING id INTO created_id;
  RETURN created_id;
END;
$$;

CREATE SCHEMA IF NOT EXISTS net;
CREATE TABLE IF NOT EXISTS net.http_requests (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  url text NOT NULL,
  body jsonb NOT NULL,
  headers jsonb NOT NULL,
  timeout_milliseconds integer NOT NULL
);
CREATE OR REPLACE FUNCTION net.http_post(
  url text,
  body jsonb DEFAULT '{}'::jsonb,
  params jsonb DEFAULT '{}'::jsonb,
  headers jsonb DEFAULT '{"Content-Type":"application/json"}'::jsonb,
  timeout_milliseconds integer DEFAULT 2000
)
RETURNS bigint
LANGUAGE plpgsql
AS $$
DECLARE request_id bigint;
BEGIN
  INSERT INTO net.http_requests(url,body,headers,timeout_milliseconds)
  VALUES($1,$2,$4,$5)
  RETURNING id INTO request_id;
  RETURN request_id;
END;
$$;


-- Mock pg_cron for migration tests; production uses the Supabase-managed scheduler.
CREATE SCHEMA IF NOT EXISTS cron;
CREATE TABLE IF NOT EXISTS cron.jobs (
  jobname text PRIMARY KEY,
  schedule text NOT NULL,
  command text NOT NULL
);
CREATE OR REPLACE VIEW cron.job AS
SELECT row_number() OVER (ORDER BY jobname)::bigint AS jobid,
       jobname, schedule, command
FROM cron.jobs;

CREATE OR REPLACE FUNCTION cron.unschedule(p_jobid bigint)
RETURNS boolean
LANGUAGE plpgsql
AS $
DECLARE removed integer;
BEGIN
  DELETE FROM cron.jobs
  WHERE jobname = (SELECT jobname FROM cron.job WHERE jobid = p_jobid);
  GET DIAGNOSTICS removed = ROW_COUNT;
  RETURN removed > 0;
END;
$;

CREATE OR REPLACE FUNCTION cron.schedule(job_name text, schedule text, command text)
RETURNS bigint
LANGUAGE plpgsql
AS $
BEGIN
  INSERT INTO cron.jobs(jobname,schedule,command)
  VALUES($1,$2,$3)
  ON CONFLICT(jobname) DO UPDATE
    SET schedule=excluded.schedule, command=excluded.command;
  RETURN 1;
END;
$;
