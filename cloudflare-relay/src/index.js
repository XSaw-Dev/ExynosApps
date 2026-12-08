/**
 * ExynosGram Cloudflare Workers + Durable Objects (WebSocket Hibernation + SQLite)
 * - Relay Store-and-Forward: pesan & gambar hanya transit di SQLite Durable Object,
 *   lalu langsung DIHAPUS setelah diunduh oleh penerima (ACK).
 * - WebSocket Hibernation API: hemat kuota durasi & mendukung rasio pesan masuk 20:1 gratis.
 * - Optional endpoint /api/livekit-token jika LIVEKIT_API_KEY & LIVEKIT_API_SECRET disimpan sebagai Wrangler Secrets.
 */

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization",
};

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...CORS_HEADERS,
    },
  });
}

function base64UrlFromBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function base64UrlFromString(text) {
  return base64UrlFromBytes(new TextEncoder().encode(text));
}

async function createLiveKitJwt({ apiKey, apiSecret, roomName, identity, name, ttlSeconds = 3600 }) {
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlFromString(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = base64UrlFromString(
    JSON.stringify({
      iss: apiKey,
      sub: identity,
      name: (name || identity).slice(0, 60),
      nbf: now - 10,
      exp: now + ttlSeconds,
      video: {
        roomJoin: true,
        room: roomName,
        canPublish: true,
        canSubscribe: true,
        canPublishData: true,
      },
    })
  );
  const signingInput = `${header}.${payload}`;
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(apiSecret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "HMAC",
    key,
    new TextEncoder().encode(signingInput)
  );
  const encodedSig = base64UrlFromBytes(new Uint8Array(signature));
  return `${signingInput}.${encodedSig}`;
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const path = url.pathname;

    if (path === "/" || path === "/health") {
      return jsonResponse({
        ok: true,
        service: "exynosgram-cloudflare-relay",
        mode: "durable-object-websocket-hibernation-sqlite",
        livekitServerConfigured: Boolean(env.LIVEKIT_URL && env.LIVEKIT_API_KEY && env.LIVEKIT_API_SECRET),
        timestamp: Date.now(),
      });
    }

    // Optional server-side LiveKit token generator
    if (path === "/api/livekit-token" && request.method === "POST") {
      if (!env.LIVEKIT_API_KEY || !env.LIVEKIT_API_SECRET) {
        return jsonResponse(
          { error: "LIVEKIT_API_KEY / LIVEKIT_API_SECRET belum diset di Wrangler Secrets." },
          400
        );
      }
      try {
        const body = await request.json();
        const roomName = String(body.roomName || "").trim();
        const identity = String(body.identity || "").trim();
        const name = String(body.name || identity).trim();
        if (!roomName || !identity) {
          return jsonResponse({ error: "roomName dan identity wajib diisi." }, 400);
        }
        const token = await createLiveKitJwt({
          apiKey: env.LIVEKIT_API_KEY,
          apiSecret: env.LIVEKIT_API_SECRET,
          roomName,
          identity,
          name,
        });
        return jsonResponse({
          token,
          url: env.LIVEKIT_URL || null,
        });
      } catch (err) {
        return jsonResponse({ error: err?.message || "Bad request" }, 400);
      }
    }

    // WebSocket room route: /ws/room/<conversationId>?uid=...&name=...
    if (path.startsWith("/ws/room/")) {
      const upgradeHeader = request.headers.get("Upgrade");
      if (!upgradeHeader || upgradeHeader.toLowerCase() !== "websocket") {
        return jsonResponse({ error: "Expected Upgrade: websocket" }, 426);
      }
      const roomId = decodeURIComponent(path.slice("/ws/room/".length)).trim();
      if (!roomId || roomId.length > 128) {
        return jsonResponse({ error: "Invalid roomId" }, 400);
      }
      const id = env.CHAT_ROOM.idFromName(roomId);
      const stub = env.CHAT_ROOM.get(id);
      return stub.fetch(request);
    }

    return jsonResponse({ error: "Not Found" }, 404);
  },
};

export class ChatRoomDurableObject {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;

    this.ctx.blockConcurrencyWhile(async () => {
      this.ctx.storage.sql.exec(`
        CREATE TABLE IF NOT EXISTS pending_packets (
          id TEXT PRIMARY KEY,
          kind TEXT NOT NULL,
          sender_uid TEXT NOT NULL,
          target_count INTEGER NOT NULL DEFAULT 2,
          ack_json TEXT NOT NULL DEFAULT '[]',
          payload_json TEXT NOT NULL,
          created_at INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS active_call (
          id TEXT PRIMARY KEY,
          session_json TEXT NOT NULL,
          updated_at INTEGER NOT NULL
        );
      `);
    });
  }

  async fetch(request) {
    const url = new URL(request.url);
    const uid = (url.searchParams.get("uid") || "").trim();
    const displayName = (url.searchParams.get("name") || "User").trim().slice(0, 60);
    const roomId = decodeURIComponent(url.pathname.slice("/ws/room/".length)).trim();

    if (!uid) {
      return new Response("Missing uid query parameter", { status: 400 });
    }

    const webSocketPair = new WebSocketPair();
    const [client, server] = Object.values(webSocketPair);

    // Hibernation-safe socket acceptance with uid tag
    this.ctx.acceptWebSocket(server, [`uid:${uid}`]);
    server.serializeAttachment({ uid, displayName, roomId });

    // Deliver queued offline packets + current active call snapshot right after connecting
    this.replayPendingForSocket(server, uid);
    this.sendCurrentCallToSocket(server);

    return new Response(null, {
      status: 101,
      webSocket: client,
    });
  }

  async webSocketMessage(ws, rawMessage) {
    const meta = ws.deserializeAttachment() || {};
    const senderUid = meta.uid || "";
    if (!senderUid) return;

    let frame;
    try {
      frame = JSON.parse(typeof rawMessage === "string" ? rawMessage : new TextDecoder().decode(rawMessage));
    } catch {
      return;
    }

    const action = String(frame.action || "").toUpperCase();

    if (action === "PING") {
      this.safeSend(ws, { event: "PONG", ts: Date.now() });
      return;
    }

    if (action === "SEND_MESSAGE" || action === "PURGE" || action === "REACTION") {
      const packetId = String(frame.packetId || crypto.randomUUID());
      const targetCount = Math.max(2, Number(frame.memberCount || 2));
      const initialAck = [senderUid];
      const outbound = {
        event: action === "SEND_MESSAGE" ? "MESSAGE" : action,
        packetId,
        roomId: meta.roomId || frame.roomId || "",
        senderUid,
        payload: frame.payload || {},
        createdAt: Date.now(),
      };

      const encoded = JSON.stringify(outbound);
      this.ctx.storage.sql.exec(
        `INSERT OR REPLACE INTO pending_packets (id, kind, sender_uid, target_count, ack_json, payload_json, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?)`,
        packetId,
        action,
        senderUid,
        targetCount,
        JSON.stringify(initialAck),
        encoded,
        outbound.createdAt
      );

      // Broadcast zero-cost to currently connected peers (excluding sender)
      this.broadcastRaw(encoded, senderUid);
      // Notify sender that server relay queued/forwarded the packet
      this.safeSend(ws, { event: "SENT_OK", packetId, roomId: outbound.roomId });
      return;
    }

    if (action === "ACK_PACKET") {
      const packetId = String(frame.packetId || "");
      if (!packetId) return;

      const rows = [...this.ctx.storage.sql.exec(
        `SELECT target_count, ack_json, sender_uid FROM pending_packets WHERE id = ?`,
        packetId
      )];
      if (rows.length === 0) return;

      const row = rows[0];
      let ackList = [];
      try {
        ackList = JSON.parse(String(row.ack_json || "[]"));
      } catch {
        ackList = [];
      }
      if (!ackList.includes(senderUid)) {
        ackList.push(senderUid);
      }

      const targetCount = Number(row.target_count || 2);
      if (ackList.length >= targetCount) {
        // Store-and-Forward complete: delete from Durable Object SQLite!
        this.ctx.storage.sql.exec(`DELETE FROM pending_packets WHERE id = ?`, packetId);
        // Notify sender's open socket that message has been cleared from server
        this.sendToUid(String(row.sender_uid), {
          event: "RELAY_CLEARED",
          packetId,
          roomId: meta.roomId || "",
        });
      } else {
        this.ctx.storage.sql.exec(
          `UPDATE pending_packets SET ack_json = ? WHERE id = ?`,
          JSON.stringify(ackList),
          packetId
        );
      }
      return;
    }

    if (action === "CALL_START_OR_JOIN") {
      const callData = frame.call || {};
      const existing = this.getActiveCall();
      const now = Date.now();
      const uids = new Set(existing?.participantUids || []);
      uids.add(senderUid);
      const names = { ...(existing?.participantNames || {}), [senderUid]: meta.displayName || senderUid };
      const declined = (existing?.declinedUids || []).filter((id) => id !== senderUid);
      const callType = callData.callType === "VIDEO" || existing?.callType === "VIDEO" ? "VIDEO" : "VOICE";

      const nextSession = {
        conversationId: String(callData.conversationId || meta.roomId || ""),
        conversationTitle: String(callData.conversationTitle || existing?.conversationTitle || "Panggilan"),
        conversationType: String(callData.conversationType || existing?.conversationType || "DIRECT"),
        roomName: String(callData.roomName || existing?.roomName || `exynos_${meta.roomId}`),
        initiatorId: existing?.initiatorId || senderUid,
        initiatorName: existing?.initiatorName || meta.displayName || "Pengguna",
        callType,
        status: "ACTIVE",
        participantUids: Array.from(uids),
        participantNames: names,
        declinedUids: declined,
        startedAtMillis: existing?.startedAtMillis || now,
        updatedAtMillis: now,
      };
      this.saveActiveCall(nextSession);
      this.broadcastCallUpdate(nextSession);
      return;
    }

    if (action === "CALL_DECLINE") {
      const existing = this.getActiveCall();
      if (!existing) return;
      if (existing.conversationType === "DIRECT" && (existing.participantUids || []).length <= 1) {
        this.clearActiveCall();
        this.broadcastCallUpdate(null);
      } else {
        const declined = new Set(existing.declinedUids || []);
        declined.add(senderUid);
        const nextSession = { ...existing, declinedUids: Array.from(declined), updatedAtMillis: Date.now() };
        this.saveActiveCall(nextSession);
        this.broadcastCallUpdate(nextSession);
      }
      return;
    }

    if (action === "CALL_LEAVE") {
      const existing = this.getActiveCall();
      if (!existing) return;
      const remaining = (existing.participantUids || []).filter((id) => id !== senderUid);
      if (existing.conversationType === "DIRECT" || remaining.length === 0) {
        this.clearActiveCall();
        this.broadcastCallUpdate(null);
      } else {
        const names = { ...(existing.participantNames || {}) };
        delete names[senderUid];
        const nextSession = {
          ...existing,
          participantUids: remaining,
          participantNames: names,
          updatedAtMillis: Date.now(),
        };
        this.saveActiveCall(nextSession);
        this.broadcastCallUpdate(nextSession);
      }
    }
  }

  async webSocketClose(ws, code, reason) {
    try {
      ws.close(code, reason);
    } catch {
      // Ignore already closed sockets
    }
  }

  async webSocketError(ws) {
    try {
      ws.close(1011, "WebSocket error");
    } catch {
      // Ignore
    }
  }

  replayPendingForSocket(ws, uid) {
    const rows = [...this.ctx.storage.sql.exec(
      `SELECT id, ack_json, payload_json FROM pending_packets ORDER BY created_at ASC LIMIT 150`
    )];
    for (const row of rows) {
      let ackList = [];
      try {
        ackList = JSON.parse(String(row.ack_json || "[]"));
      } catch {
        ackList = [];
      }
      if (!ackList.includes(uid)) {
        try {
          ws.send(String(row.payload_json));
        } catch {
          break;
        }
      }
    }
  }

  getActiveCall() {
    const rows = [...this.ctx.storage.sql.exec(`SELECT session_json FROM active_call WHERE id = 'current'`)];
    if (rows.length === 0) return null;
    try {
      return JSON.parse(String(rows[0].session_json));
    } catch {
      return null;
    }
  }

  saveActiveCall(session) {
    this.ctx.storage.sql.exec(
      `INSERT OR REPLACE INTO active_call (id, session_json, updated_at) VALUES ('current', ?, ?)`,
      JSON.stringify(session),
      Date.now()
    );
  }

  clearActiveCall() {
    this.ctx.storage.sql.exec(`DELETE FROM active_call WHERE id = 'current'`);
  }

  sendCurrentCallToSocket(ws) {
    const session = this.getActiveCall();
    if (session) {
      this.safeSend(ws, { event: "CALL_STATE", session });
    }
  }

  broadcastCallUpdate(session) {
    this.broadcastRaw(JSON.stringify({ event: "CALL_STATE", session }), null);
  }

  broadcastRaw(rawJson, excludeUid) {
    for (const ws of this.ctx.getWebSockets()) {
      const meta = ws.deserializeAttachment() || {};
      if (excludeUid && meta.uid === excludeUid) continue;
      try {
        ws.send(rawJson);
      } catch {
        // Socket may be closing
      }
    }
  }

  sendToUid(targetUid, obj) {
    const sockets = this.ctx.getWebSockets(`uid:${targetUid}`);
    const raw = JSON.stringify(obj);
    for (const ws of sockets) {
      try {
        ws.send(raw);
      } catch {
        // Ignore
      }
    }
  }

  safeSend(ws, obj) {
    try {
      ws.send(JSON.stringify(obj));
    } catch {
      // Ignore
    }
  }
}
