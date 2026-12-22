from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import tempfile
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

from .models import (
    KaggleHealthResponse,
    KaggleJobOutputResponse,
    KaggleJobStatusResponse,
    KaggleJobSubmissionResponse,
    OutputFileItem,
    SongGenerationRequest,
)
from .script_generator import (
    build_kernel_metadata,
    generate_kaggle_runner_script,
    slugify_title,
)

AUDIO_EXTENSIONS = {".mp3", ".flac", ".wav", ".m4a", ".opus", ".ogg"}


@dataclass
class KaggleAuthOverride:
    api_token: Optional[str] = None
    username: Optional[str] = None
    api_key: Optional[str] = None


class KaggleCliError(RuntimeError):
    pass


class KaggleCliRunner:
    """Executes official `kaggle` CLI (https://github.com/Kaggle/kaggle-cli.git) commands."""

    def __init__(self, workspace_root: Optional[Path] = None, kaggle_bin: Optional[str] = None):
        self.workspace_root = workspace_root or Path(
            os.environ.get("ACEMUSIC_WORK_DIR", Path.cwd() / "work_jobs")
        )
        self.workspace_root.mkdir(parents=True, exist_ok=True)
        self.kaggle_bin = kaggle_bin or shutil.which("kaggle") or "kaggle"

    def _prepare_env(self, auth: Optional[KaggleAuthOverride]) -> tuple[dict[str, str], Optional[Path]]:
        env = os.environ.copy()
        temp_config_dir: Optional[Path] = None

        if auth and (auth.api_token or (auth.username and auth.api_key)):
            temp_config_dir = Path(tempfile.mkdtemp(prefix="kaggle_cfg_"))
            env["KAGGLE_CONFIG_DIR"] = str(temp_config_dir)
            if auth.api_token:
                env["KAGGLE_API_TOKEN"] = auth.api_token.strip()
                (temp_config_dir / "access_token").write_text(auth.api_token.strip(), encoding="utf-8")
            elif auth.username and auth.api_key:
                env["KAGGLE_USERNAME"] = auth.username.strip()
                env["KAGGLE_KEY"] = auth.api_key.strip()
                kaggle_json = temp_config_dir / "kaggle.json"
                kaggle_json.write_text(
                    json.dumps({"username": auth.username.strip(), "key": auth.api_key.strip()}),
                    encoding="utf-8",
                )
                kaggle_json.chmod(0o600)

        return env, temp_config_dir

    def _run_kaggle(self, args: list[str], auth: Optional[KaggleAuthOverride] = None) -> subprocess.CompletedProcess:
        env, temp_dir = self._prepare_env(auth)
        try:
            cmd = [self.kaggle_bin, *args]
            proc = subprocess.run(
                cmd,
                env=env,
                text=True,
                capture_output=True,
                timeout=300,
                check=False,
            )
            return proc
        except FileNotFoundError as exc:
            raise KaggleCliError(
                "kaggle CLI not found in PATH. Install with `pip install git+https://github.com/Kaggle/kaggle-cli.git`."
            ) from exc
        finally:
            if temp_dir and temp_dir.exists():
                shutil.rmtree(temp_dir, ignore_errors=True)

    def resolve_username(self, explicit_username: Optional[str], auth: Optional[KaggleAuthOverride]) -> str:
        if explicit_username and explicit_username.strip():
            return explicit_username.strip()
        if auth and auth.username and auth.username.strip():
            return auth.username.strip()
        if os.environ.get("KAGGLE_USERNAME"):
            return os.environ["KAGGLE_USERNAME"].strip()
        kaggle_json = Path.home() / ".kaggle" / "kaggle.json"
        if kaggle_json.exists():
            try:
                data = json.loads(kaggle_json.read_text(encoding="utf-8"))
                if data.get("username"):
                    return str(data["username"]).strip()
            except Exception:
                pass
        # Attempt to infer username from `kaggle kernels list -m --csv`
        proc = self._run_kaggle(["kernels", "list", "-m", "--page-size", "1", "-v"], auth=auth)
        if proc.returncode == 0:
            lines = [ln.strip() for ln in proc.stdout.splitlines() if ln.strip()]
            if len(lines) >= 2 and "/" in lines[1].split(",")[0]:
                return lines[1].split(",")[0].split("/")[0]
        raise KaggleCliError(
            "Kaggle username is required. Provide `kaggle_username` in request or set KAGGLE_USERNAME / ~/.kaggle/kaggle.json."
        )

    def check_health(self, auth: Optional[KaggleAuthOverride] = None) -> KaggleHealthResponse:
        try:
            ver_proc = self._run_kaggle(["--version"], auth=auth)
        except KaggleCliError as exc:
            return KaggleHealthResponse(
                ok=False,
                kaggle_cli_available=False,
                authenticated=False,
                message=str(exc),
            )

        version_str = (ver_proc.stdout or ver_proc.stderr).strip()
        if ver_proc.returncode != 0:
            return KaggleHealthResponse(
                ok=False,
                kaggle_cli_available=False,
                authenticated=False,
                message=f"kaggle CLI error: {version_str}",
            )

        list_proc = self._run_kaggle(["kernels", "list", "-m", "--page-size", "1", "-v"], auth=auth)
        authenticated = list_proc.returncode == 0
        username = None
        if authenticated:
            try:
                username = self.resolve_username(None, auth)
            except KaggleCliError:
                username = None

        return KaggleHealthResponse(
            ok=authenticated,
            kaggle_cli_available=True,
            kaggle_cli_version=version_str,
            authenticated=authenticated,
            kaggle_username=username,
            message="Kaggle CLI ready and authenticated" if authenticated else (list_proc.stderr or list_proc.stdout).strip(),
        )

    def submit_song_job(
        self,
        request: SongGenerationRequest,
        auth: Optional[KaggleAuthOverride] = None,
    ) -> KaggleJobSubmissionResponse:
        username = self.resolve_username(request.kaggle_username, auth)
        slug = (
            slugify_title(request.kernel_slug)
            if request.kernel_slug and request.kernel_slug.strip()
            else slugify_title(request.title)
        )
        job_id = uuid.uuid4().hex[:10]
        job_dir = self.workspace_root / f"{slug}-{job_id}"
        job_dir.mkdir(parents=True, exist_ok=True)

        script_path = job_dir / "run_acemusic.py"
        script_path.write_text(generate_kaggle_runner_script(request), encoding="utf-8")

        metadata = build_kernel_metadata(request, username=username, slug=slug, code_file="run_acemusic.py")
        (job_dir / "kernel-metadata.json").write_text(
            json.dumps(metadata, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )

        push_args = ["kernels", "push", "-p", str(job_dir), "--accelerator", request.accelerator]
        proc = self._run_kaggle(push_args, auth=auth)
        combined = f"{proc.stdout}\n{proc.stderr}".strip()
        if proc.returncode != 0:
            raise KaggleCliError(f"kaggle kernels push failed: {combined}")

        kernel_ref = f"{username}/{slug}"
        url_match = re.search(r"https://www\.kaggle\.com/\S+", combined)
        kernel_url = url_match.group(0).rstrip(".") if url_match else f"https://www.kaggle.com/code/{kernel_ref}"

        return KaggleJobSubmissionResponse(
            job_id=job_id,
            kernel_ref=kernel_ref,
            kernel_url=kernel_url,
            title=request.title,
            status="QUEUED",
            accelerator=request.accelerator,
            cli_output=combined,
        )

    def get_job_status(
        self,
        kernel_ref: str,
        auth: Optional[KaggleAuthOverride] = None,
    ) -> KaggleJobStatusResponse:
        proc = self._run_kaggle(["kernels", "status", kernel_ref], auth=auth)
        raw = f"{proc.stdout}\n{proc.stderr}".strip()
        if proc.returncode != 0:
            raise KaggleCliError(f"kaggle kernels status failed: {raw}")

        status = "UNKNOWN"
        status_match = re.search(r'has status\s+"([^"]+)"', raw, re.IGNORECASE)
        if status_match:
            raw_status = status_match.group(1)
            # Handle formats like "KernelWorkerStatus.COMPLETE" or "complete"
            status = raw_status.split(".")[-1].upper()
        else:
            upper = raw.upper()
            for candidate in ("COMPLETE", "RUNNING", "QUEUED", "ERROR", "CANCEL_REQUESTED", "CANCEL_ACKNOWLEDGED"):
                if candidate in upper:
                    status = candidate
                    break

        failure_msg = None
        fail_match = re.search(r'failureMessage["\']?\s*[:=]\s*["\']?(.+)', raw, re.IGNORECASE)
        if fail_match:
            failure_msg = fail_match.group(1).strip().strip('"\'')
        elif status == "ERROR":
            failure_msg = raw

        return KaggleJobStatusResponse(
            kernel_ref=kernel_ref,
            status=status,
            failure_message=failure_msg,
            raw_output=raw,
        )

    def fetch_job_output(
        self,
        owner: str,
        slug: str,
        base_url: str,
        auth: Optional[KaggleAuthOverride] = None,
    ) -> KaggleJobOutputResponse:
        kernel_ref = f"{owner}/{slug}"
        out_dir = self.workspace_root / "outputs" / owner / slug
        out_dir.mkdir(parents=True, exist_ok=True)

        proc = self._run_kaggle(
            ["kernels", "output", kernel_ref, "-p", str(out_dir), "--force"],
            auth=auth,
        )
        if proc.returncode != 0:
            raw = f"{proc.stdout}\n{proc.stderr}".strip()
            raise KaggleCliError(f"kaggle kernels output failed: {raw}")

        files: list[OutputFileItem] = []
        log_preview: Optional[str] = None
        metadata: Optional[dict] = None

        for path in sorted(out_dir.iterdir()):
            if not path.is_file():
                continue
            ext = path.suffix.lower()
            if ext == ".log":
                text = path.read_text(encoding="utf-8", errors="replace")
                log_preview = text[-12000:]
            elif path.name == "song_metadata.json":
                try:
                    metadata = json.loads(path.read_text(encoding="utf-8"))
                except Exception:
                    metadata = None
            files.append(
                OutputFileItem(
                    file_name=path.name,
                    size_bytes=path.stat().st_size,
                    download_url=f"{base_url.rstrip('/')}/api/jobs/{owner}/{slug}/files/{path.name}",
                    is_audio=ext in AUDIO_EXTENSIONS,
                )
            )

        return KaggleJobOutputResponse(
            kernel_ref=kernel_ref,
            files=files,
            log_preview=log_preview,
            metadata=metadata,
        )

    def resolve_output_file(self, owner: str, slug: str, filename: str) -> Path:
        base_dir = (self.workspace_root / "outputs" / owner / slug).resolve()
        candidate = (base_dir / filename).resolve()
        if not str(candidate).startswith(str(base_dir)) or not candidate.is_file():
            raise FileNotFoundError(f"Output file not found: {filename}")
        return candidate
