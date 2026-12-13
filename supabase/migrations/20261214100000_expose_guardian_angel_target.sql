-- Expose only the assigned protection target to the authenticated player's own role view.
-- The target is already stored privately in role_payload and used by submit_night_action.
create or replace function public.my_role(p_sid uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $function$
declare
  r text;
  mates jsonb := '[]'::jsonb;
  guardian_target uuid;
begin
  select role_key,
         case when role_key='guardian_angel'
              then nullif(role_payload->>'target','')::uuid
              else null end
    into r, guardian_target
  from public.private_player_roles
  where session_id=p_sid and user_id=auth.uid();

  if r is null then
    return null;
  end if;

  if r='werewolf' then
    select coalesce(jsonb_agg(user_id),'[]'::jsonb)
      into mates
    from public.private_player_roles
    where session_id=p_sid and role_key='werewolf' and user_id<>auth.uid();
  end if;

  if r='guardian_angel' then
    return jsonb_build_object('role',r,'mates',mates,'target',guardian_target);
  end if;

  return jsonb_build_object('role',r,'mates',mates);
end;
$function$;
