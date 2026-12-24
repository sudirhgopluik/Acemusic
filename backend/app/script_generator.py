from __future__ import annotations

import base64
import json
import re
from typing import Any

from .models import LiveServerStartRequest, SongGenerationRequest


def slugify_title(title: str) -> str:
    """Convert a song/kernel title into a Kaggle-compliant slug."""
    cleaned = re.sub(r"[^a-zA-Z0-9]+", "-", title.strip().lower()).strip("-")
    if len(cleaned) < 5:
        cleaned = f"acemusic-{cleaned or 'song'}"
    return cleaned[:50].strip("-")


def build_kernel_metadata(
    title: str,
    username: str,
    slug: str,
    code_file: str = "run_acemusic.py",
    is_private: bool = True,
    model_dataset_source: str | None = None,
) -> dict[str, Any]:
    """Build Kaggle kernel-metadata.json compatible with kaggle-cli `kaggle kernels push`."""
    dataset_sources: list[str] = []
    if model_dataset_source and model_dataset_source.strip():
        dataset_sources.append(model_dataset_source.strip())

    return {
        "id": f"{username}/{slug}",
        "title": title.strip(),
        "code_file": code_file,
        "language": "python",
        "kernel_type": "script",
        "is_private": str(is_private).lower(),
        "enable_gpu": "true",
        "enable_tpu": "false",
        "enable_internet": "true",
        "dataset_sources": dataset_sources,
        "competition_sources": [],
        "kernel_sources": [],
        "model_sources": [],
    }


def _shared_runtime_helpers() -> str:
    return '''
WORK_DIR = Path("/kaggle/working") if Path("/kaggle/working").exists() else Path.cwd()
ACE_BIN_DIR = Path.home() / ".local" / "bin"
CACHE_ROOT = Path("/tmp/acemusic_runtime")
MODELS_DIR = CACHE_ROOT / "models"
SONGS_DIR = CACHE_ROOT / "songs"


def run_cmd(cmd, env=None, check=True, capture_output=False):
    print(f"\\n>>> Running: {cmd}", flush=True)
    result = subprocess.run(
        cmd,
        shell=isinstance(cmd, str),
        env=env,
        check=False,
        text=True,
        capture_output=capture_output,
    )
    if capture_output:
        if result.stdout:
            print(result.stdout, flush=True)
        if result.stderr:
            print(result.stderr, file=sys.stderr, flush=True)
    if check and result.returncode != 0:
        raise RuntimeError(f"Command failed ({result.returncode}): {cmd}")
    return result


def detect_cached_models_dir() -> Path:
    input_root = Path("/kaggle/input")
    if input_root.exists():
        for candidate in input_root.rglob("lm*"):
            if candidate.is_dir() and any((candidate.parent / sub).exists() for sub in ("dit", "decoder", "lm", "lm-int4", "lm-int8")):
                print(f"Found cached models in Kaggle Input: {candidate.parent}", flush=True)
                return candidate.parent
    MODELS_DIR.mkdir(parents=True, exist_ok=True)
    return MODELS_DIR


def ensure_uv_installed(env: dict) -> str:
    env.pop("UV_INSTALL_DIR", None)
    tools_dir = CACHE_ROOT / "tools"
    tools_dir.mkdir(parents=True, exist_ok=True)
    uv_bin = tools_dir / "uv"
    if not uv_bin.exists():
        print("Installing latest uv for ACE-Music...", flush=True)
        install_env = env.copy()
        install_env["UV_UNMANAGED_INSTALL"] = str(tools_dir)
        run_cmd(
            "curl -LsSf https://astral.sh/uv/install.sh | sh",
            env=install_env,
            check=True,
        )
    if not uv_bin.exists():
        found = shutil.which("uv", path=env.get("PATH", ""))
        if not found:
            raise RuntimeError("uv binary not found after install")
        uv_bin = Path(found)
    env["ACEMUSIC_UV"] = str(uv_bin)
    env["PATH"] = f"{tools_dir}:{env.get('PATH', '')}"
    run_cmd([str(uv_bin), "--version"], env=env, check=True)
    return str(uv_bin)


def ensure_acemusic_installed(env: dict) -> str:
    acemusic_bin = shutil.which("acemusic", path=env.get("PATH", ""))
    if acemusic_bin:
        return acemusic_bin
    ACE_BIN_DIR.mkdir(parents=True, exist_ok=True)
    target = ACE_BIN_DIR / "acemusic"
    print("Downloading ACE-Music-V1-Flash Linux x86_64 binary...", flush=True)
    run_cmd(
        f"curl -fsSL https://github.com/ACE-Music/ACE-Music-V1-Flash/releases/latest/download/acemusic-linux-x86_64.tar.gz | tar -xz -C '{ACE_BIN_DIR}' acemusic && chmod 755 '{target}'",
        env=env,
        check=True,
    )
    if not target.exists():
        raise RuntimeError("acemusic binary not found after extraction")
    return str(target)


def prepare_acemusic_env(precision: str, staged_low_vram: bool, loop_depth: int):
    run_cmd("nvidia-smi || true; df -h / /tmp /kaggle/working 2>/dev/null || df -h", check=False)
    env = os.environ.copy()
    env["PATH"] = f"{ACE_BIN_DIR}:/usr/local/bin:{Path.home() / '.cargo' / 'bin'}:{env.get('PATH', '')}"
    for sub in ("cache", "uv-cache", "local-share", "models", "songs", "tools", "outbox"):
        (CACHE_ROOT / sub).mkdir(parents=True, exist_ok=True)
    env["XDG_CACHE_HOME"] = str(CACHE_ROOT / "cache")
    env["XDG_DATA_HOME"] = str(CACHE_ROOT / "local-share")
    env["UV_CACHE_DIR"] = str(CACHE_ROOT / "uv-cache")
    env["HF_HOME"] = str(CACHE_ROOT / "cache" / "huggingface")
    if staged_low_vram:
        env["ACEMUSIC_LOW_VRAM"] = "1"

    ensure_uv_installed(env)
    acemusic_bin = ensure_acemusic_installed(env)
    models_dir = detect_cached_models_dir()

    run_cmd([acemusic_bin, "--version"], env=env, check=False)
    run_cmd([acemusic_bin, "hardware"], env=env, check=False)

    setup_cmd = [acemusic_bin, "setup", "--models", str(models_dir)]
    download_cmd = [acemusic_bin, "download", "--models", str(models_dir)]
    if precision and precision != "auto":
        setup_cmd.extend(["--precision", precision])
        download_cmd.extend(["--precision", precision])

    run_cmd(setup_cmd, env=env, check=True)
    run_cmd(download_cmd, env=env, check=True)

    service_cmd = [
        acemusic_bin, "service", "start",
        "--models", str(models_dir),
        "--out", str(SONGS_DIR),
        "--loop-depth", str(loop_depth),
    ]
    if staged_low_vram:
        service_cmd.append("--staged")
    if precision == "int4":
        service_cmd.extend(["--bits", "4"])
    elif precision == "int8":
        service_cmd.extend(["--bits", "8"])
    elif precision == "bf16":
        service_cmd.extend(["--bits", "16"])

    run_cmd(service_cmd, env=env, check=True)
    return acemusic_bin, env


def parse_acemusic_json(stdout_text: str) -> dict:
    stdout_clean = (stdout_text or "").strip()
    if not stdout_clean:
        return {}
    try:
        return json.loads(stdout_clean)
    except json.JSONDecodeError:
        first_brace = stdout_clean.find("{")
        last_brace = stdout_clean.rfind("}")
        if first_brace != -1 and last_brace > first_brace:
            try:
                return json.loads(stdout_clean[first_brace : last_brace + 1])
            except json.JSONDecodeError:
                return {}
    return {}


def render_single_song(acemusic_bin: str, env: dict, job: dict, out_dir: Path, filename_prefix: str = "") -> dict:
    t0 = time.time()
    ext = job.get("audio_format", "mp3")
    safe_base = "".join(c if c.isalnum() or c in "-_" else "_" for c in job["title"]).strip("_") or "song"
    stem = f"{filename_prefix}{safe_base}" if filename_prefix else safe_base
    output_audio = out_dir / f"{stem}.{ext}"
    score_output = out_dir / f"{stem}.abc"

    gen_cmd = [
        acemusic_bin, "run", job["description"],
        "--format", ext,
        "-o", str(output_audio),
        "--json",
    ]

    lyrics = (job.get("lyrics") or "").strip()
    if lyrics:
        lyrics_file = CACHE_ROOT / f"{stem}_lyrics.txt"
        lyrics_file.write_text(lyrics, encoding="utf-8")
        gen_cmd.extend(["--lyrics-file", str(lyrics_file)])

    if job.get("duration"):
        gen_cmd.extend(["--duration", str(job["duration"])])
    if job.get("seed") is not None:
        gen_cmd.extend(["--seed", str(job["seed"])])
    if job.get("generate_abc"):
        gen_cmd.extend(["--abc", "--score-output", str(score_output)])
    if job.get("whole_song"):
        gen_cmd.append("--whole-song")

    plan_lines = []
    if job.get("bpm"):
        plan_lines.append(f"bpm: {job['bpm']}")
    if job.get("keyscale"):
        plan_lines.append(f"keyscale: {job['keyscale']}")
    if job.get("timesignature"):
        plan_lines.append(f"timesignature: {job['timesignature']}")
    if job.get("language"):
        plan_lines.append(f"language: {job['language']}")
    if plan_lines:
        plan_file = CACHE_ROOT / f"{stem}_plan.yaml"
        plan_file.write_text("\\n".join(plan_lines) + "\\n", encoding="utf-8")
        gen_cmd.extend(["--plan", str(plan_file)])

    result = run_cmd(gen_cmd, env=env, check=True, capture_output=True)
    parsed = parse_acemusic_json(result.stdout)
    plan = parsed.get("plan") if isinstance(parsed.get("plan"), dict) else {}

    return {
        "title": job["title"],
        "description": job["description"],
        "lyrics": lyrics,
        "audio_file": output_audio.name,
        "score_file": score_output.name if score_output.exists() else None,
        "audio_format": ext,
        "bpm": plan.get("bpm") or job.get("bpm"),
        "keyscale": plan.get("keyscale") or job.get("keyscale"),
        "duration": plan.get("duration") or job.get("duration"),
        "elapsed_seconds": round(time.time() - t0, 2),
        "acemusic_result": parsed,
        "config": job,
    }
'''.strip()


def generate_kaggle_runner_script(request: SongGenerationRequest) -> str:
    """Generate a single-shot Kaggle GPU runner script that produces 1 song and stops GPU."""
    job_config = {
        "title": request.title.strip(),
        "description": request.description.strip(),
        "lyrics": request.lyrics,
        "duration": request.duration,
        "seed": request.seed,
        "audio_format": request.audio_format,
        "generate_abc": request.generate_abc,
        "bpm": request.bpm,
        "keyscale": request.keyscale.strip() if request.keyscale else None,
        "timesignature": request.timesignature,
        "language": request.language.strip() if request.language else None,
        "precision": request.precision,
        "staged_low_vram": request.staged_low_vram,
        "loop_depth": request.loop_depth,
        "whole_song": request.whole_song,
    }
    config_b64 = base64.b64encode(
        json.dumps(job_config, ensure_ascii=False, indent=2).encode("utf-8")
    ).decode("ascii")

    return f'''#!/usr/bin/env python3
# ACE-Music V1 Flash — Kaggle GPU Batch Runner Script
# Generated by ACE Music Studio Android App + Kaggle CLI Backend.
# Repository: https://github.com/ACE-Music/ACE-Music-V1-Flash

import base64
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

JOB_CONFIG = json.loads(base64.b64decode("{config_b64}").decode("utf-8"))

{_shared_runtime_helpers()}


def main():
    t0 = time.time()
    print("=== ACE-Music V1 Flash Kaggle GPU Runner ===", flush=True)
    print(f"Title: {{JOB_CONFIG['title']}}", flush=True)

    acemusic_bin, env = prepare_acemusic_env(
        precision=JOB_CONFIG.get("precision", "auto"),
        staged_low_vram=bool(JOB_CONFIG.get("staged_low_vram", False)),
        loop_depth=int(JOB_CONFIG.get("loop_depth", 2)),
    )
    try:
        metadata = render_single_song(acemusic_bin, env, JOB_CONFIG, WORK_DIR)
        metadata["total_elapsed_seconds"] = round(time.time() - t0, 2)
        (WORK_DIR / "song_metadata.json").write_text(
            json.dumps(metadata, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        print(f"\\nSUCCESS! Generated {{metadata['audio_file']}} in {{metadata['total_elapsed_seconds']}}s", flush=True)
    finally:
        run_cmd([acemusic_bin, "service", "stop"], env=env, check=False)


if __name__ == "__main__":
    main()
'''


def generate_live_server_script(
    request: LiveServerStartRequest,
    owner: str,
    queue_slug: str = "acemusic-live-queue",
    outbox_slug: str = "acemusic-live-outbox",
) -> str:
    """
    Generate a Zero-Tunnel Kaggle GPU Live Server script.
    Uses ONLY official Kaggle Datasets API via the kernel's built-in KAGGLE_API_V1_TOKEN:
      - Polls `<owner>/<queue_slug>/queue.json` for new song requests or `shutdown`
      - Keeps `acemusic` resident in VRAM (warmup once, ~45s per song afterwards!)
      - Publishes `server_state.json` + finished audio files to `<owner>/<outbox_slug>`
      - Auto-stops after `idle_timeout_minutes` of inactivity to protect GPU quota
    """
    server_config = {
        "owner": owner,
        "queue_slug": queue_slug,
        "outbox_slug": outbox_slug,
        "precision": request.precision,
        "staged_low_vram": request.staged_low_vram,
        "loop_depth": request.loop_depth,
        "idle_timeout_minutes": request.idle_timeout_minutes,
        "poll_interval_seconds": request.poll_interval_seconds,
        "max_kept_songs": 10,
    }
    config_b64 = base64.b64encode(
        json.dumps(server_config, ensure_ascii=False, indent=2).encode("utf-8")
    ).decode("ascii")

    return f'''#!/usr/bin/env python3
# ACE-Music V1 Flash — Zero-Tunnel Kaggle GPU Live Server
# Uses ONLY official Kaggle Datasets API (queue + outbox) — NO tunnels, 100% Kaggle TOS compliant!

import base64
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path
import requests

SERVER_CONFIG = json.loads(base64.b64decode("{config_b64}").decode("utf-8"))

{_shared_runtime_helpers()}

API_BASE = "https://api.kaggle.com/v1"


def get_kaggle_token() -> str:
    tok_path = os.environ.get("KAGGLE_API_V1_TOKEN")
    if tok_path and Path(tok_path).exists():
        val = Path(tok_path).read_text(encoding="utf-8").strip()
        if val:
            return val
    env_tok = os.environ.get("KAGGLE_API_TOKEN", "").strip()
    if env_tok:
        return env_tok
    raise RuntimeError("Tidak menemukan KAGGLE_API_V1_TOKEN di dalam container Kaggle.")


def kaggle_headers() -> dict:
    return {{
        "Authorization": f"Bearer {{get_kaggle_token()}}",
        "Content-Type": "application/json",
        "User-Agent": "kaggle-api/v1.7.0 (AceMusicLiveServer/1.1)",
    }}


def read_queue(owner: str, queue_slug: str) -> dict | None:
    try:
        r = requests.post(
            f"{{API_BASE}}/datasets.DatasetApiService/DownloadDataset",
            headers=kaggle_headers(),
            json={{"ownerSlug": owner, "datasetSlug": queue_slug, "fileName": "queue.json", "raw": True}},
            timeout=30,
        )
        if r.status_code == 200 and r.text.strip():
            return r.json()
    except Exception as exc:
        print(f"[LiveServer] Poll queue warning: {{exc}}", flush=True)
    return None


def publish_outbox(owner: str, outbox_slug: str, outbox_dir: Path, note: str) -> None:
    files_to_upload = [p for p in sorted(outbox_dir.iterdir()) if p.is_file()]
    if not files_to_upload:
        return
    headers = kaggle_headers()
    file_tokens = []
    for path in files_to_upload:
        data = path.read_bytes()
        rb = requests.post(
            f"{{API_BASE}}/blobs.BlobApiService/StartBlobUpload",
            headers=headers,
            json={{
                "type": "DATASET",
                "name": path.name,
                "contentLength": len(data),
                "lastModifiedEpochSeconds": int(path.stat().st_mtime),
            }},
            timeout=60,
        )
        rb.raise_for_status()
        blob_info = rb.json()
        put_r = requests.put(blob_info["createUrl"], data=data, timeout=180)
        put_r.raise_for_status()
        file_tokens.append({{"token": blob_info["token"]}})

    rv = requests.post(
        f"{{API_BASE}}/datasets.DatasetApiService/CreateDatasetVersion",
        headers=headers,
        json={{
            "ownerSlug": owner,
            "datasetSlug": outbox_slug,
            "body": {{
                "versionNotes": note[:180],
                "deleteOldVersions": True,
                "files": file_tokens,
            }},
        }},
        timeout=60,
    )
    if rv.status_code != 200 or rv.json().get("error"):
        rc = requests.post(
            f"{{API_BASE}}/datasets.DatasetApiService/CreateDataset",
            headers=headers,
            json={{
                "ownerSlug": owner,
                "slug": outbox_slug,
                "title": "ACE Music Live Outbox",
                "licenseName": "CC0-1.0",
                "isPrivate": True,
                "files": file_tokens,
            }},
            timeout=60,
        )
        if rc.status_code != 200:
            print(f"[LiveServer] Outbox create warning: {{rc.status_code}} {{rc.text[:250]}}", flush=True)


def detect_gpu_label() -> str:
    res = subprocess.run(
        ["nvidia-smi", "--query-gpu=name,memory.total", "--format=csv,noheader"],
        capture_output=True,
        text=True,
        check=False,
    )
    if res.returncode == 0 and res.stdout.strip():
        return res.stdout.strip().splitlines()[0]
    return "Kaggle GPU"


def prune_old_audio(outbox_dir: Path, max_kept: int) -> None:
    audio_files = sorted(
        [p for p in outbox_dir.iterdir() if p.is_file() and p.suffix.lower() in (".mp3", ".flac", ".wav")],
        key=lambda p: p.stat().st_mtime,
        reverse=True,
    )
    for old in audio_files[max_kept:]:
        old.unlink(missing_ok=True)
        old.with_suffix(".abc").unlink(missing_ok=True)


def main():
    owner = SERVER_CONFIG["owner"]
    queue_slug = SERVER_CONFIG["queue_slug"]
    outbox_slug = SERVER_CONFIG["outbox_slug"]
    idle_limit_sec = max(5, int(SERVER_CONFIG.get("idle_timeout_minutes", 30))) * 60
    poll_interval = max(4, int(SERVER_CONFIG.get("poll_interval_seconds", 6)))
    max_kept = int(SERVER_CONFIG.get("max_kept_songs", 10))

    outbox_dir = CACHE_ROOT / "outbox"
    outbox_dir.mkdir(parents=True, exist_ok=True)
    started_at = int(time.time())
    gpu_label = detect_gpu_label()

    state = {{
        "state": "STARTING",
        "gpu": gpu_label,
        "startedAt": started_at,
        "heartbeatAt": started_at,
        "idleTimeoutMinutes": SERVER_CONFIG.get("idle_timeout_minutes", 30),
        "activeJobId": None,
        "activeJobTitle": None,
        "completedJobs": {{}},
        "message": "Menyiapkan environment & kompilasi model ACE-Music V1 Flash (1x warmup ~15 menit)...",
    }}

    def flush_state(note: str):
        state["heartbeatAt"] = int(time.time())
        (outbox_dir / "server_state.json").write_text(
            json.dumps(state, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        try:
            publish_outbox(owner, outbox_slug, outbox_dir, note)
        except Exception as exc:
            print(f"[LiveServer] Failed publishing outbox: {{exc}}", flush=True)

    print("=== ACE-Music V1 Flash Zero-Tunnel Live Server ===", flush=True)
    print(f"Queue : {{owner}}/{{queue_slug}}", flush=True)
    print(f"Outbox: {{owner}}/{{outbox_slug}}", flush=True)
    flush_state("server starting")

    acemusic_bin = None
    env = os.environ.copy()
    try:
        acemusic_bin, env = prepare_acemusic_env(
            precision=SERVER_CONFIG.get("precision", "auto"),
            staged_low_vram=bool(SERVER_CONFIG.get("staged_low_vram", False)),
            loop_depth=int(SERVER_CONFIG.get("loop_depth", 2)),
        )
    except Exception as exc:
        state["state"] = "ERROR"
        state["message"] = f"Startup gagal: {{exc}}"
        flush_state("server startup error")
        raise

    state["state"] = "READY"
    state["message"] = "GPU siap & hangat! Lagu baru dari aplikasi akan dirender dalam ~30-60 detik."
    flush_state("server ready")

    processed_ids: set[str] = set()
    last_activity = time.time()
    last_heartbeat = time.time()

    try:
        while True:
            queue = read_queue(owner, queue_slug) or {{}}
            cmd = str(queue.get("command") or "run").lower().strip()
            if cmd == "shutdown":
                print("[LiveServer] Menerima perintah shutdown dari aplikasi. Mematikan GPU...", flush=True)
                state["state"] = "STOPPED"
                state["activeJobId"] = None
                state["activeJobTitle"] = None
                state["message"] = "Server dimatikan oleh pengguna (kuota GPU aman)."
                flush_state("shutdown by user")
                break

            jobs = queue.get("jobs") or []
            pending = [j for j in jobs if j.get("id") and j["id"] not in processed_ids]

            if pending:
                job = pending[0]
                job_id = str(job["id"])
                title = str(job.get("title") or f"Song {{job_id}}")
                print(f"\\n[LiveServer] Rendering job {{job_id}}: {{title}}", flush=True)

                state["state"] = "GENERATING"
                state["activeJobId"] = job_id
                state["activeJobTitle"] = title
                state["message"] = f"Sedang merender: {{title}}..."
                flush_state(f"generating {{job_id}}")

                try:
                    meta = render_single_song(
                        acemusic_bin,
                        env,
                        job,
                        outbox_dir,
                        filename_prefix=f"{{job_id}}_",
                    )
                    # Also mirror copy into /kaggle/working for permanent archive
                    shutil.copy2(outbox_dir / meta["audio_file"], WORK_DIR / meta["audio_file"])
                    if meta.get("score_file") and (outbox_dir / meta["score_file"]).exists():
                        shutil.copy2(outbox_dir / meta["score_file"], WORK_DIR / meta["score_file"])
                    prune_old_audio(outbox_dir, max_kept)

                    state["completedJobs"][job_id] = {{
                        "status": "COMPLETE",
                        "title": title,
                        "audioFile": meta["audio_file"],
                        "scoreFile": meta.get("score_file"),
                        "audioFormat": meta["audio_format"],
                        "bpm": meta.get("bpm"),
                        "keyscale": meta.get("keyscale"),
                        "duration": meta.get("duration"),
                        "elapsedSeconds": meta["elapsed_seconds"],
                        "error": None,
                    }}
                    print(f"[LiveServer] DONE {{job_id}} in {{meta['elapsed_seconds']}}s -> {{meta['audio_file']}}", flush=True)
                except Exception as exc:
                    state["completedJobs"][job_id] = {{
                        "status": "ERROR",
                        "title": title,
                        "error": str(exc),
                    }}
                    print(f"[LiveServer] ERROR {{job_id}}: {{exc}}", flush=True)

                processed_ids.add(job_id)
                last_activity = time.time()
                last_heartbeat = time.time()
                state["state"] = "READY"
                state["activeJobId"] = None
                state["activeJobTitle"] = None
                state["message"] = f"Selesai! Menunggu lagu berikutnya (auto-stop jika idle {{SERVER_CONFIG.get('idle_timeout_minutes', 30)}} mnt)."
                flush_state(f"completed {{job_id}}")
                continue

            # Auto-idle shutdown protection
            idle_sec = time.time() - last_activity
            if idle_sec >= idle_limit_sec:
                print(f"[LiveServer] Idle {{int(idle_sec)}}s >= batas {{idle_limit_sec}}s. Auto-stop untuk hemat kuota GPU.", flush=True)
                state["state"] = "STOPPED"
                state["message"] = "Auto-stop setelah idle (menghemat kuota GPU Kaggle)."
                flush_state("auto idle shutdown")
                break

            # Periodic heartbeat every 90s while idle
            if time.time() - last_heartbeat >= 90:
                last_heartbeat = time.time()
                flush_state("heartbeat ready")

            time.sleep(poll_interval)
    finally:
        if acemusic_bin:
            run_cmd([acemusic_bin, "service", "stop"], env=env, check=False)


if __name__ == "__main__":
    main()
'''
