import { after, test } from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, randomBytes, randomUUID, verify } from "node:crypto";
import { fileURLToPath } from "node:url";
import { Miniflare, convertV4MiniflareOptions } from "miniflare";

const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const APP = "vpaas-magic-cookie-0123456789abcdef0123456789abcdef";
const MODERATOR = randomBytes(32).toString("hex");
const credentials = () => ({ token: randomBytes(32).toString("hex"), attempt: randomUUID() });
const workers = [];

function fixture(enabled = true) {
    const worker = new Miniflare(convertV4MiniflareOptions({
        modules: true,
        scriptPath: fileURLToPath(new URL("../src/worker.mjs", import.meta.url)),
        compatibilityDate: "2026-01-01",
        durableObjects: { MATCHER: { className: "Matcher", useSQLite: true } },
        bindings: {
            MATCHING_ENABLED: String(enabled),
            JITSI_APP_ID: APP,
            JITSI_KEY_ID: APP + "/integration_test",
            JITSI_PRIVATE_KEY: privateKey.export({ type: "pkcs8", format: "pem" }),
            NETWORK_KEY: randomBytes(32).toString("hex"),
            MODERATOR_KEY: MODERATOR,
        },
    }));
    workers.push(worker);
    return worker;
}
after(async () => await Promise.all(workers.map(worker => worker.dispose())));

async function post(worker, operation, agent, fields, expected = 200) {
    const response = await worker.dispatchFetch("http://localhost/v1/" + operation, {
        method: "POST",
        headers: {
            "content-type": "application/json",
            ...(agent?.token ? { authorization: "Bearer " + agent.token } : {}),
        },
        body: JSON.stringify(fields),
    });
    const body = await response.json();
    assert.equal(response.status, expected, JSON.stringify(body));
    assert.equal(response.headers.get("cache-control"), "no-store");
    return body;
}

const join = (worker, agent) => post(worker, "join", agent, { attempt: agent.attempt, rules: 1 });
const status = (worker, agent) => post(worker, "status", agent, { attempt: agent.attempt });
const leave = (worker, agent) => post(worker, "leave", agent, { attempt: agent.attempt });

function claims(result) {
    const url = new URL(result.callUrl);
    assert.equal(url.origin, "https://8x8.vc");
    const [header, payload, signature] = url.searchParams.get("jwt").split(".");
    assert(verify("RSA-SHA256", Buffer.from(header + "." + payload), publicKey, Buffer.from(signature, "base64url")));
    const decoded = JSON.parse(Buffer.from(payload, "base64url"));
    assert.equal(url.pathname, "/" + APP + "/" + decoded.room);
    assert.equal(decoded.sub, APP);
    assert.equal(decoded.aud, "jitsi");
    assert.equal(decoded.context.features.recording, "false");
    assert.equal(decoded.context.features.transcription, "false");
    assert(decoded.exp > Date.now() / 1000 && decoded.exp <= Date.now() / 1000 + 300);
    return decoded;
}

test("random pair requires both learners’ consent and signs room-specific credentials", async () => {
    const worker = fixture();
    const a = credentials();
    const b = credentials();
    const other = credentials();
    assert.equal((await join(worker, a)).state, "searching");
    assert.equal((await join(worker, a)).state, "searching");
    const matched = await join(worker, b);
    assert.equal(matched.state, "matched");
    assert(matched.topic >= 0 && matched.topic < 4);
    const match = matched.match;
    assert.equal((await status(worker, a)).match, match);
    assert.equal((await post(worker, "call", a, { match }, 409)).error, "waiting");
    assert.equal((await post(worker, "accept", other, { match }, 404)).error, "not_found");
    assert.equal((await post(worker, "block", other, { match }, 404)).error, "not_found");
    assert.equal((await post(worker, "report", other, { match, reason: "other" }, 404)).error, "not_found");

    const first = await post(worker, "accept", a, { match });
    assert.equal(first.accepted, true);
    assert.equal(first.partnerAccepted, false);
    assert.equal((await post(worker, "call", b, { match }, 409)).error, "waiting");
    const accepted = await post(worker, "accept", b, { match });
    assert.equal(accepted.partnerAccepted, true);
    const firstCred = claims(await post(worker, "call", a, { match }));
    const secondCred = claims(await post(worker, "call", b, { match }));
    assert.equal(firstCred.room, secondCred.room);
    assert.equal(firstCred.context.user.moderator, "true");
    assert.equal(secondCred.context.user.moderator, "false");
    assert.notEqual(firstCred.context.user.id, secondCred.context.user.id);
    assert(!JSON.stringify(firstCred).includes(a.token));

    await leave(worker, b);
    assert.equal((await status(worker, a)).state, "idle");
    assert.equal((await post(worker, "call", a, { match }, 409)).error, "expired");
});

test("reports are idempotent, block rematching, and restrict moderation to the operator", async () => {
    const worker = fixture();
    const a = credentials();
    const b = credentials();
    await join(worker, a);
    const match = (await join(worker, b)).match;
    await leave(worker, b);
    const secondA = { ...a, attempt: randomUUID() };
    const secondB = { ...b, attempt: randomUUID() };
    await join(worker, secondA);
    assert.equal((await join(worker, secondB)).state, "matched");
    assert.equal((await post(worker, "report", a, { match, reason: "harassment" })).saved, true);
    assert.equal((await status(worker, secondA)).state, "idle");
    assert.equal((await status(worker, secondB)).state, "idle");
    await post(worker, "report", a, { match, reason: "other" });
    const newA = { ...a, attempt: randomUUID() };
    const newB = { ...b, attempt: randomUUID() };
    assert.equal((await join(worker, newA)).state, "searching");
    assert.equal((await join(worker, newB)).state, "searching");
    await post(worker, "admin/reports", a, {}, 401);
    const moderator = { token: MODERATOR };
    const { reports } = await post(worker, "admin/reports", moderator, {});
    assert.equal(reports.length, 1);
    assert.equal(reports[0].reason, "harassment");
    assert.equal(reports[0].match_id, match);
    assert(!JSON.stringify(reports).includes(b.token));
    await post(worker, "admin/triage", moderator, { report: reports[0].id, action: "suspend" });
    assert.equal((await post(worker, "admin/reports", moderator, {})).reports.length, 0);
    assert.equal((await post(worker, "join", newB, { attempt: newB.attempt, rules: 1 }, 403)).error, "suspended");
});

test("concurrent joins produce disjoint pairs and stale cancellation cannot end a newer search", async () => {
    const worker = fixture();
    const clients = Array.from({ length: 6 }, credentials);
    await Promise.all(clients.map(agent => join(worker, agent)));
    const matches = await Promise.all(clients.map(agent => status(worker, agent)));
    assert(matches.every(result => result.state === "matched"));
    for (const pair of new Set(matches.map(result => result.match))) {
        assert.equal(matches.filter(result => result.match === pair).length, 2);
    }
    assert.equal(new Set(matches.map(result => result.match)).size, 3);
    await Promise.all(clients.map(agent => leave(worker, agent)));
    assert.equal((await join(worker, clients[0])).state, "idle");
    const next = { ...clients[0], attempt: randomUUID() };
    assert.equal((await join(worker, next)).state, "searching");
    await leave(worker, clients[0]);
    assert.equal((await status(worker, next)).state, "searching");
});

test("disabled service and invalid enrollment fail closed", async () => {
    const disabled = fixture(false);
    const worker = fixture();
    const agent = credentials();
    const health = await disabled.dispatchFetch("http://localhost/health");
    assert.deepEqual(await health.json(), { enabled: false });
    assert.equal((await post(disabled, "join", agent, { attempt: agent.attempt, rules: 1 }, 503)).error, "unavailable");
    assert.equal((await post(worker, "join", null, { attempt: agent.attempt, rules: 1 }, 401)).error, "unauthorized");
    await post(worker, "join", agent, { attempt: agent.attempt, rules: 0 }, 400);
    await post(worker, "join", agent, { attempt: [agent.attempt], rules: 1 }, 400);
    await post(worker, "join", agent, { attempt: agent.attempt, rules: 1, extra: "a".repeat(2500) }, 400);
    assert.deepEqual(await (await worker.dispatchFetch("http://localhost/health")).json(), { enabled: true });
});

test("one installation has a bounded search rate", async () => {
    const worker = fixture();
    const original = credentials();
    for (let i = 0; i < 10; i++) {
        const agent = { ...original, attempt: randomUUID() };
        assert.equal((await join(worker, agent)).state, "searching");
        await leave(worker, agent);
    }
    const result = await post(worker, "join", original, { attempt: original.attempt, rules: 1 }, 429);
    assert.equal(result.error, "rate_limited");
});
