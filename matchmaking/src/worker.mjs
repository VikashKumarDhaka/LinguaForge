const MINUTE = 60_000;
const DAY = 24 * 60 * MINUTE;
const SEARCH_LEASE = 30_000;
const SEARCH_LIMIT = 3 * MINUTE;
const OFFER_LIMIT = 75_000;
const CALL_LIMIT = 20 * MINUTE;
const MATCH_HISTORY = 2 * DAY;
const REPORT_HISTORY = 30 * DAY;
const BLOCK_DURATION = 30 * DAY;
const UUID = /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/;
const APP_ID = /^vpaas-magic-cookie-[a-f0-9]{32}$/;
const CREDENTIAL = /^[a-f0-9]{64}$/;
const REASONS = new Set(["harassment", "sexual_content", "suspected_minor", "unsafe_behavior", "other"]);
const OPERATIONS = new Set(["join", "status", "accept", "leave", "call", "block", "report"]);
const encoder = new TextEncoder();
const isUuid = value => typeof value === "string" && UUID.test(value);
let currentSigningSecret;
let signingKey;

function json(data, status = 200) {
    return new Response(JSON.stringify(data), {
        status,
        headers: {
            "Content-Type": "application/json; charset=utf-8",
            "Cache-Control": "no-store",
            "Referrer-Policy": "no-referrer",
            "X-Content-Type-Options": "nosniff",
        },
    });
}

function error(status, code) {
    return json({ error: code }, status);
}

function b64url(bytes) {
    return btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function digest(value) {
    return crypto.subtle.digest("SHA-256", encoder.encode(value));
}

function getSigningKey(pem) {
    if (currentSigningSecret !== pem) {
        currentSigningSecret = pem;
        signingKey = Promise.resolve().then(() => {
            const base64 = /^-----BEGIN PRIVATE KEY-----\s+([A-Za-z0-9+/=\s]+?)\s+-----END PRIVATE KEY-----$/
                .exec(pem.trim())?.[1];
            if (!base64) throw new Error("Expected PKCS#8");
            const der = Uint8Array.from(atob(base64.replace(/\s/g, "")), c => c.charCodeAt(0));
            return crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
        });
    }
    return signingKey;
}

async function ready(env) {
    if (env.MATCHING_ENABLED !== "true" || !APP_ID.test(env.JITSI_APP_ID ?? "")
            || !env.JITSI_KEY_ID?.startsWith(env.JITSI_APP_ID + "/")
            || !/^[a-zA-Z0-9_-]{1,80}$/.test(env.JITSI_KEY_ID.split("/")[1] ?? "")
            || env.JITSI_KEY_ID.split("/").length !== 2 || !env.JITSI_PRIVATE_KEY
            || (env.NETWORK_KEY?.length ?? 0) < 32 || (env.MODERATOR_KEY?.length ?? 0) < 32
            || env.NETWORK_KEY === env.MODERATOR_KEY) return false;
    try {
        const key = await getSigningKey(env.JITSI_PRIVATE_KEY);
        return key.algorithm.modulusLength >= 2048;
    } catch {
        return false;
    }
}

async function boundedJson(request) {
    if (request.headers.get("content-type")?.split(";")[0].trim() !== "application/json"
            || Number(request.headers.get("content-length")) > 2048 || !request.body) return null;
    const reader = request.body.getReader();
    const result = new Uint8Array(2048);
    let length = 0;
    try {
        while (true) {
            const part = await reader.read();
            if (part.done) break;
            if (length + part.value.length > result.length) {
                await reader.cancel();
                return null;
            }
            result.set(part.value, length);
            length += part.value.length;
        }
        const parsed = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(result.subarray(0, length)));
        return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : null;
    } catch {
        return null;
    } finally {
        reader.releaseLock();
    }
}

function validFields(operation, body) {
    switch (operation) {
        case "join":
            return Object.keys(body).length === 2 && isUuid(body.attempt) && body.rules === 1;
        case "status":
        case "leave":
            return Object.keys(body).length === 1 && isUuid(body.attempt);
        case "accept":
        case "block":
        case "call":
            return Object.keys(body).length === 1 && isUuid(body.match);
        case "report":
            return Object.keys(body).length === 2 && isUuid(body.match) && REASONS.has(body.reason);
        default:
            return false;
    }
}

async function networkId(request, secret) {
    const network = request.headers.get("CF-Connecting-IP") || "unknown";
    const key = await crypto.subtle.importKey("raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" },
        false, ["sign"]);
    return b64url(await crypto.subtle.sign("HMAC", key, encoder.encode(network)));
}

function forward(env, operation, body) {
    const matcher = env.MATCHER.get(env.MATCHER.idFromName("global-v1"));
    return matcher.fetch(new Request("https://matcher.internal/" + operation, {
        method: "POST",
        body: JSON.stringify(body),
    }));
}

export default {
    async fetch(request, env) {
        try {
            const path = new URL(request.url).pathname;
            if (path === "/health" && request.method === "GET") return json({ enabled: await ready(env) });
            if (request.method !== "POST" || !path.startsWith("/v1/")) return error(404, "not_found");
            const operation = path.slice(4);
            const authorization = request.headers.get("authorization") ?? "";
            if (operation === "admin/reports" || operation === "admin/triage") {
                if (!authorization.startsWith("Bearer ") || authorization.length > 512
                        || (env.MODERATOR_KEY?.length ?? 0) < 32
                        || !crypto.subtle.timingSafeEqual(await digest(authorization.slice(7)),
                            await digest(env.MODERATOR_KEY))) return error(401, "unauthorized");
                const body = await boundedJson(request);
                const valid = body && (operation === "admin/reports" ? Object.keys(body).length === 0
                    : Object.keys(body).length === 2 && isUuid(body.report)
                    && ["dismiss", "suspend"].includes(body.action));
                if (!valid) return error(400, "invalid_request");
                return await forward(env, operation, body);
            }
            if (!OPERATIONS.has(operation)) return error(404, "not_found");
            const token = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
            if (!CREDENTIAL.test(token)) return error(401, "unauthorized");
            if (!await ready(env)) return error(503, "unavailable");
            const body = await boundedJson(request);
            if (!body || !validFields(operation, body)) return error(400, "invalid_request");
            const [hash, network] = await Promise.all([digest(token), networkId(request, env.NETWORK_KEY)]);
            return await forward(env, operation, { id: b64url(hash), network, ...body });
        } catch {
            return error(503, "unavailable");
        }
    },
};

async function roomLink(env, match, learner, now) {
    const room = "linguaforge-" + match.id;
    const moderator = match.a === learner;
    const epoch = Math.floor(now / 1000);
    const header = { alg: "RS256", typ: "JWT", kid: env.JITSI_KEY_ID };
    const payload = {
        aud: "jitsi", iss: "chat", sub: env.JITSI_APP_ID, room, nbf: epoch - 10,
        exp: Math.min(epoch + 5 * 60, Math.floor(match.expires / 1000)),
        context: {
            user: { id: match.id + (moderator ? "-a" : "-b"), name: moderator ? "Learner A" : "Learner B",
                moderator: moderator ? "true" : "false" },
            features: { recording: "false", "live-streaming": "false", transcription: "false",
                "outbound-call": "false", "sip-outbound-call": "false", "file-upload": "false" },
        },
    };
    const encoded = [header, payload].map(part => b64url(encoder.encode(JSON.stringify(part)))).join(".");
    const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", await getSigningKey(env.JITSI_PRIVATE_KEY),
        encoder.encode(encoded));
    return "https://8x8.vc/" + env.JITSI_APP_ID + "/" + room + "?jwt=" + encoded + "." + b64url(signature);
}

export class Matcher {
    constructor(state, env) {
        this.state = state;
        this.sql = state.storage.sql;
        this.env = env;
        this.sql.exec(`
            CREATE TABLE IF NOT EXISTS queue (
                learner TEXT PRIMARY KEY, attempt TEXT NOT NULL, joined INTEGER NOT NULL, expires INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS matches (
                id TEXT PRIMARY KEY, a TEXT NOT NULL, b TEXT NOT NULL,
                a_ready INTEGER NOT NULL DEFAULT 0, b_ready INTEGER NOT NULL DEFAULT 0,
                created INTEGER NOT NULL, expires INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0,
                topic INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS active (
                learner TEXT PRIMARY KEY, attempt TEXT NOT NULL, match_id TEXT NOT NULL
            );
            CREATE INDEX IF NOT EXISTS active_match ON active(match_id);
            CREATE TABLE IF NOT EXISTS cancelled_searches (
                learner TEXT NOT NULL, attempt TEXT NOT NULL, expires INTEGER NOT NULL, PRIMARY KEY(learner, attempt)
            );
            CREATE TABLE IF NOT EXISTS blocks (
                who TEXT NOT NULL, blocked TEXT NOT NULL, expires INTEGER NOT NULL, PRIMARY KEY(who, blocked)
            );
            CREATE TABLE IF NOT EXISTS reports (
                id TEXT PRIMARY KEY, match_id TEXT NOT NULL, reporter TEXT NOT NULL, subject TEXT NOT NULL,
                reason TEXT NOT NULL, created INTEGER NOT NULL, decision TEXT, UNIQUE(match_id, reporter)
            );
            CREATE TABLE IF NOT EXISTS suspensions (learner TEXT PRIMARY KEY, expires INTEGER NOT NULL);
            CREATE TABLE IF NOT EXISTS limits (
                bucket TEXT PRIMARY KEY, count INTEGER NOT NULL, expires INTEGER NOT NULL
            );
        `);
    }

    one(query, ...parameters) {
        return this.sql.exec(query, ...parameters).toArray()[0];
    }

    async fetch(request) {
        const operation = new URL(request.url).pathname.slice(1);
        const body = await request.json();
        const now = Date.now();
        const result = this.state.storage.transactionSync(() => this.apply(operation, body, now));
        if (await this.state.storage.getAlarm() === null) await this.state.storage.setAlarm(now + 5 * MINUTE);
        if (operation !== "call" || result instanceof Response) return result;
        const link = await roomLink(this.env, result, body.id, now);
        // Signing is asynchronous. Confirm the pair still exists after consent could have changed.
        const current = this.member(result.id, body.id, Date.now());
        if (!current || current.ended || current.expires <= Date.now()) return error(409, "expired");
        return json({ callUrl: link });
    }

    async alarm() {
        const now = Date.now();
        this.state.storage.transactionSync(() => {
            this.sql.exec("DELETE FROM active WHERE match_id IN (SELECT id FROM matches WHERE ended = 1 OR expires <= ?)", now);
            this.sql.exec("DELETE FROM matches WHERE created <= ?", now - MATCH_HISTORY);
            this.sql.exec("DELETE FROM queue WHERE expires <= ?", now);
            this.sql.exec("DELETE FROM reports WHERE created <= ?", now - REPORT_HISTORY);
            for (const table of ["blocks", "suspensions", "limits", "cancelled_searches"]) this.sql.exec("DELETE FROM " + table + " WHERE expires <= ?", now);
        });
        if (this.one("SELECT 1 FROM matches UNION ALL SELECT 1 FROM queue UNION ALL SELECT 1 FROM reports "
                + "UNION ALL SELECT 1 FROM blocks UNION ALL SELECT 1 FROM suspensions UNION ALL SELECT 1 FROM limits "
                + "UNION ALL SELECT 1 FROM cancelled_searches LIMIT 1")) {
            await this.state.storage.setAlarm(now + 5 * MINUTE);
        }
    }

    limited(bucket, max, window, now) {
        const row = this.one(`INSERT INTO limits VALUES (?, 1, ?)
            ON CONFLICT(bucket) DO UPDATE SET
            count = CASE WHEN expires <= ? THEN 1 ELSE min(count + 1, ?) END,
            expires = CASE WHEN expires <= ? THEN excluded.expires ELSE expires END
            RETURNING count`, bucket, now + window, now, max + 1, now);
        return row.count > max;
    }

    member(match, who, now) {
        return this.one("SELECT * FROM matches WHERE id = ? AND created > ? AND (a = ? OR b = ?)",
            match, now - MATCH_HISTORY, who, who);
    }

    stop(match, now) {
        this.sql.exec(`INSERT OR REPLACE INTO cancelled_searches
            SELECT learner, attempt, ? FROM active WHERE match_id = ?`, now + SEARCH_LIMIT, match);
        this.sql.exec("UPDATE matches SET ended = 1 WHERE id = ?", match);
        this.sql.exec("DELETE FROM active WHERE match_id = ?", match);
    }

    activeMatch(who, now) {
        const match = this.one(`SELECT matches.*, active.attempt FROM active
            JOIN matches ON matches.id = active.match_id WHERE active.learner = ?`, who);
        if (!match) return null;
        if (match.ended || match.expires <= now) {
            this.stop(match.id, now);
            return null;
        }
        return match;
    }

    status(body, now) {
        const match = this.activeMatch(body.id, now);
        if (match?.attempt === body.attempt) return this.describe(match, body.id, now);
        const seat = this.one("SELECT joined, expires FROM queue WHERE learner = ? AND attempt = ? AND expires > ?",
            body.id, body.attempt, now);
        if (!seat) return json({ state: "idle" });
        const end = Math.min(seat.joined + SEARCH_LIMIT, now + SEARCH_LEASE);
        this.sql.exec("UPDATE queue SET expires = ? WHERE learner = ?", end, body.id);
        return json({ state: "searching", expiresInMs: end - now });
    }

    describe(match, who, now) {
        const first = match.a === who;
        return json({ state: "matched", match: match.id, topic: match.topic,
            accepted: Boolean(first ? match.a_ready : match.b_ready),
            partnerAccepted: Boolean(first ? match.b_ready : match.a_ready),
            host: first, expiresInMs: match.expires - now });
    }

    join(body, now) {
        const match = this.activeMatch(body.id, now);
        if (match) return match.attempt === body.attempt ? this.describe(match, body.id, now) : error(409, "busy");
        const seat = this.one("SELECT attempt FROM queue WHERE learner = ? AND expires > ?", body.id, now);
        if (seat) return seat.attempt === body.attempt ? this.status(body, now) : error(409, "busy");
        if (this.one("SELECT 1 FROM cancelled_searches WHERE learner = ? AND attempt = ? AND expires > ?",
                body.id, body.attempt, now)) return json({ state: "idle" });
        if (this.limited("join-net:" + body.network, 32, 10 * MINUTE, now)
                || this.limited("join-id:" + body.id, 10, 10 * MINUTE, now)) return error(429, "rate_limited");

        const partner = this.one(`SELECT learner, attempt FROM (
            SELECT learner, attempt FROM queue
            WHERE expires > ? AND learner != ?
            AND NOT EXISTS (SELECT 1 FROM blocks WHERE expires > ? AND
                ((who = ? AND blocked = queue.learner) OR (who = queue.learner AND blocked = ?)))
            AND NOT EXISTS (SELECT 1 FROM suspensions WHERE learner = queue.learner AND expires > ?)
            ORDER BY joined LIMIT 8
        ) ORDER BY random() LIMIT 1`, now, body.id, now, body.id, body.id, now);
        if (partner) {
            const id = crypto.randomUUID();
            const topic = crypto.getRandomValues(new Uint8Array(1))[0] % 4;
            this.sql.exec("DELETE FROM queue WHERE learner IN (?, ?)", body.id, partner.learner);
            this.sql.exec("INSERT INTO matches(id, a, b, created, expires, topic) VALUES (?, ?, ?, ?, ?, ?)",
                id, partner.learner, body.id, now, now + OFFER_LIMIT, topic);
            this.sql.exec("INSERT INTO active VALUES (?, ?, ?), (?, ?, ?)",
                body.id, body.attempt, id, partner.learner, partner.attempt, id);
            return this.describe(this.member(id, body.id, now), body.id, now);
        }
        if (this.one("SELECT count(*) AS n FROM queue WHERE expires > ?", now).n >= 256) return error(503, "busy");
        this.sql.exec("INSERT OR REPLACE INTO queue VALUES (?, ?, ?, ?)", body.id, body.attempt, now, now + SEARCH_LEASE);
        return json({ state: "searching", expiresInMs: SEARCH_LEASE });
    }

    apply(operation, body, now) {
        if (operation === "admin/reports") return json({ reports: this.sql.exec(`SELECT id, match_id, subject, reason, created
            FROM reports WHERE decision IS NULL AND created > ? ORDER BY created LIMIT 50`, now - REPORT_HISTORY).toArray() });
        if (operation === "admin/triage") {
            const report = this.one("SELECT subject, decision FROM reports WHERE id = ? AND created > ?",
                body.report, now - REPORT_HISTORY);
            if (!report) return error(404, "not_found");
            if (report.decision) return json({ reviewed: true });
            if (body.action === "suspend") {
                this.sql.exec("INSERT OR REPLACE INTO suspensions VALUES (?, ?)", report.subject, now + 7 * DAY);
                this.sql.exec("DELETE FROM queue WHERE learner = ?", report.subject);
                const match = this.activeMatch(report.subject, now);
                if (match) this.stop(match.id, now);
            }
            this.sql.exec("UPDATE reports SET decision = ? WHERE id = ?", body.action, body.report);
            return json({ reviewed: true });
        }

        if (this.limited("net:" + body.network, 480, MINUTE, now)
                || this.limited("id:" + body.id, 60, MINUTE, now)) return error(429, "rate_limited");
        const suspended = this.one("SELECT 1 FROM suspensions WHERE learner = ? AND expires > ?", body.id, now);
        if (suspended && ["join", "status", "accept", "call"].includes(operation)) return error(403, "suspended");
        if (operation === "join") return this.join(body, now);
        if (operation === "status") return this.status(body, now);
        if (operation === "leave") {
            this.sql.exec("INSERT OR REPLACE INTO cancelled_searches VALUES (?, ?, ?)",
                body.id, body.attempt, now + SEARCH_LIMIT);
            this.sql.exec("DELETE FROM queue WHERE learner = ? AND attempt = ?", body.id, body.attempt);
            const match = this.activeMatch(body.id, now);
            if (match?.attempt === body.attempt) this.stop(match.id, now);
            return json({ state: "idle" });
        }
        const match = this.member(body.match, body.id, now);
        if (!match) return error(404, "not_found");
        if (operation === "block" || operation === "report") {
            const partner = match.a === body.id ? match.b : match.a;
            this.sql.exec("INSERT OR REPLACE INTO blocks VALUES (?, ?, ?)", body.id, partner, now + BLOCK_DURATION);
            if (operation === "report") this.sql.exec("INSERT OR IGNORE INTO reports VALUES (?, ?, ?, ?, ?, ?, NULL)",
                crypto.randomUUID(), match.id, body.id, partner, body.reason, now);
            const current = this.activeMatch(body.id, now);
            if (current && current.id !== match.id && (current.a === partner || current.b === partner)) {
                this.stop(current.id, now);
            }
            this.stop(match.id, now);
            return json({ saved: true });
        }
        if (match.ended || match.expires <= now) return error(409, "expired");
        if (operation === "accept") {
            const field = match.a === body.id ? "a_ready" : "b_ready";
            if (!match[field]) {
                const expires = match.a_ready || match.b_ready ? now + CALL_LIMIT : match.expires;
                this.sql.exec("UPDATE matches SET " + field + " = 1, expires = ? WHERE id = ?", expires, match.id);
            }
            return this.describe(this.member(match.id, body.id, now), body.id, now);
        }
        if (operation === "call") return match.a_ready && match.b_ready ? match : error(409, "waiting");
        return error(404, "not_found");
    }
}
