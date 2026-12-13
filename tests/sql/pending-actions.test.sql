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
  if (select advance_calls from public.game_sessions where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')<>0 then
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
  if (select advance_calls from public.game_sessions where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')<>1 then
    raise exception 'phase should advance exactly once after all pending actions resolve';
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
select 'pending action SQL tests passed' as result;
