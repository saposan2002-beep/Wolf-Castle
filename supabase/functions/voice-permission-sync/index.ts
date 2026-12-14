import { createClient } from 'npm:@supabase/supabase-js@2'
import { RoomServiceClient } from 'npm:livekit-server-sdk@2.9.7'

const cors = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'content-type, x-voice-sync-secret',
}
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { ...cors, 'Content-Type': 'application/json' },
  })

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false
  let mismatch = 0
  for (let i = 0; i < a.length; i++) mismatch |= a.charCodeAt(i) ^ b.charCodeAt(i)
  return mismatch === 0
}

function permissionSnapshot(phase: string, players: Array<{ user_id: string; alive: boolean }>) {
  return JSON.stringify({
    phase,
    players: [...players]
      .sort((a, b) => a.user_id.localeCompare(b.user_id))
      .map((player) => [player.user_id, player.alive]),
  })
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: cors })
  if (req.method !== 'POST') return json({ error: 'method_not_allowed' }, 405)

  const supabaseUrl = Deno.env.get('SUPABASE_URL')
  const serviceRoleKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')
  const rawLivekitUrl = (Deno.env.get('LIVEKIT_URL') ?? '').trim().replace(/\/+$/, '')
  const livekitHost = rawLivekitUrl.replace(/^wss?:\/\//i, '').replace(/^https?:\/\//i, '')
  const livekitKey = (Deno.env.get('LIVEKIT_API_KEY') ?? '').trim()
  const livekitSecret = (Deno.env.get('LIVEKIT_API_SECRET') ?? '').trim()

  if (!supabaseUrl || !serviceRoleKey) {
    console.error('Missing Supabase service configuration')
    return json({ error: 'server_configuration_missing' }, 500)
  }

  const admin = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  })
  let sessionId = ''
  let lockToken: string | null = null

  const renewLock = async () => {
    if (!sessionId || !lockToken) throw new Error('Voice sync lock is not held')
    const { data, error } = await admin.rpc('renew_voice_permission_sync', {
      p_session_id: sessionId,
      p_lock_token: lockToken,
    })
    if (error) throw error
    if (data !== true) throw new Error('Voice sync lock was lost; retry required')
  }

  try {
    const suppliedSecret = req.headers.get('x-voice-sync-secret') ?? ''
    const { data: expectedSecret, error: secretError } =
      await admin.rpc('voice_permission_sync_secret')

    if (secretError || typeof expectedSecret !== 'string' ||
        !constantTimeEqual(suppliedSecret, expectedSecret)) {
      return json({ error: 'unauthorized' }, 401)
    }

    const payload = await req.json()
    sessionId = typeof payload?.session_id === 'string' ? payload.session_id : ''
    const requestedOutboxId = Number(payload?.outbox_id)
    if (!sessionId) return json({ error: 'session_id_required' }, 400)

    // Webhook deliveries and the scheduled retry can overlap. Claim this session
    // before reading its outbox or touching LiveKit so older snapshots cannot win.
    lockToken = crypto.randomUUID()
    const { data: claimed, error: claimError } = await admin.rpc(
      'claim_voice_permission_sync',
      { p_session_id: sessionId, p_lock_token: lockToken },
    )
    if (claimError) throw claimError
    if (claimed !== true) {
      lockToken = null
      return json({ ok: true, skipped: 'session_sync_in_progress' }, 202)
    }

    const { data: pending, error: pendingError } = await admin
      .from('voice_permission_outbox')
      .select('id, attempts')
      .eq('session_id', sessionId)
      .is('processed_at', null)
      .order('id', { ascending: true })
      .limit(100)

    if (pendingError) throw pendingError
    if (!pending?.length) return json({ ok: true, processed: 0, already_drained: true })

    if (!livekitHost || !livekitKey || !livekitSecret) {
      throw new Error('LiveKit server configuration is missing')
    }

    const roomService = new RoomServiceClient(`https://${livekitHost}`, livekitKey, livekitSecret)
    await renewLock()

    // No active room is safe to drain: join tokens are listener-only, and each
    // joining client requests a fresh server-side permission sync after joining.
    const rooms = await roomService.listRooms([sessionId])
    if (!rooms.some((room) => room.name === sessionId)) {
      await renewLock()
    const ids = pending.map((event) => event.id)
      const { error: ackError } = await admin
        .from('voice_permission_outbox')
        .update({ processed_at: new Date().toISOString(), last_error: null })
        .in('id', ids)
      if (ackError) throw ackError
      return json({
        ok: true,
        processed: ids.length,
        requested_outbox_id: Number.isFinite(requestedOutboxId) ? requestedOutboxId : null,
        skipped: 'livekit_room_not_active',
        participants: 0,
      })
    }

    let synchronized = false
    let finalPhase = ''
    let finalParticipantCount = 0

    // A concurrent phase/death update can race with LiveKit's HTTP API. Re-read
    // state after applying permissions and repeat until the applied snapshot is current.
    for (let attempt = 0; attempt < 4; attempt++) {
      await renewLock()
      const [{ data: session, error: sessionError }, { data: players, error: playersError }] =
        await Promise.all([
          admin.from('game_sessions').select('id, phase').eq('id', sessionId).maybeSingle(),
          admin.from('session_players').select('user_id, alive').eq('session_id', sessionId),
        ])

      if (sessionError) throw sessionError
      if (playersError) throw playersError
      if (!session || !players) throw new Error('Game session or player state is unavailable')

      const snapshot = permissionSnapshot(session.phase, players)
      const participants = await roomService.listParticipants(sessionId)
      const playerById = new Map(players.map((player) => [player.user_id, player]))

      for (const participant of participants) {
        await renewLock()
        const player = playerById.get(participant.identity)
        if (!player) {
          await roomService.removeParticipant(sessionId, participant.identity)
          continue
        }

        const canPublish =
          session.phase === 'finished' || (session.phase === 'day' && player.alive)

        await roomService.updateParticipant(
          sessionId,
          participant.identity,
          undefined,
          { canPublish, canSubscribe: true, canPublishData: false } as any,
        )
      }

      const [{ data: latestSession, error: latestSessionError }, { data: latestPlayers, error: latestPlayersError }] =
        await Promise.all([
          admin.from('game_sessions').select('id, phase').eq('id', sessionId).maybeSingle(),
          admin.from('session_players').select('user_id, alive').eq('session_id', sessionId),
        ])

      if (latestSessionError) throw latestSessionError
      if (latestPlayersError) throw latestPlayersError
      if (!latestSession || !latestPlayers) throw new Error('Game session disappeared during voice sync')

      if (snapshot === permissionSnapshot(latestSession.phase, latestPlayers)) {
        synchronized = true
        finalPhase = latestSession.phase
        finalParticipantCount = participants.length
        break
      }
    }

    if (!synchronized) {
      throw new Error('Game state changed repeatedly during LiveKit permission sync; retry required')
    }

    const ids = pending.map((event) => event.id)
    const { error: ackError } = await admin
      .from('voice_permission_outbox')
      .update({ processed_at: new Date().toISOString(), last_error: null })
      .in('id', ids)

    if (ackError) throw ackError

    return json({
      ok: true,
      processed: ids.length,
      requested_outbox_id: Number.isFinite(requestedOutboxId) ? requestedOutboxId : null,
      phase: finalPhase,
      participants: finalParticipantCount,
    })
  } catch (error) {
    const message = String((error as Error)?.message ?? error)
    console.error('voice-permission-sync failed:', message)

    if (sessionId && lockToken) {
      // Do not let an expired worker mutate retry metadata after another worker
      // has acquired the session lease.
      let stillOwnsLock = false
      try {
        await renewLock()
        stillOwnsLock = true
      } catch (lockError) {
        console.error('voice sync retry bookkeeping skipped after lease loss:', String(lockError))
      }

      if (stillOwnsLock) {
        const { data: pending } = await admin
          .from('voice_permission_outbox')
          .select('id, attempts')
          .eq('session_id', sessionId)
          .is('processed_at', null)
          .limit(100)

        for (const event of pending ?? []) {
          await admin
            .from('voice_permission_outbox')
            .update({
              attempts: (event.attempts ?? 0) + 1,
              last_error: message.slice(0, 1000),
            })
            .eq('id', event.id)
        }
      }
    }

    return json({ error: 'voice_sync_failed', message }, 500)
  } finally {
    if (sessionId && lockToken) {
      const { error: releaseError } = await admin.rpc(
        'release_voice_permission_sync',
        { p_session_id: sessionId, p_lock_token: lockToken },
      )
      if (releaseError) console.error('voice sync lock release failed:', releaseError.message)
    }
  }
})
