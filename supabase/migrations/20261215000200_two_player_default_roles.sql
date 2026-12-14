-- Use a valid default role mix for two-player rooms.
create or replace function public.get_room_setup(p_room uuid)
returns jsonb
language plpgsql
security definer
set search_path to 'public'
as $function$
declare
  st public.room_setup%rowtype;
  n int;
begin
  if not exists(select 1 from public.rooms where id = p_room and host_id = auth.uid()) then
    raise exception 'هذه الصفحة لسيد الغرفة فقط';
  end if;

  select count(*) into n from public.room_members where room_id = p_room;
  select * into st from public.room_setup where room_id = p_room;
  if not found then
    return jsonb_build_object(
      'random_mode', false,
      'counts',
      case
        when n = 2 then '{"werewolf":1,"seer":1,"doctor":0,"witch":0}'::jsonb
        else '{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb
      end
    );
  end if;
  return jsonb_build_object('random_mode', st.random_mode, 'counts', st.counts);
end;
$function$;

create or replace function public.check_room_setup(
  p_room uuid,
  p_for_start boolean default false
)
returns jsonb
language plpgsql
security definer
set search_path to 'public'
as $function$
declare
  rm public.rooms%rowtype;
  st public.room_setup%rowtype;
  n int;
  counts jsonb;
  rnd boolean;
  errs text[] := '{}'::text[];
  warns text[] := '{}'::text[];
  w int;
  effw int;
  s int := 0;
  c int;
  cat record;
  vill int;
  pend text;
begin
  select * into rm from public.rooms where id = p_room;
  if not found or rm.host_id <> auth.uid() then
    raise exception 'هذه الصفحة لسيد الغرفة فقط';
  end if;

  select count(*) into n from public.room_members where room_id = p_room;
  select * into st from public.room_setup where room_id = p_room;
  counts := coalesce(
    st.counts,
    case
      when n = 2 then '{"werewolf":1,"seer":1,"doctor":0,"witch":0}'::jsonb
      else '{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb
    end
  );
  rnd := coalesce(st.random_mode, false);

  if n < 2 then
    errs := array_append(errs, 'يلزم لاعبان على الأقل لبدء المباراة');
  end if;

  w := coalesce((counts->>'werewolf')::int, 0);
  if w < 1 then
    errs := array_append(errs, 'يجب اختيار مستذئب واحد على الأقل');
  end if;
  if w > 2 then
    errs := array_append(errs, 'لا يمكن أن يزيد عدد المستذئبين عن اثنين');
  end if;

  effw := case when n >= 6 then least(greatest(w, 1), 2) else 1 end;
  if w = 2 and n < 6 then
    warns := array_append(warns, 'عدد اللاعبين أقل من 6، لذلك سيكون هناك مستذئب واحد فقط');
  end if;

  for cat in
    select *
    from public.role_catalog
    where key not in ('werewolf', 'villager')
    order by sort
  loop
    c := coalesce((counts->>cat.key)::int, 0);
    if c > 0 and not cat.implemented then
      errs := array_append(errs, 'الدور «'||cat.name_ar||'» غير مفعّل بعد');
    end if;
    if c > cat.max_count then
      errs := array_append(errs, 'عدد غير مسموح للدور «'||cat.name_ar||'»');
    end if;
    s := s + c;
  end loop;

  vill := n - effw - s;
  if not rnd and vill < 0 then
    errs := array_append(
      errs,
      'مجموع الأدوار ('||(effw+s)||') أكبر من عدد اللاعبين ('||n||')'
    );
  end if;
  if rnd and effw + s > n then
    warns := array_append(warns, 'سيختار الخادم عشوائياً الأدوار التي تناسب عدد اللاعبين');
  end if;

  select string_agg(p.display_name, '، ')
  into pend
  from public.room_members m
  join public.profiles p on p.id = m.user_id
  where m.room_id = p_room
    and m.user_id <> rm.host_id
    and not m.is_ready;

  if pend is not null then
    if p_for_start then
      errs := array_append(errs, 'بانتظار جاهزية: '||pend);
    else
      warns := array_append(warns, 'لم يضغط الجاهزية بعد: '||pend);
    end if;
  end if;

  return jsonb_build_object(
    'ok', cardinality(errs) = 0,
    'errors', to_jsonb(errs),
    'warnings', to_jsonb(warns),
    'summary', jsonb_build_object(
      'players', n,
      'wolves', effw,
      'specials', s,
      'villagers', greatest(vill, 0),
      'random', rnd
    )
  );
end;
$function$;

create or replace function public.start_game(p_room_id uuid)
returns uuid
language plpgsql
security definer
set search_path to 'public'
as $function$
declare
  rm public.rooms%rowtype;
  st public.room_setup%rowtype;
  chk jsonb;
  counts jsonb;
  rnd boolean;
  ids uuid[];
  n int;
  w int;
  wolves int;
  sid uuid;
  i int;
  j int;
  c int;
  idx int;
  cat record;
  pool text[] := '{}'::text[];
  allroles text[];
begin
  select * into rm from public.rooms where id = p_room_id for update;
  if not found or rm.host_id <> auth.uid() or rm.status <> 'waiting' then
    raise exception 'غير مسموح بالبدء';
  end if;

  chk := public.check_room_setup(p_room_id, true);
  if not (chk->>'ok')::boolean then
    raise exception '%', chk->'errors'->>0;
  end if;

  select count(*) into n from public.room_members where room_id = p_room_id;
  select * into st from public.room_setup where room_id = p_room_id;
  counts := coalesce(
    st.counts,
    case
      when n = 2 then '{"werewolf":1,"seer":1,"doctor":0,"witch":0}'::jsonb
      else '{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb
    end
  );
  rnd := coalesce(st.random_mode, false);

  select array_agg(user_id order by gen_random_uuid())
  into ids
  from public.room_members
  where room_id = p_room_id;
  n := cardinality(ids);

  w := least(coalesce((counts->>'werewolf')::int, 1), 2);
  if rnd then
    wolves := case when n >= 6 then 1 + public._secure_int(w - 1) else 1 end;
    for cat in
      select key
      from public.role_catalog
      where implemented and not auto_fill and key <> 'werewolf'
        and coalesce((counts->>key)::int, 0) > 0
      order by sort
    loop
      c := public._secure_int((counts->>cat.key)::int);
      for j in 1..c loop
        pool := array_append(pool, cat.key);
      end loop;
    end loop;
    while wolves + cardinality(pool) > n loop
      idx := 1 + public._secure_int(cardinality(pool) - 1);
      pool := pool[1:idx-1] || pool[idx+1:cardinality(pool)];
    end loop;
  else
    wolves := (chk->'summary'->>'wolves')::int;
    for cat in
      select key
      from public.role_catalog
      where implemented and not auto_fill and key <> 'werewolf'
        and coalesce((counts->>key)::int, 0) > 0
      order by sort
    loop
      for j in 1..(counts->>cat.key)::int loop
        pool := array_append(pool, cat.key);
      end loop;
    end loop;
  end if;

  allroles := array_fill('werewolf'::text, array[wolves]) || pool;
  while cardinality(allroles) < n loop
    allroles := array_append(allroles, 'villager');
  end loop;

  insert into public.game_sessions(room_id, phase, phase_ends_at)
  values(p_room_id, 'night', now() + make_interval(secs => rm.night_seconds))
  returning id into sid;

  for i in 1..n loop
    insert into public.private_player_roles(session_id, user_id, role_key, role_payload)
    values(
      sid,
      ids[i],
      allroles[i],
      case when allroles[i] = 'witch'
        then '{"sleep_used":false,"poison_used":false}'::jsonb
        else '{}'::jsonb
      end
    );
  end loop;

  update public.private_player_roles r
  set role_payload = jsonb_build_object(
    'target',
    (select x from unnest(ids) x where x <> r.user_id order by gen_random_uuid() limit 1)
  )
  where r.session_id = sid and r.role_key = 'guardian_angel';

  insert into public.session_players(session_id, user_id, seat_no)
  select sid, user_id, row_number() over(order by seat_no)
  from public.room_members
  where room_id = p_room_id;

  insert into public.game_events(session_id, round_no, kind, message)
  values(sid, 1, 'start', 'بدأت اللعبة. حلّ الليل الأول.');

  update public.rooms set status = 'playing' where id = p_room_id;
  return sid;
end;
$function$;
