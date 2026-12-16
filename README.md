<p align="center">
  <img src="assets/icon.png" alt="TraceSama Logo" width="128" height="128" />
</p>

# TraceSama

Self-hosted personal video tracing suite (**Android Kotlin + Jetpack Compose** client and **Python FastAPI** backend) designed to extract deduplicated keyframes from short social clips and locate original sources or **extended cuts** (`matched_duration > input_duration`).

- **100% deterministic pipeline — zero AI, LLM, or ML dependencies.** Uses `yt-dlp`, `ffmpeg`, `ffprobe`, perceptual hashing (`imagehash` pHash + dHash), SQLite, and pluggable reverse-image search API adapters.
- **Residential Tailscale Exit-Node Egress.** Outbound social fetches (`yt-dlp` + `httpx`) route through a userspace Tailscale HTTP/SOCKS5 proxy (`127.0.0.1:1056` / `127.0.0.1:1055`) that can be shared with **SaveSama**, while incoming FastAPI traffic stays direct.

---

## Architecture

```mermaid
flowchart LR
    A["Android Client\n(Kotlin + Compose M3)"] -->|"Direct HTTP / Tailscale MagicDNS\nhttp://sama-server:8000"| B["TraceSama Backend\n(FastAPI + SQLite + BackgroundTasks)"]
    B -->|"ffmpeg / ffprobe"| C["Scene / Interval Keyframes\n+ pHash & dHash Dedup"]
    B -->|"yt-dlp + httpx\nOUTBOUND_PROXY_URL=http://127.0.0.1:1056"| P["tailscale-proxy Sidecar\n(TS_USERSPACE=true\n127.0.0.1:1056 HTTP / :1055 SOCKS5)"]
    S["SaveSama\n(Host or Shared Stack)"] -->|"Shared Local Proxy\nhttp://127.0.0.1:1056"| P
    P -->|"WireGuard Exit Node"| E["Residential Tailscale Exit Node"]
    E --> M["Social Platforms & Reverse Search APIs\n(IG, Threads, X, YouTube, Bing / SerpApi)"]
```

---

## Monorepo Layout

```text
tracesama/
├── docker-compose.yml       # tailscale-proxy sidecar + tracesama-backend
├── .env.example             # Tailscale, proxy fallback, and search provider config
├── backend/                 # FastAPI service, deterministic media/hash pipeline, pytest suite
│   ├── Dockerfile
│   ├── pyproject.toml
│   ├── app/
│   │   ├── main.py          # /jobs/extract, /jobs/{id}/search, /jobs/{id}, /network/egress-check, /health
│   │   ├── network.py       # Proxy chain failover + direct vs proxied IP egress check
│   │   ├── media.py         # yt-dlp (proxy + cookies.txt), ffprobe duration, ffmpeg keyframe extraction
│   │   ├── dedup.py         # Deterministic pHash + dHash Hamming-distance deduplication
│   │   ├── ranking.py       # Duration-delta classification & extended-cut ranking
│   │   └── providers/       # ReverseSearchProvider ABC + Bing Visual, SerpApi Lens, Mock
│   └── tests/               # Unit + end-to-end API tests
└── android/                 # Native Kotlin + Jetpack Compose (Material 3) Android app
```

---

## Quick Start: Self-Hosting with Tailscale Exit Node

### 1. Prepare a Residential Tailscale Exit Node
On a home Raspberry Pi, Mac, Linux box, or Apple TV on your tailnet:

```bash
tailscale up --advertise-exit-node
```

Approve the exit node in the [Tailscale Admin Console](https://login.tailscale.com/admin/machines) (**Edit route settings -> Use as exit node**).

### 2. Configure Environment
```bash
cp .env.example .env
```

Edit `.env` and set:
- `TS_AUTHKEY`: an auth key from Tailscale Admin Console (`Settings -> Keys`).
- `TS_EXIT_NODE`: the hostname or Tailscale IP of your residential exit node.
- Optional reverse-search credentials:
  - `BING_VISUAL_SEARCH_KEY` (uploads frame bytes directly — works on a completely private tailnet without exposing TraceSama publicly).
  - `SERPAPI_API_KEY` + `PUBLIC_BASE_URL` (Google Lens via SerpApi).
  - Leave both empty to use the built-in deterministic `mock` provider for testing.

*(Optional)* For Instagram/Threads/X clips that require login, place a Netscape-format `cookies.txt` in the repo root and uncomment the `cookies.txt` volume line in `docker-compose.yml`.

### 3. Start the Stack
```bash
docker compose up -d --build
```

### 4. Verify Tailscale Egress
```bash
curl -s http://127.0.0.1:8000/network/egress-check | jq
```

You should see `"status": "protected"`, `"is_tailscale_egress_active": true`, and a `proxied_ip` matching your residential exit node rather than your VPS `direct_ip`.

---

## Sharing `127.0.0.1:1056` with SaveSama

`docker-compose.yml` publishes the Tailscale userspace proxy strictly to the host loopback interface (`127.0.0.1:1056` HTTP and `127.0.0.1:1055` SOCKS5).

- **If SaveSama runs directly on the host (systemd / Python / Node / Go):**
  Point SaveSama's proxy environment variable to:
  ```bash
  HTTP_PROXY=http://127.0.0.1:1056
  HTTPS_PROXY=http://127.0.0.1:1056
  # or SOCKS5:
  ALL_PROXY=socks5h://127.0.0.1:1055
  ```
- **If SaveSama runs in Docker on the same host:**
  Either attach it with `network_mode: "container:tracesama-tailscale-proxy"` (using `http://127.0.0.1:1056`) or use `extra_hosts: ["host.docker.internal:host-gateway"]` with `http://host.docker.internal:1056`.

### Without Tailscale (`FALLBACK_PROXY_URLS`)
If you do not use Tailscale, run `tracesama-backend` standalone (or remove `network_mode: "service:tailscale-proxy"`) and configure:

```bash
OUTBOUND_PROXY_URL=http://user:pass@primary-proxy:8080
FALLBACK_PROXY_URLS=http://backup-proxy-1:8080,socks5h://backup-proxy-2:1080
```

`TraceSama` automatically fails over in order across `OUTBOUND_PROXY_URL` and `FALLBACK_PROXY_URLS` for both `yt-dlp` and `httpx`.

---

## Backend Local Development & Tests

```bash
cd backend
uv venv .venv
uv pip install --python .venv/bin/python -e ".[dev]"

# Run unit + API tests (pHash dedup, duration-delta ranking, proxy fallback, ffmpeg pipeline)
.venv/bin/pytest -v

# Start local dev server
.venv/bin/uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
```

### API Endpoints
| Method | Path | Purpose |
|---|---|---|
| `GET` | `/health` | Service health, `ffmpeg`/`ffprobe`/`yt-dlp` checks, `cookies.txt` status, available providers |
| `GET` | `/network/egress-check` | Compares direct server IP vs active outbound proxy IP (`protected`, `same_ip_warning`, `proxy_unreachable`, `unconfigured`) |
| `POST` | `/jobs/extract` | Accepts JSON (`url`, `mode`, `interval_seconds`, `scene_threshold`, `max_frames`) or multipart `file` upload |
| `GET` | `/jobs/{id}` | Job status, stage progress, deduplicated keyframes, and duration-ranked matches |
| `GET` | `/jobs/{id}/frames/{frame_id}` | Serves extracted JPEG keyframe |
| `POST` | `/jobs/{id}/search` | Runs reverse-image search on selected frame IDs and ranks extended cuts (`matched_duration > input_duration`) |

### Adding a Custom Reverse-Search Provider
Subclass `ReverseSearchProvider` in `backend/app/providers/base.py`, implement `is_configured()` and `search_frame()`, and register it inside `build_default_provider_registry()` in `backend/app/services/jobs.py`.

---

## Android App (`android/`)

1. Open `android/` in Android Studio (JDK 17, Android SDK 36) or build from CLI:
   ```bash
   cd android
   ./gradlew assembleDebug testDebugUnitTest
   ```
2. Install on your phone over ADB (`adb install app/build/outputs/apk/debug/app-debug.apk`).
3. Open **Settings & History**, enter your backend URL (e.g., `http://sama-server:8000` over Tailscale MagicDNS or your public HTTPS URL), tap **Save & Verify Connection**, and verify **Tailscale Egress Active**.
4. You can also use Android's native **Share** sheet from Instagram, Threads, X, YouTube, or Facebook directly into **TraceSama**.
