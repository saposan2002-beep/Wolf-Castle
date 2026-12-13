-- Serialize room setup writes with game start.
-- start_game already locks the room row; taking the same lock here ensures
-- a save either commits before start_game reads setup, or is rejected after
-- the room transitions out of waiting.
CREATE OR REPLACE FUNCTION public.save_room_setup(p_room uuid, p_random boolean, p_counts jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  rm public.rooms%rowtype;
  k text;
  v jsonb;
  cat public.role_catalog%rowtype;
  clean jsonb := '{}'::jsonb;
begin
  select * into rm
  from public.rooms
  where id=p_room
  for update;

  if not found
     or rm.host_id is distinct from auth.uid()
     or rm.status<>'waiting' then
    raise exception 'هذه الصفحة لسيد الغرفة فقط، قبل بدء المباراة';
  end if;

  if p_counts is null or jsonb_typeof(p_counts)<>'object' then
    raise exception 'إعدادات الأدوار غير صالحة';
  end if;

  for k, v in select * from jsonb_each(p_counts) loop
    select * into cat from public.role_catalog where key=k;
    if not found then raise exception 'دور غير معروف'; end if;
    if cat.auto_fill then continue; end if;
    if jsonb_typeof(v)<>'number'
       or (v#>>'{}')::numeric<>trunc((v#>>'{}')::numeric) then
      raise exception 'عدد غير صالح للدور «%»', cat.name_ar;
    end if;
    if (v#>>'{}')::int < 0 or (v#>>'{}')::int > cat.max_count then
      raise exception 'عدد غير مسموح للدور «%» (الحد الأقصى %)', cat.name_ar, cat.max_count;
    end if;
    clean := clean || jsonb_build_object(k, (v#>>'{}')::int);
  end loop;

  insert into public.room_setup(room_id,random_mode,counts,updated_at)
  values(p_room,coalesce(p_random,false),clean,now())
  on conflict (room_id) do update
    set random_mode=excluded.random_mode,
        counts=excluded.counts,
        updated_at=now();

  return jsonb_build_object('random_mode',coalesce(p_random,false),'counts',clean);
end;
$function$;
