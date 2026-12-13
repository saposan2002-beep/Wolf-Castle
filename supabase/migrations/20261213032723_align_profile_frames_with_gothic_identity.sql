-- Replace the previous purple/blue profile frame options with the approved bronze/silver identity.
alter table public.profiles drop constraint if exists profiles_avatar_frame_check;

update public.profiles
set avatar_frame = case
  when avatar_frame = 'هالة بنفسجية' then 'إطار برونزي'
  when avatar_frame = 'إطار أزرق' then 'إطار فضي'
  else avatar_frame
end
where avatar_frame in ('هالة بنفسجية','إطار أزرق');

alter table public.profiles add constraint profiles_avatar_frame_check
  check (avatar_frame = any (array['إطار برونزي'::text, 'إطار فضي'::text]));
