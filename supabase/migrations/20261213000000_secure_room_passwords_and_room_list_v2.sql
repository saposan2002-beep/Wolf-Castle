alter table public.rooms
  add column if not exists password_hash text;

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
set search_path = public
as $function$
declare new_room_id uuid;
begin
  if auth.uid() is null then raise exception 'يجب تسجيل الدخول أولاً'; end if;
  if length(trim(p_name)) not between 2 and 40 then raise exception 'اسم الغرفة يجب أن يتراوح بين حرفين و40 حرفاً'; end if;
  if p_max_players not between 4 and 20 then raise exception 'عدد المقاعد غير صالح'; end if;
  if p_password is not null and length(p_password) not between 4 and 64 then
    raise exception 'كلمة مرور الغرفة يجب أن تكون بين 4 و64 حرفاً';
  end if;

  perform public._leave_idle_rooms(auth.uid());
  insert into public.rooms(name, host_id, max_players, discussion_seconds, voting_seconds, night_seconds, tie_rule, visibility, password_hash)
  values (trim(p_name), auth.uid(), p_max_players, p_discussion_seconds, p_voting_seconds, p_night_seconds, p_tie_rule, 'public',
    case when p_password is null or trim(p_password) = '' then null
         else extensions.crypt(p_password, extensions.gen_salt('bf')) end)
  returning id into new_room_id;

  insert into public.room_members(room_id, user_id, seat_no) values (new_room_id, auth.uid(), 1);
  return new_room_id;
end;
$function$;

create or replace function public.join_room_with_password(p_room_id uuid, p_password text default null)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare room_row public.rooms%rowtype; next_seat integer;
begin
  if auth.uid() is null then raise exception 'يجب تسجيل الدخول أولاً'; end if;
  select * into room_row from public.rooms where id = p_room_id for update;
  if not found or room_row.status <> 'waiting' then raise exception 'الغرفة غير متاحة'; end if;
  if room_row.visibility <> 'public' and not exists (
    select 1 from public.room_invites where room_id = p_room_id and receiver_id = auth.uid()
  ) then raise exception 'هذه الغرفة خاصة وتحتاج إلى دعوة'; end if;
  if exists (select 1 from public.room_members where room_id = p_room_id and user_id = auth.uid()) then return; end if;
  if room_row.password_hash is not null and
     (p_password is null or extensions.crypt(p_password, room_row.password_hash) <> room_row.password_hash) then
    raise exception 'كلمة مرور الغرفة غير صحيحة';
  end if;
  perform public._leave_idle_rooms(auth.uid());
  if (select count(*) from public.room_members where room_id = p_room_id) >= room_row.max_players then
    raise exception 'الغرفة مكتملة';
  end if;
  select coalesce(max(seat_no), 0) + 1 into next_seat from public.room_members where room_id = p_room_id;
  insert into public.room_members(room_id, user_id, seat_no) values (p_room_id, auth.uid(), next_seat);
end;
$function$;

create or replace function public.list_public_rooms_v2()
returns table(id uuid, name text, host_name text, member_count integer, max_players integer, status text, is_locked boolean)
language sql stable security definer set search_path = public
as $function$
  select r.id, r.name, p.display_name,
    (select count(*)::int from public.room_members m where m.room_id = r.id),
    r.max_players, r.status, (r.password_hash is not null)
  from public.rooms r join public.profiles p on p.id = r.host_id
  where auth.uid() is not null and r.visibility = 'public' and r.status = 'waiting'
  order by r.created_at desc limit 50;
$function$;

revoke all on function public.create_room_with_options(text, integer, integer, integer, integer, text, text) from public;
revoke all on function public.join_room_with_password(uuid, text) from public;
revoke all on function public.list_public_rooms_v2() from public;
grant execute on function public.create_room_with_options(text, integer, integer, integer, integer, text, text) to authenticated;
grant execute on function public.join_room_with_password(uuid, text) to authenticated;
grant execute on function public.list_public_rooms_v2() to authenticated;
