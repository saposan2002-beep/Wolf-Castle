-- Allow the designated living leader to resolve the vote-tiebreak action.
-- This migration is tested on an isolated PostgreSQL fixture; production rollout
-- remains a separate, explicitly approved operation.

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
    and pa.kind in ('shot', 'revenge', 'tiebreak')
    and not pa.resolved
    and (
      pa.kind in ('shot', 'revenge')
      or (
        pa.kind = 'tiebreak'
        and public._alive(p_sid, auth.uid())
        and public._rk(p_sid, auth.uid()) = 'leader'
      )
    )
  order by pa.created_at, pa.id;
end;
$function$;

revoke all on function public.get_my_pending_actions(uuid) from public, anon;
grant execute on function public.get_my_pending_actions(uuid) to authenticated;

create or replace function public.resolve_leader_tiebreak(
  p_sid uuid,
  p_action_id bigint,
  p_target uuid
)
returns void
language plpgsql
security definer
set search_path = public
as $function$
declare
  s public.game_sessions%rowtype;
  pa public.pending_actions%rowtype;
begin
  if auth.uid() is null or not public.is_session_member(p_sid) then
    raise exception 'غير مسموح';
  end if;

  select * into s
  from public.game_sessions
  where id = p_sid
  for update;

  if not found or s.phase <> 'vote' or s.phase = 'finished'
     or now() >= s.phase_ends_at then
    raise exception 'انتهى وقت حسم التعادل';
  end if;

  select * into pa
  from public.pending_actions
  where id = p_action_id
    and session_id = p_sid
    and kind = 'tiebreak'
  for update;

  if not found or pa.resolved then
    raise exception 'إجراء حسم التعادل غير متاح أو تم حله مسبقاً';
  end if;

  if pa.user_id <> auth.uid() then
    raise exception 'هذا الإجراء ليس خاصاً بك';
  end if;

  if not public._alive(p_sid, auth.uid())
     or public._rk(p_sid, auth.uid()) is distinct from 'leader' then
    raise exception 'هذه القدرة للقائد الحي فقط';
  end if;

  if p_target is null
     or p_target = auth.uid()
     or not public._alive(p_sid, p_target)
     or (pa.candidates is not null and not (p_target = any(pa.candidates))) then
    raise exception 'الهدف ليس ضمن خيارات التعادل المسموحة';
  end if;

  update public.pending_actions
  set chosen = p_target, resolved = true
  where id = p_action_id and not resolved;

  update public.private_player_roles
  set role_payload = jsonb_set(
    coalesce(role_payload, '{}'::jsonb),
    '{leader_used}',
    'true'::jsonb,
    true
  )
  where session_id = p_sid and user_id = auth.uid();

  insert into public.game_events(session_id, round_no, kind, message)
  values (p_sid, pa.round_no, 'leader_tiebreak', 'حسم القائد تعادل التصويت.');

  -- _advance reads the resolved chosen target and applies the elimination.
  perform public._advance(p_sid, true);
end;
$function$;

revoke all on function public.resolve_leader_tiebreak(uuid, bigint, uuid) from public, anon;
grant execute on function public.resolve_leader_tiebreak(uuid, bigint, uuid) to authenticated;
