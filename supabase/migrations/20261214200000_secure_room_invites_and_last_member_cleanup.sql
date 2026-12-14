-- Secure friend invitations and serialize room membership changes.
-- This migration is committed to the development branch only; it is not applied to Production.

alter table public.room_invites
  add column if not exists expires_at timestamptz not null default (now() + interval '24 hours');

create index if not exists room_invites_receiver_expiry_idx
  on public.room_invites (receiver_id, expires_at);

create or replace function public._leave_room(p_room uuid, p_uid uuid)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare
  nxt uuid;
begin
  -- All membership-changing RPCs lock the parent room first. This serializes
  -- leave vs join and prevents deleting a room while a new member is seated.
  perform 1 from public.rooms where id = p_room for update;
  if not found then
    return;
  end if;

  delete from public.room_members
  where room_id = p_room and user_id = p_uid;

  select user_id into nxt
  from public.room_members
  where room_id = p_room
  order by joined_at, user_id
  limit 1;

  if nxt is null then
    delete from public.rooms where id = p_room;
  else
    update public.rooms
    set host_id = nxt
    where id = p_room and host_id = p_uid;
  end if;
end;
$function$;

create or replace function public.leave_room(p_room_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare
  room_status text;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;

  select status into room_status
  from public.rooms
  where id = p_room_id
  for update;

  if not found then
    raise exception 'الغرفة غير متاحة';
  end if;

  if room_status = 'playing' then
    raise exception 'لا يمكن المغادرة أثناء اللعب';
  end if;

  perform public._leave_room(p_room_id, auth.uid());
end;
$function$;

create or replace function public.send_room_invite(
  p_room_id uuid,
  p_receiver_id uuid
)
returns uuid
language plpgsql
security definer
set search_path = public
as $function$
declare
  invite_id uuid;
  room_row public.rooms%rowtype;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;
  if p_receiver_id is null or p_receiver_id = auth.uid() then
    raise exception 'لا يمكن إرسال دعوة لهذا اللاعب';
  end if;

  select * into room_row
  from public.rooms
  where id = p_room_id
  for update;

  if not found or room_row.status <> 'waiting' then
    raise exception 'الغرفة غير متاحة للدعوة';
  end if;

  if not exists (
    select 1 from public.room_members
    where room_id = p_room_id and user_id = auth.uid()
  ) then
    raise exception 'يجب أن تكون عضواً في الغرفة لإرسال دعوة';
  end if;

  if not exists (
    select 1 from public.friendships
    where (user_id = auth.uid() and friend_id = p_receiver_id)
       or (user_id = p_receiver_id and friend_id = auth.uid())
  ) then
    raise exception 'يمكنك دعوة أصدقائك فقط';
  end if;

  if exists (
    select 1 from public.room_members
    where room_id = p_room_id and user_id = p_receiver_id
  ) then
    raise exception 'هذا اللاعب موجود في الغرفة بالفعل';
  end if;

  if (select count(*) from public.room_members where room_id = p_room_id) >= room_row.max_players then
    raise exception 'الغرفة مكتملة';
  end if;

  insert into public.room_invites(room_id, sender_id, receiver_id, expires_at)
  values (p_room_id, auth.uid(), p_receiver_id, now() + interval '24 hours')
  on conflict (room_id, receiver_id)
  do update set sender_id = excluded.sender_id, expires_at = excluded.expires_at
  returning id into invite_id;

  return invite_id;
end;
$function$;

create or replace function public.join_room_with_invitation(p_invite_id uuid)
returns table(id uuid, name text, host_name text, member_count integer, max_players integer, status text, is_locked boolean)
language plpgsql
security definer
set search_path = public
as $function$
declare
  invite_row public.room_invites%rowtype;
  room_row public.rooms%rowtype;
  next_seat integer;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولاً';
  end if;

  -- Resolve the room ID only from an invitation addressed to the caller.
  -- Read the target ID first, then lock in the same room -> invitation
  -- order used by the sender to avoid an invite/room lock inversion.
  select * into invite_row
  from public.room_invites ri
  where ri.id = p_invite_id and ri.receiver_id = auth.uid();

  if not found or invite_row.expires_at <= now() then
    raise exception 'الدعوة غير صالحة أو انتهت صلاحيتها';
  end if;

  select * into room_row
  from public.rooms r
  where r.id = invite_row.room_id
  for update;

  if not found or room_row.status <> 'waiting' then
    raise exception 'الغرفة لم تعد متاحة';
  end if;

  -- Revalidate and lock the invitation after acquiring the room lock.
  select * into invite_row
  from public.room_invites ri
  where ri.id = p_invite_id
    and ri.room_id = room_row.id
    and ri.receiver_id = auth.uid()
    and ri.expires_at > now()
  for update;

  if not found then
    raise exception 'الدعوة غير صالحة أو انتهت صلاحيتها';
  end if;

  if exists (
    select 1 from public.room_members
    where room_id = room_row.id and user_id = auth.uid()
  ) then
    delete from public.room_invites ri where ri.id = p_invite_id;
    return query
      select r.id, r.name, p.display_name,
             (select count(*)::integer from public.room_members m where m.room_id = r.id),
             r.max_players, r.status, (r.password_hash is not null)
      from public.rooms r join public.profiles p on p.id = r.host_id
      where r.id = room_row.id;
    return;
  end if;

  if (select count(*) from public.room_members where room_id = room_row.id) >= room_row.max_players then
    raise exception 'الغرفة مكتملة';
  end if;

  -- Keep the existing one-waiting-room-per-player behavior.
  perform public._leave_idle_rooms(auth.uid());

  select coalesce(max(seat_no), 0) + 1 into next_seat
  from public.room_members
  where room_id = room_row.id;

  insert into public.room_members(room_id, user_id, seat_no)
  values (room_row.id, auth.uid(), next_seat);

  -- A room invitation is single-use and is consumed only after successful seating.
  delete from public.room_invites ri where ri.id = p_invite_id;

  return query
    select r.id, r.name, p.display_name,
           (select count(*)::integer from public.room_members m where m.room_id = r.id),
           r.max_players, r.status, (r.password_hash is not null)
    from public.rooms r join public.profiles p on p.id = r.host_id
    where r.id = room_row.id;
end;
$function$;

-- Keep the row-removal helper private; clients may only use the checked leave RPC.
revoke all on function public._leave_room(uuid, uuid) from public, anon, authenticated;
revoke all on function public.leave_room(uuid) from public, anon;
revoke all on function public.send_room_invite(uuid, uuid) from public, anon;
revoke all on function public.join_room_with_invitation(uuid) from public, anon;
grant execute on function public.leave_room(uuid) to authenticated;
grant execute on function public.send_room_invite(uuid, uuid) to authenticated;
grant execute on function public.join_room_with_invitation(uuid) to authenticated;
