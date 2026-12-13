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
      const { data: mem } = await sb.from('room_members').select('user_id').eq('room_id', room_id).eq('user_id', user.id).maybeSingle()
      if (!mem) return json({ error: 'forbidden' }, 403)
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

    const canSpeak = (alive: boolean) => sess.phase === 'finished' || (sess.phase === 'day' && alive)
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
      let parts = await svc.listParticipants(session_id)
      // Wait briefly for LiveKit to register the participant after room.connect().
      for (let attempt = 0; attempt < 5 && !parts.some((p) => p.identity === user.id); attempt++) {
        await new Promise((resolve) => setTimeout(resolve, 200))
        parts = await svc.listParticipants(session_id)
      }
      if (!parts.some((p) => p.identity === user.id)) {
        return json({ error: 'participant_not_ready' }, 409)
      }
      await Promise.all(parts.map((p) => {
        const player = players.find((x) => x.user_id === p.identity)
        if (!player) return svc.removeParticipant(session_id, p.identity)
        return svc.updateParticipant(
          session_id,
          p.identity,
          undefined,
          { canPublish: canSpeak(player.alive), canSubscribe: true, canPublishData: false } as any
        )
      }))
      return json({ ok: true, updated: parts.length, can_publish: canSpeak(me.alive) })
    }
    return json({ error: 'unknown action' }, 400)
  } catch (e) {
    console.error('livekit-token error:', String(e))
    return json({ error: String(e) }, 500)
  }
})
