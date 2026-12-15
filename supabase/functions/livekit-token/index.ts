// Edge Function: issues LiveKit tokens and enforces who may speak, from DB state only.
// - { action:'token', session_id }  -> in-game voice (day: living players speak; finished: everyone)
// - { action:'token', room_id }     -> waiting-room voice (any room member may speak freely)
// - { action:'sync', session_id }   -> re-apply in-game permissions
import { createClient } from 'npm:@supabase/supabase-js@2'
import { AccessToken, RoomServiceClient } from 'npm:livekit-server-sdk@2.9.7'

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type' }
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { ...cors, 'Content-Type': 'application/json' } })
const clean = (s: string | undefined) => (s ?? '').trim().replace(/^[\"']+|[\"']+$/g, '').trim()
const wsUrl = (u: string) => {
  let x = clean(u).replace(/\/+$/, '')
  if (!x) return ''
  if (/^https:/i.test(x)) x = x.replace(/^https:/i, 'wss:')
  else if (/^http:/i.test(x)) x = x.replace(/^http:/i, 'ws:')
  else if (!/^wss?:/i.test(x)) x = 'wss://' + x
  return x
}
const httpUrl = (u: string) => u.replace(/^wss:/, 'https:').replace(/^ws:/, 'http:')

let verified = false
async function verifyLivekit(url: string, key: string, secret: string): Promise<string | null> {
  if (verified) return null
  if (!url) return 'LIVEKIT_URL is missing in Supabase secrets'
  if (!key) return 'LIVEKIT_API_KEY is missing in Supabase secrets'
  if (!secret) return 'LIVEKIT_API_SECRET is missing in Supabase secrets'
  try {
    await new RoomServiceClient(httpUrl(url), key, secret).listRooms()
    verified = true
    return null
  } catch (e) {
    const msg = String((e as Error)?.message ?? e)
    console.error('LiveKit verification failed:', msg)
    return 'LiveKit rejected the server settings (URL/key/secret do not match the same LiveKit project): ' + msg
  }
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: cors })
  try {
    const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_ANON_KEY')!, {
      global: { headers: { Authorization: req.headers.get('Authorization') ?? '' } },
    })
    const { data: { user } } = await sb.auth.getUser()
    if (!user) return json({ error: 'unauthorized' }, 401)
    const { action, session_id, room_id } = await req.json()

    const url = wsUrl(Deno.env.get('LIVEKIT_URL') ?? '')
    const key = clean(Deno.env.get('LIVEKIT_API_KEY'))
    const secret = clean(Deno.env.get('LIVEKIT_API_SECRET'))

    if (action === 'token' && typeof room_id === 'string') {
      const [{ data: mem, error: memberError }, { data: room, error: roomError }] = await Promise.all([
        sb.from('room_members').select('user_id').eq('room_id', room_id).eq('user_id', user.id).maybeSingle(),
        sb.from('rooms').select('status').eq('id', room_id).maybeSingle(),
      ])
      if (memberError || roomError) return json({ error: 'room lookup failed' }, 500)
      // Lobby voice is only valid before the host starts the match.
      if (!mem || !room || room.status !== 'waiting') return json({ error: 'forbidden' }, 403)
      const bad = await verifyLivekit(url, key, secret)
      if (bad) return json({ error: bad }, 500)
      const { data: prof } = await sb.from('profiles').select('display_name').eq('id', user.id).maybeSingle()
      const at = new AccessToken(key, secret, { identity: user.id, name: prof?.display_name ?? 'player', ttl: '1h' })
      at.addGrant({ roomJoin: true, room: 'lobby-' + room_id, canSubscribe: true, canPublish: true, canPublishData: false })
      return json({ token: await at.toJwt(), url })
    }

    if (typeof session_id !== 'string') return json({ error: 'bad request' }, 400)

    const { data: sess } = await sb.from('game_sessions').select('id,phase').eq('id', session_id).maybeSingle()
    const { data: players } = await sb.from('session_players').select('user_id,alive').eq('session_id', session_id)
    const me = players?.find((p) => p.user_id === user.id)
    if (!sess || !me || !players) return json({ error: 'forbidden' }, 403)

    const bad = await verifyLivekit(url, key, secret)
    if (bad) return json({ error: bad }, 500)

    if (action === 'token') {
      const { data: prof } = await sb.from('profiles').select('display_name').eq('id', user.id).maybeSingle()
      // In-game join tokens are listener-only. The authenticated sync action grants
      // publishing only after the participant has joined and the server re-checks DB state.
      // This prevents a stale token minted during daytime from publishing after a phase change.
      const at = new AccessToken(key, secret, { identity: user.id, name: prof?.display_name ?? 'player', ttl: '1m' })
      const canPublish = false
      at.addGrant({ roomJoin: true, room: session_id, canSubscribe: true, canPublish, canPublishData: false })
      return json({ token: await at.toJwt(), url, can_publish: canPublish })
    }

    if (action === 'sync') {
      const svc = new RoomServiceClient(httpUrl(url), key, secret)
      let synchronized = false
      let finalCanPublish = false
      let finalParticipantCount = 0

      // Client-triggered sync can race a phase/death update. Apply a DB snapshot,
      // re-read it, and retry if it changed; the outbox worker remains the durable
      // server-side revocation path for clients that never request another sync.
      for (let attempt = 0; attempt < 4; attempt++) {
        const [{ data: currentSession, error: currentSessionError },
          { data: currentPlayers, error: currentPlayersError }] = await Promise.all([
          sb.from('game_sessions').select('id,phase').eq('id', session_id).maybeSingle(),
          sb.from('session_players').select('user_id,alive').eq('session_id', session_id),
        ])
        if (currentSessionError) throw currentSessionError
        if (currentPlayersError) throw currentPlayersError
        const currentMe = currentPlayers?.find((p) => p.user_id === user.id)
        if (!currentSession || !currentMe || !currentPlayers) return json({ error: 'forbidden' }, 403)

        const snapshot = JSON.stringify({
          phase: currentSession.phase,
          players: [...currentPlayers]
            .sort((a, b) => a.user_id.localeCompare(b.user_id))
            .map((player) => [player.user_id, player.alive]),
        })

        let parts = await svc.listParticipants(session_id)
        for (let wait = 0; wait < 5 && !parts.some((p) => p.identity === user.id); wait++) {
          await new Promise((resolve) => setTimeout(resolve, 200))
          parts = await svc.listParticipants(session_id)
        }
        if (!parts.some((p) => p.identity === user.id)) {
          return json({ error: 'participant_not_ready' }, 409)
        }

        const playerById = new Map(currentPlayers.map((player) => [player.user_id, player]))
        await Promise.all(parts.map((participant) => {
          const player = playerById.get(participant.identity)
          if (!player) return svc.removeParticipant(session_id, participant.identity)
          const canPublish =
            currentSession.phase === 'finished' ||
            (currentSession.phase === 'day' && player.alive)
          return svc.updateParticipant(
            session_id,
            participant.identity,
            undefined,
            { canPublish, canSubscribe: true, canPublishData: false } as any
          )
        }))

        const [{ data: latestSession, error: latestSessionError },
          { data: latestPlayers, error: latestPlayersError }] = await Promise.all([
          sb.from('game_sessions').select('id,phase').eq('id', session_id).maybeSingle(),
          sb.from('session_players').select('user_id,alive').eq('session_id', session_id),
        ])
        if (latestSessionError) throw latestSessionError
        if (latestPlayersError) throw latestPlayersError
        if (!latestSession || !latestPlayers) throw new Error('Game session changed during voice sync')

        const latestSnapshot = JSON.stringify({
          phase: latestSession.phase,
          players: [...latestPlayers]
            .sort((a, b) => a.user_id.localeCompare(b.user_id))
            .map((player) => [player.user_id, player.alive]),
        })
        if (snapshot === latestSnapshot) {
          synchronized = true
          finalCanPublish =
            latestSession.phase === 'finished' ||
            (latestSession.phase === 'day' && (latestPlayers.find((p) => p.user_id === user.id)?.alive ?? false))
          finalParticipantCount = parts.length
          break
        }
      }

      if (!synchronized) {
        return json({ error: 'game_state_changed_during_voice_sync' }, 409)
      }
      return json({ ok: true, updated: finalParticipantCount, can_publish: finalCanPublish })
    }
    return json({ error: 'unknown action' }, 400)
  } catch (e) {
    console.error('livekit-token error:', String(e))
    return json({ error: String(e) }, 500)
  }
})
