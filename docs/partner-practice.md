# Partner Practice

Partner Practice finds one other adult learner for an English conversation. The app handles discovery, consent, prompts, leaving, blocking and reporting. It opens the resulting Jitsi call in the device’s browser. The existing friend and group invitations still open meet.jit.si and Matrix through Together.

## Research and decisions

- The CEFR treats conversation as interaction, including turn-taking and repair. The language-anxiety meta-analysis found that anxiety correlates with performance. A named practice topic, two explicit opt-ins and a visible exit give learners control over a short, low-pressure conversation. [CEFR Companion Volume](https://rm.coe.int/common-european-framework-of-reference-for-languages-learning-teaching/16809ea0d4) · [Zhang’s meta-analysis](https://doi.org/10.1111/modl.12590)
- Random matching needs shared live state. A SQLite-backed Cloudflare Durable Object can assign two learners atomically, clean up expired requests and run without a server to manage. SQLite-backed objects are available on the Workers Free plan within its limits. One object keeps the first rollout simple. Measure traffic and regional latency before scaling. [Durable Objects](https://developers.cloudflare.com/durable-objects/) · [Storage API](https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/) · [Pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/)
- A hard-to-guess public Jitsi link is useful for people who already know one another. For stranger sessions the service issues short-lived, room-specific JaaS credentials only to accepted participants. Guest access must be disabled for the tenant before launch. Recording and transcription features are disabled in the issued claims. Participants can still make recordings using other tools. [Jitsi host authentication](https://jitsi.org/blog/authentication-on-meet-jit-si/) · [JaaS JWT documentation](https://developer.8x8.com/jaas/docs/api-keys-jwt/)
- Play’s user-generated content policy calls for reporting, moderation and blocking in one-to-one interactions. The app uses adult self-attestation, prohibits harassment and sharing personal details, and supplies skip, block and coded reports. A staffed moderation queue and decisions about age assurance, jurisdiction, data disclosure and escalation are required to operate the public feature. Adult self-attestation provides no independent age verification. [Google Play user-generated content policy](https://support.google.com/googleplay/android-developer/answer/9876937)
- Android TLS uses the platform trust configuration with cleartext disabled. The app uses a random installation credential instead of a device identifier. Only opted-in partner sessions make matching requests. Course downloads, progress and recording remain local. [Android network security](https://developer.android.com/privacy-and-security/security-config) · [Android user data IDs](https://developer.android.com/identity/user-data-ids) · [OWASP MASVS](https://mas.owasp.org/MASVS/)

## Controls and limitations

- Pair assignment and consent changes are atomic. Search leases expire if a learner leaves or loses connectivity. A learner has at most one pending search or active pair. A stale cancel has no effect on a newer search.
- The backend persists hashes of random installation credentials. It does not store names, emails, raw IP addresses, chats, audio or call credentials. A keyed, short-lived network identifier supports rate limits. Reports store a reason code and pseudonymous participants for up to 30 days in the live database. Provider backup retention is separate. Closed match history is retained for up to 48 hours so participants can report it. Blocks last 30 days and apply to both directions for pairing. Reinstalling can change a learner’s identity.
- Booking a call requires both members’ consent. Audio and video start muted through Jitsi configuration. One participant starts the room as moderator. Credentials authorize one room until expiry and are handed only to a browser. Leaving or blocking stops new credentials. A browser tab that is already in the call must also be closed. A previously issued credential can remain usable for its short lifetime. Provider settings and its own privacy terms apply to media.
- Moderators can list open reports, mark them reviewed, or suspend a reported installation for seven days. Protect the moderator secret outside the app. Follow up on reports regularly. Rate limits reduce abuse, with limited coverage against repeated installations or distributed abuse.
- Unit and integration checks cover defined behaviors. A live two-device session with the configured tenant, device-level privacy checks and an independent security review are needed before a broad rollout.

## Activate a pilot

1. Set up a Workers account and an 8x8 Jitsi as a Service tenant. Add a JaaS signing key and verify that a bare room link cannot admit guests. Check the applicable terms, quotas and privacy settings.
2. In Cloudflare Workers & Pages, import the GitHub repository with `main` as the production branch, `matchmaking` as the root directory and `npx wrangler deploy` as the deploy command. The Worker name is `linguaforge`. You can also deploy from an authorized terminal in `matchmaking/` with `npx wrangler login` and `npx wrangler deploy`. In the deployed Worker's **Settings → Variables and Secrets**, add the following runtime secrets. The terminal equivalent is `npx wrangler secret put NAME`. Keep credentials out of Git, workflow variables, APKs and chat.

   | Secret | Value |
   | --- | --- |
   | `JITSI_APP_ID` | JaaS app ID starting with `vpaas-magic-cookie-` |
   | `JITSI_KEY_ID` | Full JaaS key ID, including the app ID and slash |
   | `JITSI_PRIVATE_KEY` | PEM PKCS#8 private key beginning with `BEGIN PRIVATE KEY` |
   | `NETWORK_KEY` | Independent random secret of at least 32 characters |
   | `MODERATOR_KEY` | Independent random secret of at least 32 characters |

3. After arranging moderation and verifying tenant access controls, add or edit the Worker's `MATCHING_ENABLED` runtime variable in **Settings → Variables and Secrets**. Choose type **Text** and set the value to `true`. Deploy the change and verify `/health` returns `{"enabled":true}`. The Worker starts paused without that value. Code deployments preserve the dashboard setting.
4. The Android workflow embeds `https://linguaforge.dhkvksh1.workers.dev` in builds from this repository's `main` branch. If the Worker moves, set the GitHub Actions repository variable `LINGUAFORGE_MATCH_URL` to its new HTTPS origin and start **Android APK → Run workflow** on `main`. Install the newly built APK on two Android phones. Check mutual acceptance, microphone and camera defaults, leaving, blocking, reporting and moderation. Verify restricted-room access and retention before distributing to strangers.
5. For moderation, send a POST to `/v1/admin/reports` with the moderator bearer credential and JSON body `{}`. To review a report, POST `{"report":"REPORT_UUID","action":"dismiss"}` or use `"suspend"` at `/v1/admin/triage`. Use a secret manager or a private terminal variable when authorizing these requests.

To pause a pilot, set the Cloudflare runtime variable `MATCHING_ENABLED` to `false` and deploy the dashboard change. The matcher stops serving learner requests and room credentials. The moderator API and data expiry remain available.
