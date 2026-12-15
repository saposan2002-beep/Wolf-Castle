CREATE SCHEMA IF NOT EXISTS private;

REVOKE ALL ON SCHEMA private FROM PUBLIC, anon;
GRANT USAGE ON SCHEMA private TO authenticated;

CREATE OR REPLACE FUNCTION private.game_results_impl(p_sid uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public'
AS $function$
DECLARE
  s public.game_sessions%rowtype;
  roster jsonb;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'غير مسموح';
  END IF;

  SELECT * INTO s
  FROM public.game_sessions
  WHERE id = p_sid;

  IF NOT FOUND
     OR NOT EXISTS (
       SELECT 1 FROM public.session_players
       WHERE session_id = p_sid AND user_id = auth.uid()
     ) THEN
    RAISE EXCEPTION 'المباراة غير موجودة أو لست عضواً فيها';
  END IF;

  IF s.phase <> 'finished' THEN
    RAISE EXCEPTION 'تظهر نتائج الأدوار بعد انتهاء المباراة فقط';
  END IF;

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'user_id', sp.user_id,
        'display_name', coalesce(p.display_name, 'لاعب'),
        'seat_no', sp.seat_no,
        'alive', sp.alive,
        'role_key', coalesce(r.role_key, 'unknown')
      )
      ORDER BY sp.seat_no
    ),
    '[]'::jsonb
  )
  INTO roster
  FROM public.session_players sp
  LEFT JOIN public.profiles p ON p.id = sp.user_id
  LEFT JOIN public.private_player_roles r
    ON r.session_id = sp.session_id AND r.user_id = sp.user_id
  WHERE sp.session_id = p_sid;

  RETURN jsonb_build_object(
    'winner', s.winner,
    'winner_users', to_jsonb(coalesce(s.winner_users, '{}'::uuid[])),
    'players', roster
  );
END;
$function$;

CREATE OR REPLACE FUNCTION private.seer_inspected_role_impl(p_sid uuid, p_target uuid)
RETURNS text
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public'
AS $function$
DECLARE
  current_round integer;
  inspected_role text;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'غير مسموح';
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM public.private_player_roles
    WHERE session_id = p_sid
      AND user_id = auth.uid()
      AND role_key = 'seer'
  ) THEN
    RAISE EXCEPTION 'هذه النتيجة متاحة للعراف فقط';
  END IF;

  SELECT round_no INTO current_round
  FROM public.game_sessions
  WHERE id = p_sid;

  IF current_round IS NULL
     OR NOT EXISTS (
       SELECT 1
       FROM public.night_actions
       WHERE session_id = p_sid
         AND round_no = current_round
         AND actor_id = auth.uid()
         AND action = 'inspect'
         AND target_id = p_target
     ) THEN
    RAISE EXCEPTION 'لم تكشف عن هذا اللاعب في هذه الليلة';
  END IF;

  SELECT role_key INTO inspected_role
  FROM public.private_player_roles
  WHERE session_id = p_sid AND user_id = p_target;

  IF inspected_role IS NULL THEN
    RAISE EXCEPTION 'تعذر العثور على دور اللاعب';
  END IF;

  RETURN inspected_role;
END;
$function$;

REVOKE ALL ON FUNCTION private.game_results_impl(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION private.seer_inspected_role_impl(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.game_results_impl(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION private.seer_inspected_role_impl(uuid, uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.game_results(p_sid uuid)
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public'
AS $function$
  SELECT private.game_results_impl(p_sid);
$function$;

CREATE OR REPLACE FUNCTION public.seer_inspected_role(p_sid uuid, p_target uuid)
RETURNS text
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public'
AS $function$
  SELECT private.seer_inspected_role_impl(p_sid, p_target);
$function$;

REVOKE ALL ON FUNCTION public.game_results(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.seer_inspected_role(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.game_results(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.seer_inspected_role(uuid, uuid) TO authenticated;