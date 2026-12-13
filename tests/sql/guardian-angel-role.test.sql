-- Guardian angel receives only their own assigned target; other roles never see it.
insert into public.session_players(session_id,user_id,alive) values
 ('b0000000-0000-4000-8000-000000000001','b1000000-0000-4000-8000-000000000001',true),
 ('b0000000-0000-4000-8000-000000000001','b2000000-0000-4000-8000-000000000002',true),
 ('b0000000-0000-4000-8000-000000000001','b3000000-0000-4000-8000-000000000003',true);

insert into public.private_player_roles(session_id,user_id,role_key,role_payload) values
 ('b0000000-0000-4000-8000-000000000001','b1000000-0000-4000-8000-000000000001','guardian_angel',
  '{"target":"b2000000-0000-4000-8000-000000000002"}'),
 ('b0000000-0000-4000-8000-000000000001','b2000000-0000-4000-8000-000000000002','villager','{}'),
 ('b0000000-0000-4000-8000-000000000001','b3000000-0000-4000-8000-000000000003','werewolf',
  '{"target":"b2000000-0000-4000-8000-000000000002"}'),
 -- This row deliberately has no matching session_players membership.
 ('b0000000-0000-4000-8000-000000000001','b4000000-0000-4000-8000-000000000004','guardian_angel',
  '{"target":"b2000000-0000-4000-8000-000000000002"}');

do $guardian_role$
declare result jsonb; denied boolean;
begin
  if has_function_privilege('anon','public.my_role(uuid)','EXECUTE') then
    raise exception 'anon must not execute my_role';
  end if;
  if not has_function_privilege('authenticated','public.my_role(uuid)','EXECUTE') then
    raise exception 'authenticated must execute my_role';
  end if;

  execute 'set local role authenticated';
  perform set_config('request.jwt.claim.sub','b1000000-0000-4000-8000-000000000001',true);
  result:=public.my_role('b0000000-0000-4000-8000-000000000001');
  if result->>'role'<>'guardian_angel'
     or result->>'target'<>'b2000000-0000-4000-8000-000000000002' then
    raise exception 'guardian angel must receive their assigned target';
  end if;

  perform set_config('request.jwt.claim.sub','b3000000-0000-4000-8000-000000000003',true);
  result:=public.my_role('b0000000-0000-4000-8000-000000000001');
  if result->>'role'<>'werewolf' or result ? 'target' then
    raise exception 'other roles must not receive the guardian target field';
  end if;

  perform set_config('request.jwt.claim.sub','b4000000-0000-4000-8000-000000000004',true);
  denied:=false;
  begin
    result:=public.my_role('b0000000-0000-4000-8000-000000000001');
  exception when others then
    denied:=position('غير مسموح' in sqlerrm)>0;
    if not denied then raise; end if;
  end;
  if not denied then
    raise exception 'a non-member with a stale private role row must be denied';
  end if;
end
$guardian_role$;

reset role;
select 'guardian angel role visibility and membership tests passed' as result;
