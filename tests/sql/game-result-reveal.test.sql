BEGIN;

INSERT INTO public.game_sessions(
  id, room_id, phase, round_no, phase_ends_at, winner, winner_users
) VALUES (
  'eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01',
  'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
  'finished', 2, now(), 'wolves',
  ARRAY['11111111-1111-4111-8111-111111111111'::uuid]
);

INSERT INTO public.profiles(id, display_name) VALUES
('11111111-1111-4111-8111-111111111111', 'Seer Test'),
('22222222-2222-4222-8222-222222222222', 'Target Test');

INSERT INTO public.session_players(session_id, user_id, seat_no, alive) VALUES
('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01', '11111111-1111-4111-8111-111111111111', 1, true),
('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01', '22222222-2222-4222-8222-222222222222', 2, false);

INSERT INTO public.private_player_roles(session_id, user_id, role_key) VALUES
('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01', '11111111-1111-4111-8111-111111111111', 'seer'),
('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01', '22222222-2222-4222-8222-222222222222', 'werewolf');

INSERT INTO public.night_actions(session_id, round_no, actor_id, target_id, action) VALUES
('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01', 2,
 '11111111-1111-4111-8111-111111111111',
 '22222222-2222-4222-8222-222222222222', 'inspect');

SELECT set_config('request.jwt.claim.sub', '11111111-1111-4111-8111-111111111111', true);

DO $$
DECLARE
  result jsonb;
  inspected text;
BEGIN
  result := public.game_results('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01');
  IF result->>'winner' <> 'wolves' THEN
    RAISE EXCEPTION 'game_results did not return the match winner';
  END IF;
  IF jsonb_array_length(result->'players') <> 2 THEN
    RAISE EXCEPTION 'game_results did not return every player';
  END IF;
  IF result->'players'->0->>'role_key' <> 'seer'
     OR result->'players'->1->>'role_key' <> 'werewolf' THEN
    RAISE EXCEPTION 'game_results did not return the actual roles';
  END IF;
  IF result ? 'faction' THEN
    RAISE EXCEPTION 'game_results unexpectedly exposed a faction field';
  END IF;

  inspected := public.seer_inspected_role(
    'eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01',
    '22222222-2222-4222-8222-222222222222'
  );
  IF inspected <> 'werewolf' THEN
    RAISE EXCEPTION 'seer_inspected_role did not return the actual role';
  END IF;
END;
$$;

SELECT set_config('request.jwt.claim.sub', '33333333-3333-4333-8333-333333333333', true);

DO $$
BEGIN
  BEGIN
    PERFORM public.game_results('eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01');
    RAISE EXCEPTION 'non-member was able to read game results';
  EXCEPTION WHEN OTHERS THEN
    IF SQLERRM = 'non-member was able to read game results' THEN
      RAISE;
    END IF;
  END;
END;
$$;

ROLLBACK;
