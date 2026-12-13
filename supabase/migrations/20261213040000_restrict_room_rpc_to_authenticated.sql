-- Restrict SECURITY DEFINER room RPCs to signed-in users.
-- Authenticated execution remains available to the Android app.
revoke execute on function public.create_room_with_options(text, integer, integer, integer, integer, text, text) from anon, public;
revoke execute on function public.join_room_with_password(uuid, text) from anon, public;
revoke execute on function public.list_public_rooms_v2() from anon, public;

grant execute on function public.create_room_with_options(text, integer, integer, integer, integer, text, text) to authenticated;
grant execute on function public.join_room_with_password(uuid, text) to authenticated;
grant execute on function public.list_public_rooms_v2() to authenticated;
