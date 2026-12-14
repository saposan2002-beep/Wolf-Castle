-- Allow a two-player match while preserving host-only setup validation.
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
    '{"werewolf":1,"seer":1,"doctor":1,"witch":0}'::jsonb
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
