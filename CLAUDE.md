# CLAUDE.md — context for Claude sessions on this repo

Claude Code reads this file at the start of every session. It records what the project is, how it's put together, what has been done so far, and the working conventions agreed with the owner, so a new session (for example in the **"DT App - DTDEMO"** project) can carry on without the old conversation.

## What this project is

A small **Spring Boot 3 / Java 17** web app for demonstrating **Dynatrace** (OneAgent, Davis AI problem detection, log monitoring). It runs on a Linux VM as a systemd service. Since v2 it also has a demo store with a sign-in under `/app`. The two original endpoints:

| Endpoint | Behaviour |
|---|---|
| `GET /normal` | 200 OK with a JSON body |
| `GET /error` | Divides by zero, logs an `ERROR` with stack trace to `/var/log/dynatrace-demo/application.log`, rethrows, and returns **HTTP 500** (`ArithmeticException: / by zero`) |

A **load generator** service runs alongside it and sends steady `/normal` and `/error` traffic. The `dtdemo-load` command can **spike** the error rate on demand, so Davis opens a Problem.

- Repo: `yahrghrr/dynatrace-demo`. **`main` is the only working branch.** It was originally `claude/nifty-ride-neyni6`, which the owner renamed to `main`. The old `master` was deleted.
- Author: **Sam JD**. The README shows "Author: **Sam JD**" under the title and an `## Author` section at the end, matching the owner's `dynatrace-app-java4shell` repo. Keep both.

## Layout

```
pom.xml                               Spring Boot 3.2.5 parent, Java 17, spring-boot-starter-web
src/main/java/com/demo/DynatraceDemoApplication.java   /normal and /error (unchanged since v1)
src/main/java/com/demo/store/        the demo store: StoreController (pages), DemoUsers (sign-in), LoginRecords (login.log), StoreConfig (sign-in check, error page)
src/main/resources/templates/        Thymeleaf pages, all through layout.html
src/main/resources/static/app/assets/  store.css, rum.js (sends the user ID to RUM)
src/test/java/com/demo/              tests on a real port, no /var/log needed
src/main/resources/application.properties   port 8080, error details on, server.error.path=/internal-error, graceful shutdown
src/main/resources/logback-spring.xml       console + /var/log/dynatrace-demo/application.log (daily rotation, 7 days)
setup.sh          one-shot VM installer (see below). Run: sudo bash setup.sh
uninstall.sh      removes both services, configs, /opt/dynatrace-demo, the user, and the dtdemo-load symlink (keeps logs)
deploy/dynatrace-demo.service           systemd unit for the app
deploy/dynatrace-demo.env               -> /etc/default/dynatrace-demo (JAVA_OPTS, SERVER_PORT, DEMO_USERS, DEMO_PASSWORD)
deploy/dynatrace-demo-loadgen.service   systemd unit for the load generator
deploy/dynatrace-demo-loadgen.env       -> /etc/default/dynatrace-demo-loadgen (BASE_URL, REQUESTS_PER_MIN=60, ERROR_PCT=2)
scripts/loadgen.sh    load generator loop (run by the loadgen service)
scripts/dtdemo-load   control CLI, installed to /usr/local/bin/dtdemo-load
scripts/trigger.sh    one-off traffic: normal|error|both|mix|loop|baseline|storm
README.md         deploy, trigger, load generator, boot behaviour, troubleshooting
RUM.md            user IDs in RUM, the impossible travel test, login records
DYNATRACE.md      how to get Davis to open a Problem card from /error (checked against docs.dynatrace.com)
```

## How the pieces work

**setup.sh** (re-runnable, idempotent):
1. Installs OpenJDK 17, Maven and curl, using apt or dnf/yum.
2. Builds the app with `mvn -B clean package -DskipTests`.
3. Creates the system user `dynatrace-demo`.
4. Installs the jar to `/opt/dynatrace-demo/dynatrace-demo.jar` and the scripts to `/opt/dynatrace-demo/bin/`, and symlinks `/usr/local/bin/dtdemo-load`.
5. Creates `/var/log/dynatrace-demo` and `/var/lib/dynatrace-demo-loadgen`.
6. Installs and runs **enable + restart** on both units, so both **start at boot**. The loadgen unit starts after the app.
7. Waits up to 60 s for `/normal` to respond.
8. Keeps any existing `/etc/default/*` files, so local edits survive a redeploy.
9. `LOADGEN=0` installs the generator but doesn't enable it, and `PORT=` overrides the port.

**Demo store** (`/app`, v2):
- **Sign-in:** users come from `DEMO_USERS` and share `DEMO_PASSWORD`, which `setup.sh` generates once in `/etc/default/dynatrace-demo` (mode 0640). With no password, nobody can sign in. Never put a default password in this public repo.
- **RUM:** OneAgent injects the RUM JavaScript. `rum.js` calls `identifyUser` on every signed-in page through both APIs (`dynatrace` and `dtrum`), and `dtrum.endSession()` at sign-out.
- **`/app/report`** always divides by zero and gives HTTP 500. The exception is not handled, so OneAgent sees it.
- **Login records:** the switch on `/app/settings` is in memory only, so it is **off after every restart**, on purpose: the owner wants to test RUM-only detection first. Field names in `login.log` match the example queries in `yahrghrr/dynatrace-app-impossibletravel`; keep them in step.

**Units:** both run as `dynatrace-demo` (not root), with `Restart=always` and `After=network-online.target`. The app unit runs `java $JAVA_OPTS -jar …` and has `SuccessExitStatus=143`.

**Load generator** (`scripts/loadgen.sh`):
- **Timing:** loops on a 1-second tick and re-reads `/etc/default/dynatrace-demo-loadgen` every tick, so settings apply without a restart. It spreads `REQUESTS_PER_MIN` over the ticks using an accumulator and sends each tick's requests in a single `curl` process.
- **Spikes:** `/var/lib/dynatrace-demo-loadgen/spike` holds `END_EPOCH ERROR_PCT REQ_PER_MIN` and overrides the baseline until it expires. Spikes don't survive a reboot in practice, because they time out.
- **Status and logs:** writes `/var/lib/dynatrace-demo-loadgen/status` every tick, and logs to journald every minute and whenever the mode changes. Unreachable requests are counted and the generator keeps going.

**`dtdemo-load` commands:**

| Command | What it does |
|---|---|
| `status`, `watch` | Show the current mode, load and last-minute counts (`watch` refreshes every 2 s) |
| `spike [MIN=10] [ERR%=50] [REQ/MIN=180]` | Start an error spike |
| `calm` | End the spike now |
| `baseline REQ/MIN ERR%` | Edit the env file |
| `start\|stop\|restart\|enable\|disable` | Control the loadgen service |
| `logs` | Follow the generator's log |

Commands that change state re-run themselves through `sudo`. For testing outside the installed layout, the paths can be overridden with `LOADGEN_CONF`, `LOADGEN_STATE_DIR` and `LOADGEN_NO_SUDO`.

## Key decisions and gotchas (don't undo these)

- **`server.error.path=/internal-error` is required.** Spring Boot's built-in error page defaults to `/error` and collides with the app's own `GET /error`. Without this setting the handler ran twice per request, the exception was logged twice, and the client got a Tomcat HTML stack-trace page plus an "Exception Processing ErrorPage" log entry. With it, `/error` returns a clean JSON 500 and logs once.
- **The store's error page covers `/app/` only.** Don't add `templates/error.html`: Spring Boot would then use it for `/error` in a browser too.
- **The background errors are deliberate.** The baseline sends about 2% errors, roughly 1 per minute. The alert thresholds in DYNATRACE.md sit above that:
  - fixed failure rate **10%**
  - custom alert **> 10 failures/min**
  - "alert on every error" setups first run `dtdemo-load baseline 60 0`
- **Facts from the Dynatrace docs** (checked Nov 2026):
  - Baseline-based failure-rate alerting starts only after a service has run for **20% of a week (~34 h)**.
  - Baselines are evaluated over 5- and 15-minute windows.
  - The **Anomaly Detection app is deprecated**; custom alerts go in **Settings → Analyze and alert → Alerts → All alerts → Custom alerts**.
  - Global service anomaly settings are at **Settings → Analyze and alert → Alerts → Services**. Per-service overrides are at **Services Classic → service → … → Settings → Anomaly detection**.
  - Grail metric: `dt.service.request.failure_count` (dimension `dt.service.name`). Classic metric: `builtin:service.errors.server.count`.
  - Info and Warning events never open Problems.
  - Log events are set up in OpenPipeline (**Davis event processor**, `event.type` property) and time out after 15 minutes by default.
- **Don't write unverified Dynatrace facts** (menu paths, defaults, field names) as certain. Check docs.dynatrace.com first. The **Work** cloud environment allows that host; `curl` works, and the sitemap is at `https://docs.dynatrace.com/docs/sitemap.xml`. If you can't verify something, say so in the doc.

## Working conventions agreed with the owner

- **Commit and push directly to `main`.** No PRs unless asked.
- End commit messages with the attribution trailers the session's system reminder gives. Never put a model name in commits or files.
- Keep the README in its current style: copyable `bash` blocks, one command per block where it matters.
- Cloud sessions run in the owner's **Work** environment, which allows `docs.dynatrace.com`.

## Testing (what can and can't be done in a cloud container)

- `mvn -q clean package -DskipTests` builds `target/dynatrace-demo-2.0.0.jar`. Java and Maven are usually preinstalled.
- `mvn -q clean package` also runs the tests, in a few seconds.
- To sign in to `/app` locally, set `DEMO_PASSWORD` when starting the app.
- To run the app: `mkdir -p /var/log/dynatrace-demo && java -jar target/dynatrace-demo-2.0.0.jar &`, then `curl localhost:8080/normal` (200) and `curl localhost:8080/error` (JSON 500).
- To try the load generator without systemd, set `LOADGEN_CONF`, `LOADGEN_STATE_DIR` (and `LOADGEN_NO_SUDO=1` if not root) to scratch paths. Run `scripts/loadgen.sh` in the background and drive it with `scripts/dtdemo-load`.
- **Cloud containers have no systemd and no Docker daemon,** so `setup.sh` and boot-time start can't be tested end to end here. Verify the pieces separately and say so.

## Status and open items

Done and verified in a container:
- App build and both endpoints.
- The `/error` fix.
- The load generator's rate accuracy (120 req/min at 25% target gave 120 requests at 27% errors) and spike, calm, baseline and input validation.
- Two-user permissions (the service user vs root running `dtdemo-load`).
- Behaviour while the app is down.
- The demo store: tests, and a browser run with a stand-in for the RUM API.

Verified on the owner's VM (Ubuntu 24.04, December 2026):
- `setup.sh` end to end, both as a first install and as the update from v1 to v2, and both services after a reboot.
- OneAgent adds the RUM script to the sign-in page, and page loads arrive in Dynatrace.

Not yet verified:
- **RUM with signed-in sessions:** the user ID and the location in the tenant, and the VPN test in RUM.md.
- **The DYNATRACE.md steps have never been tried in a real Dynatrace tenant.**
- The owner's screenshot showed a service-scoped **Settings → Analyze and alert → Alerts** page. The docs only describe the Services Classic route for per-service anomaly settings, so it's unconfirmed whether that page offers the Services settings for one service.

Possible follow-ups the owner hasn't asked for yet:
- A `<developers>` entry in `pom.xml` for Sam JD. The README already has the author.

Other branches on the remote, `claude/blissful-maxwell-3la93g` and `claude/clever-bohr-neprz8`, hold Dynatrace dashboard work from other sessions. They aren't part of this app and aren't merged into `main`, so leave them alone unless asked.

## History (for orientation)

1. Imported the original zip (app, `setup.sh`, pom, logback). Rewrote the installer and added the systemd unit, `trigger.sh`, README and uninstall script. Fixed the `/error` collision.
2. Added DYNATRACE.md, which explains why single errors don't open Problems and gives three ways to get one, plus `baseline`/`storm` modes in `trigger.sh`.
3. Added the newer-platform paths after the owner's screenshot of the new Settings UI.
4. Added the continuous load generator service, `dtdemo-load`, and setup/uninstall integration, and raised the thresholds above the background error rate.
5. Moved the work branch to `main`, after which the owner deleted `master`.
6. Checked DYNATRACE.md against docs.dynatrace.com and corrected it.
7. Added Sam JD as author.
8. Added this CLAUDE.md.
9. v2.0.0: added the demo store with sign-in, RUM user ID, a page that divides by zero, and the login records switch. Added RUM.md.
