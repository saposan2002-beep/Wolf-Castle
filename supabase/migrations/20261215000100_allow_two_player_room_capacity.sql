-- Permit rooms whose capacity is as low as two players.
create or replace function public.create_room_with_options(
  p_name text,
  p_max_players integer default 12,
  p_discussion_seconds integer default 120,
  p_voting_seconds integer default 30,
  p_night_seconds integer default 60,
  p_tie_rule text default 'revote',
  p_password text default null
)
returns uuid
language plpgsql
security definer
set search_path to 'public'
as $function$
declare
  new_room_id uuid;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;
  if length(trim(p_name)) not between 2 and 40 then
    raise exception 'اسم الغرفة يجب أن يتراوح بين حرفين و40 حرفاً';
  end if;
  if p_max_players not between 2 and 20 then
    raise exception 'عدد المقاعد غير صالح';
  end if;
  if p_password is not null and length(p_password) not between 4 and 64 then
    raise exception 'كلمة مرور الغرفة يجب أن تكون بين 4 و64 حرفاً';
  end if;

  perform public._leave_idle_rooms(auth.uid());

  insert into public.rooms(
    name, host_id, max_players, discussion_seconds, voting_seconds,
    night_seconds, tie_rule, visibility, password_hash
  )
  values (
    trim(p_name), auth.uid(), p_max_players, p_discussion_seconds,
    p_voting_seconds, p_night_seconds, p_tie_rule, 'public',
    case when p_password is null or trim(p_password) = '' then null
         else extensions.crypt(p_password, extensions.gen_salt('bf')) end
  )
  returning id into new_room_id;

  -- The host is automatically seated as player one.
  insert into public.room_members(room_id, user_id, seat_no)
  values (new_room_id, auth.uid(), 1);

  return new_room_id;
end;
$function$;
