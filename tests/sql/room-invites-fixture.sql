-- Minimal isolated schema for room invite and last-member cleanup regression tests.
do $$ begin
  if not exists (select 1 from pg_roles where rolname='authenticated') then create role authenticated nologin; end if;
  if not exists (select 1 from pg_roles where rolname='anon') then create role anon nologin; end if;
end $$;
create schema if not exists auth;
create extension if not exists pgcrypto;
create or replace function auth.uid() returns uuid language sql stable as $$
  select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid
$$;
create table public.profiles(id uuid primary key, display_name text not null);
create table public.rooms(
 id uuid primary key default gen_random_uuid(),
 name text not null,
 host_id uuid not null references profiles(id) on delete cascade,
 visibility text not null default 'public',
 status text not null default 'waiting',
 max_players integer not null default 12,
 discussion_seconds integer not null default 120,
 voting_seconds integer not null default 30,
 night_seconds integer not null default 60,
 tie_rule text not null default 'revote',
 created_at timestamptz not null default now(),
 password_hash text
);
create table public.room_members(
 room_id uuid not null references rooms(id) on delete cascade,
 user_id uuid not null references profiles(id) on delete cascade,
 seat_no integer,
 is_ready boolean not null default false,
 joined_at timestamptz not null default now(),
 primary key(room_id,user_id),
 unique(room_id,seat_no)
);
create table public.room_invites(
 id uuid primary key default gen_random_uuid(),
 room_id uuid not null references rooms(id) on delete cascade,
 sender_id uuid not null references profiles(id) on delete cascade,
 receiver_id uuid not null references profiles(id) on delete cascade,
 created_at timestamptz not null default now(),
 unique(room_id,receiver_id)
);
create table public.friendships(
 user_id uuid not null references profiles(id) on delete cascade,
 friend_id uuid not null references profiles(id) on delete cascade,
 created_at timestamptz not null default now(),
 primary key(user_id,friend_id),
 check(user_id<>friend_id)
);
create or replace function public._leave_idle_rooms(p_uid uuid)
returns void language plpgsql security definer set search_path=public
as $$
declare r record;
begin
 for r in select m.room_id from room_members m join rooms ro on ro.id=m.room_id
          where m.user_id=p_uid and ro.status in ('waiting','finished')
 loop
   perform public._leave_room(r.room_id,p_uid);
 end loop;
 if exists(select 1 from room_members m join rooms ro on ro.id=m.room_id
           where m.user_id=p_uid and ro.status='playing') then
   raise exception 'أنت داخل لعبة جارية';
 end if;
end $$;
