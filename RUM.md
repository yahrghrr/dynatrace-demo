# Testing impossible travel with Dynatrace RUM

The demo store at `/app` has a sign-in, so Dynatrace Real User Monitoring (RUM) can tie each session to a user ID. This guide sets that up and runs a test for the [Impossible Travel app](https://github.com/yahrghrr/dynatrace-app-impossibletravel): the same user in Malaysia and, through a VPN, in another country.

> **About this guide:** the Dynatrace settings were checked against docs.dynatrace.com in December 2026. OneAgent's script and page loads were seen working in a real tenant. The VPN test itself has not been run yet.

## How the user ID gets into RUM

1. OneAgent adds the RUM JavaScript to every HTML page the app serves. Java servlet applications such as this one are supported.
2. On each page after sign-in, [`rum.js`](src/main/resources/static/app/assets/rum.js) calls `identifyUser` with the username.
3. RUM takes the location from the visitor's IP address.
4. Signing out ends the RUM session, so the next user on that browser gets a separate one.

The bottom right of every page shows what happened: `Dynatrace RUM: active, user ID "aisha" sent`, `Classic only` or `not found on this page`.

## Set up

1. **Turn RUM on.** In **Experience Vitals → Overview → Web**, select the frontend, open **Settings**, and turn on **RUM** under **Enablement and cost control**. Until you create a frontend for this app, its data goes to **My web application**. The Impossible Travel app reads RUM data on Grail, so RUM Classic alone is not enough.
2. **Restart the app** if OneAgent was installed after it started: `sudo systemctl restart dynatrace-demo`.
3. **Let the paths through** if a reverse proxy limits what reaches the app:

   | Path | Methods | Why |
   |---|---|---|
   | `/app`, `/app/*` | GET, HEAD, POST | The store |
   | `/ruxitagentjs_*` | GET, HEAD | The RUM JavaScript, answered by OneAgent |
   | `/rb_*` | GET, POST, OPTIONS | The RUM data, answered by OneAgent. The query string must stay unchanged |

4. **Pass on the visitor's IP address.** Every request, including `/rb_*`, needs it in `X-Forwarded-For` as the first entry. The headers Dynatrace reads are under **Settings → Process and contextualize → Real User Monitoring → Network and location → Identify client IP addresses**.
5. **Recommended:** turn on **Use persistent cookies for user tracking** in the frontend's **Data Privacy → General** settings. It is off by default. Without it, a browser looks like a new device after every restart.

## Run the test

Use the public address in both browsers. A private address such as `10.x.x.x` has no location.

1. **Browser 1, no VPN:** sign in as `aisha` and open a few pages.
2. **Browser 2, a different browser or device:** connect a VPN to a distant country first, then sign in as `aisha` too and open a few pages.
3. **Sign out in both.** The user ID is read from the session record, which may arrive only after the session ends.
4. Check what RUM recorded:

   ```
   fetch user.events, from: now() - 2h
   | filter contains(page.url.full, "/app")
   | summarize events = count(), by: { dt.rum.session.id, browser.name, geo.country.iso_code, geo.city.name }
   | lookup [
       fetch user.sessions, from: now() - 2h
       | fields dt.rum.session.id, user.identifier
     ], sourceField: dt.rum.session.id, lookupField: dt.rum.session.id, prefix: "session."
   ```

   You want two sessions with `aisha` as the user and a different city in each.
5. Open the Impossible Travel app with demo mode off.

**What to expect:**

- The two places must be at least 300 km apart and need a speed of 900 km/h or more.
- Switching the VPN on partway through in one browser is a different test. The app takes 30 points off when the browser and system stay the same, so it often ends up low or medium.
- A known VPN exit in the app's settings also takes 30 points off, so leave your test VPN off that list.
- With fewer than 100 identified users, the application itself shows as "not scored". The case still appears.

## Add login records later

The switch **Settings → Impossible Travel login records** in the store (`/app/settings`) is off, and goes back to off whenever the app restarts. While it is on, every sign-in attempt adds one JSON line to `/var/log/dynatrace-demo/login.log`:

```json
{"timestamp":"2026-12-27T11:44:27.135Z","action":"login","application":"dynatrace-demo","username":"aisha","outcome":"success","client_ip":"203.0.113.10","request_id":"ec43e207-…","simulated":false,"geo":{"country":"MY","region":"Kuala Lumpur","city":"Kuala Lumpur","lat":3.139,"lon":101.6869}}
```

- The fields match the Impossible Travel app's example queries for **Log records** and **Location**, so you can paste those into its Data setup page.
- `geo` comes from Cloudflare headers. The country is there when Cloudflare's IP geolocation is on. The app needs a city or coordinates to open a case, and those need the managed transform **Add visitor location headers**.
- **Write sample trip** on the same page adds two invented logins, in Kuala Lumpur and São Paulo, marked `"simulated":true`. It works without Cloudflare.
- If `login.log` does not show up in **Logs**, add its path as a custom log source.
- To see RUM-only results again, turn the switch off and disable the log source in the Impossible Travel app. Records already ingested stay in Dynatrace.

## Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| The page says RUM was not found | RUM is off, the app was not restarted after OneAgent was installed, or `/ruxitagentjs_*` is blocked. Check in a browser: OneAgent does not add the script for `curl`'s own User-Agent |
| RUM is active but nothing arrives | `/rb_*` is blocked. In the browser's developer tools, look for a request whose path starts with `rb_`; new-format beacons have `pv=4` |
| The page says "Classic only" | RUM on Grail is off for this frontend. See step 1 of the setup |
| Everyone has the same location, or none | The proxy does not pass on the visitor's IP address, or you used a private address |
| No user on the session | The session has not ended yet, or your Dynatrace user may not read sensitive RUM fields |
| Data shows under another name | No frontend detection rule matches, so it went to **My web application** |

Sources (docs.dynatrace.com): *Set up an auto-injected frontend*, *Enable RUM for your RUM Classic web applications*, *Infrastructure requirements for RUM*, *Configure data privacy settings for web frontends*, *Finalize the initial setup for your auto-injected frontend*, and the *RUM JavaScript API* reference.
