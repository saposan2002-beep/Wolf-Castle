-- Expose only the authenticated player's unresolved post-death actions.
create or replace function public.get_my_pending_actions(p_sid uuid)
returns table(action_id bigint, kind text, candidates uuid[], round_no integer)
language plpgsql
stable
security definer
set search_path = public
as $function$
begin
  if auth.uid() is null or not public.is_session_member(p_sid) then
    raise exception 'غير مسموح';
  end if;

  return query
  select pa.id, pa.kind, pa.candidates, pa.round_no
  from public.pending_actions pa
  where pa.session_id = p_sid
    and pa.user_id = auth.uid()
    and pa.kind in ('shot', 'revenge')
    and not pa.resolved
  order by pa.created_at, pa.id;
end;
$function$;

revoke all on function public.get_my_pending_actions(uuid) from public, anon;
grant execute on function public.get_my_pending_actions(uuid) to authenticated;
