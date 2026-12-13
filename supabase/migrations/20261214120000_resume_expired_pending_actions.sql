-- Resume hunter/avenger actions once their short decision window expires.
-- next_phase prevents replaying the night/vote resolution after an action is answered.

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
  expired_count integer := 0;
begin
  select * into s from public.game_sessions where id=p_sid for update;
  if not found or s.phase='finished' then return; end if;
  select * into rm from public.rooms where id=s.room_id;

  -- Older active matches may have pending shot/revenge rows without next_phase.
  -- Infer the deferred transition from the phase in which the death occurred.
  if s.next_phase is null and s.phase in ('night','vote')
     and exists(select 1 from public.pending_actions
                where session_id=p_sid and not resolved and kind in ('shot','revenge')) then
    s.next_phase := case when s.phase='night' then 'day' else 'night' end;
    update public.game_sessions set next_phase=s.next_phase where id=p_sid;
  end if;

  -- A pending post-death action pauses the phase, but only until phase_ends_at.
  -- Once the deadline passes, expire unanswered actions and resume exactly once.
  if s.next_phase is not null then
    if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
      if now() < s.phase_ends_at then return; end if;
      update public.pending_actions
      set resolved=true
      where session_id=p_sid and not resolved and kind in ('shot','revenge');
      get diagnostics expired_count = row_count;
      if expired_count > 0 then
        insert into public.game_events(session_id,round_no,kind,message)
        values(p_sid,s.round_no,'pending_action_timeout','انتهت مهلة الإجراءات الخاصة ولم تُنفذ.');
      end if;
      if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
        return;
      end if;
    end if;

    win := public._check_win(p_sid);
    if win is not null then
      perform public._finish(p_sid,win);
      return;
    end if;

    if s.next_phase='day' then
      update public.game_sessions
      set phase='day',next_phase=null,phase_ends_at=now()+make_interval(secs=>rm.discussion_seconds)
      where id=p_sid;
      return;
    elsif s.next_phase='night' then
      update public.game_sessions
      set round_no=s.round_no+1,phase='night',revoted=false,next_phase=null,
          phase_ends_at=now()+make_interval(secs=>rm.night_seconds)
      where id=p_sid;
      insert into public.game_events(session_id,round_no,kind,message)
      values(p_sid,s.round_no+1,'night','حلّ الليل.');
      return;
    else
      update public.game_sessions set next_phase=null where id=p_sid;
    end if;
  end if;

  if not p_force and now() < s.phase_ends_at then return; end if;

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
    if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
      update public.game_sessions set next_phase='day' where id=p_sid;
      return;
    end if;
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

    if exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
      update public.game_sessions set next_phase='night' where id=p_sid;
      return;
    end if;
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


CREATE OR REPLACE FUNCTION public.resolve_pending_action(p_sid uuid, p_action_id bigint, p_target uuid)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  pa public.pending_actions%rowtype;
  s public.game_sessions%rowtype;
  cause text;
begin
  if auth.uid() is null or not public.is_session_member(p_sid) then
    raise exception 'غير مسموح';
  end if;

  select * into s
  from public.game_sessions
  where id=p_sid
  for update;

  if not found or s.phase='finished' then
    raise exception 'المباراة غير متاحة';
  end if;
  if now() >= s.phase_ends_at then
    raise exception 'انتهت مهلة الإجراء الخاص';
  end if;

  select * into pa
  from public.pending_actions
  where id=p_action_id and session_id=p_sid
  for update;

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

  if p_target=auth.uid()
     or not public._alive(p_sid,p_target) then
    raise exception 'الهدف غير صالح';
  end if;

  -- لا نسمح بتجاوز قائمة مرشحين إن كانت قد حُددت مسبقاً.
  if pa.candidates is not null
     and not (p_target=any(pa.candidates)) then
    raise exception 'الهدف ليس ضمن الخيارات المسموحة';
  end if;

  cause := case pa.kind when 'shot' then 'shot' else 'revenge' end;

  update public.pending_actions
  set chosen=p_target, resolved=true
  where id=p_action_id and not resolved;

  perform public._die(p_sid,pa.round_no,p_target,cause,pa.user_id);
  if not exists(select 1 from public.pending_actions where session_id=p_sid and not resolved) then
    perform public._advance(p_sid,true);
  end if;

  insert into public.game_events(session_id,round_no,kind,message)
  values(
    p_sid,
    pa.round_no,
    'pending_action',
    case pa.kind
      when 'shot' then 'نفّذ الصياد طلقته الأخيرة.'
      else 'نفّذ المنتقم ثأره.'
    end
  );
end;
$function$;
