-- Assertions for the real migration function plus the resolver fixture.
do $$
declare
  n integer;
  got bigint;
  failed boolean;
begin
  if has_table_privilege('authenticated','public.pending_actions','SELECT') then
    raise exception 'authenticated unexpectedly has direct SELECT';
  end if;
  if has_table_privilege('anon','public.pending_actions','SELECT') then
    raise exception 'anon unexpectedly has direct SELECT';
  end if;
  if not has_function_privilege('authenticated','public.get_my_pending_actions(uuid)','EXECUTE') then
    raise exception 'authenticated cannot execute get_my_pending_actions';
  end if;
  if has_function_privilege('anon','public.get_my_pending_actions(uuid)','EXECUTE') then
    raise exception 'anon can execute get_my_pending_actions';
  end if;

  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  select count(*),min(action_id) into n,got
    from public.get_my_pending_actions('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');
  if n<>1 or got<>101 then
    raise exception 'hunter listing should expose only unresolved own shot; count %, id %',n,got;
  end if;

  perform set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',true);
  select count(*),min(action_id) into n,got
    from public.get_my_pending_actions('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');
  if n<>1 or got<>103 then
    raise exception 'avenger listing should expose only own revenge; count %, id %',n,got;
  end if;

  perform set_config('request.jwt.claim.sub','66666666-6666-4666-8666-666666666666',true);
  failed:=false;
  begin
    perform * from public.get_my_pending_actions('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');
  exception when others then
    failed:=position('غير مسموح' in sqlerrm)>0;
  end;
  if not failed then raise exception 'non-member should be rejected'; end if;

  perform set_config('request.jwt.claim.sub','',true);
  failed:=false;
  begin
    perform * from public.get_my_pending_actions('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');
  exception when others then failed:=position('غير مسموح' in sqlerrm)>0;
  end;
  if not failed then raise exception 'unauthenticated request should be rejected'; end if;
end $$;

reset role;

-- Verify that a living owner, another member, and an out-of-list target are rejected.
do $$
declare failed boolean;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','33333333-3333-4333-8333-333333333333',true);
  failed:=false;
  begin
    perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',105,
      '44444444-4444-4444-8444-444444444444');
  exception when others then failed:=position('يجب أن يكون صاحب الإجراء قد مات' in sqlerrm)>0;
  end;
  if not failed then raise exception 'living action owner should be rejected'; end if;

  failed:=false;
  begin
    perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',101,
      '33333333-3333-4333-8333-333333333333');
  exception when others then failed:=position('هذا الإجراء ليس خاصاً بك' in sqlerrm)>0;
  end;
  if not failed then raise exception 'another member should not resolve action'; end if;

  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  failed:=false;
  begin
    perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',101,
      '55555555-5555-4555-8555-555555555555');
  exception when others then failed:=position('الهدف ليس ضمن الخيارات المسموحة' in sqlerrm)>0;
  end;
  if not failed then raise exception 'target outside candidates should be rejected'; end if;
end $$;

reset role;
-- Mark the unrelated tiebreak and the deliberately invalid live-owner test row resolved.
update public.pending_actions set resolved=true where id in (102,105);

-- Hunter resolves while avenger remains pending.
do $$
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',101,
    '33333333-3333-4333-8333-333333333333');
end $$;

reset role;
do $$
begin
  if exists(select 1 from public.session_players where session_id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
            and user_id='33333333-3333-4333-8333-333333333333' and alive) then
    raise exception 'hunter target should be dead';
  end if;
  if (select phase from public.game_sessions where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')<>'day' then
    raise exception 'phase advanced while avenger action remained unresolved';
  end if;
end $$;

-- Avenger resolves the last pending action; the phase should advance once.
do $$
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',true);
  perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',103,
    '44444444-4444-4444-8444-444444444444');
end $$;

reset role;
do $$
begin
  if exists(select 1 from public.session_players where session_id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
            and user_id='44444444-4444-4444-8444-444444444444' and alive) then
    raise exception 'avenger target should be dead';
  end if;
  if (select phase from public.game_sessions where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')<>'vote' then
    raise exception 'production phase engine should advance day to vote after all pending actions resolve';
  end if;
end $$;

-- Resolved actions cannot be executed a second time.
do $$
declare failed boolean;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  failed:=false;
  begin
    perform public.resolve_pending_action('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',101,
      '55555555-5555-4555-8555-555555555555');
  exception when others then failed:=position('تم حله مسبقاً' in sqlerrm)>0;
  end;
  if not failed then raise exception 'resolved action should be rejected'; end if;
end $$;

reset role;

-- Exercise the exact production _die body: hunter death queues a shot;
-- indirect avenger death queues revenge; direct killer retaliation is immediate.
do $death_test$
declare n integer;
begin
  perform public._die('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',1,
    '77777777-7777-4777-8777-777777777777','wolf',null);
  perform public._die('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',1,
    '88888888-8888-4888-8888-888888888888','fire',null);

  select count(*) into n from public.pending_actions
  where session_id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
    and user_id='77777777-7777-4777-8777-777777777777'
    and kind='shot' and not resolved;
  if n<>1 then raise exception 'hunter death must create exactly one pending shot'; end if;

  select count(*) into n from public.pending_actions
  where session_id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
    and user_id='88888888-8888-4888-8888-888888888888'
    and kind='revenge' and not resolved;
  if n<>1 then raise exception 'indirect avenger death must create exactly one pending revenge'; end if;

  if exists(select 1 from public.session_players
    where session_id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
      and user_id in ('77777777-7777-4777-8777-777777777777','88888888-8888-4888-8888-888888888888')
      and alive) then
    raise exception 'hunter and avenger should be dead in the death-trigger fixture';
  end if;

  -- When the avenger's killer is still alive, the avenger retaliates immediately.
  perform public._die('cccccccc-cccc-4ccc-8ccc-cccccccccccc',1,
    'aaaaaaaa-1111-4111-8111-111111111111','wolf',
    'bbbbbbbb-2222-4222-8222-222222222222');
  if exists(select 1 from public.session_players
    where session_id='cccccccc-cccc-4ccc-8ccc-cccccccccccc'
      and user_id in ('aaaaaaaa-1111-4111-8111-111111111111','bbbbbbbb-2222-4222-8222-222222222222')
      and alive) then
    raise exception 'avenger and living killer should both be dead after immediate retaliation';
  end if;
  if exists(select 1 from public.pending_actions
    where session_id='cccccccc-cccc-4ccc-8ccc-cccccccccccc' and not resolved) then
    raise exception 'immediate avenger retaliation must not create a pending action';
  end if;
end $death_test$;



-- Run both post-death actions through the real resolver and production phase engine.
do $engine_test$
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','77777777-7777-4777-8777-777777777777',true);
  perform public.resolve_pending_action('dddddddd-dddd-4ddd-8ddd-dddddddddddd',201,
    'aaaaaaaa-1111-4111-8111-111111111111');
end
$engine_test$;

reset role;
do $phase_check$
begin
  if (select phase from public.game_sessions where id='dddddddd-dddd-4ddd-8ddd-dddddddddddd')<>'night' then
    raise exception 'real engine advanced before the avenger action was resolved';
  end if;
  if exists(select 1 from public.session_players
    where session_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd'
      and user_id='aaaaaaaa-1111-4111-8111-111111111111' and alive) then
    raise exception 'real engine did not apply hunter shot';
  end if;
end $phase_check$;

do $engine_test$
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','88888888-8888-4888-8888-888888888888',true);
  perform public.resolve_pending_action('dddddddd-dddd-4ddd-8ddd-dddddddddddd',202,
    'bbbbbbbb-2222-4222-8222-222222222222');
end
$engine_test$;

reset role;
do $phase_check$
begin
  if (select phase from public.game_sessions where id='dddddddd-dddd-4ddd-8ddd-dddddddddddd')<>'day' then
    raise exception 'production engine did not resume night-to-day after the final pending action';
  end if;
  if exists(select 1 from public.session_players
    where session_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd'
      and user_id='bbbbbbbb-2222-4222-8222-222222222222' and alive) then
    raise exception 'real engine did not apply avenger revenge';
  end if;
end $phase_check$;



-- End-to-end: the actual night engine kills the hunter, lover death kills the avenger,
-- and both post-death actions are generated by the production _die function.
do $natural_death$
begin
  perform public._advance('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',true);
end
$natural_death$;

do $natural_assert$
declare shot_count integer; revenge_count integer;
begin
  select count(*) filter(where kind='shot'),
         count(*) filter(where kind='revenge')
    into shot_count,revenge_count
  from public.pending_actions
  where session_id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd' and not resolved;
  if shot_count<>1 or revenge_count<>1 then
    raise exception 'natural death chain should queue one hunter shot and one avenger revenge; got %, %',
      shot_count,revenge_count;
  end if;
  if (select phase from public.game_sessions where id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd')<>'night' then
    raise exception 'night phase should pause while both post-death actions are pending';
  end if;
  if exists(select 1 from public.session_players
    where session_id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd'
      and user_id in ('12121212-1212-4121-8121-121212121212','23232323-2323-4232-8232-232323232323')
      and alive) then
    raise exception 'hunter and linked avenger should both die in the natural chain';
  end if;
end
$natural_assert$;

do $natural_hunter$
declare action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd' and kind='shot';
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','12121212-1212-4121-8121-121212121212',true);
  perform public.resolve_pending_action('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',
    action_id,'45454545-4545-4454-8454-454545454545');
end
$natural_hunter$;

reset role;
do $natural_wait$
begin
  if (select phase from public.game_sessions where id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd')<>'night' then
    raise exception 'phase must remain night until avenger revenge is resolved';
  end if;
end
$natural_wait$;

do $natural_avenger$
declare action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd' and kind='revenge';
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','23232323-2323-4232-8232-232323232323',true);
  perform public.resolve_pending_action('cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd',
    action_id,'56565656-5656-4565-8565-565656565656');
end
$natural_avenger$;

reset role;
do $natural_complete$
begin
  if (select phase from public.game_sessions where id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd')<>'day' then
    raise exception 'production engine should resume to day after the last natural pending action';
  end if;
  if exists(select 1 from public.session_players
    where session_id='cdcdcdcd-cdcd-4cdc-8dcd-cdcdcdcdcdcd'
      and user_id in ('45454545-4545-4454-8454-454545454545','56565656-5656-4565-8565-565656565656')
      and alive) then
    raise exception 'hunter and avenger targets should both be eliminated';
  end if;
end
$natural_complete$;



-- Room owner is the only player allowed to configure roles or start an online match.
do $room_non_owner$
declare failed boolean;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','20202020-2020-4202-8202-202020202020',true);
  failed:=false;
  begin
    perform public.save_room_setup('90909090-9090-4909-8909-909090909090',false,'{"werewolf":1}'::jsonb);
  exception when others then
    failed:=position('هذه الصفحة لسيد الغرفة فقط' in sqlerrm)>0;
  end;
  if not failed then raise exception 'non-owner must not be able to configure room roles'; end if;

  failed:=false;
  begin
    perform public.start_game('90909090-9090-4909-8909-909090909090');
  exception when others then
    failed:=position('غير مسموح بالبدء' in sqlerrm)>0;
  end;
  if not failed then raise exception 'non-owner must not be able to start the match'; end if;
end
$room_non_owner$;

reset role;
do $room_owner$
declare n integer; saved jsonb;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','10101010-1010-4101-8101-101010101010',true);
  saved:=public.save_room_setup('90909090-9090-4909-8909-909090909090',true,'{"werewolf":1}'::jsonb);
  if saved->>'random_mode'<>'true' or saved->'counts'<>'{"werewolf":1}'::jsonb then
    raise exception 'room owner should receive the saved role configuration';
  end if;
end
$room_owner$;

reset role;
update public.rooms set status='playing'
where id='90909090-9090-4909-8909-909090909090';
do $room_started$
declare failed boolean;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','10101010-1010-4101-8101-101010101010',true);
  failed:=false;
  begin
    perform public.save_room_setup('90909090-9090-4909-8909-909090909090',false,'{"werewolf":1}'::jsonb);
  exception when others then
    failed:=position('هذه الصفحة لسيد الغرفة فقط' in sqlerrm)>0;
  end;
  if not failed then raise exception 'room role setup must be locked after match starts'; end if;
end
$room_started$;



-- Owner can start a fully ready room; the production start_game distributes roles and changes status.
do $owner_start_success$
declare sid uuid; n integer; w integer; v integer; room_state text;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','30303030-3030-4303-8303-303030303030',true);
  sid:=public.start_game('80808080-8080-4808-8808-808080808080');
  if sid is null then raise exception 'room owner should receive a game session id'; end if;
  execute 'reset role';

  select count(*) into n from public.session_players where session_id=sid;
  select count(*) into w from public.private_player_roles where session_id=sid and role_key='werewolf';
  select count(*) into v from public.private_player_roles where session_id=sid and role_key='villager';
  select status into room_state from public.rooms where id='80808080-8080-4808-8808-808080808080';
  if n<>4 or w<>1 or v<>3 or room_state<>'playing' then
    raise exception 'owner start should create 4 seats (1 wolf, 3 villagers) and set room playing; got %, %, %, %',
      n,w,v,room_state;
  end if;
end
$owner_start_success$;



-- Random-mode start uses the production secure random helper and keeps all role counts within seats.
do $random_owner_start$
declare sid uuid; n integer; w integer; s integer; v integer; room_state text;
begin
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','71717171-7171-4717-8717-717171717171',true);
  sid:=public.start_game('70707070-7070-4707-8707-707070707070');
  if sid is null then raise exception 'random-mode room owner should start the match'; end if;
  execute 'reset role';

  select count(*) into n from public.session_players where session_id=sid;
  select count(*) into w from public.private_player_roles where session_id=sid and role_key='werewolf';
  select count(*) into s from public.private_player_roles where session_id=sid and role_key='seer';
  select count(*) into v from public.private_player_roles where session_id=sid and role_key='villager';
  select status into room_state from public.rooms where id='70707070-7070-4707-8707-707070707070';
  if n<>6 or w<1 or w>2 or s<0 or s>1 or v<>(6-w-s) or room_state<>'playing' then
    raise exception 'random start should fit 6 seats with 1-2 wolves and 0-1 seer; got seats %, wolves %, seer %, villagers %, status %',
      n,w,s,v,room_state;
  end if;
end
$random_owner_start$;

reset role;

-- Pending shot/revenge windows expire, reject late clicks, and resume the saved phase once.
insert into public.game_sessions(id,room_id,phase,round_no,phase_ends_at,next_phase) values
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','night',1,now()-interval '1 hour','day'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','vote',1,now()-interval '1 hour',null),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','vote',1,now()+interval '1 minute','night');

insert into public.session_players(session_id,user_id,alive) values
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','11111111-1111-4111-8111-111111111111',false),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','22222222-2222-4222-8222-222222222222',false),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','33333333-3333-4333-8333-333333333333',true),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','44444444-4444-4444-8444-444444444444',true),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','55555555-5555-4555-8555-555555555555',true),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','66666666-6666-4666-8666-666666666666',true),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','11111111-1111-4111-8111-111111111111',false),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','22222222-2222-4222-8222-222222222222',false),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','33333333-3333-4333-8333-333333333333',true),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','44444444-4444-4444-8444-444444444444',true),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','55555555-5555-4555-8555-555555555555',true),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','66666666-6666-4666-8666-666666666666',true),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','11111111-1111-4111-8111-111111111111',false),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','22222222-2222-4222-8222-222222222222',false),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','33333333-3333-4333-8333-333333333333',true),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','44444444-4444-4444-8444-444444444444',true),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','55555555-5555-4555-8555-555555555555',true),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','66666666-6666-4666-8666-666666666666',true);

insert into public.private_player_roles(session_id,user_id,role_key) values
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','11111111-1111-4111-8111-111111111111','hunter'),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','22222222-2222-4222-8222-222222222222','avenger'),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','33333333-3333-4333-8333-333333333333','werewolf'),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','44444444-4444-4444-8444-444444444444','villager'),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','55555555-5555-4555-8555-555555555555','villager'),
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','66666666-6666-4666-8666-666666666666','villager'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','11111111-1111-4111-8111-111111111111','hunter'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','22222222-2222-4222-8222-222222222222','avenger'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','33333333-3333-4333-8333-333333333333','werewolf'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','44444444-4444-4444-8444-444444444444','villager'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','55555555-5555-4555-8555-555555555555','villager'),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','66666666-6666-4666-8666-666666666666','villager'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','11111111-1111-4111-8111-111111111111','hunter'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','22222222-2222-4222-8222-222222222222','avenger'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','33333333-3333-4333-8333-333333333333','werewolf'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','44444444-4444-4444-8444-444444444444','villager'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','55555555-5555-4555-8555-555555555555','villager'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','66666666-6666-4666-8666-666666666666','villager');

insert into public.pending_actions(session_id,user_id,kind,candidates,round_no) values
('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0','11111111-1111-4111-8111-111111111111','shot',
 array['44444444-4444-4444-8444-444444444444'::uuid],1),
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1','22222222-2222-4222-8222-222222222222','revenge',
 array['44444444-4444-4444-8444-444444444444'::uuid],1),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2','11111111-1111-4111-8111-111111111111','shot',
 array['44444444-4444-4444-8444-444444444444'::uuid],1);

insert into public.game_events(session_id,round_no,kind,message) values
('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1',1,'vote','تم حسم التصويت مسبقاً.'),
('f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2',1,'vote','تم حسم التصويت مسبقاً.');

-- A late click must be rejected; then the expired night action is cleared and day resumes.
do $timeout_night$
declare failed boolean; action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0' and not resolved;
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  failed:=false;
  begin
    perform public.resolve_pending_action('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0',
      action_id,
      '44444444-4444-4444-8444-444444444444');
  exception when others then
    if position('انتهت مهلة الإجراء الخاص' in sqlerrm)>0 then
      failed:=true;
    else
      raise exception 'late hunter action returned an unexpected error: %', sqlerrm;
    end if;
  end;
  if not failed then raise exception 'late hunter action must be rejected'; end if;
end
$timeout_night$;

reset role;
do $timeout_night_resume$
begin
  perform public._advance('f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0',false);
  if (select phase from public.game_sessions where id='f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0')<>'day' then
    raise exception 'expired night action must resume the day phase';
  end if;
  if exists(select 1 from public.pending_actions where session_id='f0f0f0f0-f0f0-40f0-80f0-f0f0f0f0f0f0' and not resolved) then
    raise exception 'expired night action must be marked resolved';
  end if;
end
$timeout_night_resume$;

-- A timed-out vote-phase revenge must resume to the next night without replaying the vote.
do $timeout_vote_resume$
begin
  perform public._advance('f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1',false);
  if (select phase from public.game_sessions where id='f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1')<>'night'
     or (select round_no from public.game_sessions where id='f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1')<>2 then
    raise exception 'expired vote-phase action must advance to the next night';
  end if;
  if (select count(*) from public.game_events where session_id='f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1' and kind='vote')<>1 then
    raise exception 'vote resolution must not replay after a pending action timeout';
  end if;
  if exists(select 1 from public.pending_actions where session_id='f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1' and not resolved) then
    raise exception 'vote-phase pending action should be expired';
  end if;
  if (select count(*) from public.game_events where session_id='f1f1f1f1-f1f1-41f1-81f1-f1f1f1f1f1f1' and kind='pending_action_timeout')<>1 then
    raise exception 'timeout should create exactly one public timeout event';
  end if;
end
$timeout_vote_resume$;

-- A manually answered vote-phase action must also resume without re-running the vote.
do $resolved_vote_resume$
declare action_id bigint;
begin
  select id into action_id from public.pending_actions
  where session_id='f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2' and not resolved;
  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);
  perform public.resolve_pending_action(
    'f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2',
    action_id,
    '44444444-4444-4444-8444-444444444444'
  );
end
$resolved_vote_resume$;

reset role;
do $resolved_vote_assert$
begin
  if (select phase from public.game_sessions where id='f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2')<>'night'
     or (select round_no from public.game_sessions where id='f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2')<>2 then
    raise exception 'resolved vote-phase action must advance to next night';
  end if;
  if (select count(*) from public.game_events where session_id='f2f2f2f2-f2f2-42f2-82f2-f2f2f2f2f2f2' and kind='vote')<>1 then
    raise exception 'vote resolution must not replay after manual pending action resolution';
  end if;
end
$resolved_vote_assert$;


-- Action submissions must lock the session row before checking phase/deadline.
-- This serializes them with _advance and prevents late writes or accidental early phase resolution.
do $action_lock_assertions$
declare fn text;
begin
  select pg_get_functiondef('public.cast_vote(uuid,uuid)'::regprocedure) into fn;
  if position('FOR UPDATE' in upper(fn))=0
     or position('FOR UPDATE' in upper(fn))>position('ليس وقت التصويت' in fn) then
    raise exception 'cast_vote must lock the session row before validating the vote phase';
  end if;

  select pg_get_functiondef('public.submit_night_action(uuid,uuid)'::regprocedure) into fn;
  if position('FOR UPDATE' in upper(fn))=0
     or position('FOR UPDATE' in upper(fn))>position('ليس وقت الإجراءات الليلية' in fn) then
    raise exception 'submit_night_action must lock the session row before validating the night phase';
  end if;

  select pg_get_functiondef('public.witch_action(uuid,text,uuid)'::regprocedure) into fn;
  if position('FOR UPDATE' in upper(fn))=0
     or position('FOR UPDATE' in upper(fn))>position('ليس وقت الإجراءات الليلية' in fn) then
    raise exception 'witch_action must lock the session row before validating the night phase';
  end if;
end
$action_lock_assertions$;

select 'pending action SQL tests passed' as result;


-- Room setup saves serialize with start_game on the same rooms row.
insert into public.rooms(id,host_id,status)
values('d4000000-0000-4000-8000-000000000004',
       'd1000000-0000-4000-8000-000000000001','waiting')
on conflict(id) do update set host_id=excluded.host_id,status='waiting';

do $room_setup_serialization$
declare fn text; failed boolean; result jsonb;
begin
  select pg_get_functiondef('public.save_room_setup(uuid,boolean,jsonb)'::regprocedure) into fn;
  if position('FOR UPDATE' in upper(fn))=0
     or position('FOR UPDATE' in upper(fn))>position('هذه الصفحة لسيد الغرفة فقط' in fn) then
    raise exception 'save_room_setup must lock the room row before checking owner/status';
  end if;

  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','d1000000-0000-4000-8000-000000000001',true);
  result:=public.save_room_setup(
    'd4000000-0000-4000-8000-000000000004',false,'{}'::jsonb
  );
  if result->>'random_mode'<>'false' then
    raise exception 'host should be able to save setup while room is waiting';
  end if;
  reset role;

  update public.rooms set status='playing'
  where id='d4000000-0000-4000-8000-000000000004';

  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','d1000000-0000-4000-8000-000000000001',true);
  failed:=false;
  begin
    perform public.save_room_setup(
      'd4000000-0000-4000-8000-000000000004',true,'{}'::jsonb
    );
  exception when others then
    failed:=position('هذه الصفحة لسيد الغرفة فقط' in sqlerrm)>0;
    if not failed then raise; end if;
  end;
  if not failed then
    raise exception 'room setup changes must be rejected once the game has started';
  end if;
end
$room_setup_serialization$;

reset role;
