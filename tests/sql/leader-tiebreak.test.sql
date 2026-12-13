-- End-to-end leader tiebreak: private listing, authorization, candidate validation,
-- one-time use, and elimination through the real _advance/_die/_finish functions.

insert into public.role_catalog(key, faction, name_ar, max_count, auto_fill, implemented, sort)
values
  ('leader','village','القائد',1,false,true,90),
  ('villager','village','قروي',20,true,true,100)
on conflict(key) do update set faction=excluded.faction, implemented=true;

insert into public.rooms(id,status,discussion_seconds,voting_seconds,night_seconds,tie_rule)
values ('a0000000-0000-4000-8000-000000000001','playing',90,25,45,'none');

insert into public.game_sessions(id,room_id,phase,round_no,phase_ends_at)
values ('a0000000-0000-4000-8000-000000000002',
        'a0000000-0000-4000-8000-000000000001','vote',3,now()+interval '1 hour');

insert into public.session_players(session_id,user_id,alive) values
 ('a0000000-0000-4000-8000-000000000002','a1000000-0000-4000-8000-000000000001',true),
 ('a0000000-0000-4000-8000-000000000002','a2000000-0000-4000-8000-000000000002',true),
 ('a0000000-0000-4000-8000-000000000002','a3000000-0000-4000-8000-000000000003',true),
 ('a0000000-0000-4000-8000-000000000002','a4000000-0000-4000-8000-000000000004',true);

insert into public.private_player_roles(session_id,user_id,role_key,role_payload) values
 ('a0000000-0000-4000-8000-000000000002','a1000000-0000-4000-8000-000000000001','leader','{"leader_used":false}'),
 ('a0000000-0000-4000-8000-000000000002','a2000000-0000-4000-8000-000000000002','villager','{}'),
 ('a0000000-0000-4000-8000-000000000002','a3000000-0000-4000-8000-000000000003','villager','{}'),
 ('a0000000-0000-4000-8000-000000000002','a4000000-0000-4000-8000-000000000004','villager','{}');

-- Two votes for each candidate.
insert into public.game_votes(session_id,round_no,voter_id,target_id) values
 ('a0000000-0000-4000-8000-000000000002',3,'a1000000-0000-4000-8000-000000000001','a2000000-0000-4000-8000-000000000002'),
 ('a0000000-0000-4000-8000-000000000002',3,'a2000000-0000-4000-8000-000000000002','a3000000-0000-4000-8000-000000000003'),
 ('a0000000-0000-4000-8000-000000000002',3,'a3000000-0000-4000-8000-000000000003','a2000000-0000-4000-8000-000000000002'),
 ('a0000000-0000-4000-8000-000000000002',3,'a4000000-0000-4000-8000-000000000004','a3000000-0000-4000-8000-000000000003');

insert into public.pending_actions(session_id,user_id,kind,candidates,round_no)
values ('a0000000-0000-4000-8000-000000000002',
        'a1000000-0000-4000-8000-000000000001','tiebreak',
        array['a2000000-0000-4000-8000-000000000002'::uuid,
              'a3000000-0000-4000-8000-000000000003'::uuid],3);

do $leader_listing$
declare n integer; k text;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','a1000000-0000-4000-8000-000000000001',true);
  select count(*),min(kind) into n,k
  from public.get_my_pending_actions('a0000000-0000-4000-8000-000000000002');
  if n<>1 or k<>'tiebreak' then
    raise exception 'living leader should see exactly their tiebreak action; got %, %',n,k;
  end if;
end
$leader_listing$;

do $leader_auth$
declare failed boolean; action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='a0000000-0000-4000-8000-000000000002' and kind='tiebreak';

  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','a2000000-0000-4000-8000-000000000002',true);
  failed:=false;
  begin
    perform public.resolve_leader_tiebreak(
      'a0000000-0000-4000-8000-000000000002',action_id,
      'a3000000-0000-4000-8000-000000000003');
  exception when others then
    failed:=position('هذا الإجراء ليس خاصاً بك' in sqlerrm)>0;
  end;
  if not failed then raise exception 'another member must not resolve the leader action'; end if;

  perform set_config('request.jwt.claim.sub','a1000000-0000-4000-8000-000000000001',true);
  failed:=false;
  begin
    perform public.resolve_leader_tiebreak(
      'a0000000-0000-4000-8000-000000000002',action_id,
      'a4000000-0000-4000-8000-000000000004');
  exception when others then
    failed:=position('الهدف ليس ضمن خيارات التعادل المسموحة' in sqlerrm)>0;
  end;
  if not failed then raise exception 'leader must not select a target outside the tied candidates'; end if;

  execute 'reset role';
  update public.pending_actions set candidates=null where id=action_id;
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','a1000000-0000-4000-8000-000000000001',true);
  failed:=false;
  begin
    perform public.resolve_leader_tiebreak(
      'a0000000-0000-4000-8000-000000000002',action_id,
      'a2000000-0000-4000-8000-000000000002');
  exception when others then
    failed:=position('الهدف ليس ضمن خيارات التعادل المسموحة' in sqlerrm)>0;
  end;
  if not failed then raise exception 'leader resolution must reject a missing candidate list'; end if;
  execute 'reset role';
  update public.pending_actions
  set candidates=array['a2000000-0000-4000-8000-000000000002'::uuid,
                       'a3000000-0000-4000-8000-000000000003'::uuid]
  where id=action_id;
end
$leader_auth$;

do $leader_resolve$
declare action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='a0000000-0000-4000-8000-000000000002' and kind='tiebreak';
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','a1000000-0000-4000-8000-000000000001',true);
  perform public.resolve_leader_tiebreak(
    'a0000000-0000-4000-8000-000000000002',action_id,
    'a2000000-0000-4000-8000-000000000002');
end
$leader_resolve$;

reset role;

do $leader_assert$
begin
  if exists(select 1 from public.session_players
    where session_id='a0000000-0000-4000-8000-000000000002'
      and user_id='a2000000-0000-4000-8000-000000000002' and alive) then
    raise exception 'leader-selected tied target should be eliminated';
  end if;
  if not exists(select 1 from public.session_players
    where session_id='a0000000-0000-4000-8000-000000000002'
      and user_id='a3000000-0000-4000-8000-000000000003' and alive) then
    raise exception 'the unselected tied target should remain alive';
  end if;
  if not (select (role_payload->>'leader_used')::boolean
          from public.private_player_roles
          where session_id='a0000000-0000-4000-8000-000000000002'
            and user_id='a1000000-0000-4000-8000-000000000001') then
    raise exception 'leader ability must be marked as used';
  end if;
  if exists(select 1 from public.pending_actions
    where session_id='a0000000-0000-4000-8000-000000000002'
      and kind='tiebreak' and not resolved) then
    raise exception 'leader tiebreak action should be resolved';
  end if;
end
$leader_assert$;

select 'leader tiebreak SQL tests passed' as result;
